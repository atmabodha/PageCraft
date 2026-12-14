package com.example.imaging

import android.graphics.Bitmap
import com.example.data.model.PageCropQuad
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Conservative, letterhead-safe document boundary detector ("First, do no harm").
 *
 * Detects the true 4 outer paper corners using:
 * 1. Multi-channel Sobel NMS edges + 2-cluster desk segmentation + gradient-barrier flood fill
 * 2. Convex-hull minimum-area edge-extension quad fitting + weighted edge snapping
 * 3. Oriented 4-side Hough line intersection (biased toward the OUTERMOST true paper boundary)
 * 4. Strict anti-overcrop guards that reject any candidate edge that cuts across a letterhead,
 *    horizontal divider line, colored banner, or continuing white paper.
 */
internal object DocumentBoundaryDetector {

    private data class Pt(val x: Float, val y: Float)

    private data class Line2D(val a: Float, val b: Float, val c: Float) {
        fun intersect(other: Line2D): Pt? {
            val det = a * other.b - other.a * b
            if (abs(det) < 1e-4f) return null
            val x = (c * other.b - other.c * b) / det
            val y = (a * other.c - other.a * c) / det
            return Pt(x, y)
        }
    }

    private data class CandidateQuad(
        val tl: Pt,
        val tr: Pt,
        val br: Pt,
        val bl: Pt,
        val sourceBonus: Float = 0f
    )

    private data class ColorRgb(val r: Float, val g: Float, val b: Float)

    fun detectFromBitmap(sample: Bitmap): AutoCropDetectionResult {
        val w = sample.width
        val h = sample.height
        if (w < 32 || h < 32) {
            return AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }
        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        return detect(pixels, w, h)
    }

