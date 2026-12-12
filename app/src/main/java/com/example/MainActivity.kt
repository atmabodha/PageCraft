package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.local.DocumentWithPages
import com.example.data.model.DocumentFolders
import com.example.ui.ScannerViewModel
import com.example.ui.components.ExportPdfSheet
import com.example.ui.components.IdCardComposerSheet
import com.example.ui.components.OcrResultSheet
import com.example.ui.screens.CameraScannerScreen
import com.example.ui.screens.DocumentWorkspaceScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.PageEditorScreen
import com.example.ui.theme.PageCraftTheme

private object Routes {
    const val HOME = "home"
    const val CAMERA = "camera/{docId}/{insertIndex}/{folder}"
    const val WORKSPACE = "workspace/{docId}"
    const val EDITOR = "editor/{docId}/{pageId}/{tab}"

    fun camera(
        docId: Long = -1L,
        insertIndex: Int = 0,
        folder: String = DocumentFolders.GENERAL
    ) = "camera/$docId/$insertIndex/$folder"

    fun workspace(docId: Long) = "workspace/$docId"
    fun editor(docId: Long, pageId: Long, tab: Int = 1) = "editor/$docId/$pageId/$tab"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PageCraftTheme {
                PageCraftApp()
            }
        }
    }
}

@Composable
fun PageCraftApp(
    viewModel: ScannerViewModel = viewModel()
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val documents by viewModel.documents.collectAsStateWithLifecycle()
    val savedSignatures by viewModel.savedSignatures.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()

    var activeExportDoc by remember { mutableStateOf<DocumentWithPages?>(null) }
    // Pair of (targetDocId or null for new doc, insertIndex)
    var idCardTarget by remember { mutableStateOf<Pair<Long?, Int>?>(null) }

    LaunchedEffect(Unit) {
        viewModel.notifications.collect { notice ->
            val result = snackbarHostState.showSnackbar(
                message = notice.message,
                actionLabel = if (notice.undoPage != null) "Undo" else null,
                duration = if (notice.undoPage != null) SnackbarDuration.Long else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed && notice.undoPage != null) {
                viewModel.undoDeletePage(notice.undoPage)
            }
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.navigationBarsPadding()
            )
        }
    ) { _ ->
        Box(modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME
            ) {
                composable(Routes.HOME) {
                    HomeScreen(
                        documents = documents,
                        isBusy = isBusy,
                        onStartCameraScan = { folder ->
                            navController.navigate(
                                Routes.camera(docId = -1L, insertIndex = 0, folder = folder)
                            )
                        },
                        onStartIdCard = {
                            idCardTarget = null to 0
                        },
                        onImportPhotos = { uris, folder ->
                            viewModel.importPhotosAsNewDocument(
                                uris = uris,
                                folderTag = folder
                            ) { newDocId ->
                                navController.navigate(Routes.workspace(newDocId))
                            }
                        },
                        onOpenDocument = { docId ->
                            navController.navigate(Routes.workspace(docId))
                        },
                        onExportDocument = { docWithPages ->
                            viewModel.resetExportState()
                            activeExportDoc = docWithPages
                        },
                        onChangeDocumentFolder = { docId, folder ->
                            viewModel.updateFolderTag(docId, folder)
                        },
                        onMergeDocuments = { orderedIds, mergedTitle ->
                            viewModel.mergeDocuments(orderedIds, mergedTitle) { newDocId ->
                                navController.navigate(Routes.workspace(newDocId))
                            }
                        },
                        onDeleteDocument = { docId ->
                            viewModel.deleteDocument(docId)
                        }
                    )
                }

                composable(
                    route = Routes.CAMERA,
                    arguments = listOf(
                        navArgument("docId") { type = NavType.LongType },
                        navArgument("insertIndex") { type = NavType.IntType },
                        navArgument("folder") { type = NavType.StringType }
                    )
                ) { backStackEntry ->
                    val docId = backStackEntry.arguments?.getLong("docId") ?: -1L
                    val insertIndex = backStackEntry.arguments?.getInt("insertIndex") ?: 0
                    val folder = backStackEntry.arguments?.getString("folder") ?: DocumentFolders.GENERAL
                    val insertLabel = if (docId >= 0L) "Insert at Page ${insertIndex + 1}" else null

                    CameraScannerScreen(
                        insertHintLabel = insertLabel,
                        onClose = { navController.popBackStack() },
                        onFinishWithFiles = { files, autoCrop ->
                            if (docId < 0L) {
                                viewModel.createDocumentFromCameraFiles(
                                    files = files,
                                    autoCrop = autoCrop,
                                    folderTag = folder
                                ) { newDocId ->
                                    navController.navigate(Routes.workspace(newDocId)) {
                                        popUpTo(Routes.HOME)
                                    }
                                }
                            } else {
                                viewModel.insertCameraFilesIntoDocument(
                                    documentId = docId,
                                    files = files,
                                    insertIndex = insertIndex,
                                    autoCrop = autoCrop
                                ) {
                                    navController.popBackStack()
                                }
                            }
                        }
                    )
                }

                composable(
                    route = Routes.WORKSPACE,
                    arguments = listOf(navArgument("docId") { type = NavType.LongType })
                ) { backStackEntry ->
                    val docId = backStackEntry.arguments?.getLong("docId") ?: return@composable
                    val documentFlow = remember(docId) { viewModel.observeDocument(docId) }
                    val docWithPages by documentFlow.collectAsStateWithLifecycle(initialValue = null)

                    DocumentWorkspaceScreen(
                        documentWithPages = docWithPages,
                        isBusy = isBusy,
                        onBack = { navController.popBackStack() },
                        onRenameDocument = { newTitle ->
                            viewModel.renameDocument(docId, newTitle)
                        },
                        onChangeFolderTag = { newFolder ->
                            viewModel.updateFolderTag(docId, newFolder)
                        },
                        onCropPage = { pageId ->
                            navController.navigate(Routes.editor(docId, pageId, tab = 0))
                        },
                        onOpenPageEditor = { pageId ->
                            navController.navigate(Routes.editor(docId, pageId, tab = 1))
                        },
                        onMarkupPage = { pageId ->
                            navController.navigate(Routes.editor(docId, pageId, tab = 3))
                        },
                        onMovePage = { fromIdx, toIdx ->
                            viewModel.movePage(docId, fromIdx, toIdx)
                        },
                        onDeletePage = { pageId ->
                            viewModel.deletePage(docId, pageId)
                        },
                        onAutoAdjustAll = {
                            viewModel.autoAdjustAllPages(docId)
                        },
                        onExtractAllOcr = {
                            docWithPages?.let { current ->
                                viewModel.extractOcrForDocument(current)
                            }
                        },
                        onSplitPages = { selectedPageIds, newTitle, removeFromSource ->
                            viewModel.splitPagesToNewDocument(
                                sourceDocId = docId,
                                selectedPageIds = selectedPageIds,
                                newTitle = newTitle,
                                removeFromSource = removeFromSource
                            ) { newDocId ->
                                navController.navigate(Routes.workspace(newDocId))
                            }
                        },
                        onLaunchCameraAt = { insertIndex ->
                            navController.navigate(
                                Routes.camera(
                                    docId = docId,
                                    insertIndex = insertIndex,
                                    folder = docWithPages?.document?.folderTag ?: DocumentFolders.GENERAL
                                )
                            )
                        },
                        onLaunchIdCardAt = { insertIndex ->
                            idCardTarget = docId to insertIndex
                        },
                        onImportPhotosAt = { insertIndex, uris, autoCrop ->
                            viewModel.importPhotosIntoDocument(
                                documentId = docId,
                                uris = uris,
                                insertIndex = insertIndex,
                                autoCrop = autoCrop
                            )
                        },
                        onOpenExportSheet = {
                            docWithPages?.let { current ->
                                viewModel.resetExportState()
                                activeExportDoc = current
                            }
                        }
                    )
                }

                composable(
                    route = Routes.EDITOR,
                    arguments = listOf(
                        navArgument("docId") { type = NavType.LongType },
                        navArgument("pageId") { type = NavType.LongType },
                        navArgument("tab") { type = NavType.IntType }
                    )
                ) { backStackEntry ->
                    val docId = backStackEntry.arguments?.getLong("docId") ?: return@composable
                    val pageId = backStackEntry.arguments?.getLong("pageId") ?: return@composable
                    val initialTab = backStackEntry.arguments?.getInt("tab") ?: 1
                    val documentFlow = remember(docId) { viewModel.observeDocument(docId) }
                    val docWithPages by documentFlow.collectAsStateWithLifecycle(initialValue = null)
                    val sortedPages = docWithPages?.sortedPages.orEmpty()
                    val pageIdx = sortedPages.indexOfFirst { it.id == pageId }
                    val page = sortedPages.getOrNull(pageIdx)

                    if (page != null) {
                        PageEditorScreen(
                            page = page,
                            pageNumber = pageIdx + 1,
                            totalPages = sortedPages.size,
                            initialTab = initialTab,
                            savedSignatures = savedSignatures,
                            onBack = { navController.popBackStack() },
                            onSavePage = { updated -> viewModel.updatePage(updated) },
                            onApplyToAll = { updated -> viewModel.applyFilterToAllPages(docId, updated) },
                            onExtractOcr = { targetPage ->
                                viewModel.extractOcrForPage(targetPage, "Page ${pageIdx + 1}")
                            },
                            onCreateSignature = { strokes, colorArgb, onSaved ->
                                viewModel.saveDrawnSignature(
                                    name = "Signature",
                                    strokes = strokes,
                                    colorArgb = colorArgb,
                                    onSaved = onSaved
                                )
                            },
                            onDeleteSignature = { signature ->
                                viewModel.deleteSignature(signature)
                            }
                        )
                    }
                }
            }
        }
    }

    activeExportDoc?.let { doc ->
        ExportPdfSheet(
            documentWithPages = doc,
            exportState = exportState,
            onDismiss = {
                activeExportDoc = null
                viewModel.resetExportState()
            },
            onGeneratePdf = { title, pageSize, quality, watermarkText, showPageNumbers ->
                viewModel.buildPdf(
                    documentId = doc.document.id,
                    title = title,
                    pageSize = pageSize,
                    quality = quality,
                    watermarkText = watermarkText,
                    showPageNumbers = showPageNumbers
                )
            },
            onSaveToSafUri = { uri ->
                viewModel.saveReadyPdfToUri(uri)
            }
        )
    }

    idCardTarget?.let { (targetDocId, insertIndex) ->
        IdCardComposerSheet(
            onDismiss = { idCardTarget = null },
            onCreateSheet = { frontFile, backFile ->
                idCardTarget = null
                viewModel.composeIdCardDocument(
                    frontFile = frontFile,
                    backFile = backFile,
                    targetDocumentId = targetDocId,
                    insertIndex = insertIndex
                ) { resultDocId ->
                    if (targetDocId == null) {
                        navController.navigate(Routes.workspace(resultDocId))
                    }
                }
            }
        )
    }

    OcrResultSheet(
        ocrState = ocrState,
        onDismiss = { viewModel.dismissOcr() }
    )
}
