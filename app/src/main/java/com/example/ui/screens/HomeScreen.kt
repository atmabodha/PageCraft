package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentWithPages
import com.example.data.model.DocumentFolders
import com.example.ui.components.FilteredPageImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    documents: List<DocumentWithPages>,
    isBusy: Boolean,
    onStartCameraScan: (folderTag: String) -> Unit,
    onStartIdCard: () -> Unit,
    onImportPhotos: (uris: List<Uri>, folderTag: String) -> Unit,
    onOpenDocument: (Long) -> Unit,
    onExportDocument: (DocumentWithPages) -> Unit,
    onChangeDocumentFolder: (Long, String) -> Unit,
    onMergeDocuments: (orderedIds: List<Long>, mergedTitle: String) -> Unit,
    onDeleteDocument: (Long) -> Unit
) {
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFolder by remember { mutableStateOf(DocumentFolders.ALL) }
    var pendingDeleteDoc by remember { mutableStateOf<DocumentWithPages?>(null) }
    var pendingFolderDoc by remember { mutableStateOf<DocumentWithPages?>(null) }

    // Merge PDFs multi-select mode
    var isMergeMode by remember { mutableStateOf(false) }
    var selectedMergeIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var showMergeTitleDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = isMergeMode) {
        isMergeMode = false
        selectedMergeIds = emptyList()
    }

    val activeTargetFolder = if (selectedFolder == DocumentFolders.ALL) {
        DocumentFolders.GENERAL
    } else {
        selectedFolder
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportPhotos(uris, activeTargetFolder)
        }
    }

    val folderCounts = remember(documents) {
        documents.groupingBy { it.document.folderTag }.eachCount()
    }

    val filteredDocs = remember(documents, searchQuery, selectedFolder) {
        documents.filter { docWithPages ->
            val matchesFolder = selectedFolder == DocumentFolders.ALL ||
                docWithPages.document.folderTag.equals(selectedFolder, ignoreCase = true)
            val matchesQuery = searchQuery.isBlank() ||
                docWithPages.document.title.contains(searchQuery.trim(), ignoreCase = true) ||
                docWithPages.document.folderTag.contains(searchQuery.trim(), ignoreCase = true)
            matchesFolder && matchesQuery
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (isMergeMode) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.background,
                        titleContentColor = if (isMergeMode) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onBackground
                    ),
                    title = {
                        if (isMergeMode) {
                            Column {
                                Text(
                                    text = "Merge PDFs",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = if (selectedMergeIds.isEmpty()) "Tap documents in the order you want"
                                    else "${selectedMergeIds.size} selected in order",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                )
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DocumentScanner,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = stringResource(R.string.app_name),
                                        style = MaterialTheme.typography.headlineSmall
                                    )
                                    Text(
                                        text = if (documents.isEmpty()) stringResource(R.string.home_subtitle)
                                        else "${documents.size} ${if (documents.size == 1) "document" else "documents"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        if (isMergeMode) {
                            IconButton(
                                onClick = {
                                    isMergeMode = false
                                    selectedMergeIds = emptyList()
                                },
                                modifier = Modifier.testTag("home_merge_cancel")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Cancel merge mode"
                                )
                            }
                        } else {
                            IconButton(
                                onClick = onStartIdCard,
                                modifier = Modifier.testTag("home_id_card_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Badge,
                                    contentDescription = "Scan 2-in-1 ID Card",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (documents.size >= 2) {
                                IconButton(
                                    onClick = {
                                        isMergeMode = true
                                        selectedMergeIds = emptyList()
                                        searchVisible = false
                                        searchQuery = ""
                                    },
                                    modifier = Modifier.testTag("home_merge_mode_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CallMerge,
                                        contentDescription = "Merge PDFs"
                                    )
                                }
                            }
                            if (documents.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        searchVisible = !searchVisible
                                        if (!searchVisible) searchQuery = ""
                                    },
                                    modifier = Modifier.testTag("home_search_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (searchVisible) Icons.Outlined.Close else Icons.Outlined.Search,
                                        contentDescription = "Search documents"
                                    )
                                }
                            }
                        }
                    }
                )

                AnimatedVisibility(visible = searchVisible && !isMergeMode) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search scanned PDFs or folders…") },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Outlined.Search, contentDescription = null)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .testTag("home_search_input")
                    )
                }

                if (documents.isNotEmpty() && !isMergeMode) {
                    val allFolderChips = remember {
                        listOf(DocumentFolders.ALL) + DocumentFolders.defaultFolders
                    }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(allFolderChips) { folder ->
                            val count = if (folder == DocumentFolders.ALL) documents.size
                            else folderCounts[folder] ?: 0
                            val isSelected = selectedFolder == folder
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedFolder = folder },
                                label = {
                                    Text(
                                        text = if (count > 0) "$folder ($count)" else folder,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                leadingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else null,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                modifier = Modifier.testTag("home_folder_chip_${folder.lowercase()}")
                            )
                        }
                    }
                }

                if (isBusy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        },
        bottomBar = {
            if (isMergeMode) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (selectedMergeIds.size < 2) "Select at least 2 PDFs"
                                else "Ready to merge ${selectedMergeIds.size} PDFs",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Pages will combine in #1, #2, #3 order",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { showMergeTitleDialog = true },
                            enabled = selectedMergeIds.size >= 2,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                            modifier = Modifier.testTag("home_merge_confirm_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CallMerge,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Merge (${selectedMergeIds.size})")
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (documents.isNotEmpty() && !isMergeMode) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.PhotoLibrary,
                                contentDescription = null
                            )
                        },
                        text = {
                            Text(
                                text = stringResource(R.string.action_import_photos),
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.testTag("home_import_fab")
                    )
                    ExtendedFloatingActionButton(
                        onClick = { onStartCameraScan(activeTargetFolder) },
                        icon = {
                            Icon(
                                imageVector = Icons.Filled.AddAPhoto,
                                contentDescription = null
                            )
                        },
                        text = {
                            Text(
                                text = stringResource(R.string.action_scan_pages),
                                style = MaterialTheme.typography.labelLarge
                            )
                        },
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.testTag("home_scan_fab")
                    )
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (documents.isEmpty()) {
                HomeEmptyState(
                    onScanClick = { onStartCameraScan(DocumentFolders.GENERAL) },
                    onImportClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onIdCardClick = onStartIdCard
                )
            } else if (filteredDocs.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (searchQuery.isNotBlank()) "No documents match \"$searchQuery\""
                        else "No scans in $selectedFolder yet",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    if (selectedFolder != DocumentFolders.ALL) {
                        Spacer(modifier = Modifier.height(12.dp))
                        TextButton(onClick = { selectedFolder = DocumentFolders.ALL }) {
                            Text("Show all documents")
                        }
                    }
                }
            } else {
                val columns = when {
                    maxWidth >= 840.dp -> 3
                    maxWidth >= 580.dp -> 2
                    else -> 1
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = if (isMergeMode) 28.dp else 148.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredDocs, key = { it.document.id }) { docWithPages ->
                        val mergeOrder = selectedMergeIds.indexOf(docWithPages.document.id)
                            .takeIf { it >= 0 }
                            ?.plus(1)

                        DocumentLibraryCard(
                            docWithPages = docWithPages,
                            isMergeMode = isMergeMode,
                            mergeOrderNumber = mergeOrder,
                            onOpen = {
                                if (isMergeMode) {
                                    val id = docWithPages.document.id
                                    selectedMergeIds = if (id in selectedMergeIds) {
                                        selectedMergeIds - id
                                    } else {
                                        selectedMergeIds + id
                                    }
                                } else {
                                    onOpenDocument(docWithPages.document.id)
                                }
                            },
                            onExport = { onExportDocument(docWithPages) },
                            onFolderClick = { pendingFolderDoc = docWithPages },
                            onDelete = { pendingDeleteDoc = docWithPages }
                        )
                    }
                }
            }
        }
    }

    pendingDeleteDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDoc = null },
            title = { Text("Delete document?") },
            text = {
                Text("\"${target.document.title}\" and all ${target.pages.size} scanned pages will be permanently removed.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDocument(target.document.id)
                        pendingDeleteDoc = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDoc = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    pendingFolderDoc?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingFolderDoc = null },
            title = { Text("Move to Folder") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = target.document.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    DocumentFolders.defaultFolders.forEach { folder ->
                        val isCurrent = target.document.folderTag.equals(folder, ignoreCase = true)
                        Surface(
                            onClick = {
                                onChangeDocumentFolder(target.document.id, folder)
                                pendingFolderDoc = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isCurrent) Icons.Filled.Folder else Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = if (isCurrent) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = folder,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isCurrent) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "Selected",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingFolderDoc = null }) {
                    Text("Close")
                }
            }
        )
    }

    if (showMergeTitleDialog) {
        val defaultMergedTitle = remember(selectedMergeIds) {
            val stamp = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date())
            "Merged PDF • $stamp"
        }
        var mergeTitle by remember(defaultMergedTitle) { mutableStateOf(defaultMergedTitle) }

        AlertDialog(
            onDismissRequest = { showMergeTitleDialog = false },
            title = { Text("Name Merged PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Combines all pages from ${selectedMergeIds.size} selected documents in your chosen order. Original documents stay untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = mergeTitle,
                        onValueChange = { mergeTitle = it },
                        label = { Text("New document title") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("merge_title_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ids = selectedMergeIds
                        showMergeTitleDialog = false
                        isMergeMode = false
                        selectedMergeIds = emptyList()
                        onMergeDocuments(ids, mergeTitle.trim().ifBlank { defaultMergedTitle })
                    },
                    modifier = Modifier.testTag("merge_dialog_create_button")
                ) {
                    Text("Create Merged PDF")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMergeTitleDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun HomeEmptyState(
    onScanClick: () -> Unit,
    onImportClick: () -> Unit,
    onIdCardClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 2.dp,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_scanner_empty_1797102279546),
                contentDescription = "Document scanner illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        Text(
            text = stringResource(R.string.home_empty_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.home_empty_body),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 420.dp)
        )

        Spacer(modifier = Modifier.height(24.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        ) {
            Button(
                onClick = onScanClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                ),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 15.dp),
                modifier = Modifier
                    .weight(1.2f)
                    .testTag("empty_scan_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.AddAPhoto,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.action_scan_pages))
            }

            OutlinedButton(
                onClick = onImportClick,
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(vertical = 15.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .testTag("empty_import_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.action_import_photos))
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onIdCardClick,
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(vertical = 13.dp, horizontal = 16.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .testTag("empty_id_card_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Badge,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Scan ID Card (Front + Back on 1 Page)")
        }
    }
}

@Composable
private fun DocumentLibraryCard(
    docWithPages: DocumentWithPages,
    isMergeMode: Boolean,
    mergeOrderNumber: Int?,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onFolderClick: () -> Unit,
    onDelete: () -> Unit
) {
    val coverPage = docWithPages.sortedPages.firstOrNull()
    val pageCount = docWithPages.pages.size
    val dateLabel = remember(docWithPages.document.updatedAt) {
        SimpleDateFormat("MMM d • HH:mm", Locale.getDefault())
            .format(Date(docWithPages.document.updatedAt))
    }

    val isSelectedForMerge = mergeOrderNumber != null

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelectedForMerge) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = BorderStroke(
            width = if (isSelectedForMerge) 2.dp else 1.dp,
            color = if (isSelectedForMerge) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .testTag("document_card_${docWithPages.document.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .height(96.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                if (coverPage != null) {
                    FilteredPageImage(
                        imagePath = coverPage.imagePath,
                        filterConfig = coverPage.toFilterConfig(),
                        contentDescription = "Cover page of ${docWithPages.document.title}",
                        maxDimension = 300,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PictureAsPdf,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                if (mergeOrderNumber != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .size(26.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "#$mergeOrderNumber",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondary
                            )
                        }
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(topStart = 8.dp),
                    modifier = Modifier.align(Alignment.BottomEnd)
                ) {
                    Text(
                        text = "${pageCount}P",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = docWithPages.document.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = { if (!isMergeMode) onFolderClick() },
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = CircleShape
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Folder,
                                contentDescription = "Change folder",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = docWithPages.document.folderTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isMergeMode) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (pageCount > 0) {
                            Surface(
                                onClick = onExport,
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.testTag("doc_export_${docWithPages.document.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = "Export and share PDF",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Export PDF",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("doc_delete_${docWithPages.document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete document",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(
                        text = if (isSelectedForMerge) "Selected #$mergeOrderNumber • Tap to remove"
                        else "Tap card to include in merged PDF",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelectedForMerge) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
