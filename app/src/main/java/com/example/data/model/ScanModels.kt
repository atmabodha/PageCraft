package com.example.data.model

import kotlin.math.abs
import kotlin.math.roundToInt

enum class FilterPreset(
    val label: String,
    val shortBadge: String,
    val defaultBrightness: Float,
    val defaultContrast: Float,
    val defaultSaturation: Float,
    val defaultSharpness: Float
) {
    ORIGINAL(
        label = "Original",
        shortBadge = "ORIG",
        defaultBrightness = 0f,
        defaultContrast = 1.0f,
        defaultSaturation = 1.0f,
        defaultSharpness = 0.0f
    ),
    AUTO_ENHANCE(
        label = "Auto Pro",
        shortBadge = "AUTO",
        defaultBrightness = 14f,
        defaultContrast = 1.38f,
        defaultSaturation = 0.90f,
        defaultSharpness = 0.55f
    ),
    MAGIC_COLOR(
        label = "Magic Color",
        shortBadge = "MAGIC",
        defaultBrightness = 16f,
        defaultContrast = 1.32f,
        defaultSaturation = 1.25f,
        defaultSharpness = 0.45f
    ),
    GRAYSCALE(
        label = "Grayscale",
        shortBadge = "GRAY",
        defaultBrightness = 8f,
        defaultContrast = 1.25f,
        defaultSaturation = 0.0f,
        defaultSharpness = 0.35f
    ),
    BLACK_WHITE(
        label = "B&W Ink",
        shortBadge = "B&W",
        defaultBrightness = 22f,
        defaultContrast = 1.95f,
        defaultSaturation = 0.0f,
        defaultSharpness = 0.65f
    ),
    WARM_PAPER(
        label = "Warm Paper",
        shortBadge = "WARM",
        defaultBrightness = 6f,
        defaultContrast = 1.15f,
        defaultSaturation = 0.80f,
        defaultSharpness = 0.20f
    );

    companion object {
        fun fromName(name: String): FilterPreset =
            entries.firstOrNull { it.name == name } ?: ORIGINAL
    }
}

enum class PdfPageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4(label = "A4", widthPt = 595, heightPt = 842),
    LETTER(label = "US Letter", widthPt = 612, heightPt = 792),
    FIT(label = "Fit Image", widthPt = 0, heightPt = 0);

    companion object {
        fun fromName(name: String): PdfPageSize =
            entries.firstOrNull { it.name == name } ?: A4
    }
}

enum class PdfQuality(val label: String, val maxDimensionPx: Int, val jpegQuality: Int) {
    BALANCED(label = "Balanced", maxDimensionPx = 1500, jpegQuality = 82),
    HIGH(label = "High Print", maxDimensionPx = 2300, jpegQuality = 92);

    companion object {
        fun fromName(name: String): PdfQuality =
            entries.firstOrNull { it.name == name } ?: BALANCED
    }
}

/**
 * Normalized 4-corner document crop quadrilateral (0f..1f in rotated image coordinates).
 * Supports both axis-aligned cropping and 4-corner perspective straightening (dewarp).
 */
data class PageCropQuad(
    val topLeftX: Float = 0f,
    val topLeftY: Float = 0f,
    val topRightX: Float = 1f,
    val topRightY: Float = 0f,
    val bottomRightX: Float = 1f,
    val bottomRightY: Float = 1f,
    val bottomLeftX: Float = 0f,
    val bottomLeftY: Float = 1f
) {
    fun isFullFrame(epsilon: Float = 0.008f): Boolean =
        abs(topLeftX) <= epsilon &&
            abs(topLeftY) <= epsilon &&
            abs(topRightX - 1f) <= epsilon &&
            abs(topRightY) <= epsilon &&
            abs(bottomRightX - 1f) <= epsilon &&
            abs(bottomRightY - 1f) <= epsilon &&
            abs(bottomLeftX) <= epsilon &&
            abs(bottomLeftY - 1f) <= epsilon

    /**
     * Rotates the normalized quad 90 degrees clockwise to stay aligned when the page rotates.
     * Mapping (x, y) -> (1 - y, x) and cycling corner roles accordingly.
     */
    fun rotated90Clockwise(): PageCropQuad = PageCropQuad(
        topLeftX = (1f - bottomLeftY).coerceIn(0f, 1f),
        topLeftY = bottomLeftX.coerceIn(0f, 1f),
        topRightX = (1f - topLeftY).coerceIn(0f, 1f),
        topRightY = topLeftX.coerceIn(0f, 1f),
        bottomRightX = (1f - topRightY).coerceIn(0f, 1f),
        bottomRightY = topRightX.coerceIn(0f, 1f),
        bottomLeftX = (1f - bottomRightY).coerceIn(0f, 1f),
        bottomLeftY = bottomRightX.coerceIn(0f, 1f)
    )

    fun cacheKey(): String = listOf(
        topLeftX, topLeftY,
        topRightX, topRightY,
        bottomRightX, bottomRightY,
        bottomLeftX, bottomLeftY
    ).joinToString(",") { (it * 1000f).roundToInt().toString() }

    companion object {
        val FULL = PageCropQuad()
    }
}

object DocumentFolders {
    const val ALL = "All"
    const val GENERAL = "General"
    const val WORK = "Work"
    const val RECEIPTS = "Receipts"
    const val IDS = "IDs"
    const val MEDICAL = "Medical"
    const val PERSONAL = "Personal"

    val defaultFolders = listOf(GENERAL, WORK, RECEIPTS, IDS, MEDICAL, PERSONAL)
}

data class PageFilterConfig(
    val preset: FilterPreset = FilterPreset.ORIGINAL,
    val brightness: Float = 0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val sharpness: Float = 0.0f,
    val rotationDegrees: Int = 0,
    val isAutoAdjusted: Boolean = false,
    val cropQuad: PageCropQuad = PageCropQuad.FULL,
    val annotations: PageAnnotations = PageAnnotations.EMPTY
) {
    fun cacheKey(includeCrop: Boolean = true, includeAnnotations: Boolean = true): String {
        val base = "${preset.name}_${brightness.toInt()}_${(contrast * 100).toInt()}_" +
            "${(saturation * 100).toInt()}_${(sharpness * 100).toInt()}_$rotationDegrees"
        val cropPart = if (includeCrop) cropQuad.cacheKey() else "UNCROPPED"
        val annPart = if (includeAnnotations) annotations.cacheKey() else "NO_ANN"
        return "$base|$cropPart|$annPart"
    }
}
