package com.example.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import com.example.data.model.FilterPreset
import com.example.data.model.NormalizedPoint
import com.example.data.model.PageAnnotations
import com.example.data.model.PageCropQuad
import com.example.data.model.PageFilterConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class AutoCropDetectionResult(
    val quad: PageCropQuad,
    val bordersDetected: Boolean
)

object DocumentImageProcessor {

    private val previewCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(
        ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceAtLeast(8 * 1024)
    ) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int = bitmap.byteCount / 1024
    }

    fun getScansDirectory(context: Context): File =
        File(context.filesDir, "scans").apply { if (!exists()) mkdirs() }

    fun getPdfsDirectory(context: Context): File =
        File(context.filesDir, "pdfs").apply { if (!exists()) mkdirs() }

    fun getSignaturesDirectory(context: Context): File =
        File(context.filesDir, "signatures").apply { if (!exists()) mkdirs() }

    suspend fun saveSignaturePng(
        context: Context,
        strokes: List<List<NormalizedPoint>>,
        colorArgb: Int
    ): File = withContext(Dispatchers.IO) {
        val width = 760
        val height = 280
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colorArgb
            style = Paint.Style.STROKE
            strokeWidth = 9f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        strokes.forEach { pts ->
            if (pts.size == 1) {
                canvas.drawCircle(pts[0].x * width, pts[0].y * height, 4.5f, paint.apply { style = Paint.Style.FILL })
                paint.style = Paint.Style.STROKE
            } else if (pts.size > 1) {
                val path = Path()
                path.moveTo(pts[0].x * width, pts[0].y * height)
                for (i in 1 until pts.size) {
                    path.lineTo(pts[i].x * width, pts[i].y * height)
                }
                canvas.drawPath(path, paint)
            }
        }

        val target = File(getSignaturesDirectory(context), "sig_${UUID.randomUUID()}.png")
        FileOutputStream(target).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        target
    }

    /**
     * Composes front and back sides of an ID card / license / receipt cleanly onto a single
     * crisp A4-proportioned portrait page (1480 x 2100 px) with balanced white margins.
     */
    suspend fun composeIdCardTwoInOneSheet(
        context: Context,
        frontFile: File,
        backFile: File,
        autoCropSides: Boolean = true
    ): File? = withContext(Dispatchers.IO) {
        val frontRaw = decodeSampledBitmap(frontFile.absolutePath, 1400) ?: return@withContext null
        val backRaw = decodeSampledBitmap(backFile.absolutePath, 1400) ?: run {
            frontRaw.recycle()
            return@withContext null
        }

        val frontCropped = if (autoCropSides) {
            val quad = detectDocumentQuad(frontFile.absolutePath).quad
            applyCropAndPerspective(frontRaw, quad).also { if (it !== frontRaw) frontRaw.recycle() }
        } else {
            frontRaw
        }
        val backCropped = if (autoCropSides) {
            val quad = detectDocumentQuad(backFile.absolutePath).quad
            applyCropAndPerspective(backRaw, quad).also { if (it !== backRaw) backRaw.recycle() }
        } else {
            backRaw
        }

        val pageW = 1480
        val pageH = 2100
        val out = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val marginX = 160f
        val topMargin = 210f
        val gap = 140f
        val slotW = pageW - marginX * 2f
        val slotH = (pageH - topMargin * 2f - gap) / 2f

        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(48, 22, 43, 77)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(135, 83, 93, 107)
            textAlign = Paint.Align.CENTER
            textSize = 28f
            typeface = Typeface.MONOSPACE
        }

        fun drawCardInSlot(card: Bitmap, slotTop: Float, caption: String) {
            val scale = min(slotW / card.width.toFloat(), slotH / card.height.toFloat())
            val dw = card.width * scale
            val dh = card.height * scale
            val left = (pageW - dw) / 2f
            val top = slotTop + (slotH - dh) / 2f
            val rect = RectF(left, top, left + dw, top + dh)
            canvas.drawBitmap(card, null, rect, bitmapPaint)
            canvas.drawRoundRect(rect, 14f, 14f, borderPaint)
            canvas.drawText(caption, pageW / 2f, top - 18f, labelPaint)
        }

        drawCardInSlot(frontCropped, topMargin, "FRONT SIDE")
        drawCardInSlot(backCropped, topMargin + slotH + gap, "BACK SIDE")

        frontCropped.recycle()
        backCropped.recycle()

        val target = File(getScansDirectory(context), "id_sheet_${UUID.randomUUID()}.jpg")
        FileOutputStream(target).use { fos ->
            out.compress(Bitmap.CompressFormat.JPEG, 92, fos)
        }
        out.recycle()
        target
    }

    fun invalidatePreviewCache() {
        previewCache.evictAll()
    }

    suspend fun saveBitmapToScanFile(context: Context, bitmap: Bitmap, rotationDegrees: Int = 0): File =
        withContext(Dispatchers.IO) {
            val oriented = if (rotationDegrees % 360 != 0) {
                rotateBitmap(bitmap, rotationDegrees)
            } else {
                bitmap
            }
            val scaled = scaleDownIfNeeded(oriented, maxEdge = 2200)
            val targetFile = File(getScansDirectory(context), "scan_${UUID.randomUUID()}.jpg")
            FileOutputStream(targetFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            if (scaled !== oriented && scaled !== bitmap) scaled.recycle()
            if (oriented !== bitmap) oriented.recycle()
            targetFile
        }

    suspend fun copyUriToScanFile(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
        try {
            val rotation = readExifRotation(context, uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, 2200)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val rawBitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return@withContext null

            val file = saveBitmapToScanFile(context, rawBitmap, rotation)
            rawBitmap.recycle()
            file
        } catch (_: Exception) {
            null
        }
    }

    suspend fun loadProcessedPreview(
        imagePath: String,
        config: PageFilterConfig,
        maxDimension: Int,
        applyCrop: Boolean = true,
        applyAnnotations: Boolean = true
    ): Bitmap? = withContext(Dispatchers.Default) {
        val cacheKey = "$imagePath|${config.cacheKey(includeCrop = applyCrop, includeAnnotations = applyAnnotations)}|$maxDimension"
        previewCache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) return@withContext cached
        }
        val decoded = decodeSampledBitmap(imagePath, maxDimension) ?: return@withContext null
        val processed = applyFilterPipeline(
            source = decoded,
            config = config,
            applyCrop = applyCrop,
            applyAnnotations = applyAnnotations
        )
        if (processed !== decoded) decoded.recycle()
        previewCache.put(cacheKey, processed)
        processed
    }

    fun decodeSampledBitmap(imagePath: String, maxDimension: Int): Bitmap? {
        val file = File(imagePath)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imagePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(imagePath, options) ?: return null
        val scaled = scaleDownIfNeeded(bitmap, maxDimension)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    /**
     * Automatically detects the 4 corners of a paper document against its surrounding background
     * using border-background color modeling, edge-density projection, and corner-extremum analysis.
     */
    suspend fun detectDocumentQuad(
        imagePath: String,
        rotationDegrees: Int = 0
    ): AutoCropDetectionResult = withContext(Dispatchers.Default) {
        val decoded = decodeSampledBitmap(imagePath, 260)
            ?: return@withContext AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)

        val sample = if (rotationDegrees % 360 != 0) {
            rotateBitmap(decoded, rotationDegrees).also { decoded.recycle() }
        } else {
            decoded
        }

        val w = sample.width
        val h = sample.height
        if (w < 24 || h < 24) {
            sample.recycle()
            return@withContext AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        sample.recycle()

        // 1. Sample outer border ring (3% frame border) to model the surrounding desk/table color
        val borderMarginX = max(2, (w * 0.03f).roundToInt())
        val borderMarginY = max(2, (h * 0.03f).roundToInt())
        val borderR = ArrayList<Int>(w * 4)
        val borderG = ArrayList<Int>(w * 4)
        val borderB = ArrayList<Int>(w * 4)
        val borderLuma = ArrayList<Int>(w * 4)

        for (y in 0 until h) {
            val isTopOrBottom = y < borderMarginY || y >= h - borderMarginY
            val row = y * w
            for (x in 0 until w) {
                if (isTopOrBottom || x < borderMarginX || x >= w - borderMarginX) {
                    val c = pixels[row + x]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    borderR.add(r)
                    borderG.add(g)
                    borderB.add(b)
                    borderLuma.add((299 * r + 587 * g + 114 * b) / 1000)
                }
            }
        }

        borderR.sort()
        borderG.sort()
        borderB.sort()
        borderLuma.sort()
        val mid = borderR.size / 2
        val bgR = borderR[mid]
        val bgG = borderG[mid]
        val bgB = borderB[mid]
        val bgLuma = borderLuma[mid]

        // Compute foreground distance from background for every pixel
        val distMap = IntArray(w * h)
        val distHist = IntArray(256)
        var centerDistAccum = 0L
        var centerCount = 0
        val cx0 = (w * 0.25f).roundToInt()
        val cx1 = (w * 0.75f).roundToInt()
        val cy0 = (h * 0.25f).roundToInt()
        val cy1 = (h * 0.75f).roundToInt()

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val c = pixels[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val luma = (299 * r + 587 * g + 114 * b) / 1000
                // Color + brightness difference from desk border (paper usually stands out sharply)
                val colorDist = (abs(r - bgR) + abs(g - bgG) + abs(b - bgB)) / 3
                val lumaBoost = if (luma > bgLuma + 14) ((luma - bgLuma) * 0.55f).roundToInt() else 0
                val score = (colorDist + lumaBoost).coerceIn(0, 255)
                distMap[row + x] = score
                distHist[score]++
                if (x in cx0..cx1 && y in cy0..cy1) {
                    centerDistAccum += score
                    centerCount++
                }
            }
        }

        val avgCenterDist = if (centerCount > 0) centerDistAccum.toFloat() / centerCount else 0f
        if (avgCenterDist < 22f) {
            // Center has almost identical color/tone as the outer edges -> already fills frame
            return@withContext AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        // Dynamic threshold separating desk background from paper sheet
        val threshold = (avgCenterDist * 0.48f).roundToInt().coerceIn(24, 96)
        val rawMask = BooleanArray(w * h) { distMap[it] >= threshold }

        // 2. Denoise via 3x3 majority filter to eliminate specks on desks
        val mask = BooleanArray(w * h)
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                var hits = 0
                for (dy in -1..1) {
                    val nr = (y + dy) * w
                    for (dx in -1..1) {
                        if (rawMask[nr + x + dx]) hits++
                    }
                }
                mask[row + x] = hits >= 5
            }
        }

        // 3. Scan inward from all 4 sides using density profiles to find clean document bounding box
        val rowCounts = IntArray(h)
        val colCounts = IntArray(w)
        var fgTotal = 0
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (mask[row + x]) {
                    rowCounts[y]++
                    colCounts[x]++
                    fgTotal++
                }
            }
        }

        val fgRatio = fgTotal.toFloat() / (w * h).toFloat()
        if (fgRatio < 0.16f || fgRatio > 0.94f) {
            return@withContext AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        val minRowHits = (w * 0.18f).roundToInt()
        val minColHits = (h * 0.18f).roundToInt()

        var topY = 0
        while (topY < h / 2 && rowCounts[topY] < minRowHits) topY++
        var bottomY = h - 1
        while (bottomY > h / 2 && rowCounts[bottomY] < minRowHits) bottomY--
        var leftX = 0
        while (leftX < w / 2 && colCounts[leftX] < minColHits) leftX++
        var rightX = w - 1
        while (rightX > w / 2 && colCounts[rightX] < minColHits) rightX--

        if (rightX - leftX < w * 0.35f || bottomY - topY < h * 0.35f) {
            return@withContext AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        }

        // 4. Find 4 perspective corner candidates inside the validated document region
        var tlSum = Int.MAX_VALUE
        var tlX = leftX
        var tlY = topY

        var trDiff = Int.MIN_VALUE
        var trX = rightX
        var trY = topY

        var brSum = Int.MIN_VALUE
        var brX = rightX
        var brY = bottomY

        var blDiff = Int.MAX_VALUE
        var blX = leftX
        var blY = bottomY

        for (y in topY..bottomY) {
            val row = y * w
            for (x in leftX..rightX) {
                if (!mask[row + x]) continue
                val sum = x + y
                val diff = x - y
                if (sum < tlSum) {
                    tlSum = sum
                    tlX = x
                    tlY = y
                }
                if (diff > trDiff) {
                    trDiff = diff
                    trX = x
                    trY = y
                }
                if (sum > brSum) {
                    brSum = sum
                    brX = x
                    brY = y
                }
                if (diff < blDiff) {
                    blDiff = diff
                    blX = x
                    blY = y
                }
            }
        }

        // Blend extreme corners gently with bounding box so rounded paper shadows never over-pinch
        val blend = 0.65f
        fun mix(a: Int, b: Int, maxVal: Int): Float =
            ((a * blend + b * (1f - blend)) / maxVal.toFloat()).coerceIn(0f, 1f)

        val candidate = PageCropQuad(
            topLeftX = mix(tlX, leftX, w),
            topLeftY = mix(tlY, topY, h),
            topRightX = mix(trX, rightX, w),
            topRightY = mix(trY, topY, h),
            bottomRightX = mix(brX, rightX, w),
            bottomRightY = mix(brY, bottomY, h),
            bottomLeftX = mix(blX, leftX, w),
            bottomLeftY = mix(blY, bottomY, h)
        )

        val quadArea = computeQuadArea(candidate)
        val valid = quadArea in 0.22f..0.94f && !candidate.isFullFrame(epsilon = 0.025f)
        if (!valid) {
            AutoCropDetectionResult(PageCropQuad.FULL, bordersDetected = false)
        } else {
            AutoCropDetectionResult(candidate, bordersDetected = true)
        }
    }

    /**
     * Analyzes the image luminance histogram inside the cropped document area to derive optimal
     * contrast, brightness, saturation, and sharpness for a clean, white-paper PDF look.
     */
    suspend fun computeAutoAdjust(
        imagePath: String,
        currentRotation: Int,
        cropQuad: PageCropQuad = PageCropQuad.FULL
    ): PageFilterConfig = withContext(Dispatchers.Default) {
        val raw = decodeSampledBitmap(imagePath, 420)
            ?: return@withContext PageFilterConfig(
                preset = FilterPreset.AUTO_ENHANCE,
                brightness = FilterPreset.AUTO_ENHANCE.defaultBrightness,
                contrast = FilterPreset.AUTO_ENHANCE.defaultContrast,
                saturation = FilterPreset.AUTO_ENHANCE.defaultSaturation,
                sharpness = FilterPreset.AUTO_ENHANCE.defaultSharpness,
                rotationDegrees = currentRotation,
                isAutoAdjusted = true,
                cropQuad = cropQuad
            )

        val oriented = if (currentRotation % 360 != 0) {
            rotateBitmap(raw, currentRotation).also { raw.recycle() }
        } else {
            raw
        }
        val sample = if (!cropQuad.isFullFrame()) {
            applyCropAndPerspective(oriented, cropQuad).also { if (it !== oriented) oriented.recycle() }
        } else {
            oriented
        }

        val width = sample.width
        val height = sample.height
        val pixels = IntArray(width * height)
        sample.getPixels(pixels, 0, width, 0, 0, width, height)
        sample.recycle()

        val histogram = IntArray(256)
        var totalSamples = 0
        var colorSpreadAccum = 0L

        var idx = 0
        while (idx < pixels.size) {
            val c = pixels[idx]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val luma = ((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)
            histogram[luma]++
            colorSpreadAccum += max(r, max(g, b)) - min(r, min(g, b))
            totalSamples++
            idx += 2
        }

        if (totalSamples == 0) {
            return@withContext PageFilterConfig(
                preset = FilterPreset.AUTO_ENHANCE,
                brightness = 14f,
                contrast = 1.38f,
                saturation = 0.90f,
                sharpness = 0.55f,
                rotationDegrees = currentRotation,
                isAutoAdjusted = true,
                cropQuad = cropQuad
            )
        }

        val lowTarget = (totalSamples * 0.03f).toInt()
        val highTarget = (totalSamples * 0.92f).toInt()

        var cumulative = 0
        var darkPoint = 25
        var brightPoint = 225
        for (i in 0..255) {
            cumulative += histogram[i]
            if (cumulative >= lowTarget) {
                darkPoint = i
                break
            }
        }
        cumulative = 0
        for (i in 0..255) {
            cumulative += histogram[i]
            if (cumulative >= highTarget) {
                brightPoint = i
                break
            }
        }

        val dynamicRange = (brightPoint - darkPoint).coerceAtLeast(50)
        val rawContrast = (232f / dynamicRange.toFloat()).coerceIn(1.18f, 1.82f)
        val midpoint = (darkPoint + brightPoint) / 2f
        val desiredBrightness = ((148f - midpoint) * 0.42f + 12f).coerceIn(-12f, 42f)

        val avgChroma = colorSpreadAccum.toFloat() / totalSamples.toFloat()
        val idealSaturation = if (avgChroma < 18f) 0.15f else 0.96f

        PageFilterConfig(
            preset = FilterPreset.AUTO_ENHANCE,
            brightness = desiredBrightness,
            contrast = rawContrast,
            saturation = idealSaturation,
            sharpness = 0.55f,
            rotationDegrees = currentRotation,
            isAutoAdjusted = true,
            cropQuad = cropQuad
        )
    }

    fun applyFilterPipeline(
        source: Bitmap,
        config: PageFilterConfig,
        applyCrop: Boolean = true,
        applyAnnotations: Boolean = true
    ): Bitmap {
        val rotated = if (config.rotationDegrees % 360 != 0) {
            rotateBitmap(source, config.rotationDegrees)
        } else {
            source
        }

        val cropped = if (applyCrop && !config.cropQuad.isFullFrame()) {
            applyCropAndPerspective(rotated, config.cropQuad).also {
                if (rotated !== source && it !== rotated) rotated.recycle()
            }
        } else {
            rotated
        }

        val width = cropped.width
        val height = cropped.height
        val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val colorMatrix = buildColorMatrix(config)
        paint.colorFilter = ColorMatrixColorFilter(colorMatrix)
        canvas.drawBitmap(cropped, 0f, 0f, paint)

        if (cropped !== source) cropped.recycle()

        val needsPixelPass = config.sharpness > 0.05f || config.preset == FilterPreset.BLACK_WHITE
        val filtered = if (!needsPixelPass) {
            output
        } else {
            applySharpenAndInkPass(
                bitmap = output,
                sharpness = config.sharpness,
                blackWhiteBoost = config.preset == FilterPreset.BLACK_WHITE
            ).also { if (it !== output) output.recycle() }
        }

        if (applyAnnotations && !config.annotations.isEmpty) {
            renderAnnotationsOnBitmap(filtered, config.annotations)
        }
        return filtered
    }

    fun renderAnnotationsOnBitmap(target: Bitmap, annotations: PageAnnotations) {
        val canvas = Canvas(target)
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        val baseDim = min(w, h)

        // 1. Highlighter & Pen strokes
        annotations.strokes.forEach { stroke ->
            if (stroke.points.isEmpty()) return@forEach
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (stroke.isHighlighter) {
                    Color.argb(
                        92,
                        Color.red(stroke.colorArgb),
                        Color.green(stroke.colorArgb),
                        Color.blue(stroke.colorArgb)
                    )
                } else {
                    stroke.colorArgb
                }
                style = Paint.Style.STROKE
                strokeWidth = (stroke.widthNorm * baseDim).coerceAtLeast(3f)
                strokeCap = if (stroke.isHighlighter) Paint.Cap.SQUARE else Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            if (stroke.points.size == 1) {
                val p = stroke.points[0]
                canvas.drawPoint(p.x * w, p.y * h, strokePaint)
            } else {
                val path = Path()
                path.moveTo(stroke.points[0].x * w, stroke.points[0].y * h)
                for (i in 1 until stroke.points.size) {
                    path.lineTo(stroke.points[i].x * w, stroke.points[i].y * h)
                }
                canvas.drawPath(path, strokePaint)
            }
        }

        // 2. Solid Opaque Blackout Redaction Boxes
        renderRedactionsOnBitmap(target, annotations)

        // 3. Placed Signatures & Text/Date Stamps
        val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        annotations.overlays.forEach { overlay ->
            val boxW = overlay.widthNorm * w
            val boxH = overlay.heightNorm * h
            val left = overlay.centerX * w - boxW / 2f
            val top = overlay.centerY * h - boxH / 2f
            val rect = RectF(left, top, left + boxW, top + boxH)

            if (overlay.isSignature && !overlay.imagePath.isNullOrBlank()) {
                val sigFile = File(overlay.imagePath)
                if (sigFile.exists()) {
                    val sigBmp = BitmapFactory.decodeFile(sigFile.absolutePath)
                    if (sigBmp != null) {
                        val scale = min(boxW / sigBmp.width.toFloat(), boxH / sigBmp.height.toFloat())
                        val dw = sigBmp.width * scale
                        val dh = sigBmp.height * scale
                        val drawRect = RectF(
                            overlay.centerX * w - dw / 2f,
                            overlay.centerY * h - dh / 2f,
                            overlay.centerX * w + dw / 2f,
                            overlay.centerY * h + dh / 2f
                        )
                        canvas.drawBitmap(sigBmp, null, drawRect, imgPaint)
                        sigBmp.recycle()
                    }
                }
            } else if (!overlay.labelText.isNullOrBlank()) {
                val stampBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = overlay.colorArgb
                    style = Paint.Style.STROKE
                    strokeWidth = (baseDim * 0.0045f).coerceAtLeast(2.5f)
                }
                val stampBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(215, 255, 255, 255)
                    style = Paint.Style.FILL
                }
                val radius = (baseDim * 0.014f).coerceAtLeast(6f)
                canvas.drawRoundRect(rect, radius, radius, stampBg)
                canvas.drawRoundRect(rect, radius, radius, stampBorder)

                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = overlay.colorArgb
                    textAlign = Paint.Align.CENTER
                    isFakeBoldText = true
                    typeface = Typeface.MONOSPACE
                    textSize = (boxH * 0.44f)
                        .coerceAtMost((boxW * 0.86f) / (overlay.labelText.length.coerceAtLeast(4) * 0.62f))
                }
                val fm = textPaint.fontMetrics
                val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText(overlay.labelText, rect.centerX(), textY, textPaint)
            }
        }
    }

    fun renderRedactionsOnBitmap(target: Bitmap, annotations: PageAnnotations) {
        if (annotations.redactions.isEmpty()) return
        val canvas = Canvas(target)
        val w = target.width.toFloat()
        val h = target.height.toFloat()
        val redactPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.FILL
        }
        annotations.redactions.forEach { box ->
            val rect = RectF(
                min(box.left, box.right) * w,
                min(box.top, box.bottom) * h,
                max(box.left, box.right) * w,
                max(box.top, box.bottom) * h
            )
            canvas.drawRect(rect, redactPaint)
        }
    }

    /**
     * Warps and crops any 4-corner quadrilateral into a flat, straight rectangular document sheet
     * using Android's Skia homography matrix (Matrix.setPolyToPoly).
     */
    fun applyCropAndPerspective(source: Bitmap, quad: PageCropQuad): Bitmap {
        if (quad.isFullFrame()) return source

        val w = source.width.toFloat()
        val h = source.height.toFloat()

        val tlX = quad.topLeftX.coerceIn(0f, 1f) * w
        val tlY = quad.topLeftY.coerceIn(0f, 1f) * h
        val trX = quad.topRightX.coerceIn(0f, 1f) * w
        val trY = quad.topRightY.coerceIn(0f, 1f) * h
        val brX = quad.bottomRightX.coerceIn(0f, 1f) * w
        val brY = quad.bottomRightY.coerceIn(0f, 1f) * h
        val blX = quad.bottomLeftX.coerceIn(0f, 1f) * w
        val blY = quad.bottomLeftY.coerceIn(0f, 1f) * h

        val topWidth = hypot(trX - tlX, trY - tlY)
        val bottomWidth = hypot(brX - blX, brY - blY)
        val leftHeight = hypot(blX - tlX, blY - tlY)
        val rightHeight = hypot(brX - trX, brY - trY)

        val outW = max(topWidth, bottomWidth).roundToInt().coerceIn(48, source.width.coerceAtLeast(48))
        val outH = max(leftHeight, rightHeight).roundToInt().coerceIn(48, source.height.coerceAtLeast(48))

        val srcPoly = floatArrayOf(
            tlX, tlY,
            trX, trY,
            brX, brY,
            blX, blY
        )
        val dstPoly = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )

        val matrix = Matrix()
        val ok = matrix.setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)
        if (!ok) return source

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, matrix, paint)
        return out
    }

    private fun computeQuadArea(q: PageCropQuad): Float {
        // Shoelace formula for quadrilateral area in normalized [0..1]x[0..1] space
        val sum1 = q.topLeftX * q.topRightY +
            q.topRightX * q.bottomRightY +
            q.bottomRightX * q.bottomLeftY +
            q.bottomLeftX * q.topLeftY
        val sum2 = q.topLeftY * q.topRightX +
            q.topRightY * q.bottomRightX +
            q.bottomRightY * q.bottomLeftX +
            q.bottomLeftY * q.topLeftX
        return abs(sum1 - sum2) * 0.5f
    }

    private fun buildColorMatrix(config: PageFilterConfig): ColorMatrix {
        val combined = ColorMatrix()

        val satMatrix = ColorMatrix().apply {
            setSaturation(config.saturation.coerceIn(0f, 1.8f))
        }
        combined.postConcat(satMatrix)

        val contrast = config.contrast.coerceIn(0.4f, 2.5f)
        val brightness = config.brightness.coerceIn(-100f, 100f)
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        val bcMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        combined.postConcat(bcMatrix)

        when (config.preset) {
            FilterPreset.WARM_PAPER -> {
                val warmMatrix = ColorMatrix(
                    floatArrayOf(
                        1.04f, 0f, 0f, 0f, 4f,
                        0f, 1.01f, 0f, 0f, 2f,
                        0f, 0f, 0.92f, 0f, -4f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                combined.postConcat(warmMatrix)
            }
            FilterPreset.AUTO_ENHANCE -> {
                val cleanPaperMatrix = ColorMatrix(
                    floatArrayOf(
                        1.00f, 0f, 0f, 0f, 2f,
                        0f, 1.01f, 0f, 0f, 3f,
                        0f, 0f, 1.04f, 0f, 5f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                combined.postConcat(cleanPaperMatrix)
            }
            else -> Unit
        }
        return combined
    }

    private fun applySharpenAndInkPass(
        bitmap: Bitmap,
        sharpness: Float,
        blackWhiteBoost: Boolean
    ): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 3 || h < 3) return bitmap

        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)

        val amount = sharpness.coerceIn(0f, 1f) * 0.65f

        for (y in 0 until h) {
            val rowOffset = y * w
            val upOffset = max(0, y - 1) * w
            val downOffset = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val c = src[idx]
                var r = (c shr 16) and 0xFF
                var g = (c shr 8) and 0xFF
                var b = c and 0xFF

                if (amount > 0.02f && x in 1 until (w - 1) && y in 1 until (h - 1)) {
                    val left = src[idx - 1]
                    val right = src[idx + 1]
                    val up = src[upOffset + x]
                    val down = src[downOffset + x]

                    val avgR = (((left shr 16) and 0xFF) + ((right shr 16) and 0xFF) +
                        ((up shr 16) and 0xFF) + ((down shr 16) and 0xFF)) shr 2
                    val avgG = (((left shr 8) and 0xFF) + ((right shr 8) and 0xFF) +
                        ((up shr 8) and 0xFF) + ((down shr 8) and 0xFF)) shr 2
                    val avgB = ((left and 0xFF) + (right and 0xFF) +
                        (up and 0xFF) + (down and 0xFF)) shr 2

                    r = (r + ((r - avgR) * amount)).roundToInt().coerceIn(0, 255)
                    g = (g + ((g - avgG) * amount)).roundToInt().coerceIn(0, 255)
                    b = (b + ((b - avgB) * amount)).roundToInt().coerceIn(0, 255)
                }

                if (blackWhiteBoost) {
                    val luma = (299 * r + 587 * g + 114 * b) / 1000
                    val crisp = when {
                        luma > 188 -> 255
                        luma < 72 -> 18
                        else -> (((luma - 72) * 237) / 116 + 18).coerceIn(0, 255)
                    }
                    r = crisp
                    g = crisp
                    b = crisp
                }

                dst[idx] = Color.argb(255, r, g, b)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    private fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun calculateInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sampleSize = 1
        var longest = max(width, height)
        while (longest / 2 >= maxEdge) {
            sampleSize *= 2
            longest /= 2
        }
        return sampleSize
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }
    }
}
