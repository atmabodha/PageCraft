package com.example.pdf

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.data.local.ScanPageEntity
import com.example.data.model.PdfPageSize
import com.example.data.model.PdfQuality
import com.example.imaging.DocumentImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfGenerationResult(
    val file: File,
    val fileSizeBytes: Long,
    val pageCount: Int
)

object PdfExportEngine {

    /**
     * Generates a genuine multi-page PDF file applying every page's exact order,
     * rotation, filter preset, brightness, contrast, saturation, and sharpness.
     */
    suspend fun generatePdf(
        context: Context,
        documentTitle: String,
        pages: List<ScanPageEntity>,
        pageSize: PdfPageSize,
        quality: PdfQuality,
        watermarkText: String = "",
        showPageNumbers: Boolean = false,
        onProgress: (current: Int, total: Int) -> Unit = { _, _ -> }
    ): PdfGenerationResult = withContext(Dispatchers.IO) {
        require(pages.isNotEmpty()) { "Add at least one page before generating a PDF." }

        val pdfDocument = PdfDocument()
        val renderScale = if (quality == PdfQuality.HIGH) 2f else 1.5f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cleanWatermark = watermarkText.trim()

        try {
            pages.forEachIndexed { index, scanPage ->
                onProgress(index + 1, pages.size)

                val rawBitmap = DocumentImageProcessor.decodeSampledBitmap(
                    imagePath = scanPage.imagePath,
                    maxDimension = quality.maxDimensionPx
                ) ?: return@forEachIndexed

                val filteredBitmap = DocumentImageProcessor.applyFilterPipeline(
                    source = rawBitmap,
                    config = scanPage.toFilterConfig(),
                    applyCrop = true,
                    applyAnnotations = true
                )
                if (filteredBitmap !== rawBitmap) rawBitmap.recycle()

                val isLandscapeImage = filteredBitmap.width > filteredBitmap.height
                val (pageWidth, pageHeight) = when (pageSize) {
                    PdfPageSize.FIT -> {
                        val fitWidth = (595f * renderScale).roundToInt()
                        val aspect = filteredBitmap.height.toFloat() / filteredBitmap.width.toFloat()
                        fitWidth to (fitWidth * aspect).roundToInt().coerceAtLeast(200)
                    }
                    PdfPageSize.A4, PdfPageSize.LETTER -> {
                        val baseW = if (isLandscapeImage) pageSize.heightPt else pageSize.widthPt
                        val baseH = if (isLandscapeImage) pageSize.widthPt else pageSize.heightPt
                        (baseW * renderScale).roundToInt() to (baseH * renderScale).roundToInt()
                    }
                }

                val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
                val pdfPage = pdfDocument.startPage(pageInfo)
                val canvas = pdfPage.canvas
                canvas.drawColor(Color.WHITE)

                val baseMargin = if (pageSize == PdfPageSize.FIT) 0f else (18f * renderScale)
                val bottomExtra = if (showPageNumbers) (22f * renderScale) else 0f
                val availW = (pageWidth - baseMargin * 2f).coerceAtLeast(1f)
                val availH = (pageHeight - baseMargin * 2f - bottomExtra).coerceAtLeast(1f)
                val scale = min(availW / filteredBitmap.width.toFloat(), availH / filteredBitmap.height.toFloat())
                val drawW = filteredBitmap.width * scale
                val drawH = filteredBitmap.height * scale
                val left = (pageWidth - drawW) / 2f
                val top = baseMargin + (availH - drawH) / 2f

                canvas.drawBitmap(
                    filteredBitmap,
                    null,
                    RectF(left, top, left + drawW, top + drawH),
                    paint
                )

                // Diagonal Watermark Stamp
                if (cleanWatermark.isNotEmpty()) {
                    canvas.save()
                    canvas.translate(pageWidth / 2f, pageHeight / 2f)
                    canvas.rotate(-34f)
                    val wmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(44, 22, 43, 77)
                        textAlign = Paint.Align.CENTER
                        isFakeBoldText = true
                        letterSpacing = 0.14f
                        textSize = (min(pageWidth, pageHeight) * 0.09f)
                            .coerceAtMost((pageWidth * 0.9f) / (cleanWatermark.length.coerceAtLeast(4) * 0.62f))
                    }
                    val fm = wmPaint.fontMetrics
                    val yOffset = -(fm.ascent + fm.descent) / 2f
                    canvas.drawText(cleanWatermark.uppercase(), 0f, yOffset, wmPaint)
                    canvas.restore()
                }

                // Archival Page Number Footer ("Page 1 of N")
                if (showPageNumbers) {
                    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(185, 45, 55, 72)
                        textAlign = Paint.Align.CENTER
                        textSize = 11f * renderScale
                        typeface = android.graphics.Typeface.MONOSPACE
                    }
                    val footerY = pageHeight - (10f * renderScale)
                    canvas.drawText(
                        "Page ${index + 1} of ${pages.size}",
                        pageWidth / 2f,
                        footerY,
                        footerPaint
                    )
                }

                pdfDocument.finishPage(pdfPage)
                filteredBitmap.recycle()
            }