    fun detect(pixels: IntArray, w: Int, h: Int): AutoCropDetectionResult {
        if (w < 32 || h < 32 || pixels.size < w * h) {
            return AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        val n = w * h
        val rChan = FloatArray(n)
        val gChan = FloatArray(n)
        val bChan = FloatArray(n)
        for (i in 0 until n) {
            val c = pixels[i]
            rChan[i] = ((c shr 16) and 0xFF).toFloat()
            gChan[i] = ((c shr 8) and 0xFF).toFloat()
            bChan[i] = (c and 0xFF).toFloat()
        }

        val blurR = gaussianBlur5x5(rChan, w, h)
        val blurG = gaussianBlur5x5(gChan, w, h)
        val blurB = gaussianBlur5x5(bChan, w, h)
        val luma = FloatArray(n) { i -> 0.299f * blurR[i] + 0.587f * blurG[i] + 0.114f * blurB[i] }

        // Estimate dominant paper color from bright, low-saturation pixels inside the center region
        val paperColor = estimateCentralPaperColor(blurR, blurG, blurB, luma, w, h)
        // Estimate outer-frame background clusters from the 3.5% outer perimeter
        val borderClusters = estimateBorderClusters(blurR, blurG, blurB, luma, w, h)

        // Multi-channel Sobel gradient + NMS
        val gx = FloatArray(n)
        val gy = FloatArray(n)
        val gradMag = FloatArray(n)
        var maxGrad = 1f

        for (y in 1 until h - 1) {
            val rUp = (y - 1) * w
            val rMid = y * w
            val rDn = (y + 1) * w
            for (x in 1 until w - 1) {
                val idx = rMid + x
                val gxR = sobelX(blurR, rUp, rMid, rDn, x)
                val gyR = sobelY(blurR, rUp, rDn, x)
                val gxG = sobelX(blurG, rUp, rMid, rDn, x)
                val gyG = sobelY(blurG, rUp, rDn, x)
                val gxB = sobelX(blurB, rUp, rMid, rDn, x)
                val gyB = sobelY(blurB, rUp, rDn, x)

                val mR = gxR * gxR + gyR * gyR
                val mG = gxG * gxG + gyG * gyG
                val mB = gxB * gxB + gyB * gyB

                val bestGx: Float
                val bestGy: Float
                if (mR >= mG && mR >= mB) {
                    bestGx = gxR; bestGy = gyR
                } else if (mG >= mB) {
                    bestGx = gxG; bestGy = gyG
                } else {
                    bestGx = gxB; bestGy = gyB
                }

                val mag = sqrt((mR + mG + mB) * 0.55f)
                gx[idx] = bestGx
                gy[idx] = bestGy
                gradMag[idx] = mag
                if (mag > maxGrad) maxGrad = mag
            }
        }

        val scaleGrad = 255f / maxGrad.coerceAtLeast(24f)
        for (i in 0 until n) gradMag[i] = (gradMag[i] * scaleGrad).coerceIn(0f, 255f)
        val nms = nonMaximumSuppression(gradMag, gx, gy, w, h)

        val candidates = ArrayList<CandidateQuad>(24)

        // Pipeline A1: 2-Cluster Border Color Model + Otsu + Morphology + Hull Quad
        buildColorSegmentationMask(blurR, blurG, blurB, borderClusters, w, h)?.let { mask ->
            extractQuadFromMask(mask, w, h)?.let { rawQuad ->
                candidates.add(rawQuad.copy(sourceBonus = 0.05f))
                snapQuadToEdges(rawQuad, nms, gx, gy, w, h)?.let { snapped ->
                    candidates.add(snapped.copy(sourceBonus = 0.09f))
                }
            }
        }

        // Pipeline A2: Border-Seeded Gradient-Barrier Flood Fill + Hull Quad
        // (Flood-filling strictly from the outer border naturally stops at the OUTERMOST page edge,
        // so colored letterhead banners inside the page are included in the foreground!)
        buildFloodFillDocumentMask(blurR, blurG, blurB, gradMag, w, h)?.let { mask ->
            extractQuadFromMask(mask, w, h)?.let { rawQuad ->
                candidates.add(rawQuad.copy(sourceBonus = 0.06f))
                snapQuadToEdges(rawQuad, nms, gx, gy, w, h)?.let { snapped ->
                    candidates.add(snapped.copy(sourceBonus = 0.10f))
                }
            }
        }

        // Pipeline B: Pure Edge-Based Oriented 4-Side Hough Line Finder
        candidates.addAll(findHoughEdgeQuads(nms, gx, gy, w, h))

        // Score all candidates through strict letterhead-safe & paper-continuation verification
        var bestQuad: CandidateQuad? = null
        var bestScore = 0f

        for (cand in candidates) {
            if (!isGeometricallyValidQuad(cand, w, h)) continue
            val score = scoreCandidateQuad(
                q = cand,
                nms = nms,
                gradMag = gradMag,
                gx = gx,
                gy = gy,
                blurR = blurR,
                blurG = blurG,
                blurB = blurB,
                paperColor = paperColor,
                borderClusters = borderClusters,
                w = w,
                h = h
            )
            if (score > bestScore) {
                bestScore = score
                bestQuad = cand
            }
        }

        if (bestQuad == null || bestScore < 0.34f) {
            return AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        val normalized = PageCropQuad(
            topLeftX = (bestQuad.tl.x / (w - 1).toFloat()).coerceIn(0f, 1f),
            topLeftY = (bestQuad.tl.y / (h - 1).toFloat()).coerceIn(0f, 1f),
            topRightX = (bestQuad.tr.x / (w - 1).toFloat()).coerceIn(0f, 1f),
            topRightY = (bestQuad.tr.y / (h - 1).toFloat()).coerceIn(0f, 1f),
            bottomRightX = (bestQuad.br.x / (w - 1).toFloat()).coerceIn(0f, 1f),
            bottomRightY = (bestQuad.br.y / (h - 1).toFloat()).coerceIn(0f, 1f),
            bottomLeftX = (bestQuad.bl.x / (w - 1).toFloat()).coerceIn(0f, 1f),
            bottomLeftY = (bestQuad.bl.y / (h - 1).toFloat()).coerceIn(0f, 1f)
        )

        if (normalized.isFullFrame(epsilon = 0.02f)) {
            return AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        return AutoCropDetectionResult(normalized, bordersDetected = true)
    }

    private fun estimateCentralPaperColor(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
        luma: FloatArray,
        w: Int,
        h: Int
    ): ColorRgb {
        val x0 = (w * 0.20f).roundToInt()
        val x1 = (w * 0.80f).roundToInt()
        val y0 = (h * 0.22f).roundToInt()
        val y1 = (h * 0.80f).roundToInt()

        // Find 85th percentile luminance in the central region (the paper sheet itself, ignoring dark ink)
        val hist = IntArray(256)
        var total = 0
        for (y in y0..y1 step 2) {
            val row = y * w
            for (x in x0..x1 step 2) {
                hist[luma[row + x].roundToInt().coerceIn(0, 255)]++
                total++
            }
        }
        var target = (total * 0.82f).toInt()
        var acc = 0
        var p82 = 210
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= target) {
                p82 = v
                break
            }
        }

        var sumR = 0f; var sumG = 0f; var sumB = 0f; var count = 0
        for (y in y0..y1 step 2) {
            val row = y * w
            for (x in x0..x1 step 2) {
                val idx = row + x
                val lv = luma[idx]
                if (lv >= p82 - 12 && lv <= p82 + 24) {
                    sumR += r[idx]; sumG += g[idx]; sumB += b[idx]
                    count++
                }
            }
        }
        return if (count > 0) ColorRgb(sumR / count, sumG / count, sumB / count)
        else ColorRgb(235f, 235f, 235f)
    }

    private data class BorderModel(
        val c1: ColorRgb,
        val c2: ColorRgb,
        val spread: Float
    )

    private fun estimateBorderClusters(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
        luma: FloatArray,
        w: Int,
        h: Int
    ): BorderModel {
        val marginX = max(3, (w * 0.035f).roundToInt())
        val marginY = max(3, (h * 0.035f).roundToInt())

        val borderIdx = IntArray(w * h)
        var bCount = 0
        for (y in 0 until h) {
            val isTB = y < marginY || y >= h - marginY
            val row = y * w
            for (x in 0 until w) {
                if (isTB || x < marginX || x >= w - marginX) {
                    borderIdx[bCount++] = row + x
                }
            }
        }
        if (bCount < 8) {
            val fallback = ColorRgb(r[0], g[0], b[0])
            return BorderModel(fallback, fallback, 10f)
        }

        var minLumaIdx = borderIdx[0]
        var maxLumaIdx = borderIdx[0]
        for (i in 0 until bCount) {
            val idx = borderIdx[i]
            if (luma[idx] < luma[minLumaIdx]) minLumaIdx = idx
            if (luma[idx] > luma[maxLumaIdx]) maxLumaIdx = idx
        }

        var c1R = r[minLumaIdx]; var c1G = g[minLumaIdx]; var c1B = b[minLumaIdx]
        var c2R = r[maxLumaIdx]; var c2G = g[maxLumaIdx]; var c2B = b[maxLumaIdx]

        repeat(5) {
            var s1R = 0f; var s1G = 0f; var s1B = 0f; var n1 = 0
            var s2R = 0f; var s2G = 0f; var s2B = 0f; var n2 = 0
            for (i in 0 until bCount) {
                val idx = borderIdx[i]
                val d1 = colorDistSq(r[idx], g[idx], b[idx], c1R, c1G, c1B)
                val d2 = colorDistSq(r[idx], g[idx], b[idx], c2R, c2G, c2B)
                if (d1 <= d2) {
                    s1R += r[idx]; s1G += g[idx]; s1B += b[idx]; n1++
                } else {
                    s2R += r[idx]; s2G += g[idx]; s2B += b[idx]; n2++
                }
            }
            if (n1 > 0) { c1R = s1R / n1; c1G = s1G / n1; c1B = s1B / n1 }
            if (n2 > 0) { c2R = s2R / n2; c2G = s2G / n2; c2B = s2B / n2 }
        }

        var spreadSum = 0f
        for (i in 0 until bCount) {
            val idx = borderIdx[i]
            val d1 = colorDistSq(r[idx], g[idx], b[idx], c1R, c1G, c1B)
            val d2 = colorDistSq(r[idx], g[idx], b[idx], c2R, c2G, c2B)
            spreadSum += sqrt(min(d1, d2))
        }
        return BorderModel(
            c1 = ColorRgb(c1R, c1G, c1B),
            c2 = ColorRgb(c2R, c2G, c2B),
            spread = spreadSum / bCount.toFloat()
        )
    }

    // -------------------------------------------------------------------------
    // Pipeline A1: 2-Cluster Border Color Modeling + Otsu + Morphology
    // -------------------------------------------------------------------------

    private fun buildColorSegmentationMask(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
        border: BorderModel,
        w: Int,
        h: Int
    ): BooleanArray? {
        val dist = IntArray(w * h)
        val hist = IntArray(256)
        var centerSum = 0L
        var centerN = 0
        val cx0 = (w * 0.30f).roundToInt()
        val cx1 = (w * 0.70f).roundToInt()
        val cy0 = (h * 0.30f).roundToInt()
        val cy1 = (h * 0.70f).roundToInt()

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val idx = row + x
                val d1 = colorDistSq(r[idx], g[idx], b[idx], border.c1.r, border.c1.g, border.c1.b)
                val d2 = colorDistSq(r[idx], g[idx], b[idx], border.c2.r, border.c2.g, border.c2.b)
                val score = sqrt(min(d1, d2)).roundToInt().coerceIn(0, 255)
                dist[idx] = score
                hist[score]++
                if (x in cx0..cx1 && y in cy0..cy1) {
                    centerSum += score
                    centerN++
                }
            }
        }

