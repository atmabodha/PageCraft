package com.example.ocr

import com.example.data.local.ScanPageEntity
import com.example.imaging.DocumentImageProcessor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object OnDeviceOcrEngine {

    suspend fun extractTextFromPage(page: ScanPageEntity): String = withContext(Dispatchers.Default) {
        val raw = DocumentImageProcessor.decodeSampledBitmap(page.imagePath, 1600)
            ?: return@withContext ""
        val config = page.toFilterConfig()
        val processed = DocumentImageProcessor.applyFilterPipeline(
            source = raw,
            config = config,
            applyCrop = true,
            applyAnnotations = false
        )
        if (processed !== raw) raw.recycle()

        // Ensure solid blackout redaction boxes physically occlude sensitive text before OCR runs
        if (config.annotations.redactions.isNotEmpty()) {
            DocumentImageProcessor.renderRedactionsOnBitmap(processed, config.annotations)
        }

        try {
            recognizeBitmap(processed)
        } finally {
            processed.recycle()
        }
    }

    suspend fun extractTextFromPages(pages: List<ScanPageEntity>): String = withContext(Dispatchers.Default) {
        if (pages.isEmpty()) return@withContext ""
        if (pages.size == 1) return@withContext extractTextFromPage(pages.first())

        val builder = StringBuilder()
        pages.forEachIndexed { idx, page ->
            val pageText = extractTextFromPage(page).trim()
            if (idx > 0) builder.append("\n\n")
            builder.append("--- Page ${idx + 1} ---\n")
            builder.append(pageText.ifEmpty { "(No readable text detected)" })
        }
        builder.toString()
    }

    private suspend fun recognizeBitmap(bitmap: android.graphics.Bitmap): String =
        suspendCancellableCoroutine { cont ->
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val inputImage = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(inputImage)
                .addOnSuccessListener { visionText ->
                    recognizer.close()
                    if (cont.isActive) {
                        cont.resume(visionText.text.trim())
                    }
                }
                .addOnFailureListener { ex ->
                    recognizer.close()
                    if (cont.isActive) {
                        cont.resumeWithException(ex)
                    }
                }
            cont.invokeOnCancellation {
                runCatching { recognizer.close() }
            }
        }
}
