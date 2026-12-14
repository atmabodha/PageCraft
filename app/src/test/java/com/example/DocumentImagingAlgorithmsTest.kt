package com.example

import com.example.data.model.FilterPreset
import com.example.data.model.PageCropQuad
import com.example.imaging.DocumentBoundaryDetector
import com.example.imaging.DocumentEnhancementEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DocumentImagingAlgorithmsTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun red(c: Int): Int = (c shr 16) and 0xFF
    private fun green(c: Int): Int = (c shr 8) and 0xFF
    private fun blue(c: Int): Int = c and 0xFF
    private fun luma(c: Int): Int = (299 * red(c) + 587 * green(c) + 114 * blue(c)) / 1000

    private fun pointInConvexQuad(
        x: Float,
        y: Float,
        pts: Array<Pair<Float, Float>>
    ): Boolean {
        var sign = 0f
        for (i in 0 until 4) {
            val (ax, ay) = pts[i]
            val (bx, by) = pts[(i + 1) % 4]
            val cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax)
            if (sign == 0f) sign = cross else if (sign * cross < 0f) return false
        }
        return true
    }

    private fun drawHorizontalBar(
        pixels: IntArray,
        w: Int,
        h: Int,
        x0: Int,
        x1: Int,
        yCenter: Int,
        thickness: Int,
        color: Int
    ) {
        val half = thickness / 2
        for (y in (yCenter - half)..(yCenter + half)) {
            if (y !in 0 until h) continue
            val row = y * w
            for (x in x0..x1) {
                if (x in 0 until w) pixels[row + x] = color
            }
        }
    }

    @Test
    fun `detects tilted trapezoidal page on uneven dark wooden desk`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        val quad = arrayOf(
            (w * 0.18f) to (h * 0.14f),
            (w * 0.84f) to (h * 0.19f),
            (w * 0.89f) to (h * 0.86f),
            (w * 0.12f) to (h * 0.81f)
        )

        for (y in 0 until h) {
            val fy = y.toFloat() / h
            for (x in 0 until w) {
                val fx = x.toFloat() / w
                val shade = 1f - 0.35f * (fx * 0.5f + fy * 0.5f)
                pixels[y * w + x] = if (pointInConvexQuad(x.toFloat(), y.toFloat(), quad)) {
                    argb(
                        (238 * (0.85f + 0.15f * shade)).toInt(),
                        (234 * (0.85f + 0.15f * shade)).toInt(),
                        (226 * (0.85f + 0.15f * shade)).toInt()
                    )
                } else {
                    argb((95 * shade).toInt(), (66 * shade).toInt(), (46 * shade).toInt())
                }
            }
        }

        // Draw fake dark text lines inside the paper
        for (line in 0..8) {
            val y = (h * (0.28f + line * 0.055f)).toInt()
            drawHorizontalBar(pixels, w, h, (w * 0.26f).toInt(), (w * 0.74f).toInt(), y, 3, argb(35, 38, 42))
        }

        val result = DocumentBoundaryDetector.detect(pixels, w, h)
        assertTrue("Expected document borders to be detected", result.bordersDetected)
        val q = result.quad
        assertTrue("TL X close (${q.topLeftX})", abs(q.topLeftX - 0.18f) < 0.07f)
        assertTrue("TL Y close (${q.topLeftY})", abs(q.topLeftY - 0.14f) < 0.07f)
        assertTrue("TR X close (${q.topRightX})", abs(q.topRightX - 0.84f) < 0.07f)
        assertTrue("TR Y close (${q.topRightY})", abs(q.topRightY - 0.19f) < 0.07f)
        assertTrue("BR X close (${q.bottomRightX})", abs(q.bottomRightX - 0.89f) < 0.07f)
        assertTrue("BR Y close (${q.bottomRightY})", abs(q.bottomRightY - 0.86f) < 0.07f)
        assertTrue("BL X close (${q.bottomLeftX})", abs(q.bottomLeftX - 0.12f) < 0.07f)
        assertTrue("BL Y close (${q.bottomLeftY})", abs(q.bottomLeftY - 0.81f) < 0.07f)
    }

    @Test
    fun `detects low-contrast white page on light beige desk`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h) { argb(212, 200, 182) }

        val left = (w * 0.15f).toInt()
        val top = (h * 0.12f).toInt()
        val right = (w * 0.85f).toInt()
        val bottom = (h * 0.88f).toInt()

        // Subtle drop shadow + white sheet
        for (y in (top + 2)..(bottom + 4)) {
            for (x in (left - 2)..(right + 3)) {
                if (x in 0 until w && y in 0 until h) pixels[y * w + x] = argb(172, 162, 148)
            }
        }
        for (y in top..bottom) {
            for (x in left..right) {
                pixels[y * w + x] = argb(244, 244, 242)
            }
        }
        for (line in 0..7) {
            val y = (h * (0.24f + line * 0.07f)).toInt()
            drawHorizontalBar(pixels, w, h, (w * 0.24f).toInt(), (w * 0.76f).toInt(), y, 3, argb(42, 42, 42))
        }

        val result = DocumentBoundaryDetector.detect(pixels, w, h)
        assertTrue("Expected low-contrast page borders to be detected", result.bordersDetected)
        val q = result.quad
        assertTrue("Left edge close (${q.topLeftX})", abs(q.topLeftX - 0.15f) < 0.07f)
        assertTrue("Top edge close (${q.topLeftY})", abs(q.topLeftY - 0.12f) < 0.07f)
        assertTrue("Right edge close (${q.bottomRightX})", abs(q.bottomRightX - 0.85f) < 0.07f)
        assertTrue("Bottom edge close (${q.bottomRightY})", abs(q.bottomRightY - 0.88f) < 0.07f)
    }

    @Test
    fun `does not falsely crop an already full-frame document`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h) { argb(245, 245, 243) }
        for (line in 0..14) {
            val y = 24 + line * 19
            drawHorizontalBar(pixels, w, h, 18, w - 18, y, 2, argb(35, 35, 35))
        }

        val result = DocumentBoundaryDetector.detect(pixels, w, h)
        assertFalse("Full-frame page should not trigger false interior crop", result.bordersDetected)
    }

    @Test
    fun `auto enhance removes uneven shadows and yellow color cast while preserving crisp ink`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        // Simulate warm indoor lamp + heavy diagonal hand shadow across bottom-right
        for (y in 0 until h) {
            val fy = y.toFloat() / h
            for (x in 0 until w) {
                val fx = x.toFloat() / w
                val shadowFactor = 1.0f - 0.48f * (fx * 0.5f + fy * 0.5f)
                pixels[y * w + x] = argb(
                    (232 * shadowFactor).toInt(),
                    (210 * shadowFactor).toInt(),
                    (174 * shadowFactor).toInt()
                )
            }
        }

        // Ink strokes in bright top-left AND heavily shadowed bottom-right
        drawHorizontalBar(pixels, w, h, 30, 150, 50, 4, argb(55, 50, 44))
        drawHorizontalBar(pixels, w, h, 90, 210, 270, 4, argb(30, 27, 23))

        val enhanced = DocumentEnhancementEngine.enhanceDocumentPixels(pixels, w, h, FilterPreset.AUTO_ENHANCE)

        val brightPaper = enhanced[20 * w + 30]
        val shadowPaper = enhanced[300 * w + 210]
        val brightInkPx = enhanced[50 * w + 80]
        val shadowInkPx = enhanced[270 * w + 150]

        assertTrue("Bright paper should be white, was ${luma(brightPaper)}", luma(brightPaper) >= 242)
        assertTrue("Shadowed paper should also be white, was ${luma(shadowPaper)}", luma(shadowPaper) >= 235)
        assertTrue(
            "Yellow tint should be neutralized (R-B=${red(shadowPaper) - blue(shadowPaper)})",
            abs(red(shadowPaper) - blue(shadowPaper)) <= 12
        )
        assertTrue("Bright-side ink should stay crisp dark, was ${luma(brightInkPx)}", luma(brightInkPx) < 110)
        assertTrue("Shadow-side ink should stay crisp dark, was ${luma(shadowInkPx)}", luma(shadowInkPx) < 120)
    }

    @Test
    fun `auto adjust preserves color when page contains blue signature`() {
        val w = 200
        val h = 260
        val pixels = IntArray(w * h) { argb(238, 236, 230) }

        for (i in 0..5) {
            drawHorizontalBar(pixels, w, h, 25, 175, 35 + i * 24, 3, argb(32, 32, 32))
        }
        // Small vibrant blue handwritten signature at bottom
        drawHorizontalBar(pixels, w, h, 40, 155, 210, 5, argb(20, 65, 210))
        drawHorizontalBar(pixels, w, h, 50, 145, 222, 5, argb(20, 65, 210))

        val config = DocumentEnhancementEngine.analyzeAutoAdjustPixels(
            pixels = pixels,
            w = w,
            h = h,
            currentRotation = 0,
            cropQuad = PageCropQuad.FULL
        )

        assertTrue(
            "Blue signature should keep saturation vibrant, got ${config.saturation}",
            config.saturation >= 0.9f
        )
    }

    @Test
    fun `preserves letterhead above bold horizontal divider line on dark desk`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h) { argb(82, 58, 40) }

        val left = (w * 0.10f).toInt()
        val top = (h * 0.08f).toInt()
        val right = (w * 0.90f).toInt()
        val bottom = (h * 0.92f).toInt()

        for (y in top..bottom) {
            for (x in left..right) {
                pixels[y * w + x] = argb(242, 240, 236)
            }
        }

        // Colored letterhead logo block + company name lines at top of sheet
        for (y in (h * 0.11f).toInt()..(h * 0.18f).toInt()) {
            for (x in (w * 0.14f).toInt()..(w * 0.25f).toInt()) {
                pixels[y * w + x] = argb(24, 78, 164)
            }
        }
        drawHorizontalBar(pixels, w, h, (w * 0.29f).toInt(), (w * 0.78f).toInt(), (h * 0.13f).toInt(), 4, argb(28, 36, 52))
        drawHorizontalBar(pixels, w, h, (w * 0.29f).toInt(), (w * 0.64f).toInt(), (h * 0.165f).toInt(), 3, argb(72, 82, 96))

        // Bold full-width horizontal divider rule separating letterhead from body
        drawHorizontalBar(pixels, w, h, (w * 0.12f).toInt(), (w * 0.88f).toInt(), (h * 0.23f).toInt(), 5, argb(18, 22, 28))

        // Body text lines below letterhead
        for (line in 0..9) {
            val y = (h * (0.31f + line * 0.056f)).toInt()
            drawHorizontalBar(pixels, w, h, (w * 0.16f).toInt(), (w * 0.82f).toInt(), y, 3, argb(38, 38, 40))
        }

        val result = DocumentBoundaryDetector.detect(pixels, w, h)
        assertTrue("Expected desk borders to be detected around letter", result.bordersDetected)
        val q = result.quad
        assertTrue(
            "Top-left must include full letterhead (near 0.08, NOT cut at 0.23), got ${q.topLeftY}",
            q.topLeftY <= 0.13f && q.topLeftY >= 0.03f
        )
        assertTrue(
            "Top-right must include full letterhead (near 0.08, NOT cut at 0.23), got ${q.topRightY}",
            q.topRightY <= 0.13f && q.topRightY >= 0.03f
        )
        assertTrue("Left edge close (${q.topLeftX})", abs(q.topLeftX - 0.10f) < 0.07f)
        assertTrue("Right edge close (${q.bottomRightX})", abs(q.bottomRightX - 0.90f) < 0.07f)
    }

    @Test
    fun `does not chop off letterhead on tightly framed letter with bold horizontal rule`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h) { argb(244, 242, 238) }

        // Logo + letterhead text near top
        for (y in (h * 0.05f).toInt()..(h * 0.14f).toInt()) {
            for (x in (w * 0.07f).toInt()..(w * 0.20f).toInt()) {
                pixels[y * w + x] = argb(180, 42, 42)
            }
        }
        drawHorizontalBar(pixels, w, h, (w * 0.24f).toInt(), (w * 0.86f).toInt(), (h * 0.08f).toInt(), 5, argb(25, 25, 30))
        drawHorizontalBar(pixels, w, h, (w * 0.24f).toInt(), (w * 0.72f).toInt(), (h * 0.12f).toInt(), 3, argb(70, 70, 78))

        // Strong horizontal divider across full frame at y = 0.22
        drawHorizontalBar(pixels, w, h, 8, w - 9, (h * 0.22f).toInt(), 5, argb(15, 18, 24))

        for (line in 0..10) {
            val y = (h * (0.30f + line * 0.058f)).toInt()
            drawHorizontalBar(pixels, w, h, 20, w - 20, y, 3, argb(36, 36, 38))
        }

        val result = DocumentBoundaryDetector.detect(pixels, w, h)
        assertFalse(
            "Tightly framed letterhead must NOT be cropped at divider line (got topY=${result.quad.topLeftY})",
            result.bordersDetected
        )
    }

    @Test
    fun `preserves full-bleed colored letterhead banner in both crop detection and auto enhance`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        val bannerBottom = (h * 0.18f).toInt()
        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = if (y <= bannerBottom) {
                    // Deep navy letterhead banner across the top
                    argb(26, 72, 138)
                } else {
                    // Warm off-white letter paper below
                    argb(234, 224, 206)
                }
            }
        }
        // White text inside navy banner
        drawHorizontalBar(pixels, w, h, 36, 196, (h * 0.07f).toInt(), 4, argb(245, 247, 250))
        drawHorizontalBar(pixels, w, h, 36, 150, (h * 0.12f).toInt(), 3, argb(220, 232, 248))

        // Dark body text below banner
        for (line in 0..9) {
            val y = (h * (0.28f + line * 0.065f)).toInt()
            drawHorizontalBar(pixels, w, h, 24, w - 24, y, 3, argb(36, 34, 32))
        }

        val detection = DocumentBoundaryDetector.detect(pixels, w, h)
        assertTrue(
            "Colored letterhead banner must NOT be cropped off (detected=${detection.bordersDetected}, topY=${detection.quad.topLeftY})",
            !detection.bordersDetected || detection.quad.topLeftY <= 0.05f
        )

        val enhanced = DocumentEnhancementEngine.enhanceDocumentPixels(pixels, w, h, FilterPreset.AUTO_ENHANCE)
        val bannerPx = enhanced[(h * 0.04f).toInt() * w + (w / 2)]
        val paperPx = enhanced[(h * 0.23f).toInt() * w + (w / 2)]

        assertTrue(
            "Letterhead banner should remain colored navy blue (not bleached white), got R=${red(bannerPx)} G=${green(bannerPx)} B=${blue(bannerPx)}",
            blue(bannerPx) - red(bannerPx) >= 40 && luma(bannerPx) < 185
        )
        assertTrue(
            "White paper below banner should brighten cleanly, got luma=${luma(paperPx)}",
            luma(paperPx) >= 235
        )
    }

    @Test
    fun `preserves colored letterhead banner when letter rests on wooden desk`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h) { argb(92, 64, 42) }

        val left = (w * 0.12f).toInt()
        val top = (h * 0.09f).toInt()
        val right = (w * 0.88f).toInt()
        val bottom = (h * 0.91f).toInt()
        val bannerBottom = (h * 0.22f).toInt()

        for (y in top..bottom) {
            for (x in left..right) {
                pixels[y * w + x] = if (y <= bannerBottom) {
                    argb(24, 68, 134)
                } else {
                    argb(242, 240, 236)
                }
            }
        }
        drawHorizontalBar(pixels, w, h, left + 18, right - 18, (h * 0.14f).toInt(), 4, argb(244, 246, 250))
        for (line in 0..8) {
            val y = (h * (0.30f + line * 0.062f)).toInt()
            drawHorizontalBar(pixels, w, h, left + 16, right - 16, y, 3, argb(38, 38, 40))
        }

        val result = DocumentBoundaryDetector.detect(pixels, w, h)
        assertTrue(
            "Colored banner on desk must NEVER be chopped off at y=0.22 (detected=${result.bordersDetected}, topY=${result.quad.topLeftY})",
            !result.bordersDetected || (result.quad.topLeftY <= 0.14f && result.quad.topRightY <= 0.14f)
        )
    }

    @Test
    fun `produces pure white PDF paper and crisp jet-black ink across warm light and cool blue shadow`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        // Top half: warm indoor lamp paper; Bottom half: cool bluish phone/hand shadow
        for (y in 0 until h) {
            val inShadow = y > h / 2
            for (x in 0 until w) {
                pixels[y * w + x] = if (inShadow) {
                    argb(122, 130, 146)
                } else {
                    argb(232, 218, 192)
                }
            }
        }

        // Faint paper crease / reverse-side bleed-through band on lit side (should vanish to #FFFFFF)
        drawHorizontalBar(pixels, w, h, 20, w - 20, 95, 6, argb(214, 201, 177))

        // Camera-softened printed text strokes in both lit region and shadowed region
        drawHorizontalBar(pixels, w, h, 30, 200, 50, 4, argb(92, 86, 78))
        drawHorizontalBar(pixels, w, h, 30, 200, 240, 4, argb(46, 48, 54))

        val enhanced = DocumentEnhancementEngine.enhanceDocumentPixels(pixels, w, h, FilterPreset.AUTO_ENHANCE)
        val crisp = DocumentEnhancementEngine.sharpenDocumentPixels(enhanced, w, h, 0.65f)

        val litPaper = crisp[20 * w + 120]
        val shadowPaper = crisp[285 * w + 120]
        val creasePixel = crisp[95 * w + 120]
        val litInk = crisp[50 * w + 120]
        val shadowInk = crisp[240 * w + 120]

        assertTrue("Lit paper should be pure #FFFFFF, got R=${red(litPaper)} G=${green(litPaper)} B=${blue(litPaper)}",
            red(litPaper) == 255 && green(litPaper) == 255 && blue(litPaper) == 255)
        assertTrue("Cool shadowed paper should snap to clean neutral white, got R=${red(shadowPaper)} G=${green(shadowPaper)} B=${blue(shadowPaper)}",
            luma(shadowPaper) >= 250 && abs(red(shadowPaper) - blue(shadowPaper)) <= 4)
        assertTrue("Subtle paper crease / bleed-through should vanish to white, got luma=${luma(creasePixel)}",
            luma(creasePixel) >= 248)
        assertTrue("Lit-side softened ink should become deep crisp PDF black, got luma=${luma(litInk)}",
            luma(litInk) <= 50 && abs(red(litInk) - blue(litInk)) <= 4)
        assertTrue("Shadow-side ink should become deep crisp PDF black, got luma=${luma(shadowInk)}",
            luma(shadowInk) <= 55 && abs(red(shadowInk) - blue(shadowInk)) <= 4)
    }

    @Test
    fun `sharpenDocumentPixels deepens soft character strokes without adding noise to pure white paper`() {
        val w = 80
        val h = 80
        val pixels = IntArray(w * h) { argb(255, 255, 255) }

        // Soft anti-aliased horizontal stroke (simulating slightly blurred 10pt printed line)
        drawHorizontalBar(pixels, w, h, 10, 70, 38, 1, argb(165, 165, 165))
        drawHorizontalBar(pixels, w, h, 10, 70, 39, 1, argb(72, 72, 72))
        drawHorizontalBar(pixels, w, h, 10, 70, 40, 1, argb(58, 58, 58))
        drawHorizontalBar(pixels, w, h, 10, 70, 41, 1, argb(72, 72, 72))
        drawHorizontalBar(pixels, w, h, 10, 70, 42, 1, argb(165, 165, 165))

        val sharpened = DocumentEnhancementEngine.sharpenDocumentPixels(pixels, w, h, 0.65f)
        val paperPx = sharpened[10 * w + 40]
        val coreBefore = luma(pixels[40 * w + 40])
        val coreAfter = luma(sharpened[40 * w + 40])

        assertTrue("Pure white paper must stay exact #FFFFFF (got ${luma(paperPx)})", luma(paperPx) == 255)
        assertTrue(
            "Soft stroke core should deepen crisply (before=$coreBefore, after=$coreAfter)",
            coreAfter <= coreBefore - 15
        )
    }

    @Test
    fun `recovers glare-washed letters under bright lighting to uniform crisp PDF density`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = when {
                    // Zone 1: Bright overhead lamp glare hotspot (clipped 255 paper)
                    y < 110 -> argb(255, 255, 255)
                    // Zone 2: Normal indoor room lighting
                    y < 215 -> argb(226, 218, 204)
                    // Zone 3: Deep cool shadow
                    else -> argb(116, 124, 140)
                }
            }
        }

        // Glare-washed faint gray letters in bright top zone (previously washed out / invisible!)
        drawHorizontalBar(pixels, w, h, 24, 216, 40, 3, argb(204, 202, 200))
        drawHorizontalBar(pixels, w, h, 24, 216, 68, 3, argb(208, 206, 204))

        // Normal letters in center zone
        drawHorizontalBar(pixels, w, h, 24, 216, 155, 3, argb(48, 46, 42))
        drawHorizontalBar(pixels, w, h, 24, 216, 182, 3, argb(48, 46, 42))

        // Shadowed letters in bottom zone
        drawHorizontalBar(pixels, w, h, 24, 216, 255, 3, argb(30, 32, 36))
        drawHorizontalBar(pixels, w, h, 24, 216, 282, 3, argb(30, 32, 36))

        for (preset in listOf(FilterPreset.AUTO_ENHANCE, FilterPreset.BLACK_WHITE)) {
            val out = DocumentEnhancementEngine.enhanceDocumentPixels(pixels, w, h, preset)
            val glarePaper = out[20 * w + 120]
            val normalPaper = out[132 * w + 120]
            val shadowPaper = out[302 * w + 120]
            val glareInk = out[68 * w + 120]
            val normalInk = out[155 * w + 120]
            val shadowInk = out[255 * w + 120]

            assertTrue("[$preset] Glare paper should be uniform #FFFFFF, got ${luma(glarePaper)}", luma(glarePaper) >= 252)
            assertTrue("[$preset] Normal paper should be uniform #FFFFFF, got ${luma(normalPaper)}", luma(normalPaper) >= 252)
            assertTrue("[$preset] Shadow paper should be uniform #FFFFFF, got ${luma(shadowPaper)}", luma(shadowPaper) >= 252)
            assertTrue(
                "[$preset] Glare-washed letter must recover to crisp dark ink, got luma=${luma(glareInk)}",
                luma(glareInk) <= 48
            )
            assertTrue("[$preset] Normal letter should be crisp dark ink, got luma=${luma(normalInk)}", luma(normalInk) <= 45)
            assertTrue("[$preset] Shadow letter should be crisp dark ink, got luma=${luma(shadowInk)}", luma(shadowInk) <= 45)
        }
    }

    @Test
    fun `renders light letters on dark navy heading and dark charcoal footer crisply`() {
        val w = 240
        val h = 320
        val pixels = IntArray(w * h)

        for (y in 0 until h) {
            for (x in 0 until w) {
                pixels[y * w + x] = when {
                    y < 56 -> argb(24, 58, 114)      // Dark navy letterhead heading
                    y >= 268 -> argb(42, 44, 48)     // Dark charcoal letterhead footer
                    else -> argb(232, 222, 206)      // Warm off-white letter body
                }
            }
        }

        // Camera-softened white title + light gold subtitle inside dark navy heading
        drawHorizontalBar(pixels, w, h, 24, 212, 20, 4, argb(164, 170, 178))
        drawHorizontalBar(pixels, w, h, 24, 176, 38, 3, argb(178, 156, 98))

        // Normal dark body text lines in middle
        for (line in 0..7) {
            drawHorizontalBar(pixels, w, h, 24, 216, 84 + line * 22, 3, argb(46, 44, 42))
        }

        // Camera-softened light-gray contact info inside dark charcoal footer
        drawHorizontalBar(pixels, w, h, 28, 212, 294, 3, argb(152, 156, 162))

        val enhanced = DocumentEnhancementEngine.enhanceDocumentPixels(pixels, w, h, FilterPreset.AUTO_ENHANCE)
        val crisp = DocumentEnhancementEngine.sharpenDocumentPixels(enhanced, w, h, 0.65f)

        val headerBg = crisp[8 * w + 120]
        val headerWhiteText = crisp[20 * w + 120]
        val headerGoldText = crisp[38 * w + 120]
        val bodyPaper = crisp[120 * w + 120]
        val bodyInk = crisp[128 * w + 120]
        val footerBg = crisp[276 * w + 120]
        val footerLightText = crisp[294 * w + 120]

        assertTrue(
            "Dark navy heading background should stay rich navy (got R=${red(headerBg)} G=${green(headerBg)} B=${blue(headerBg)})",
            luma(headerBg) <= 105 && blue(headerBg) - red(headerBg) >= 45
        )
        assertTrue(
            "White title on dark heading must pop brightly (got luma=${luma(headerWhiteText)} vs bg=${luma(headerBg)})",
            luma(headerWhiteText) >= 225 && (luma(headerWhiteText) - luma(headerBg)) >= 145
        )
        assertTrue(
            "Light gold subtitle on dark heading must pop brightly and keep warm hue (got R=${red(headerGoldText)} G=${green(headerGoldText)} B=${blue(headerGoldText)})",
            luma(headerGoldText) >= 205 && red(headerGoldText) - blue(headerGoldText) >= 20
        )
        assertTrue("Body paper should stay pure white (got ${luma(bodyPaper)})", luma(bodyPaper) >= 250)
        assertTrue("Body text should stay crisp jet-black (got ${luma(bodyInk)})", luma(bodyInk) <= 45)
        assertTrue(
            "Dark charcoal footer background must stay deep dark (not washed out gray), got luma=${luma(footerBg)}",
            luma(footerBg) <= 82
        )
        assertTrue(
            "Light text on dark charcoal footer must pop brightly (got luma=${luma(footerLightText)} vs bg=${luma(footerBg)})",
            luma(footerLightText) >= 220 && (luma(footerLightText) - luma(footerBg)) >= 145
        )

        // Also verify B&W Ink keeps dark heading & footer light text cleanly readable
        val bw = DocumentEnhancementEngine.enhanceDocumentPixels(pixels, w, h, FilterPreset.BLACK_WHITE)
        assertTrue("B&W heading white text should stay crisp white (${luma(bw[20 * w + 120])})", luma(bw[20 * w + 120]) >= 235)
        assertTrue("B&W heading dark bg should stay dark (${luma(bw[8 * w + 120])})", luma(bw[8 * w + 120]) <= 50)
        assertTrue("B&W footer light text should stay crisp white (${luma(bw[294 * w + 120])})", luma(bw[294 * w + 120]) >= 235)
        assertTrue("B&W footer dark bg should stay dark (${luma(bw[276 * w + 120])})", luma(bw[276 * w + 120]) <= 50)
    }
}