        val centerAvg = if (centerN > 0) centerSum.toFloat() / centerN else 0f
        if (centerAvg < max(14f, border.spread * 1.25f)) return null

        val otsu = computeOtsuThreshold(hist, w * h)
        val threshold = max(otsu, (border.spread * 1.35f + 6f).roundToInt()).coerceIn(14, 140)

        val raw = BooleanArray(w * h) { dist[it] >= threshold }
        val closeRadius = max(3, (min(w, h) * 0.025f).roundToInt())
        val closed = morphErode(morphDilate(raw, w, h, closeRadius), w, h, closeRadius)
        return morphDilate(morphErode(closed, w, h, 2), w, h, 2)
    }

    // -------------------------------------------------------------------------
    // Pipeline A2: Border-Seeded Gradient-Barrier Flood Fill
    // -------------------------------------------------------------------------

    private fun buildFloodFillDocumentMask(
        r: FloatArray,
        g: FloatArray,
        b: FloatArray,
        gradMag: FloatArray,
        w: Int,
        h: Int
    ): BooleanArray? {
        val n = w * h
        val gradHist = IntArray(256)
        for (i in 0 until n) gradHist[gradMag[i].roundToInt().coerceIn(0, 255)]++
        var accum = 0
        var gradBarrier = 26f
        val target = (n * 0.78f).toInt()
        for (v in 0..255) {
            accum += gradHist[v]
            if (accum >= target) {
                gradBarrier = v.toFloat().coerceIn(16f, 62f)
                break
            }
        }

        val isBackground = BooleanArray(n)
        val queue = IntArray(n)
        var head = 0
        var tail = 0

        fun trySeed(idx: Int) {
            if (!isBackground[idx] && gradMag[idx] < gradBarrier) {
                isBackground[idx] = true
                queue[tail++] = idx
            }
        }

        for (x in 0 until w) {
            trySeed(x)
            trySeed((h - 1) * w + x)
        }
        for (y in 0 until h) {
            trySeed(y * w)
            trySeed(y * w + (w - 1))
        }
        if (tail == 0) return null

        val colorStepSq = 18f * 18f
        val dx = intArrayOf(-1, 1, 0, 0)
        val dy = intArrayOf(0, 0, -1, 1)

        while (head < tail) {
            val cur = queue[head++]
            val cx = cur % w
            val cy = cur / w
            val cr = r[cur]; val cg = g[cur]; val cb = b[cur]

            for (d in 0 until 4) {
                val nx = cx + dx[d]
                val ny = cy + dy[d]
                if (nx !in 0 until w || ny !in 0 until h) continue
                val nIdx = ny * w + nx
                if (isBackground[nIdx]) continue
                if (gradMag[nIdx] < gradBarrier &&
                    colorDistSq(r[nIdx], g[nIdx], b[nIdx], cr, cg, cb) < colorStepSq
                ) {
                    isBackground[nIdx] = true
                    queue[tail++] = nIdx
                }
            }
        }

        val fgCount = n - tail
        val fgRatio = fgCount.toFloat() / n.toFloat()
        if (fgRatio < 0.14f || fgRatio > 0.94f) return null

        val fgMask = BooleanArray(n) { !isBackground[it] }
        val closeRadius = max(3, (min(w, h) * 0.022f).roundToInt())
        val closed = morphErode(morphDilate(fgMask, w, h, closeRadius), w, h, closeRadius)
        return morphDilate(morphErode(closed, w, h, 2), w, h, 2)
    }

    // -------------------------------------------------------------------------
    // Largest Central Connected Component -> Convex Hull -> 4-Edge Quad Reduction
    // -------------------------------------------------------------------------

    private fun extractQuadFromMask(mask: BooleanArray, w: Int, h: Int): CandidateQuad? {
        val n = w * h
        val visited = BooleanArray(n)
        val queue = IntArray(n)
        val cx0 = (w * 0.30f).roundToInt()
        val cx1 = (w * 0.70f).roundToInt()
        val cy0 = (h * 0.30f).roundToInt()
        val cy1 = (h * 0.70f).roundToInt()

        var bestCompPixels: IntArray? = null
        var bestCompSize = 0
        val dx = intArrayOf(-1, 1, 0, 0)
        val dy = intArrayOf(0, 0, -1, 1)

        for (start in 0 until n) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            visited[start] = true
            queue[tail++] = start
            var touchesCenter = false

            while (head < tail) {
                val cur = queue[head++]
                val cx = cur % w
                val cy = cur / w
                if (!touchesCenter && cx in cx0..cx1 && cy in cy0..cy1) {
                    touchesCenter = true
                }
                for (d in 0 until 4) {
                    val nx = cx + dx[d]
                    val ny = cy + dy[d]
                    if (nx !in 0 until w || ny !in 0 until h) continue
                    val nIdx = ny * w + nx
                    if (mask[nIdx] && !visited[nIdx]) {
                        visited[nIdx] = true
                        queue[tail++] = nIdx
                    }
                }
            }

            if (touchesCenter && tail > bestCompSize) {
                bestCompSize = tail
                bestCompPixels = queue.copyOf(tail)
            }
        }

        val comp = bestCompPixels ?: return null
        val ratio = bestCompSize.toFloat() / n.toFloat()
        if (ratio < 0.14f || ratio > 0.96f) return null

        val inComp = BooleanArray(n)
        for (idx in comp) inComp[idx] = true
        val boundary = ArrayList<Pt>(comp.size / 4 + 16)
        for (idx in comp) {
            val x = idx % w
            val y = idx / w
            if (x == 0 || x == w - 1 || y == 0 || y == h - 1 ||
                !inComp[idx - 1] || !inComp[idx + 1] || !inComp[idx - w] || !inComp[idx + w]
            ) {
                boundary.add(Pt(x.toFloat(), y.toFloat()))
            }
        }
        if (boundary.size < 8) return null

        val hull = convexHull(boundary)
        if (hull.size < 4) return null

        val quadPts = simplifyConvexHullToQuad(hull) ?: return null
        return orderQuadCorners(quadPts)
    }

    private fun convexHull(points: List<Pt>): List<Pt> {
        val sorted = points.sortedWith(compareBy<Pt> { it.x }.thenBy { it.y })
        if (sorted.size <= 3) return sorted

        val lower = ArrayList<Pt>()
        for (p in sorted) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower[lower.size - 1], p) <= 0f) {
                lower.removeAt(lower.size - 1)
            }
            lower.add(p)
        }
        val upper = ArrayList<Pt>()
        for (i in sorted.indices.reversed()) {
            val p = sorted[i]
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper[upper.size - 1], p) <= 0f) {
                upper.removeAt(upper.size - 1)
            }
            upper.add(p)
        }
        lower.removeAt(lower.size - 1)
        upper.removeAt(upper.size - 1)
        lower.addAll(upper)
        return lower
    }

    private fun simplifyConvexHullToQuad(hull: List<Pt>): List<Pt>? {
        val poly = hull.toMutableList()
        var guard = poly.size + 4
        while (poly.size > 4 && guard-- > 0) {
            val m = poly.size
            var bestIdx = -1
            var bestAddedArea = Float.MAX_VALUE
            var bestIntersect: Pt? = null

            for (i in 0 until m) {
                val pPrev = poly[(i - 1 + m) % m]
                val pStart = poly[i]
                val pEnd = poly[(i + 1) % m]
                val pNext = poly[(i + 2) % m]

                val l1 = lineThrough(pPrev, pStart) ?: continue
                val l2 = lineThrough(pEnd, pNext) ?: continue
                val inter = l1.intersect(l2) ?: continue

                val side = cross(pStart, pEnd, inter)
                if (side >= -1e-3f) continue
                val triArea = abs(side) * 0.5f
                if (triArea < bestAddedArea) {
                    bestAddedArea = triArea
                    bestIdx = i
                    bestIntersect = inter
                }
            }

            if (bestIdx >= 0 && bestIntersect != null) {
                val removeSecond = (bestIdx + 1) % poly.size
                poly[bestIdx] = bestIntersect
                poly.removeAt(removeSecond)
            } else {
                var minTriIdx = 0
                var minArea = Float.MAX_VALUE
                for (i in 0 until m) {
                    val prev = poly[(i - 1 + m) % m]
                    val curr = poly[i]
                    val next = poly[(i + 1) % m]
                    val area = abs(cross(prev, curr, next)) * 0.5f
                    if (area < minArea) {
                        minArea = area
                        minTriIdx = i
                    }
                }
                poly.removeAt(minTriIdx)
            }
        }
        return if (poly.size == 4) poly else null
    }

    private fun snapQuadToEdges(
        quad: CandidateQuad,
        nms: FloatArray,
        gx: FloatArray,
        gy: FloatArray,
        w: Int,
        h: Int
    ): CandidateQuad? {
        val topLine = refineEdgeLine(quad.tl, quad.tr, nms, gx, gy, w, h) ?: lineThrough(quad.tl, quad.tr) ?: return null
        val rightLine = refineEdgeLine(quad.tr, quad.br, nms, gx, gy, w, h) ?: lineThrough(quad.tr, quad.br) ?: return null
        val bottomLine = refineEdgeLine(quad.br, quad.bl, nms, gx, gy, w, h) ?: lineThrough(quad.br, quad.bl) ?: return null
        val leftLine = refineEdgeLine(quad.bl, quad.tl, nms, gx, gy, w, h) ?: lineThrough(quad.bl, quad.tl) ?: return null

        val tl = topLine.intersect(leftLine) ?: return null
        val tr = topLine.intersect(rightLine) ?: return null
        val br = bottomLine.intersect(rightLine) ?: return null
        val bl = bottomLine.intersect(leftLine) ?: return null

        return CandidateQuad(
            tl = clampPt(tl, w, h),
            tr = clampPt(tr, w, h),
            br = clampPt(br, w, h),
            bl = clampPt(bl, w, h)
        )
    }

    private fun refineEdgeLine(
        p0: Pt,
        p1: Pt,
        nms: FloatArray,
        gx: FloatArray,
        gy: FloatArray,
        w: Int,
        h: Int
    ): Line2D? {
        val dx = p1.x - p0.x
        val dy = p1.y - p0.y
        val len = hypot(dx, dy)
        if (len < 16f) return null

        val nx = -dy / len
        val ny = dx / len
        val samples = max(24, (len * 0.7f).roundToInt())
        val searchBand = max(4, (min(w, h) * 0.025f).roundToInt())

        val ptsX = FloatArray(samples)
        val ptsY = FloatArray(samples)
        val weights = FloatArray(samples)
        var count = 0

        for (s in 0 until samples) {
            val t = 0.10f + 0.80f * (s.toFloat() / (samples - 1).toFloat())
            val bx = p0.x + dx * t
            val by = p0.y + dy * t

            var bestW = 0f
            var bestX = bx
            var bestY = by
            for (offset in -searchBand..searchBand) {
                val sx = (bx + nx * offset).roundToInt()
                val sy = (by + ny * offset).roundToInt()
                if (sx !in 1 until w - 1 || sy !in 1 until h - 1) continue
                val idx = sy * w + sx
                val edge = nms[idx]
                if (edge < 18f) continue
                val gLen = hypot(gx[idx], gy[idx]).coerceAtLeast(1f)
                val align = abs((gx[idx] * nx + gy[idx] * ny) / gLen)
                if (align < 0.72f) continue
                val weighted = edge * align * (1f - abs(offset) / (searchBand + 3f))
                if (weighted > bestW) {
                    bestW = weighted
                    bestX = sx.toFloat()
                    bestY = sy.toFloat()
                }
            }
            if (bestW > 16f) {
                ptsX[count] = bestX
                ptsY[count] = bestY
                weights[count] = bestW
                count++
            }
        }

        if (count < samples * 0.35f) return null
        return fitWeightedLine(ptsX, ptsY, weights, count)
    }

    private fun fitWeightedLine(xs: FloatArray, ys: FloatArray, ws: FloatArray, count: Int): Line2D? {
        if (count < 4) return null
        val curW = ws.copyOf(count)
        var line: Line2D? = null

        repeat(2) { pass ->
            var sumW = 0f; var mx = 0f; var my = 0f
            for (i in 0 until count) {
                sumW += curW[i]
                mx += curW[i] * xs[i]
                my += curW[i] * ys[i]
            }
            if (sumW < 1e-3f) return null
            mx /= sumW; my /= sumW

            var sxx = 0f; var syy = 0f; var sxy = 0f
            for (i in 0 until count) {
                val vx = xs[i] - mx
                val vy = ys[i] - my
                val wi = curW[i]
                sxx += wi * vx * vx
                syy += wi * vy * vy
                sxy += wi * vx * vy
            }
            val angle = 0.5f * atan2(2f * sxy, sxx - syy) + (PI / 2.0).toFloat()
            val a = cos(angle)
            val b = sin(angle)
            val c = a * mx + b * my
            line = Line2D(a, b, c)

            if (pass == 0) {
                for (i in 0 until count) {
                    val dist = abs(a * xs[i] + b * ys[i] - c)
                    curW[i] = if (dist > 3.5f) curW[i] * 0.1f else curW[i]
                }
            }
        }
        return line
    }

    // -------------------------------------------------------------------------
    // Pipeline B: Pure Edge-Based Oriented 4-Side Hough Line Finder
    // -------------------------------------------------------------------------

    private fun findHoughEdgeQuads(
        nms: FloatArray,
        gx: FloatArray,
        gy: FloatArray,
        w: Int,
        h: Int
    ): List<CandidateQuad> {
        val topLines = findSideLines(nms, gx, gy, w, h, isHorizontal = true, isFirstHalf = true)
        val bottomLines = findSideLines(nms, gx, gy, w, h, isHorizontal = true, isFirstHalf = false)
        val leftLines = findSideLines(nms, gx, gy, w, h, isHorizontal = false, isFirstHalf = true)
        val rightLines = findSideLines(nms, gx, gy, w, h, isHorizontal = false, isFirstHalf = false)

        if (topLines.isEmpty() || bottomLines.isEmpty() || leftLines.isEmpty() || rightLines.isEmpty()) {
            return emptyList()
        }

        val out = ArrayList<CandidateQuad>(48)
        for (t in topLines) {
            for (b in bottomLines) {
                for (l in leftLines) {
                    for (r in rightLines) {
                        val tl = t.intersect(l) ?: continue
                        val tr = t.intersect(r) ?: continue
                        val br = b.intersect(r) ?: continue
                        val bl = b.intersect(l) ?: continue
                        out.add(CandidateQuad(tl, tr, br, bl))
                    }
                }
            }
        }
        return out
    }

    private fun findSideLines(
        nms: FloatArray,
        gx: FloatArray,
        gy: FloatArray,
        w: Int,
        h: Int,
        isHorizontal: Boolean,
        isFirstHalf: Boolean
    ): List<Line2D> {
        val angleSteps = 23
        val cosTable = FloatArray(angleSteps)
        val sinTable = FloatArray(angleSteps)
        for (ai in 0 until angleSteps) {
            val deg = -22f + ai * 2f
            val rad = if (isHorizontal) Math.toRadians((90f + deg).toDouble()) else Math.toRadians(deg.toDouble())
            cosTable[ai] = cos(rad).toFloat()
            sinTable[ai] = sin(rad).toFloat()
        }

        val diag = hypot(w.toFloat(), h.toFloat()).roundToInt() + 4
        val rhoBins = diag * 2
        val acc = FloatArray(angleSteps * rhoBins)

        val xMin = if (isHorizontal) 2 else if (isFirstHalf) 2 else (w * 0.56f).roundToInt()
        val xMax = if (isHorizontal) w - 3 else if (isFirstHalf) (w * 0.44f).roundToInt() else w - 3
        val yMin = if (!isHorizontal) 2 else if (isFirstHalf) 2 else (h * 0.56f).roundToInt()
        val yMax = if (!isHorizontal) h - 3 else if (isFirstHalf) (h * 0.44f).roundToInt() else h - 3

        for (y in yMin..yMax) {
            val row = y * w
            for (x in xMin..xMax) {
                val idx = row + x
                val mag = nms[idx]
                if (mag < 24f) continue
                val gxv = gx[idx]
                val gyv = gy[idx]
                if (isHorizontal && abs(gyv) < abs(gxv) * 1.35f) continue
                if (!isHorizontal && abs(gxv) < abs(gyv) * 1.35f) continue

                val gLen = hypot(gxv, gyv).coerceAtLeast(1f)
                val ugx = gxv / gLen
                val ugy = gyv / gLen

                // Cap single-pixel vote at 90 so an ultra-high-contrast printed black divider rule
                // cannot drown out the true, gentler paper-to-desk perimeter edge!
                val cappedMag = mag.coerceAtMost(90f)
                for (ai in 0 until angleSteps) {
                    val align = abs(ugx * cosTable[ai] + ugy * sinTable[ai])
                    if (align < 0.88f) continue
                    val rho = x * cosTable[ai] + y * sinTable[ai]
                    val rBin = (rho + diag).roundToInt().coerceIn(0, rhoBins - 1)
                    acc[ai * rhoBins + rBin] += cappedMag * align
                }
            }
        }

        val peaks = ArrayList<Triple<Float, Int, Int>>(4)
        val minSepRho = max(8, (min(w, h) * 0.045f).roundToInt())

        repeat(4) {
            var bestV = 0f
            var bestAi = -1
            var bestRb = -1
            for (ai in 0 until angleSteps) {
                val base = ai * rhoBins
                for (rb in 0 until rhoBins) {
                    val v = acc[base + rb]
                    if (v > bestV) {
                        bestV = v
                        bestAi = ai
                        bestRb = rb
                    }
                }
            }
            if (bestAi < 0 || bestV < 280f) return@repeat
            peaks.add(Triple(bestV, bestAi, bestRb))

            for (ai in 0 until angleSteps) {
                val base = ai * rhoBins
                val rStart = max(0, bestRb - minSepRho)
                val rEnd = min(rhoBins - 1, bestRb + minSepRho)
                for (rb in rStart..rEnd) {
                    acc[base + rb] = 0f
                }
            }
        }

        return peaks.map { (_, ai, rb) ->
            Line2D(cosTable[ai], sinTable[ai], (rb - diag).toFloat())
        }
    }

    // -------------------------------------------------------------------------
    // Geometry Validation & Letterhead-Safe Perimeter Verification
    // -------------------------------------------------------------------------

    private fun isGeometricallyValidQuad(q: CandidateQuad, w: Int, h: Int): Boolean {
        val margin = max(w, h) * 0.03f
        val pts = listOf(q.tl, q.tr, q.br, q.bl)
        for (p in pts) {
            if (p.x < -margin || p.x > w - 1 + margin || p.y < -margin || p.y > h - 1 + margin) {
                return false
            }
        }

        var sign = 0f
        for (i in 0 until 4) {
            val a = pts[i]
            val b = pts[(i + 1) % 4]
            val c = pts[(i + 2) % 4]
            val cr = cross(a, b, c)
            if (abs(cr) < 1f) return false
            if (sign == 0f) sign = cr else if (sign * cr < 0f) return false
        }

        for (i in 0 until 4) {
            val prev = pts[(i + 3) % 4]
            val curr = pts[i]
            val next = pts[(i + 1) % 4]
            val angleDeg = interiorAngleDeg(prev, curr, next)
            if (angleDeg < 58f || angleDeg > 122f) return false
        }

        val area = quadArea(q.tl, q.tr, q.br, q.bl)
        val totalArea = (w * h).toFloat()
        val ratio = area / totalArea
        if (ratio < 0.16f || ratio > 0.96f) return false

        val topW = hypot(q.tr.x - q.tl.x, q.tr.y - q.tl.y)
        val botW = hypot(q.br.x - q.bl.x, q.br.y - q.bl.y)
        val leftH = hypot(q.bl.x - q.tl.x, q.bl.y - q.tl.y)
        val rightH = hypot(q.br.x - q.tr.x, q.br.y - q.tr.y)
        val avgW = (topW + botW) * 0.5f
        val avgH = (leftH + rightH) * 0.5f
        if (avgW < w * 0.30f || avgH < h * 0.30f) return false
        val aspect = avgW / avgH.coerceAtLeast(1f)
        if (aspect < 0.35f || aspect > 2.8f) return false

        return true
    }

    /**
     * Scores a candidate quad with strict anti-overcrop guards:
     * 1. Region-Transition Guard: Every interior edge must separate two DIFFERENT tones (blocks
     *    printed horizontal letterhead rules & table borders that have white paper on both sides).
     * 2. Paper-Continuation Guard: The region outside any cropped edge must NOT look like
     *    continuing white paper (blocks chopping off letterhead titles, logos, headers, footers).
     * 3. Exterior Desk-Consistency Guard: The strip immediately outside a cropped edge must match
     *    the surrounding frame background rather than a colored full-bleed letterhead banner!
     */
    private fun scoreCandidateQuad(
        q: CandidateQuad,
        nms: FloatArray,
        gradMag: FloatArray,
        gx: FloatArray,
        gy: FloatArray,
        blurR: FloatArray,
        blurG: FloatArray,
        blurB: FloatArray,
        paperColor: ColorRgb,
        borderClusters: BorderModel,
        w: Int,
        h: Int
    ): Float {
        val edges = arrayOf(
            q.tl to q.tr, // Top
            q.tr to q.br, // Right
            q.br to q.bl, // Bottom
            q.bl to q.tl  // Left
        )
        val centerX = (q.tl.x + q.tr.x + q.br.x + q.bl.x) * 0.25f
        val centerY = (q.tl.y + q.tr.y + q.br.y + q.bl.y) * 0.25f

        var totalCoverage = 0f
        var totalStrength = 0f
        var totalContrast = 0f
        var strongSides = 0

        for (sideIdx in 0 until 4) {
            val (p0, p1) = edges[sideIdx]
            val dx = p1.x - p0.x
            val dy = p1.y - p0.y
            val len = hypot(dx, dy).coerceAtLeast(1f)
            var nx = -dy / len
            var ny = dx / len
            val midX = (p0.x + p1.x) * 0.5f
            val midY = (p0.y + p1.y) * 0.5f
            if (nx * (centerX - midX) + ny * (centerY - midY) < 0f) {
                nx = -nx; ny = -ny
            }

            // Distance of this candidate side from its corresponding image frame boundary
            val frameClearance = when (sideIdx) {
                0 -> midY / h.toFloat()
                1 -> (w - 1 - midX) / w.toFloat()
                2 -> (h - 1 - midY) / h.toFloat()
                else -> midX / w.toFloat()
            }
            val isPulledInward = frameClearance > 0.045f

            val samples = 36
            var hits = 0
            var edgeSum = 0f
            var stepContrastSum = 0f
            var contrastValid = 0
            var paperOutsideHits = 0
            var deskOutsideHits = 0
            var exteriorSamples = 0

            for (s in 0 until samples) {
                val t = 0.06f + 0.88f * (s.toFloat() / (samples - 1).toFloat())
                val sx = p0.x + dx * t
                val sy = p0.y + dy * t

                var localBest = 0f
                for (off in -2..2) {
                    val ix = (sx + nx * off).roundToInt()
                    val iy = (sy + ny * off).roundToInt()
                    if (ix !in 1 until w - 1 || iy !in 1 until h - 1) continue
                    val idx = iy * w + ix
                    val mag = max(nms[idx], gradMag[idx] * 0.7f)
                    if (mag < 12f) continue
                    val gLen = hypot(gx[idx], gy[idx]).coerceAtLeast(1f)
                    val align = abs((gx[idx] * nx + gy[idx] * ny) / gLen)
                    val score = mag.coerceAtMost(110f) * align
                    if (score > localBest) localBest = score
                }
                if (localBest >= 20f) hits++
                edgeSum += (localBest / 110f).coerceAtMost(1.0f)

                // Compare interior (8px inside) vs exterior (8px outside)
                val inX = (sx + nx * 8f).roundToInt()
                val inY = (sy + ny * 8f).roundToInt()
                val outX = (sx - nx * 8f).roundToInt()
                val outY = (sy - ny * 8f).roundToInt()
                if (inX in 0 until w && inY in 0 until h && outX in 0 until w && outY in 0 until h) {
                    val inIdx = inY * w + inX
                    val outIdx = outY * w + outX
                    val diff = sqrt(
                        colorDistSq(
                            blurR[inIdx], blurG[inIdx], blurB[inIdx],
                            blurR[outIdx], blurG[outIdx], blurB[outIdx]
                        )
                    )
                    stepContrastSum += (diff / 55f).coerceAtMost(1.0f)
                    contrastValid++
                }

                // Sample deeper outside band (6px, 14px, 24px outside) to detect continuing paper or banners
                if (isPulledInward) {
                    for (depth in intArrayOf(6, 14, 24)) {
                        val ox = (sx - nx * depth).roundToInt()
                        val oy = (sy - ny * depth).roundToInt()
                        if (ox !in 0 until w || oy !in 0 until h) continue
                        val oIdx = oy * w + ox
                        val oR = blurR[oIdx]; val oG = blurG[oIdx]; val oB = blurB[oIdx]
                        val distToPaper = sqrt(colorDistSq(oR, oG, oB, paperColor.r, paperColor.g, paperColor.b))
                        val distToDesk = sqrt(
                            min(
                                colorDistSq(oR, oG, oB, borderClusters.c1.r, borderClusters.c1.g, borderClusters.c1.b),
                                colorDistSq(oR, oG, oB, borderClusters.c2.r, borderClusters.c2.g, borderClusters.c2.b)
                            )
                        )
                        if (distToPaper < 22f && distToPaper + 6f < distToDesk) {
                            paperOutsideHits++
                        }
                        if (distToDesk <= max(28f, borderClusters.spread * 2.2f)) {
                            deskOutsideHits++
                        }
                        exteriorSamples++
                    }
                }
            }

            val sideCov = hits.toFloat() / samples.toFloat()
            val sideStr = edgeSum / samples.toFloat()
            val sideCon = if (contrastValid > 0) stepContrastSum / contrastValid.toFloat() else 0f

            if (isPulledInward && exteriorSamples >= 12) {
                val paperOutsideFrac = paperOutsideHits.toFloat() / exteriorSamples.toFloat()
                val deskOutsideFrac = deskOutsideHits.toFloat() / exteriorSamples.toFloat()

                // GUARD 1 (Anti-Divider-Line): A horizontal/vertical rule with paper on both sides
                // has near-zero inside-vs-outside region contrast -> REJECT immediately!
                if (sideCon < 0.24f) return 0f

                // GUARD 2 (Anti-Letterhead / Anti-Header-Chop): If white paper continues outside
                // this edge (e.g., around a letterhead logo/title or footer text) -> REJECT!
                if (paperOutsideFrac > 0.24f) return 0f

                // GUARD 3 (Anti-Colored-Banner-Chop): The area outside a cropped page side must
                // resemble the actual desk/border background, NOT a colored letterhead banner!
                if (deskOutsideFrac < 0.55f) return 0f
            }

            if (sideCov >= 0.36f && sideCon >= 0.22f) strongSides++
            totalCoverage += sideCov
            totalStrength += sideStr
            totalContrast += sideCon
        }

        if (strongSides < 3) return 0f

        val avgCov = totalCoverage * 0.25f
        val avgStr = totalStrength * 0.25f
        val avgCon = totalContrast * 0.25f

        // Strongly favor enclosing the FULL outer document rather than an interior sub-rectangle
        val areaFrac = quadArea(q.tl, q.tr, q.br, q.bl) / (w * h).toFloat()
        val areaBonus = (areaFrac * 0.22f).coerceAtMost(0.18f)

        return avgCov * 0.38f + avgStr * 0.24f + avgCon * 0.38f + areaBonus + q.sourceBonus
    }

    // -------------------------------------------------------------------------
    // Math & Morphology Helpers
    // -------------------------------------------------------------------------

    private fun orderQuadCorners(pts: List<Pt>): CandidateQuad {
        val sortedBySum = pts.sortedBy { it.x + it.y }
        val tl = sortedBySum.first()
        val br = sortedBySum.last()
        val remaining = pts.filter { it !== tl && it !== br }
        val tr = if (remaining[0].x - remaining[0].y >= remaining[1].x - remaining[1].y) remaining[0] else remaining[1]
        val bl = if (tr === remaining[0]) remaining[1] else remaining[0]
        return CandidateQuad(tl, tr, br, bl)
    }

    private fun lineThrough(a: Pt, b: Pt): Line2D? {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len = hypot(dx, dy)
        if (len < 1e-3f) return null
        val nx = -dy / len
        val ny = dx / len
        val c = nx * a.x + ny * a.y
        return Line2D(nx, ny, c)
    }

    private fun cross(o: Pt, a: Pt, b: Pt): Float =
        (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)

    private fun interiorAngleDeg(prev: Pt, curr: Pt, next: Pt): Float {
        val v1x = prev.x - curr.x
        val v1y = prev.y - curr.y
        val v2x = next.x - curr.x
        val v2y = next.y - curr.y
        val denom = (hypot(v1x, v1y) * hypot(v2x, v2y)).coerceAtLeast(1e-4f)
        val cosVal = ((v1x * v2x + v1y * v2y) / denom).coerceIn(-1f, 1f)
        return Math.toDegrees(acos(cosVal.toDouble())).toFloat()
    }

    private fun quadArea(tl: Pt, tr: Pt, br: Pt, bl: Pt): Float {
        val s1 = tl.x * tr.y + tr.x * br.y + br.x * bl.y + bl.x * tl.y
        val s2 = tl.y * tr.x + tr.y * br.x + br.y * bl.x + bl.y * tl.x
        return abs(s1 - s2) * 0.5f
    }

    private fun clampPt(p: Pt, w: Int, h: Int): Pt =
        Pt(p.x.coerceIn(0f, (w - 1).toFloat()), p.y.coerceIn(0f, (h - 1).toFloat()))

    private fun colorDistSq(r1: Float, g1: Float, b1: Float, r2: Float, g2: Float, b2: Float): Float {
        val dr = r1 - r2
        val dg = g1 - g2
        val db = b1 - b2
        return 0.30f * dr * dr + 0.59f * dg * dg + 0.11f * db * db
    }

    private fun sobelX(src: FloatArray, rUp: Int, rMid: Int, rDn: Int, x: Int): Float =
        -src[rUp + x - 1] + src[rUp + x + 1] -
            2f * src[rMid + x - 1] + 2f * src[rMid + x + 1] -
            src[rDn + x - 1] + src[rDn + x + 1]

    private fun sobelY(src: FloatArray, rUp: Int, rDn: Int, x: Int): Float =
        -src[rUp + x - 1] - 2f * src[rUp + x] - src[rUp + x + 1] +
            src[rDn + x - 1] + 2f * src[rDn + x] + src[rDn + x + 1]

    private fun gaussianBlur5x5(src: FloatArray, w: Int, h: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - 2)
                val x1 = max(0, x - 1)
                val x3 = min(w - 1, x + 1)
                val x4 = min(w - 1, x + 2)
                tmp[row + x] = (src[row + x0] + 4f * src[row + x1] + 6f * src[row + x] +
                    4f * src[row + x3] + src[row + x4]) * 0.0625f
            }
        }
        for (y in 0 until h) {
            val y0 = max(0, y - 2) * w
            val y1 = max(0, y - 1) * w
            val y2 = y * w
            val y3 = min(h - 1, y + 1) * w
            val y4 = min(h - 1, y + 2) * w
            for (x in 0 until w) {
                out[y2 + x] = (tmp[y0 + x] + 4f * tmp[y1 + x] + 6f * tmp[y2 + x] +
                    4f * tmp[y3 + x] + tmp[y4 + x]) * 0.0625f
            }
        }
        return out
    }

    private fun nonMaximumSuppression(
        mag: FloatArray,
        gx: FloatArray,
        gy: FloatArray,
        w: Int,
        h: Int
    ): FloatArray {
        val out = FloatArray(w * h)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val idx = row + x
                val m = mag[idx]
                if (m < 8f) continue
                val ax = abs(gx[idx])
                val ay = abs(gy[idx])
                val n1: Float
                val n2: Float
                if (ax > ay * 2.414f) {
                    n1 = mag[idx - 1]; n2 = mag[idx + 1]
                } else if (ay > ax * 2.414f) {
                    n1 = mag[idx - w]; n2 = mag[idx + w]
                } else if (gx[idx] * gy[idx] > 0f) {
                    n1 = mag[idx - w - 1]; n2 = mag[idx + w + 1]
                } else {
                    n1 = mag[idx - w + 1]; n2 = mag[idx + w - 1]
                }
                if (m >= n1 && m >= n2) out[idx] = m
            }
        }
        return out
    }

    private fun computeOtsuThreshold(hist: IntArray, total: Int): Int {
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i]
        var sumB = 0.0
        var wB = 0
        var maxVar = -1.0
        var bestT = 24
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val diff = mB - mF
            val betweenVar = wB.toDouble() * wF.toDouble() * diff * diff
            if (betweenVar > maxVar) {
                maxVar = betweenVar
                bestT = t
            }
        }
        return bestT
    }

    private fun morphDilate(src: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val tmp = BooleanArray(w * h)
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            var count = 0
            for (k in 0..min(radius, w - 1)) if (src[row + k]) count++
            for (x in 0 until w) {
                tmp[row + x] = count > 0
                val drop = x - radius
                if (drop >= 0 && src[row + drop]) count--
                val add = x + radius + 1
                if (add < w && src[row + add]) count++
            }
        }
        for (x in 0 until w) {
            var count = 0
            for (k in 0..min(radius, h - 1)) if (tmp[k * w + x]) count++
            for (y in 0 until h) {
                out[y * w + x] = count > 0
                val drop = y - radius
                if (drop >= 0 && tmp[drop * w + x]) count--
                val add = y + radius + 1
                if (add < h && tmp[add * w + x]) count++
            }
        }
        return out
    }

    private fun morphErode(src: BooleanArray, w: Int, h: Int, radius: Int): BooleanArray {
        val inv = BooleanArray(src.size) { !src[it] }
        val dilated = morphDilate(inv, w, h, radius)
        return BooleanArray(src.size) { !dilated[it] }
    }
}
