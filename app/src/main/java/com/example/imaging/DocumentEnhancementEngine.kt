package com.example.imaging

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.model.FilterPreset
import com.example.data.model.PageCropQuad
import com.example.data.model.PageFilterConfig
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Digital-PDF-grade document reconstruction engine with uniform lighting, glare recovery,
 * and inverted-polarity dark letterhead/footer support.
 *
 * Handles EVERY real-world document lighting & typography challenge:
 * 1. Global Neutral Paper White-Balance: neutralizes warm/cool room illumination without touching
 *    colored letterhead banners or logos.
 * 2. Chroma-Gated Dual-Scale Local Illumination Surface: flattens shadows and warm/cool lighting
 *    gradients to uniform pure white while strictly protecting BOTH colored banners (navy/green/red)
 *    AND neutral dark charcoal/black letterhead headings & footers from washing out.
 * 3. Local Veiling-Glare & Ink-Floor Equalization: recovers black letters washed out by bright
 *    overhead glare hotspots to uniform jet-black density across the entire page.
 * 4. Inverted-Polarity Dark Banner Reconstruction: detects dark-background headings, footers, and
 *    table headers (via local median luminance) and applies an inverted contrast-lifting curve so
 *    white, silver, gold, or light-colored text on dark backgrounds pops crisply instead of getting
 *    crushed into the dark background.
 * 5. Polarity-Aware 5x5 Luminance Document Crispness: sharpens dark-on-light body text AND
 *    light-on-dark heading/footer text crisply with zero halos or paper noise.
 */
internal object DocumentEnhancementEngine {

    fun analyzeAutoAdjustConfig(
        sample: Bitmap,
        currentRotation: Int,
        cropQuad: PageCropQuad
    ): PageFilterConfig {
        val w = sample.width
        val h = sample.height
        if (w < 8 || h < 8) {
            return PageFilterConfig(
                preset = FilterPreset.AUTO_ENHANCE,
                brightness = 0f,
                contrast = 1.04f,
                saturation = 1.0f,
                sharpness = 0.65f,
                rotationDegrees = currentRotation,
                isAutoAdjusted = true,
                cropQuad = cropQuad
            )
        }
        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        return analyzeAutoAdjustPixels(pixels, w, h, currentRotation, cropQuad)
    }

    internal fun analyzeAutoAdjustPixels(
        pixels: IntArray,
        w: Int,
        h: Int,
        currentRotation: Int,
        cropQuad: PageCropQuad
    ): PageFilterConfig {
        if (w < 8 || h < 8 || pixels.size < w * h) {
            return PageFilterConfig(
                preset = FilterPreset.AUTO_ENHANCE,
                brightness = 0f,
                contrast = 1.04f,
                saturation = 1.0f,
                sharpness = 0.65f,
                rotationDegrees = currentRotation,
                isAutoAdjusted = true,
                cropQuad = cropQuad
            )
        }

        // Measure 96th-percentile chroma among non-paper pixels so even small colored letterhead
        // logos, blue ink signatures, or red stamps automatically stay vibrant in color.
        val chromaHist = IntArray(256)
        var nonWhiteSamples = 0
        var i = 0
        while (i < pixels.size) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val luma = (299 * r + 587 * g + 114 * b) / 1000
            if (luma < 232) {
                chromaHist[(mx - mn).coerceIn(0, 255)]++
                nonWhiteSamples++
            }
            i += 2
        }

        var p96Chroma = 0
        if (nonWhiteSamples > 20) {
            val target = (nonWhiteSamples * 0.96f).toInt()
            var acc = 0
            for (v in 0..255) {
                acc += chromaHist[v]
                if (acc >= target) {
                    p96Chroma = v
                    break
                }
            }
        }

        val normPixels = enhanceDocumentPixels(pixels, w, h, FilterPreset.AUTO_ENHANCE)
        val lumaHist = IntArray(256)
        var total = 0
        var j = 0
        while (j < normPixels.size) {
            val c = normPixels[j]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            lumaHist[((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)]++
            total++
            j += 2
        }

        val p03 = histogramQuantile(lumaHist, total, 0.03f)
        val fineContrast = when {
            p03 > 110 -> 1.12f
            p03 > 65 -> 1.07f
            else -> 1.04f
        }
        val fineBrightness = if (p03 > 110) -2f else 0f
        val idealSaturation = if (p96Chroma < 22) 0.0f else 1.05f

        return PageFilterConfig(
            preset = FilterPreset.AUTO_ENHANCE,
            brightness = fineBrightness,
            contrast = fineContrast,
            saturation = idealSaturation,
            sharpness = 0.65f,
            rotationDegrees = currentRotation,
            isAutoAdjusted = true,
            cropQuad = cropQuad
        )
    }