            val pdfsDir = DocumentImageProcessor.getPdfsDirectory(context)
            val safeName = sanitizeFilename(documentTitle)
            val outputFile = File(pdfsDir, "$safeName.pdf")
            val baseCanonical = pdfsDir.canonicalPath + File.separator
            require(outputFile.canonicalPath.startsWith(baseCanonical)) {
                "Invalid export destination path."
            }
            FileOutputStream(outputFile).use { fos ->
                pdfDocument.writeTo(fos)
            }
            PdfGenerationResult(
                file = outputFile,
                fileSizeBytes = outputFile.length(),
                pageCount = pages.size
            )
        } finally {
            pdfDocument.close()
        }
    }

    suspend fun copyPdfToUri(context: Context, sourcePdf: File, destinationUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                    FileInputStream(sourcePdf).use { input ->
                        input.copyTo(out)
                    }
                } != null
            } catch (_: Exception) {
                false
            }
        }

    fun getShareableUri(context: Context, pdfFile: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, pdfFile)
    }

    fun sharePdfGeneral(context: Context, pdfFile: File, title: String) {
        val uri = getShareableUri(context, pdfFile)
        val intent = buildBasePdfSendIntent(uri, title)
        val chooser = Intent.createChooser(intent, "Share PDF via").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    /**
     * Shares directly to WhatsApp if installed; returns false if WhatsApp isn't installed
     * and gracefully falls back to the system Share Sheet.
     */
    fun sharePdfToWhatsApp(context: Context, pdfFile: File, title: String): Boolean {
        val uri = getShareableUri(context, pdfFile)
        val whatsappIntent = buildBasePdfSendIntent(uri, title).apply {
            setPackage("com.whatsapp")
        }
        return try {
            context.startActivity(whatsappIntent)
            true
        } catch (_: ActivityNotFoundException) {
            sharePdfGeneral(context, pdfFile, title)
            false
        }
    }

    /**
     * Uploads directly to Google Drive app if installed; otherwise opens the system Share Sheet
     * so the user can pick any cloud storage provider (Drive, OneDrive, Dropbox).
     */
    fun sharePdfToGoogleDrive(context: Context, pdfFile: File, title: String): Boolean {
        val uri = getShareableUri(context, pdfFile)
        val driveIntent = buildBasePdfSendIntent(uri, title).apply {
            setPackage("com.google.android.apps.docs")
        }
        return try {
            context.startActivity(driveIntent)
            true
        } catch (_: ActivityNotFoundException) {
            sharePdfGeneral(context, pdfFile, title)
            false
        }
    }

    /**
     * Opens an email composer pre-populated with subject, body, and attached PDF.
     */
    fun sharePdfViaEmail(context: Context, pdfFile: File, title: String) {
        val uri = getShareableUri(context, pdfFile)
        val emailIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, "$title.pdf")
            putExtra(Intent.EXTRA_TEXT, "Please find the scanned PDF document \"$title\" attached.")
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(emailIntent, "Send PDF via Email").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun openPdfPreview(context: Context, pdfFile: File): Boolean {
        val uri = getShareableUri(context, pdfFile)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(Intent.createChooser(viewIntent, "Open PDF with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    fun sanitizeFilename(name: String): String {
        val cleaned = name.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "_")
            .trim('.', '_')
            .take(64)
        return cleaned.ifBlank { "PageCraft_Document" }
    }

    fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${(bytes / 1024.0).roundToInt()} KB"
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    private fun buildBasePdfSendIntent(uri: Uri, title: String): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, "$title.pdf")
            putExtra(Intent.EXTRA_TITLE, "$title.pdf")
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(title, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
