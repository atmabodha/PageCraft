package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.DocumentEntity
import com.example.data.local.DocumentWithPages
import com.example.data.local.SavedSignatureEntity
import com.example.data.local.ScanDao
import com.example.data.local.ScanPageEntity
import com.example.data.model.DocumentFolders
import com.example.data.model.NormalizedPoint
import com.example.data.model.PageCropQuad
import com.example.data.model.PdfPageSize
import com.example.data.model.PdfQuality
import com.example.imaging.DocumentImageProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ScanRepository(
    private val context: Context,
    private val scanDao: ScanDao
) {
    fun observeAllDocuments(): Flow<List<DocumentWithPages>> =
        scanDao.observeAllDocumentsWithPages()

    fun observeDocument(documentId: Long): Flow<DocumentWithPages?> =
        scanDao.observeDocumentWithPages(documentId)

    fun observeSavedSignatures(): Flow<List<SavedSignatureEntity>> =
        scanDao.observeSavedSignatures()

    suspend fun getDocument(documentId: Long): DocumentWithPages? =
        scanDao.getDocumentWithPages(documentId)

    suspend fun createDocumentFromFiles(
        files: List<File>,
        autoCrop: Boolean = true,
        customTitle: String? = null,
        folderTag: String = DocumentFolders.GENERAL
    ): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val title = customTitle?.takeIf { it.isNotBlank() } ?: defaultDocumentTitle(now)
        val docId = scanDao.insertDocument(
            DocumentEntity(
                title = title,
                createdAt = now,
                updatedAt = now,
                folderTag = folderTag
            )
        )
        val pages = files.mapIndexed { idx, file ->
            val quad = if (autoCrop) {
                DocumentImageProcessor.detectDocumentQuad(file.absolutePath).quad
            } else {
                PageCropQuad.FULL
            }
            ScanPageEntity(
                documentId = docId,
                orderIndex = idx,
                imagePath = file.absolutePath,
                createdAt = now + idx
            ).withCropQuad(quad)
        }
        scanDao.insertPages(pages)
        docId
    }

    suspend fun createIdCardSheet(
        frontFile: File,
        backFile: File,
        targetDocumentId: Long?,
        insertIndex: Int = 0
    ): Long? = withContext(Dispatchers.IO) {
        val compositeFile = DocumentImageProcessor.composeIdCardTwoInOneSheet(
            context = context,
            frontFile = frontFile,
            backFile = backFile,
            autoCropSides = true
        ) ?: return@withContext null

        // Clean up temporary individual card files once merged onto the sheet
        runCatching { frontFile.delete() }
        runCatching { backFile.delete() }

        if (targetDocumentId == null || targetDocumentId < 0L) {
            val stamp = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date())
            createDocumentFromFiles(
                files = listOf(compositeFile),
                autoCrop = false,
                customTitle = "ID Card $stamp",
                folderTag = DocumentFolders.IDS
            )
        } else {
            insertFilesIntoDocument(
                documentId = targetDocumentId,
                files = listOf(compositeFile),
                insertIndex = insertIndex,
                autoCrop = false
            )
            targetDocumentId
        }
    }

    suspend fun importUrisToNewDocument(
        uris: List<Uri>,
        autoCrop: Boolean = true,
        folderTag: String = DocumentFolders.GENERAL
    ): Long? = withContext(Dispatchers.IO) {
        val savedFiles = uris.mapNotNull { uri ->
            DocumentImageProcessor.copyUriToScanFile(context, uri)
        }
        if (savedFiles.isEmpty()) return@withContext null
        createDocumentFromFiles(savedFiles, autoCrop = autoCrop, folderTag = folderTag)
    }

    suspend fun importUrisIntoDocument(
        documentId: Long,
        uris: List<Uri>,
        insertIndex: Int,
        autoCrop: Boolean = true
    ): Int = withContext(Dispatchers.IO) {
        val savedFiles = uris.mapNotNull { uri ->
            DocumentImageProcessor.copyUriToScanFile(context, uri)
        }
        if (savedFiles.isEmpty()) return@withContext 0
        insertFilesIntoDocument(documentId, savedFiles, insertIndex, autoCrop = autoCrop)
        savedFiles.size
    }

    suspend fun insertFilesIntoDocument(
        documentId: Long,
        files: List<File>,
        insertIndex: Int,
        autoCrop: Boolean = true
    ) = withContext(Dispatchers.IO) {
        if (files.isEmpty()) return@withContext
        val existing = scanDao.getPagesForDocument(documentId).toMutableList()
        val targetIndex = insertIndex.coerceIn(0, existing.size)
        val now = System.currentTimeMillis()

        val shifted = existing.mapIndexed { idx, page ->
            val newOrder = if (idx >= targetIndex) idx + files.size else idx
            if (page.orderIndex != newOrder) page.copy(orderIndex = newOrder) else page
        }
        if (shifted.isNotEmpty()) {
            scanDao.updatePages(shifted)
        }

        val newPages = files.mapIndexed { offset, file ->
            val quad = if (autoCrop) {
                DocumentImageProcessor.detectDocumentQuad(file.absolutePath).quad
            } else {
                PageCropQuad.FULL
            }
            ScanPageEntity(
                documentId = documentId,
                orderIndex = targetIndex + offset,
                imagePath = file.absolutePath,
                createdAt = now + offset
            ).withCropQuad(quad)
        }
        scanDao.insertPages(newPages)
        scanDao.touchDocument(documentId, now)
    }

    /**
     * Merges multiple documents in the exact order selected into a brand-new combined PDF document.
     * Copies underlying page files so deleting original documents never breaks the merged copy.
     */
    suspend fun mergeDocuments(
        orderedDocumentIds: List<Long>,
        mergedTitle: String
    ): Long? = withContext(Dispatchers.IO) {
        if (orderedDocumentIds.size < 2) return@withContext null
        val sourceDocs = orderedDocumentIds.mapNotNull { scanDao.getDocumentWithPages(it) }
        val allPages = sourceDocs.flatMap { it.sortedPages }
        if (allPages.isEmpty()) return@withContext null

        val now = System.currentTimeMillis()
        val finalTitle = mergedTitle.trim().ifEmpty { "Merged ${defaultDocumentTitle(now)}" }
        val newDocId = scanDao.insertDocument(
            DocumentEntity(
                title = finalTitle,
                createdAt = now,
                updatedAt = now,
                folderTag = sourceDocs.first().document.folderTag
            )
        )

        val clonedPages = allPages.mapIndexed { idx, srcPage ->
            val clonedPath = cloneScanFile(srcPage.imagePath) ?: srcPage.imagePath
            srcPage.copy(
                id = 0L,
                documentId = newDocId,
                orderIndex = idx,
                imagePath = clonedPath,
                createdAt = now + idx
            )
        }
        scanDao.insertPages(clonedPages)
        newDocId
    }

    /**
     * Extracts selected pages into a brand-new document, optionally removing them from the source.
     */
    suspend fun splitPagesToNewDocument(
        sourceDocumentId: Long,
        selectedPageIds: Set<Long>,
        newTitle: String,
        removeFromSource: Boolean
    ): Long? = withContext(Dispatchers.IO) {
        val sourceDoc = scanDao.getDocumentWithPages(sourceDocumentId) ?: return@withContext null
        val selectedPages = sourceDoc.sortedPages.filter { it.id in selectedPageIds }
        if (selectedPages.isEmpty()) return@withContext null

        val now = System.currentTimeMillis()
        val finalTitle = newTitle.trim().ifEmpty { "${sourceDoc.document.title} (Split)" }
        val newDocId = scanDao.insertDocument(
            DocumentEntity(
                title = finalTitle,
                createdAt = now,
                updatedAt = now,
                folderTag = sourceDoc.document.folderTag
            )
        )

        val clonedPages = selectedPages.mapIndexed { idx, srcPage ->
            val clonedPath = cloneScanFile(srcPage.imagePath) ?: srcPage.imagePath
            srcPage.copy(
                id = 0L,
                documentId = newDocId,
                orderIndex = idx,
                imagePath = clonedPath,
                createdAt = now + idx
            )
        }
        scanDao.insertPages(clonedPages)

        if (removeFromSource) {
            selectedPages.forEach { page ->
                scanDao.deletePageById(page.id)
                runCatching { File(page.imagePath).delete() }
            }
            val remaining = scanDao.getPagesForDocument(sourceDocumentId)
            val reindexed = remaining.mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            if (reindexed.isNotEmpty()) {
                scanDao.updatePages(reindexed)
            }
            scanDao.touchDocument(sourceDocumentId, now)
        }
        newDocId
    }

    suspend fun saveDrawnSignature(
        name: String,
        strokes: List<List<NormalizedPoint>>,
        colorArgb: Int
    ): SavedSignatureEntity = withContext(Dispatchers.IO) {
        val file = DocumentImageProcessor.saveSignaturePng(context, strokes, colorArgb)
        val cleanName = name.trim().ifEmpty { "Signature" }
        val entity = SavedSignatureEntity(
            name = cleanName,
            imagePath = file.absolutePath
        )
        val id = scanDao.insertSignature(entity)
        entity.copy(id = id)
    }

    suspend fun deleteSavedSignature(signature: SavedSignatureEntity) = withContext(Dispatchers.IO) {
        scanDao.deleteSignatureById(signature.id)
        runCatching { File(signature.imagePath).delete() }
    }

    suspend fun movePage(documentId: Long, fromIndex: Int, toIndex: Int) =
        withContext(Dispatchers.IO) {
            val pages = scanDao.getPagesForDocument(documentId).toMutableList()
            if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) {
                return@withContext
            }
            val item = pages.removeAt(fromIndex)
            pages.add(toIndex, item)
            val reindexed = pages.mapIndexed { idx, page -> page.copy(orderIndex = idx) }
            scanDao.updatePages(reindexed)
            scanDao.touchDocument(documentId, System.currentTimeMillis())
        }

    suspend fun deletePage(documentId: Long, pageId: Long): ScanPageEntity? =
        withContext(Dispatchers.IO) {
            val page = scanDao.getPageById(pageId) ?: return@withContext null
            scanDao.deletePageById(pageId)
            val remaining = scanDao.getPagesForDocument(documentId)
            val reindexed = remaining.mapIndexed { idx, item -> item.copy(orderIndex = idx) }
            if (reindexed.isNotEmpty()) {
                scanDao.updatePages(reindexed)
            }
            scanDao.touchDocument(documentId, System.currentTimeMillis())
            page
        }

    suspend fun restorePage(deletedPage: ScanPageEntity) = withContext(Dispatchers.IO) {
        val existing = scanDao.getPagesForDocument(deletedPage.documentId).toMutableList()
        val insertIdx = deletedPage.orderIndex.coerceIn(0, existing.size)
        val shifted = existing.mapIndexed { idx, page ->
            val newOrder = if (idx >= insertIdx) idx + 1 else idx
            page.copy(orderIndex = newOrder)
        }
        if (shifted.isNotEmpty()) {
            scanDao.updatePages(shifted)
        }
        scanDao.insertPage(deletedPage.copy(id = 0L, orderIndex = insertIdx))
        scanDao.touchDocument(deletedPage.documentId, System.currentTimeMillis())
    }

    suspend fun updatePage(page: ScanPageEntity) = withContext(Dispatchers.IO) {
        scanDao.updatePage(page)
        scanDao.touchDocument(page.documentId, System.currentTimeMillis())
    }

    suspend fun rotatePage(page: ScanPageEntity) = withContext(Dispatchers.IO) {
        val rotatedQuad = page.toCropQuad().rotated90Clockwise()
        val updated = page
            .copy(rotationDegrees = (page.rotationDegrees + 90) % 360)
            .withCropQuad(rotatedQuad)
        scanDao.updatePage(updated)
        scanDao.touchDocument(page.documentId, System.currentTimeMillis())
    }

    suspend fun applyFiltersToAllPages(documentId: Long, templatePage: ScanPageEntity) =
        withContext(Dispatchers.IO) {
            val pages = scanDao.getPagesForDocument(documentId)
            val updated = pages.map { page ->
                page.copy(
                    filterPreset = templatePage.filterPreset,
                    brightness = templatePage.brightness,
                    contrast = templatePage.contrast,
                    saturation = templatePage.saturation,
                    sharpness = templatePage.sharpness,
                    isAutoAdjusted = templatePage.isAutoAdjusted
                )
            }
            scanDao.updatePages(updated)
            scanDao.touchDocument(documentId, System.currentTimeMillis())
        }

    suspend fun autoAdjustAllPages(documentId: Long) = withContext(Dispatchers.IO) {
        val pages = scanDao.getPagesForDocument(documentId)
        val updated = pages.map { page ->
            val currentQuad = page.toCropQuad()
            val effectiveQuad = if (currentQuad.isFullFrame()) {
                DocumentImageProcessor.detectDocumentQuad(page.imagePath, page.rotationDegrees).quad
            } else {
                currentQuad
            }
            val autoConfig = DocumentImageProcessor.computeAutoAdjust(
                imagePath = page.imagePath,
                currentRotation = page.rotationDegrees,
                cropQuad = effectiveQuad
            ).copy(annotations = page.toAnnotations())
            page.withFilterConfig(autoConfig)
        }
        if (updated.isNotEmpty()) {
            scanDao.updatePages(updated)
            scanDao.touchDocument(documentId, System.currentTimeMillis())
        }
    }

    suspend fun renameDocument(documentId: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val cleaned = newTitle.trim().ifEmpty { defaultDocumentTitle() }
        scanDao.renameDocument(documentId, cleaned, System.currentTimeMillis())
    }

    suspend fun updateFolderTag(documentId: Long, folderTag: String) = withContext(Dispatchers.IO) {
        val cleaned = folderTag.trim().ifEmpty { DocumentFolders.GENERAL }
        scanDao.updateFolderTag(documentId, cleaned, System.currentTimeMillis())
    }

    suspend fun updateExportSettings(
        documentId: Long,
        pageSize: PdfPageSize,
        quality: PdfQuality,
        watermarkText: String,
        showPageNumbers: Boolean
    ) = withContext(Dispatchers.IO) {
        scanDao.updateExportSettings(
            documentId = documentId,
            pageSize = pageSize.name,
            quality = quality.name,
            watermarkText = watermarkText.trim(),
            showPageNumbers = showPageNumbers,
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun recordExportedPdf(documentId: Long, pdfPath: String) = withContext(Dispatchers.IO) {
        scanDao.updateLastPdfPath(documentId, pdfPath, System.currentTimeMillis())
    }

    suspend fun deleteDocument(documentId: Long) = withContext(Dispatchers.IO) {
        val docWithPages = scanDao.getDocumentWithPages(documentId)
        scanDao.deleteDocumentById(documentId)
        docWithPages?.pages?.forEach { page ->
            runCatching { File(page.imagePath).delete() }
        }
        docWithPages?.document?.lastPdfPath?.let { path ->
            runCatching { File(path).delete() }
        }
    }

    private fun cloneScanFile(sourcePath: String): String? {
        val src = File(sourcePath)
        if (!src.exists()) return null
        val dest = File(DocumentImageProcessor.getScansDirectory(context), "scan_${UUID.randomUUID()}.jpg")
        return try {
            src.copyTo(dest, overwrite = true)
            dest.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun defaultDocumentTitle(timestamp: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault())
        return "Scan ${fmt.format(Date(timestamp))}"
    }
}
