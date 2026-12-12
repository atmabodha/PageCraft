package com.example.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.data.model.DocumentFolders
import com.example.data.model.FilterPreset
import com.example.data.model.PageAnnotations
import com.example.data.model.PageCropQuad
import com.example.data.model.PageFilterConfig
import com.example.data.model.PdfPageSize
import com.example.data.model.PdfQuality

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val pageSize: String = PdfPageSize.A4.name,
    val quality: String = PdfQuality.BALANCED.name,
    val lastPdfPath: String? = null,
    val folderTag: String = DocumentFolders.GENERAL,
    val watermarkText: String = "",
    val showPageNumbers: Boolean = false
)

@Entity(
    tableName = "scan_pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["documentId"])]
)
data class ScanPageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val documentId: Long,
    val orderIndex: Int,
    val imagePath: String,
    val rotationDegrees: Int = 0,
    val filterPreset: String = FilterPreset.ORIGINAL.name,
    val brightness: Float = 0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val sharpness: Float = 0.0f,
    val isAutoAdjusted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val cropTopLeftX: Float = 0f,
    val cropTopLeftY: Float = 0f,
    val cropTopRightX: Float = 1f,
    val cropTopRightY: Float = 0f,
    val cropBottomRightX: Float = 1f,
    val cropBottomRightY: Float = 1f,
    val cropBottomLeftX: Float = 0f,
    val cropBottomLeftY: Float = 1f,
    val annotationsJson: String = ""
) {
    fun toCropQuad(): PageCropQuad = PageCropQuad(
        topLeftX = cropTopLeftX,
        topLeftY = cropTopLeftY,
        topRightX = cropTopRightX,
        topRightY = cropTopRightY,
        bottomRightX = cropBottomRightX,
        bottomRightY = cropBottomRightY,
        bottomLeftX = cropBottomLeftX,
        bottomLeftY = cropBottomLeftY
    )

    fun toAnnotations(): PageAnnotations = PageAnnotations.fromJsonString(annotationsJson)

    fun toFilterConfig(): PageFilterConfig = PageFilterConfig(
        preset = FilterPreset.fromName(filterPreset),
        brightness = brightness,
        contrast = contrast,
        saturation = saturation,
        sharpness = sharpness,
        rotationDegrees = rotationDegrees,
        isAutoAdjusted = isAutoAdjusted,
        cropQuad = toCropQuad(),
        annotations = toAnnotations()
    )

    fun withFilterConfig(config: PageFilterConfig): ScanPageEntity = copy(
        filterPreset = config.preset.name,
        brightness = config.brightness,
        contrast = config.contrast,
        saturation = config.saturation,
        sharpness = config.sharpness,
        rotationDegrees = ((config.rotationDegrees % 360) + 360) % 360,
        isAutoAdjusted = config.isAutoAdjusted,
        cropTopLeftX = config.cropQuad.topLeftX,
        cropTopLeftY = config.cropQuad.topLeftY,
        cropTopRightX = config.cropQuad.topRightX,
        cropTopRightY = config.cropQuad.topRightY,
        cropBottomRightX = config.cropQuad.bottomRightX,
        cropBottomRightY = config.cropQuad.bottomRightY,
        cropBottomLeftX = config.cropQuad.bottomLeftX,
        cropBottomLeftY = config.cropQuad.bottomLeftY,
        annotationsJson = config.annotations.toJsonString()
    )

    fun withCropQuad(quad: PageCropQuad): ScanPageEntity = copy(
        cropTopLeftX = quad.topLeftX,
        cropTopLeftY = quad.topLeftY,
        cropTopRightX = quad.topRightX,
        cropTopRightY = quad.topRightY,
        cropBottomRightX = quad.bottomRightX,
        cropBottomRightY = quad.bottomRightY,
        cropBottomLeftX = quad.bottomLeftX,
        cropBottomLeftY = quad.bottomLeftY
    )
}

@Entity(tableName = "saved_signatures")
data class SavedSignatureEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val imagePath: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class DocumentWithPages(
    @Embedded val document: DocumentEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "documentId"
    )
    val pages: List<ScanPageEntity>
) {
    val sortedPages: List<ScanPageEntity>
        get() = pages.sortedWith(compareBy<ScanPageEntity> { it.orderIndex }.thenBy { it.id })
}
