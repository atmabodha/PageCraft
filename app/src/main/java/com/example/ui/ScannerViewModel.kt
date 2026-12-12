package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppDatabase
import com.example.data.local.DocumentWithPages
import com.example.data.local.SavedSignatureEntity
import com.example.data.local.ScanPageEntity
import com.example.data.model.NormalizedPoint
import com.example.data.model.PdfPageSize
import com.example.data.model.PdfQuality
import com.example.data.repository.ScanRepository
import com.example.ocr.OnDeviceOcrEngine
import com.example.pdf.PdfExportEngine
import com.example.pdf.PdfGenerationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed interface PdfExportUiState {
    data object Idle : PdfExportUiState
    data class Generating(val currentPage: Int, val totalPages: Int) : PdfExportUiState
    data class Ready(val result: PdfGenerationResult, val documentTitle: String) : PdfExportUiState
    data class Error(val message: String) : PdfExportUiState
}

sealed interface OcrUiState {
    data object Hidden : OcrUiState
    data class Loading(val label: String) : OcrUiState
    data class Ready(val title: String, val extractedText: String) : OcrUiState
    data class Error(val message: String) : OcrUiState
}

data class SnackbarNotification(
    val message: String,
    val undoPage: ScanPageEntity? = null
)

class ScannerViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getInstance(application)
    val repository = ScanRepository(application, database.scanDao())

    val documents: StateFlow<List<DocumentWithPages>> = repository.observeAllDocuments()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val savedSignatures: StateFlow<List<SavedSignatureEntity>> = repository.observeSavedSignatures()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    private val _exportState = MutableStateFlow<PdfExportUiState>(PdfExportUiState.Idle)
    val exportState: StateFlow<PdfExportUiState> = _exportState.asStateFlow()

    private val _ocrState = MutableStateFlow<OcrUiState>(OcrUiState.Hidden)
    val ocrState: StateFlow<OcrUiState> = _ocrState.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _notifications = MutableSharedFlow<SnackbarNotification>(extraBufferCapacity = 4)
    val notifications = _notifications.asSharedFlow()

    fun observeDocument(documentId: Long): Flow<DocumentWithPages?> =
        repository.observeDocument(documentId)

    fun createDocumentFromCameraFiles(
        files: List<File>,
        autoCrop: Boolean = true,
        folderTag: String = "General",
        onCreated: (Long) -> Unit
    ) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            val docId = repository.createDocumentFromFiles(
                files = files,
                autoCrop = autoCrop,
                folderTag = folderTag
            )
            _isBusy.value = false
            onCreated(docId)
        }
    }

    fun insertCameraFilesIntoDocument(
        documentId: Long,
        files: List<File>,
        insertIndex: Int,
        autoCrop: Boolean = true,
        onDone: () -> Unit
    ) {
        if (files.isEmpty()) {
            onDone()
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            repository.insertFilesIntoDocument(
                documentId = documentId,
                files = files,
                insertIndex = insertIndex,
                autoCrop = autoCrop
            )
            _isBusy.value = false
            _notifications.tryEmit(
                SnackbarNotification(
                    if (files.size == 1) "Inserted 1 page at position ${insertIndex + 1}"
                    else "Inserted ${files.size} pages at position ${insertIndex + 1}"
                )
            )
            onDone()
        }
    }

    fun composeIdCardDocument(
        frontFile: File,
        backFile: File,
        targetDocumentId: Long?,
        insertIndex: Int = 0,
        onCompleted: (Long) -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val docId = repository.createIdCardSheet(
                frontFile = frontFile,
                backFile = backFile,
                targetDocumentId = targetDocumentId,
                insertIndex = insertIndex
            )
            _isBusy.value = false
            if (docId != null) {
                _notifications.tryEmit(SnackbarNotification("Created 2-in-1 ID Card sheet"))
                onCompleted(docId)
            } else {
                _notifications.tryEmit(SnackbarNotification("Could not compose ID Card sheet"))
            }
        }
    }

    fun importPhotosAsNewDocument(
        uris: List<Uri>,
        autoCrop: Boolean = true,
        folderTag: String = "General",
        onCreated: (Long) -> Unit
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            val docId = repository.importUrisToNewDocument(
                uris = uris,
                autoCrop = autoCrop,
                folderTag = folderTag
            )
            _isBusy.value = false
            if (docId != null) {
                onCreated(docId)
            } else {
                _notifications.tryEmit(SnackbarNotification("Could not import the selected gallery images."))
            }
        }
    }

    fun importPhotosIntoDocument(
        documentId: Long,
        uris: List<Uri>,
        insertIndex: Int,
        autoCrop: Boolean = true
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isBusy.value = true
            val count = repository.importUrisIntoDocument(
                documentId = documentId,
                uris = uris,
                insertIndex = insertIndex,
                autoCrop = autoCrop
            )
            _isBusy.value = false
            if (count > 0) {
                _notifications.tryEmit(
                    SnackbarNotification(
                        if (count == 1) "Added 1 gallery image at page ${insertIndex + 1}"
                        else "Added $count gallery images at page ${insertIndex + 1}"
                    )
                )
            }
        }
    }

    fun mergeDocuments(
        orderedDocIds: List<Long>,
        mergedTitle: String,
        onMerged: (Long) -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val newDocId = repository.mergeDocuments(orderedDocIds, mergedTitle)
            _isBusy.value = false
            if (newDocId != null) {
                _notifications.tryEmit(SnackbarNotification("Merged ${orderedDocIds.size} documents into one PDF"))
                onMerged(newDocId)
            } else {
                _notifications.tryEmit(SnackbarNotification("Select at least 2 documents with pages to merge"))
            }
        }
    }

    fun splitPagesToNewDocument(
        sourceDocId: Long,
        selectedPageIds: Set<Long>,
        newTitle: String,
        removeFromSource: Boolean,
        onCreated: (Long) -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val newDocId = repository.splitPagesToNewDocument(
                sourceDocumentId = sourceDocId,
                selectedPageIds = selectedPageIds,
                newTitle = newTitle,
                removeFromSource = removeFromSource
            )
            _isBusy.value = false
            if (newDocId != null) {
                _notifications.tryEmit(
                    SnackbarNotification("Extracted ${selectedPageIds.size} pages into new document")
                )
                onCreated(newDocId)
            }
        }
    }

    fun extractOcrForPage(page: ScanPageEntity, label: String) {
        viewModelScope.launch {
            _ocrState.value = OcrUiState.Loading("Reading text from $label…")
            try {
                val text = OnDeviceOcrEngine.extractTextFromPage(page)
                _ocrState.value = OcrUiState.Ready(
                    title = label,
                    extractedText = text.ifBlank { "No readable text found on this page." }
                )
            } catch (e: Exception) {
                _ocrState.value = OcrUiState.Error(e.localizedMessage ?: "OCR failed.")
            }
        }
    }

    fun extractOcrForDocument(docWithPages: DocumentWithPages) {
        viewModelScope.launch {
            val pages = docWithPages.sortedPages
            if (pages.isEmpty()) return@launch
            _ocrState.value = OcrUiState.Loading("Scanning text across ${pages.size} pages…")
            try {
                val text = OnDeviceOcrEngine.extractTextFromPages(pages)
                _ocrState.value = OcrUiState.Ready(
                    title = docWithPages.document.title,
                    extractedText = text.ifBlank { "No readable text detected in this document." }
                )
            } catch (e: Exception) {
                _ocrState.value = OcrUiState.Error(e.localizedMessage ?: "OCR failed.")
            }
        }
    }

    fun dismissOcr() {
        _ocrState.value = OcrUiState.Hidden
    }

    fun saveDrawnSignature(
        name: String,
        strokes: List<List<NormalizedPoint>>,
        colorArgb: Int,
        onSaved: (SavedSignatureEntity) -> Unit
    ) {
        viewModelScope.launch {
            val saved = repository.saveDrawnSignature(name, strokes, colorArgb)
            onSaved(saved)
        }
    }

    fun deleteSignature(signature: SavedSignatureEntity) {
        viewModelScope.launch {
            repository.deleteSavedSignature(signature)
        }
    }

    fun movePage(documentId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            repository.movePage(documentId, fromIndex, toIndex)
        }
    }

    fun deletePage(documentId: Long, pageId: Long) {
        viewModelScope.launch {
            val deleted = repository.deletePage(documentId, pageId)
            if (deleted != null) {
                _notifications.tryEmit(
                    SnackbarNotification(
                        message = "Page ${deleted.orderIndex + 1} removed",
                        undoPage = deleted
                    )
                )
            }
        }
    }

    fun undoDeletePage(page: ScanPageEntity) {
        viewModelScope.launch {
            repository.restorePage(page)
        }
    }

    fun rotatePage(page: ScanPageEntity) {
        viewModelScope.launch {
            repository.rotatePage(page)
        }
    }

    fun updatePage(page: ScanPageEntity) {
        viewModelScope.launch {
            repository.updatePage(page)
        }
    }

    fun applyFilterToAllPages(documentId: Long, sourcePage: ScanPageEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.applyFiltersToAllPages(documentId, sourcePage)
            _isBusy.value = false
            _notifications.tryEmit(SnackbarNotification("Applied filter settings to all pages"))
        }
    }

    fun autoAdjustAllPages(documentId: Long) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.autoAdjustAllPages(documentId)
            _isBusy.value = false
            _notifications.tryEmit(SnackbarNotification("All pages auto-adjusted for professional PDF"))
        }
    }

    fun renameDocument(documentId: Long, newTitle: String) {
        viewModelScope.launch {
            repository.renameDocument(documentId, newTitle)
        }
    }

    fun updateFolderTag(documentId: Long, folderTag: String) {
        viewModelScope.launch {
            repository.updateFolderTag(documentId, folderTag)
            _notifications.tryEmit(SnackbarNotification("Moved to $folderTag folder"))
        }
    }

    fun deleteDocument(documentId: Long) {
        viewModelScope.launch {
            repository.deleteDocument(documentId)
            _notifications.tryEmit(SnackbarNotification("Document deleted"))
        }
    }

    fun resetExportState() {
        _exportState.value = PdfExportUiState.Idle
    }

    fun buildPdf(
        documentId: Long,
        title: String,
        pageSize: PdfPageSize,
        quality: PdfQuality,
        watermarkText: String,
        showPageNumbers: Boolean
    ) {
        viewModelScope.launch {
            val cleanedTitle = title.trim().ifEmpty { "PageCraft Document" }
            repository.renameDocument(documentId, cleanedTitle)
            repository.updateExportSettings(
                documentId = documentId,
                pageSize = pageSize,
                quality = quality,
                watermarkText = watermarkText,
                showPageNumbers = showPageNumbers
            )
            val docWithPages = repository.getDocument(documentId)
            val pages = docWithPages?.sortedPages.orEmpty()
            if (pages.isEmpty()) {
                _exportState.value = PdfExportUiState.Error("Add at least one page before exporting.")
                return@launch
            }
            _exportState.value = PdfExportUiState.Generating(1, pages.size)
            try {
                val result = PdfExportEngine.generatePdf(
                    context = getApplication(),
                    documentTitle = cleanedTitle,
                    pages = pages,
                    pageSize = pageSize,
                    quality = quality,
                    watermarkText = watermarkText,
                    showPageNumbers = showPageNumbers,
                    onProgress = { current, total ->
                        _exportState.value = PdfExportUiState.Generating(current, total)
                    }
                )
                repository.recordExportedPdf(documentId, result.file.absolutePath)
                _exportState.value = PdfExportUiState.Ready(result, cleanedTitle)
            } catch (e: Exception) {
                _exportState.value = PdfExportUiState.Error(
                    e.localizedMessage ?: "Failed to generate PDF."
                )
            }
        }
    }

    fun saveReadyPdfToUri(destinationUri: Uri) {
        val ready = _exportState.value as? PdfExportUiState.Ready ?: return
        viewModelScope.launch {
            val saved = PdfExportEngine.copyPdfToUri(
                context = getApplication(),
                sourcePdf = ready.result.file,
                destinationUri = destinationUri
            )
            _notifications.tryEmit(
                SnackbarNotification(
                    if (saved) "Saved ${ready.documentTitle}.pdf successfully"
                    else "Could not save PDF to selected location"
                )
            )
        }
    }
}