    fun enhanceDocumentBitmap(
        source: Bitmap,
        preset: FilterPreset
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 8 || h < 8) return source.copy(Bitmap.Config.ARGB_8888, true)

        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val dst = enhanceDocumentPixels(src, w, h, preset)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    internal fun enhanceDocumentPixels(
        src: IntArray,
        w: Int,
        h: Int,
        preset: FilterPreset
    ): IntArray {
        if (w < 8 || h < 8 || src.size < w * h) return src.copyOf()

        val params = when (preset) {
            FilterPreset.AUTO_ENHANCE -> EnhanceParams(
                baseBlend = 1.00f,
                whiteShoulder = 224f,
                whiteMarginFromPeak = 10f,
                inkGamma = 1.48f,
                blackPinScale = 0.76f,
                blackPinBias = 16f,
                chromaBoost = 1.14f,
                glareRecoveryStrength = 0.96f,
                isBwInk = false,
                isGray = false
            )
            FilterPreset.MAGIC_COLOR -> EnhanceParams(
                baseBlend = 1.00f,
                whiteShoulder = 218f,
                whiteMarginFromPeak = 12f,
                inkGamma = 1.58f,
                blackPinScale = 0.80f,
                blackPinBias = 20f,
                chromaBoost = 1.30f,
                glareRecoveryStrength = 0.98f,
                isBwInk = false,
                isGray = false
            )
            FilterPreset.GRAYSCALE -> EnhanceParams(
                baseBlend = 0.96f,
                whiteShoulder = 228f,
                whiteMarginFromPeak = 8f,
                inkGamma = 1.32f,
                blackPinScale = 0.66f,
                blackPinBias = 10f,
                chromaBoost = 0f,
                glareRecoveryStrength = 0.80f,
                isBwInk = false,
                isGray = true
            )
            FilterPreset.BLACK_WHITE -> EnhanceParams(
                baseBlend = 1.00f,
                whiteShoulder = 214f,
                whiteMarginFromPeak = 14f,
                inkGamma = 1.70f,
                blackPinScale = 0.82f,
                blackPinBias = 22f,
                chromaBoost = 0f,
                glareRecoveryStrength = 1.00f,
                isBwInk = true,
                isGray = true
            )
            else -> return src.copyOf()
        }

        // 1. Global neutral paper white-balance (removes room lamp color cast without touching banners)
        val wb = estimateGlobalWhiteBalance(src)

        // 2. Chroma-gated dual-scale per-channel local illumination grid (~112px longest edge)
        val gridMax = 112
        val longest = max(w, h)
        val scale = if (longest > gridMax) gridMax.toFloat() / longest.toFloat() else 1f
        val gw = (w * scale).roundToInt().coerceAtLeast(8)
        val gh = (h * scale).roundToInt().coerceAtLeast(8)
        val gridSize = gw * gh

        val gridR = FloatArray(gridSize)
        val gridG = FloatArray(gridSize)
        val gridB = FloatArray(gridSize)
        val hasNeutral = BooleanArray(gridSize)

        // Reject dark charcoal/black letterhead banners from ever masquerading as "shadowed paper"
        val neutralPaperMinLum = (wb.paperLuma * 0.41f).coerceIn(70f, 100f)

        val cellW = max(1, w / gw)
        val cellH = max(1, h / gh)

        for (gy in 0 until gh) {
            val sy0 = (gy * h) / gh
            val sy1 = min(h, sy0 + cellH)
            val gRow = gy * gw
            val stepY = max(1, (sy1 - sy0) / 3)
            for (gx in 0 until gw) {
                val sx0 = (gx * w) / gw
                val sx1 = min(w, sx0 + cellW)
                val stepX = max(1, (sx1 - sx0) / 3)

                var bestLum = 0f
                var bestR = 0f
                var bestG = 0f
                var bestB = 0f
                var darkSamples = 0
                var totalSamples = 0

                var sy = sy0
                while (sy < sy1) {
                    val sRow = sy * w
                    var sx = sx0
                    while (sx < sx1) {
                        val c = src[sRow + sx]
                        val rawR = ((c shr 16) and 0xFF).toFloat()
                        val rawG = ((c shr 8) and 0xFF).toFloat()
                        val rawB = (c and 0xFF).toFloat()
                        val rawMx = max(rawR, max(rawG, rawB))
                        val rawMn = min(rawR, min(rawG, rawB))
                        val rawChroma = rawMx - rawMn
                        val rawSat = if (rawMx > 1f) rawChroma / rawMx else 0f

                        val r = (rawR * wb.gainR).coerceIn(0f, 255f)
                        val g = (rawG * wb.gainG).coerceIn(0f, 255f)
                        val b = (rawB * wb.gainB).coerceIn(0f, 255f)
                        val mx = max(r, max(g, b))
                        val mn = min(r, min(g, b))
                        val chroma = mx - mn
                        val satRatio = if (mx > 1f) chroma / mx else 0f
                        val lum = 0.299f * r + 0.587f * g + 0.114f * b

                        totalSamples++
                        if (lum < neutralPaperMinLum) darkSamples++

                        val isNeutralRaw = rawChroma < 42f && rawSat < 0.24f
                        val isNeutralWb = chroma < 38f && satRatio < 0.22f
                        if (lum >= neutralPaperMinLum && (isNeutralRaw || isNeutralWb) && lum > bestLum) {
                            bestLum = lum
                            bestR = r
                            bestG = g
                            bestB = b
                        }
                        sx += stepX
                    }
                    sy += stepY
                }

                // Do NOT treat white text inside a dark charcoal/navy letterhead banner as paper illumination!
                val isDarkBannerCell = totalSamples > 0 && darkSamples * 2 > totalSamples
                val gi = gRow + gx
                if (!isDarkBannerCell && bestLum >= neutralPaperMinLum) {
                    gridR[gi] = bestR
                    gridG[gi] = bestG
                    gridB[gi] = bestB
                    hasNeutral[gi] = true
                }
            }
        }

        // 3. Dual-scale separable morphological background estimation:
        //    - Fine scale (~4.2%): hugs sharp hand/phone shadow edges tightly
        //    - Broad scale (~10.5%): bridges across solid logos, headlines, and dark letterhead banners
        val fineR = max(3, (max(gw, gh) * 0.042f).roundToInt())
        val broadR = max(7, (max(gw, gh) * 0.105f).roundToInt())

        val fineMaxR = separableMaxFilter(gridR, gw, gh, fineR)
        val fineMaxG = separableMaxFilter(gridG, gw, gh, fineR)
        val fineMaxB = separableMaxFilter(gridB, gw, gh, fineR)

        val broadMaxR = separableMaxFilter(gridR, gw, gh, broadR)
        val broadMaxG = separableMaxFilter(gridG, gw, gh, broadR)
        val broadMaxB = separableMaxFilter(gridB, gw, gh, broadR)

        val fallbackFloor = (wb.paperLuma * 0.88f).coerceIn(120f, 232f)
        val minShadowIllum = (wb.paperLuma * 0.36f).coerceIn(62f, 118f)

        val combR = FloatArray(gridSize)
        val combG = FloatArray(gridSize)
        val combB = FloatArray(gridSize)

        for (i in 0 until gridSize) {
            val fineLum = 0.299f * fineMaxR[i] + 0.587f * fineMaxG[i] + 0.114f * fineMaxB[i]
            val broadLum = 0.299f * broadMaxR[i] + 0.587f * broadMaxG[i] + 0.114f * broadMaxB[i]

            if (hasNeutral[i] && fineLum >= minShadowIllum) {
                combR[i] = max(fineMaxR[i], broadMaxR[i] * 0.82f).coerceAtLeast(minShadowIllum)
                combG[i] = max(fineMaxG[i], broadMaxG[i] * 0.82f).coerceAtLeast(minShadowIllum)
                combB[i] = max(fineMaxB[i], broadMaxB[i] * 0.82f).coerceAtLeast(minShadowIllum)
            } else if (broadLum >= minShadowIllum) {
                combR[i] = max(broadMaxR[i], fallbackFloor * 0.82f).coerceAtLeast(minShadowIllum)
                combG[i] = max(broadMaxG[i], fallbackFloor * 0.82f).coerceAtLeast(minShadowIllum)
                combB[i] = max(broadMaxB[i], fallbackFloor * 0.82f).coerceAtLeast(minShadowIllum)
            } else {
                combR[i] = fallbackFloor
                combG[i] = fallbackFloor
                combB[i] = fallbackFloor
            }
        }

        val blurR = max(2, fineR / 2)
        val smoothR = separableBoxBlur(separableBoxBlur(combR, gw, gh, blurR), gw, gh, blurR)
        val smoothG = separableBoxBlur(separableBoxBlur(combG, gw, gh, blurR), gw, gh, blurR)
        val smoothB = separableBoxBlur(separableBoxBlur(combB, gw, gh, blurR), gw, gh, blurR)

        // 4. Flat-field every pixel against the smooth local neutral paper surface
        val norm = IntArray(w * h)
        val normLuma = IntArray(w * h)
        val normHist = IntArray(256)
        val xRatio = (gw - 1).toFloat() / max(1, w - 1).toFloat()
        val yRatio = (gh - 1).toFloat() / max(1, h - 1).toFloat()

        for (y in 0 until h) {
            val fy = y * yRatio
            val iy0 = fy.toInt().coerceIn(0, gh - 1)
            val iy1 = min(gh - 1, iy0 + 1)
            val ty = fy - iy0
            val gRow0 = iy0 * gw
            val gRow1 = iy1 * gw
            val row = y * w

            for (x in 0 until w) {
                val fx = x * xRatio
                val ix0 = fx.toInt().coerceIn(0, gw - 1)
                val ix1 = min(gw - 1, ix0 + 1)
                val tx = fx - ix0

                val illR = bilerp(smoothR, gRow0, gRow1, ix0, ix1, tx, ty).coerceAtLeast(minShadowIllum)
                val illG = bilerp(smoothG, gRow0, gRow1, ix0, ix1, tx, ty).coerceAtLeast(minShadowIllum)
                val illB = bilerp(smoothB, gRow0, gRow1, ix0, ix1, tx, ty).coerceAtLeast(minShadowIllum)

                val c = src[row + x]
                val origR = ((c shr 16) and 0xFF).toFloat()
                val origG = ((c shr 8) and 0xFF).toFloat()
                val origB = (c and 0xFF).toFloat()

                val wbR = origR * wb.gainR
                val wbG = origG * wb.gainG
                val wbB = origB * wb.gainB

                val gainR = (255f / illR).coerceIn(0.95f, 3.10f)
                val gainG = (255f / illG).coerceIn(0.95f, 3.10f)
                val gainB = (255f / illB).coerceIn(0.95f, 3.10f)

                val flatR = (wbR * gainR).coerceIn(0f, 255f)
                val flatG = (wbG * gainG).coerceIn(0f, 255f)
                val flatB = (wbB * gainB).coerceIn(0f, 255f)

                val outR = if (params.baseBlend >= 0.999f) {
                    flatR.roundToInt().coerceIn(0, 255)
                } else {
                    (origR + (flatR - origR) * params.baseBlend).roundToInt().coerceIn(0, 255)
                }
                val outG = if (params.baseBlend >= 0.999f) {
                    flatG.roundToInt().coerceIn(0, 255)
                } else {
                    (origG + (flatG - origG) * params.baseBlend).roundToInt().coerceIn(0, 255)
                }
                val outB = if (params.baseBlend >= 0.999f) {
                    flatB.roundToInt().coerceIn(0, 255)
                } else {
                    (origB + (flatB - origB) * params.baseBlend).roundToInt().coerceIn(0, 255)
                }

                val lum = ((299 * outR + 587 * outG + 114 * outB) / 1000).coerceIn(0, 255)
                norm[row + x] = (outR shl 16) or (outG shl 8) or outB
                normLuma[row + x] = lum
                if ((x and 1) == 0 && (y and 1) == 0) {
                    normHist[lum]++
                }
            }
        }

        // 5. Global baseline tone parameters
        var histTotal = 0
        for (v in normHist) histTotal += v
        val p02 = histogramQuantile(normHist, histTotal, 0.02f)
        val p70 = histogramQuantile(normHist, histTotal, 0.70f)

        val globalWhiteCut = min(params.whiteShoulder, (p70 - params.whiteMarginFromPeak))
            .coerceIn(196f, 232f)
        val globalBlackPin = (p02 * params.blackPinScale + params.blackPinBias)
            .coerceIn(12f, 82f)

        // 6. Dual-Mode Region Analysis:
        //    (A) Normal Paper Regions: local veiling-glare ink-floor & white-cut maps
        //    (B) Dark Banner / Heading / Footer Regions: dark-background polarity detection so
        //        white/gold/light-colored letters on dark backgrounds get lifted & crispened!
        val regionSurface = estimateLocalRegionSurface(
            norm = norm,
            normLuma = normLuma,
            w = w,
            h = h,
            globalBlackPin = globalBlackPin,
            globalWhiteCut = globalWhiteCut,
            recoveryStrength = params.glareRecoveryStrength
        )

        // Precompute fast 256-entry normal-polarity PDF tone curve LUT
        val curveLut = IntArray(256)
        if (params.isBwInk) {
            for (k in 0..255) {
                val t = k / 255f
                val s = ((t - 0.36f) / 0.28f).coerceIn(0f, 1f)
                val smooth = s * s * (3f - 2f * s)
                curveLut[k] = (smooth * 255f).roundToInt().coerceIn(0, 255)
            }
        } else {
            for (k in 0..255) {
                val t = k / 255f
                val tInk = t.pow(params.inkGamma)
                val smooth = tInk * tInk * (3f - 2f * tInk)
                val curved = tInk * 0.52f + smooth * 0.48f
                curveLut[k] = (14f + curved * 241f).roundToInt().coerceIn(0, 255)
            }
        }

        // Precompute fast 256-entry inverted-polarity light-text lift LUT (gamma < 1 so light
        // letters on dark letterhead headings & footers pop cleanly off the dark background!)
        val lightTextLiftLut = FloatArray(256) { k ->
            val t = k / 255f
            if (params.isBwInk) {
                val s = ((t - 0.22f) / 0.34f).coerceIn(0f, 1f)
                s * s * (3f - 2f * s)
            } else {
                val lifted = t.pow(0.62f)
                val smooth = lifted * lifted * (3f - 2f * lifted)
                (lifted * 0.65f + smooth * 0.35f).coerceIn(0f, 1f)
            }
        }

        // 7. Reconstruct uniform digital-PDF pixels across BOTH normal paper & dark banner regions
        val dst = IntArray(w * h)
        val regXRatio = (regionSurface.gw - 1).toFloat() / max(1, w - 1).toFloat()
        val regYRatio = (regionSurface.gh - 1).toFloat() / max(1, h - 1).toFloat()

        for (y in 0 until h) {
            val fy = y * regYRatio
            val iy0 = fy.toInt().coerceIn(0, regionSurface.gh - 1)
            val iy1 = min(regionSurface.gh - 1, iy0 + 1)
            val ty = fy - iy0
            val iRow0 = iy0 * regionSurface.gw
            val iRow1 = iy1 * regionSurface.gw
            val row = y * w

            for (x in 0 until w) {
                val fx = x * regXRatio
                val ix0 = fx.toInt().coerceIn(0, regionSurface.gw - 1)
                val ix1 = min(regionSurface.gw - 1, ix0 + 1)
                val tx = fx - ix0

                val idx = row + x
                val rgb = norm[idx]
                val r0 = (rgb shr 16) and 0xFF
                val g0 = (rgb shr 8) and 0xFF
                val b0 = rgb and 0xFF
                val lum0 = normLuma[idx]

                val darkWeight = bilerp(regionSurface.darkBannerWeight, iRow0, iRow1, ix0, ix1, tx, ty)

                // --- Path A: Normal White-Paper PDF Reconstruction ---
                val localBlack = bilerp(regionSurface.blackFloor, iRow0, iRow1, ix0, ix1, tx, ty)
                val localWhite = bilerp(regionSurface.whiteCut, iRow0, iRow1, ix0, ix1, tx, ty)
                val span = (localWhite - localBlack).coerceAtLeast(22f)

                val neutralMapped = when {
                    lum0 >= localWhite -> 255
                    lum0 <= localBlack -> {
                        if (params.isBwInk) 0
                        else ((lum0.toFloat() / localBlack.coerceAtLeast(1f)) * 14f).roundToInt().coerceIn(0, 14)
                    }
                    else -> {
                        val k = (((lum0 - localBlack) / span) * 255f).roundToInt().coerceIn(0, 255)
                        curveLut[k]
                    }
                }

                var normOutR: Float
                var normOutG: Float
                var normOutB: Float
                if (params.isGray) {
                    val nf = neutralMapped.toFloat()
                    normOutR = nf; normOutG = nf; normOutB = nf
                } else {
                    val maxC = max(r0, max(g0, b0))
                    val minC = min(r0, min(g0, b0))
                    val chroma = maxC - minC
                    val satRatio = if (maxC > 0) chroma.toFloat() / maxC.toFloat() else 0f
                    val chromaWeight = ((chroma - 16f) / 18f).coerceIn(0f, 1f)
                    val satWeight = ((satRatio - 0.08f) / 0.11f).coerceIn(0f, 1f)
                    val colorWeight = chromaWeight * satWeight

                    if (colorWeight <= 0.001f) {
                        val nf = neutralMapped.toFloat()
                        normOutR = nf; normOutG = nf; normOutB = nf
                    } else {
                        val targetLum = if (lum0 > 214) {
                            (lum0 * 0.72f + neutralMapped * 0.28f).coerceAtMost(246f)
                        } else {
                            lum0 * 0.24f + neutralMapped * 0.76f
                        }
                        val lumScale = if (lum0 > 4) (targetLum / lum0.toFloat()).coerceIn(0.42f, 1.45f) else 1f
                        var cR = (r0 * lumScale).coerceIn(0f, 255f)
                        var cG = (g0 * lumScale).coerceIn(0f, 255f)
                        var cB = (b0 * lumScale).coerceIn(0f, 255f)
                        if (params.chromaBoost != 1.0f) {
                            val cLum = 0.299f * cR + 0.587f * cG + 0.114f * cB
                            cR = (cLum + (cR - cLum) * params.chromaBoost).coerceIn(0f, 255f)
                            cG = (cLum + (cG - cLum) * params.chromaBoost).coerceIn(0f, 255f)
                            cB = (cLum + (cB - cLum) * params.chromaBoost).coerceIn(0f, 255f)
                        }
                        val nf = neutralMapped.toFloat()
                        normOutR = nf + (cR - nf) * colorWeight
                        normOutG = nf + (cG - nf) * colorWeight
                        normOutB = nf + (cB - nf) * colorWeight
                    }
                }

                if (darkWeight <= 0.01f) {
                    dst[idx] = (0xFF shl 24) or
                        (normOutR.roundToInt().coerceIn(0, 255) shl 16) or
                        (normOutG.roundToInt().coerceIn(0, 255) shl 8) or
                        normOutB.roundToInt().coerceIn(0, 255)
                    continue
                }

                // --- Path B: Dark Letterhead Heading / Footer Reconstruction (Light Text on Dark Bg) ---
                val bgLum = bilerp(regionSurface.darkBgLum, iRow0, iRow1, ix0, ix1, tx, ty)
                val textPeak = bilerp(regionSurface.darkTextLum, iRow0, iRow1, ix0, ix1, tx, ty)
                val bgFloor = bgLum + 8f
                val liftSpan = (textPeak - bgFloor).coerceAtLeast(24f)

                val darkOutR: Float
                val darkOutG: Float
                val darkOutB: Float

                if (lum0 <= bgFloor) {
                    // Rich, clean dark banner background (keep original dark hue; gently deepen murky haze)
                    if (params.isBwInk) {
                        darkOutR = 24f; darkOutG = 24f; darkOutB = 24f
                    } else if (params.isGray) {
                        val gVal = (lum0 * 0.86f).coerceIn(14f, 118f)
                        darkOutR = gVal; darkOutG = gVal; darkOutB = gVal
                    } else {
                        val bgDeepen = if (bgLum > 85f) 0.86f else 0.94f
                        var bR = (r0 * bgDeepen).coerceIn(0f, 255f)
                        var bG = (g0 * bgDeepen).coerceIn(0f, 255f)
                        var bB = (b0 * bgDeepen).coerceIn(0f, 255f)
                        val bLum = 0.299f * bR + 0.587f * bG + 0.114f * bB
                        val boost = params.chromaBoost.coerceAtMost(1.22f)
                        bR = (bLum + (bR - bLum) * boost).coerceIn(0f, 255f)
                        bG = (bLum + (bG - bLum) * boost).coerceIn(0f, 255f)
                        bB = (bLum + (bB - bLum) * boost).coerceIn(0f, 255f)
                        darkOutR = bR; darkOutG = bG; darkOutB = bB
                    }
                } else {
                    // Light-colored or white text on dark heading/footer: lift brightly so every glyph pops!
                    val k = (((lum0 - bgFloor) / liftSpan) * 255f).roundToInt().coerceIn(0, 255)
                    val lift = lightTextLiftLut[k]
                    val targetDarkBg = if (params.isBwInk) 24f else (bgLum * 0.90f).coerceIn(18f, 115f)
                    val targetBright = if (params.isBwInk) 255f else 252f
                    val targetLum = targetDarkBg + lift * (targetBright - targetDarkBg)

                    if (params.isGray) {
                        darkOutR = targetLum; darkOutG = targetLum; darkOutB = targetLum
                    } else {
                        val maxC = max(r0, max(g0, b0))
                        val minC = min(r0, min(g0, b0))
                        val chroma = maxC - minC
                        val satRatio = if (maxC > 0) chroma.toFloat() / maxC.toFloat() else 0f
                        // White/silver text on dark banner snaps to crisp neutral white; colored light text
                        // (gold, cyan, yellow, light blue) preserves its exact hue at bright legible luminance!
                        val letterColorWeight = ((chroma - 20f) / 22f).coerceIn(0f, 1f) *
                            ((satRatio - 0.12f) / 0.14f).coerceIn(0f, 1f)

                        if (letterColorWeight <= 0.01f) {
                            darkOutR = targetLum; darkOutG = targetLum; darkOutB = targetLum
                        } else {
                            // Colored light letters (gold, cyan, yellow, peach) on a dark banner:
                            // lift cleanly to bright vivid luminance (~226) without clipping their hue to white!
                            val colorTargetLum = (targetDarkBg + lift * (226f - targetDarkBg)).coerceAtMost(232f)
                            val scaleFactor = if (lum0 > 6) (colorTargetLum / lum0.toFloat()).coerceIn(1.0f, 2.20f) else 1f
                            var lR = (r0 * scaleFactor).coerceIn(0f, 255f)
                            var lG = (g0 * scaleFactor).coerceIn(0f, 255f)
                            var lB = (b0 * scaleFactor).coerceIn(0f, 255f)
                            val curLum = 0.299f * lR + 0.587f * lG + 0.114f * lB
                            if (curLum < colorTargetLum - 6f) {
                                val blendWhite = ((colorTargetLum - curLum) / (255f - curLum).coerceAtLeast(1f))
                                    .coerceIn(0f, 0.28f)
                                lR += (255f - lR) * blendWhite
                                lG += (255f - lG) * blendWhite
                                lB += (255f - lB) * blendWhite
                            }
                            darkOutR = targetLum + (lR - targetLum) * letterColorWeight
                            darkOutG = targetLum + (lG - targetLum) * letterColorWeight
                            darkOutB = targetLum + (lB - targetLum) * letterColorWeight
                        }
                    }
                }

                val outR = (normOutR + (darkOutR - normOutR) * darkWeight).roundToInt().coerceIn(0, 255)
                val outG = (normOutG + (darkOutG - normOutG) * darkWeight).roundToInt().coerceIn(0, 255)
                val outB = (normOutB + (darkOutB - normOutB) * darkWeight).roundToInt().coerceIn(0, 255)
                dst[idx] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }
        return dst
    }

    private data class LocalRegionSurface(
        val gw: Int,
        val gh: Int,
        val blackFloor: FloatArray,
        val whiteCut: FloatArray,
        val darkBannerWeight: FloatArray,
        val darkBgLum: FloatArray,
        val darkTextLum: FloatArray
    )

    /**
     * Analyzes each region of the flat-fielded page (~44 cells on longest edge) to compute:
     * 1. Normal-paper glare ink-floor K(x, y) & white-cut W(x, y) so bright-glare text matches
     *    normal jet-black text uniformly.
     * 2. Dark-banner polarity masks (darkBannerWeight, darkBgLum, darkTextLum) via local median
     *    luminance so dark letterhead headings, footers, and dark table headers lift light/white
     *    letters crisply off the dark background instead of darkening them.
     */
    private fun estimateLocalRegionSurface(
        norm: IntArray,
        normLuma: IntArray,
        w: Int,
        h: Int,
        globalBlackPin: Float,
        globalWhiteCut: Float,
        recoveryStrength: Float
    ): LocalRegionSurface {
        val gridMax = 44
        val longest = max(w, h)
        val scale = if (longest > gridMax) gridMax.toFloat() / longest.toFloat() else 1f
        val gw = (w * scale).roundToInt().coerceIn(8, gridMax)
        val gh = (h * scale).roundToInt().coerceIn(8, gridMax)
        val gSize = gw * gh

        val cellBlack = FloatArray(gSize) { globalBlackPin }
        val cellWhite = FloatArray(gSize) { globalWhiteCut }
        val hasNormalText = BooleanArray(gSize)

        val darkWeight = FloatArray(gSize)
        val darkBgLum = FloatArray(gSize) { 55f }
        val darkTextLum = FloatArray(gSize) { 185f }
        val isDarkCell = BooleanArray(gSize)

        val step = if (longest > 750) 2 else 1
        val cellHist = IntArray(256)

        for (gy in 0 until gh) {
            val sy0 = (gy * h) / gh
            val sy1 = ((gy + 1) * h) / gh
            val gRow = gy * gw
            for (gx in 0 until gw) {
                val sx0 = (gx * w) / gw
                val sx1 = ((gx + 1) * w) / gw
                val gi = gRow + gx

                cellHist.fill(0)
                var totalPix = 0
                var maxNeutral = 0
                var min1 = 255
                var min2 = 255
                var min3 = 255
                var neutralCount = 0

                var y = sy0
                while (y < sy1) {
                    val row = y * w
                    var x = sx0
                    while (x < sx1) {
                        val idx = row + x
                        val lum = normLuma[idx]
                        cellHist[lum]++
                        totalPix++

                        val rgb = norm[idx]
                        val r = (rgb shr 16) and 0xFF
                        val g = (rgb shr 8) and 0xFF
                        val b = rgb and 0xFF
                        val chroma = max(r, max(g, b)) - min(r, min(g, b))
                        if (chroma < 32) {
                            neutralCount++
                            if (lum > maxNeutral) maxNeutral = lum
                            if (lum < min1) {
                                min3 = min2; min2 = min1; min1 = lum
                            } else if (lum < min2) {
                                min3 = min2; min2 = lum
                            } else if (lum < min3) {
                                min3 = lum
                            }
                        }
                        x += step
                    }
                    y += step
                }

                if (totalPix < 4) continue

                val medianLum = histogramQuantile(cellHist, totalPix, 0.50f).toFloat()
                if (medianLum < 154f) {
                    // Dark letterhead heading / footer / dark table header cell!
                    val bgDark = histogramQuantile(cellHist, totalPix, 0.35f).toFloat()
                    val brightPeak = histogramQuantile(cellHist, totalPix, 0.96f).toFloat()
                    darkWeight[gi] = ((156f - medianLum) / 26f).coerceIn(0f, 1f)
                    darkBgLum[gi] = bgDark.coerceIn(12f, 138f)
                    // Track actual light-letter peak if letters exist in this cell; otherwise default cleanly
                    darkTextLum[gi] = if (brightPeak - bgDark >= 18f) {
                        brightPeak.coerceIn(bgDark + 24f, 245f)
                    } else {
                        (bgDark + 85f).coerceAtMost(235f)
                    }
                    isDarkCell[gi] = true
                    continue
                }

                // Normal white-paper cell: check for bright-glare washed-out neutral text
                if (neutralCount < 6 || maxNeutral < 180) continue
                val strokeDark = if (min3 < 255) (min2 + min3) * 0.5f else min2.toFloat()
                val contrastDrop = maxNeutral - strokeDark
                if (contrastDrop < 26f) continue

                val darkEdgeLimit = (maxNeutral - 16).coerceAtMost(236)
                var sharpEdges = 0
                y = sy0
                while (y < sy1 && sharpEdges < 6) {
                    val row = y * w
                    val yNext = min(h - 1, y + step) * w
                    var x = sx0
                    while (x < sx1 && sharpEdges < 6) {
                        val idx = row + x
                        val lum = normLuma[idx]
                        if (lum <= darkEdgeLimit) {
                            val xNext = min(w - 1, x + step)
                            val dx = abs(lum - normLuma[row + xNext])
                            val dy = abs(lum - normLuma[yNext + x])
                            if (dx >= 12 || dy >= 12) {
                                sharpEdges++
                            }
                        }
                        x += step
                    }
                    y += step
                }

                if (sharpEdges >= 2) {
                    hasNormalText[gi] = true
                    val detectedBlack = (strokeDark + 6f).coerceIn(globalBlackPin, min(maxNeutral - 18f, 222f))
                    val targetBlack = globalBlackPin + (detectedBlack - globalBlackPin) * recoveryStrength
                    cellBlack[gi] = targetBlack

                    val targetWhite = if (targetBlack > globalBlackPin + 14f) {
                        val localSpan = (maxNeutral - targetBlack).coerceAtLeast(18f)
                        val glareWhite = (maxNeutral - max(7f, localSpan * 0.22f)).coerceIn(globalWhiteCut, 247f)
                        globalWhiteCut + (glareWhite - globalWhiteCut) * recoveryStrength
                    } else {
                        globalWhiteCut
                    }
                    cellWhite[gi] = targetWhite
                }
            }
        }

        // Propagate normal-paper glare parameters across adjacent whitespace cells (skipping dark banners)
        var known = hasNormalText.copyOf()
        var curBlack = cellBlack.copyOf()
        var curWhite = cellWhite.copyOf()

        for (ring in 0 until 4) {
            val retain = if (ring < 2) 1.0f else 0.90f
            val nextKnown = known.copyOf()
            val nextBlack = curBlack.copyOf()
            val nextWhite = curWhite.copyOf()
            for (gy in 0 until gh) {
                for (gx in 0 until gw) {
                    val gi = gy * gw + gx
                    if (known[gi] || isDarkCell[gi]) continue
                    var sumB = 0f
                    var sumW = 0f
                    var cnt = 0
                    for (oy in -1..1) {
                        val ny = gy + oy
                        if (ny !in 0 until gh) continue
                        val nRow = ny * gw
                        for (ox in -1..1) {
                            val nx = gx + ox
                            if (nx !in 0 until gw) continue
                            val ni = nRow + nx
                            if (known[ni]) {
                                sumB += curBlack[ni]
                                sumW += curWhite[ni]
                                cnt++
                            }
                        }
                    }
                    if (cnt > 0) {
                        val avgB = sumB / cnt
                        val avgW = sumW / cnt
                        nextBlack[gi] = globalBlackPin + (avgB - globalBlackPin) * retain
                        nextWhite[gi] = globalWhiteCut + (avgW - globalWhiteCut) * retain
                        nextKnown[gi] = true
                    }
                }
            }
            known = nextKnown
            curBlack = nextBlack
            curWhite = nextWhite
        }

        // Smooth dark-banner bg/text estimates strictly WITHIN dark banner cells (so headers stay uniform
        // and never bleed into adjacent white paper!)
        val smoothDarkBg = darkBgLum.copyOf()
        val smoothDarkText = darkTextLum.copyOf()
        for (gy in 0 until gh) {
            for (gx in 0 until gw) {
                val gi = gy * gw + gx
                if (!isDarkCell[gi]) continue
                var sumBg = 0f
                var sumTxt = 0f
                var cnt = 0
                for (oy in -1..1) {
                    val ny = gy + oy
                    if (ny !in 0 until gh) continue
                    val nRow = ny * gw
                    for (ox in -1..1) {
                        val nx = gx + ox
                        if (nx !in 0 until gw) continue
                        val ni = nRow + nx
                        if (isDarkCell[ni]) {
                            sumBg += darkBgLum[ni]
                            sumTxt += darkTextLum[ni]
                            cnt++
                        }
                    }
                }
                if (cnt > 0) {
                    smoothDarkBg[gi] = sumBg / cnt
                    // Keep the tighter local text peak if this cell actually contains bright letters
                    smoothDarkText[gi] = min(darkTextLum[gi], sumTxt / cnt)
                        .coerceAtLeast(smoothDarkBg[gi] + 24f)
                }
            }
        }

        val smoothBlack = separableBoxBlur(curBlack, gw, gh, 1)
        val smoothWhite = separableBoxBlur(curWhite, gw, gh, 1)
        return LocalRegionSurface(
            gw = gw,
            gh = gh,
            blackFloor = smoothBlack,
            whiteCut = smoothWhite,
            darkBannerWeight = darkWeight,
            darkBgLum = smoothDarkBg,
            darkTextLum = smoothDarkText
        )
    }

    private data class WhiteBalanceResult(
        val gainR: Float,
        val gainG: Float,
        val gainB: Float,
        val paperLuma: Float
    )

    private fun estimateGlobalWhiteBalance(src: IntArray): WhiteBalanceResult {
        val lumaHist = IntArray(256)
        var total = 0
        var i = 0
        while (i < src.size) {
            val c = src[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            lumaHist[((299 * r + 587 * g + 114 * b) / 1000).coerceIn(0, 255)]++
            total++
            i += 3
        }
        val p82 = histogramQuantile(lumaHist, total, 0.82f)

        var sumR = 0L; var sumG = 0L; var sumB = 0L; var count = 0
        var allR = 0L; var allG = 0L; var allB = 0L; var allCount = 0
        i = 0
        while (i < src.size) {
            val c = src[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (299 * r + 587 * g + 114 * b) / 1000
            if (lum >= p82 - 10) {
                allR += r; allG += g; allB += b; allCount++
                val chroma = max(r, max(g, b)) - min(r, min(g, b))
                if (chroma <= 68) {
                    sumR += r; sumG += g; sumB += b; count++
                }
            }
            i += 3
        }

        val useR: Float; val useG: Float; val useB: Float
        if (count >= 16) {
            useR = (sumR.toFloat() / count).coerceAtLeast(70f)
            useG = (sumG.toFloat() / count).coerceAtLeast(70f)
            useB = (sumB.toFloat() / count).coerceAtLeast(70f)
        } else if (allCount >= 16) {
            useR = (allR.toFloat() / allCount).coerceAtLeast(70f)
            useG = (allG.toFloat() / allCount).coerceAtLeast(70f)
            useB = (allB.toFloat() / allCount).coerceAtLeast(70f)
        } else {
            return WhiteBalanceResult(1f, 1f, 1f, 220f)
        }

        val ref = (0.299f * useR + 0.587f * useG + 0.114f * useB).coerceAtLeast(75f)
        val gainR = (ref / useR).coerceIn(0.80f, 1.32f)
        val gainG = (ref / useG).coerceIn(0.80f, 1.32f)
        val gainB = (ref / useB).coerceIn(0.80f, 1.46f)
        return WhiteBalanceResult(gainR, gainG, gainB, ref)
    }

    /**
     * Polarity-aware, halo-suppressed, noise-gated 5x5 luminance Document Crispness filter.
     *
     * - On light paper backgrounds (blurLum >= 135): emphasizes dark text strokes (detail < 0)
     *   while suppressing bright ringing halos.
     * - On dark letterhead headings & footers (blurLum < 125): flips polarity to emphasize
     *   light/white text strokes (detail > 0) while suppressing dark background bleed-in!
     */
    fun applyUnsharpMask(bitmap: Bitmap, sharpness: Float): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 5 || h < 5 || sharpness <= 0.04f) return bitmap

        val src = IntArray(w * h)
        bitmap.getPixels(src, 0, w, 0, 0, w, h)
        val dst = sharpenDocumentPixels(src, w, h, sharpness)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    internal fun sharpenDocumentPixels(
        src: IntArray,
        w: Int,
        h: Int,
        sharpness: Float
    ): IntArray {
        val amount = sharpness.coerceIn(0f, 1f) * 1.55f
        if (w < 5 || h < 5 || amount < 0.05f || src.size < w * h) return src.copyOf()

        val n = w * h
        val luma = IntArray(n)
        for (i in 0 until n) {
            val c = src[i]
            luma[i] = (299 * ((c shr 16) and 0xFF) + 587 * ((c shr 8) and 0xFF) + 114 * (c and 0xFF)) / 1000
        }

        // Fast separable 5-tap Gaussian [1, 4, 6, 4, 1] / 16 on luminance
        val tmp = IntArray(n)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val x0 = max(0, x - 2)
                val x1 = max(0, x - 1)
                val x3 = min(w - 1, x + 1)
                val x4 = min(w - 1, x + 2)
                tmp[row + x] = (
                    luma[row + x0] +
                        (luma[row + x1] shl 2) +
                        luma[row + x] * 6 +
                        (luma[row + x3] shl 2) +
                        luma[row + x4] + 8
                    ) shr 4
            }
        }

        val dst = IntArray(n)
        val noiseGate = 5
        for (y in 0 until h) {
            val y0 = max(0, y - 2) * w
            val y1 = max(0, y - 1) * w
            val row = y * w
            val y3 = min(h - 1, y + 1) * w
            val y4 = min(h - 1, y + 2) * w

            for (x in 0 until w) {
                val idx = row + x
                val c = src[idx]
                val blurLum = (
                    tmp[y0 + x] +
                        (tmp[y1 + x] shl 2) +
                        tmp[idx] * 6 +
                        (tmp[y3 + x] shl 2) +
                        tmp[y4 + x] + 8
                    ) shr 4

                val detail = luma[idx] - blurLum
                if (abs(detail) <= noiseGate) {
                    dst[idx] = c
                    continue
                }

                // Polarity-aware halo suppression:
                // Light paper -> boost dark ink strokes (detail < 0)
                // Dark banner -> boost light/white text strokes (detail > 0)
                val isDarkLocalBg = blurLum < 128
                val gain = if (isDarkLocalBg) {
                    if (detail > 0) amount * 1.50f else amount * 0.72f
                } else {
                    if (detail < 0) amount * 1.45f else amount * 0.72f
                }
                var delta = (detail * gain).roundToInt().coerceIn(-75, 75)
                val r0 = (c shr 16) and 0xFF
                val g0 = (c shr 8) and 0xFF
                val b0 = c and 0xFF

                // Prevent positive sharpening boost from clipping bright colored text (e.g. gold/cyan on navy) to white
                if (delta > 0) {
                    val mx = max(r0, max(g0, b0))
                    val mn = min(r0, min(g0, b0))
                    if (mx - mn > 24 && mx + delta > 255) {
                        delta = (255 - mx).coerceAtLeast(0)
                    }
                }

                val r = (r0 + delta).coerceIn(0, 255)
                val g = (g0 + delta).coerceIn(0, 255)
                val b = (b0 + delta).coerceIn(0, 255)
                dst[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return dst
    }

    private data class EnhanceParams(
        val baseBlend: Float,
        val whiteShoulder: Float,
        val whiteMarginFromPeak: Float,
        val inkGamma: Float,
        val blackPinScale: Float,
        val blackPinBias: Float,
        val chromaBoost: Float,
        val glareRecoveryStrength: Float,
        val isBwInk: Boolean,
        val isGray: Boolean
    )

    private fun bilerp(
        grid: FloatArray,
        row0: Int,
        row1: Int,
        x0: Int,
        x1: Int,
        tx: Float,
        ty: Float
    ): Float {
        val top = grid[row0 + x0] + (grid[row0 + x1] - grid[row0 + x0]) * tx
        val bot = grid[row1 + x0] + (grid[row1 + x1] - grid[row1 + x0]) * tx
        return top + (bot - top) * ty
    }

    private fun histogramQuantile(hist: IntArray, total: Int, fraction: Float): Int {
        if (total <= 0) return (fraction * 255f).roundToInt()
        val target = (total * fraction).toInt()
        var acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= target) return v
        }
        return 255
    }

    private fun separableMaxFilter(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var mx = 0f
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                for (k in x0..x1) {
                    val v = src[row + k]
                    if (v > mx) mx = v
                }
                tmp[row + x] = mx
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var mx = 0f
                val y0 = max(0, y - radius)
                val y1 = min(h - 1, y + radius)
                for (k in y0..y1) {
                    val v = tmp[k * w + x]
                    if (v > mx) mx = v
                }
                out[y * w + x] = mx
            }
        }
        return out
    }

    private fun separableBoxBlur(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var sum = 0f
                val x0 = max(0, x - radius)
                val x1 = min(w - 1, x + radius)
                for (k in x0..x1) sum += src[row + k]
                tmp[row + x] = sum / (x1 - x0 + 1).toFloat()
            }
        }
        for (x in 0 until w) {
            for (y in 0 until h) {
                var sum = 0f
                val y0 = max(0, y - radius)
                val y1 = min(h - 1, y + radius)
                for (k in y0..y1) sum += tmp[k * w + x]
                out[y * w + x] = sum / (y1 - y0 + 1).toFloat()
            }
        }
        return out
    }
}
