package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentWithPages
import com.example.data.local.ScanPageEntity
import com.example.data.model.DocumentFolders
import com.example.data.model.FilterPreset
import com.example.ui.components.FilteredPageImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentWorkspaceScreen(
    documentWithPages: DocumentWithPages?,
    isBusy: Boolean,
    onBack: () -> Unit,
    onRenameDocument: (String) -> Unit,
    onChangeFolderTag: (String) -> Unit,
    onCropPage: (Long) -> Unit,
    onOpenPageEditor: (Long) -> Unit,
    onMarkupPage: (Long) -> Unit,
    onMovePage: (fromIndex: Int, toIndex: Int) -> Unit,
    onDeletePage: (Long) -> Unit,
    onAutoAdjustAll: () -> Unit,
    onExtractAllOcr: () -> Unit,
    onSplitPages: (selectedPageIds: Set<Long>, newTitle: String, removeFromSource: Boolean) -> Unit,
    onLaunchCameraAt: (insertIndex: Int) -> Unit,
    onLaunchIdCardAt: (insertIndex: Int) -> Unit,
    onImportPhotosAt: (insertIndex: Int, uris: List<Uri>, autoCrop: Boolean) -> Unit,
    onOpenExportSheet: () -> Unit
) {
    val pages = documentWithPages?.sortedPages.orEmpty()
    val docTitle = documentWithPages?.document?.title ?: "Document"
    val folderTag = documentWithPages?.document?.folderTag ?: DocumentFolders.GENERAL

    var isReorderMode by remember { mutableStateOf(false) }
    var isSplitMode by remember { mutableStateOf(false) }
    var selectedSplitIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showSplitConfirmDialog by remember { mutableStateOf(false) }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var insertTargetIndex by remember { mutableStateOf<Int?>(null) }
    var moveDialogPageIndex by remember { mutableStateOf<Int?>(null) }
    var pendingPhotoInsertIndex by remember { mutableIntStateOf(0) }
    var autoCropGalleryImport by remember { mutableStateOf(true) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 25)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportPhotosAt(pendingPhotoInsertIndex, uris, autoCropGalleryImport)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (isSplitMode) {
                                    isSplitMode = false
                                    selectedSplitIds = emptySet()
                                } else {
                                    onBack()
                                }
                            },
                            modifier = Modifier.testTag("workspace_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    },
                    title = {
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showRenameDialog = true }
                                    .padding(horizontal = 2.dp, vertical = 2.dp)
                                    .testTag("workspace_rename_trigger")
                            ) {
                                Text(
                                    text = if (isSplitMode) "Select Pages to Split" else docTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!isSplitMode) {
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Icon(
                                        imageVector = Icons.Outlined.Edit,
                                        contentDescription = "Rename document",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            Surface(
                                onClick = { showFolderPicker = true },
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = CircleShape,
                                modifier = Modifier.testTag("workspace_folder_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Folder,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "$folderTag • ${pages.size}P",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        if (pages.isNotEmpty() && !isSplitMode) {
                            IconButton(
                                onClick = onExtractAllOcr,
                                modifier = Modifier.testTag("workspace_ocr_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.TextFields,
                                    contentDescription = "Extract text from document (OCR)",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                )

                // Workspace Action Toolbar
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        FilledTonalButton(
                            onClick = onAutoAdjustAll,
                            enabled = pages.isNotEmpty() && !isBusy,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("workspace_auto_adjust_all_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_auto_adjust_all),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    item {
                        FilterChip(
                            selected = isReorderMode,
                            onClick = {
                                isReorderMode = !isReorderMode
                                if (isReorderMode) {
                                    isSplitMode = false
                                    selectedSplitIds = emptySet()
                                }
                            },
                            enabled = pages.size > 1,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isReorderMode) Icons.Filled.Check else Icons.Filled.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                            },
                            label = {
                                Text(if (isReorderMode) "Done" else "Reorder")
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("workspace_reorder_toggle")
                        )
                    }

                    item {
                        FilterChip(
                            selected = isSplitMode,
                            onClick = {
                                isSplitMode = !isSplitMode
                                selectedSplitIds = emptySet()
                                if (isSplitMode) isReorderMode = false
                            },
                            enabled = pages.size > 1,
                            leadingIcon = {
                                Icon(Icons.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(17.dp))
                            },
                            label = { Text(if (isSplitMode) "Cancel Split" else "Split PDF") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiary,
                                selectedLabelColor = MaterialTheme.colorScheme.onTertiary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onTertiary
                            ),
                            modifier = Modifier.testTag("workspace_split_toggle")
                        )
                    }

                    item {
                        OutlinedButton(
                            onClick = {
                                pendingPhotoInsertIndex = pages.size
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("workspace_add_gallery_button")
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Gallery +")
                        }
                    }

                    item {
                        OutlinedButton(
                            onClick = { insertTargetIndex = pages.size },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.testTag("workspace_insert_page_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(stringResource(R.string.action_insert_page))
                        }
                    }
                }

                AnimatedVisibility(visible = isReorderMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Reorder mode: Use arrows to shift pages or tap the page number to move to an exact slot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                }

                AnimatedVisibility(visible = isSplitMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.78f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Split mode: Tap pages you want to extract into a separate PDF (${selectedSplitIds.size} selected).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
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
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp
            ) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (isSplitMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    isSplitMode = false
                                    selectedSplitIds = emptySet()
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp)
                            ) {
                                Text("Cancel")
                            }
                            Button(
                                onClick = { showSplitConfirmDialog = true },
                                enabled = selectedSplitIds.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 13.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("workspace_confirm_split_button")
                            ) {
                                Icon(Icons.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Extract ${selectedSplitIds.size} ${if (selectedSplitIds.size == 1) "Page" else "Pages"}")
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onLaunchCameraAt(pages.size) },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 13.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.testTag("workspace_quick_scan_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AddAPhoto,
                                    contentDescription = "Scan page with camera",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Scan")
                            }

                            OutlinedButton(
                                onClick = {
                                    pendingPhotoInsertIndex = pages.size
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 13.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.testTag("workspace_quick_gallery_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PhotoLibrary,
                                    contentDescription = "Add images from gallery",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text("Gallery")
                            }

                            Button(
                                onClick = onOpenExportSheet,
                                enabled = pages.isNotEmpty() && !isBusy,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(vertical = 13.dp, horizontal = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("workspace_export_pdf_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PictureAsPdf,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Export PDF",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (pages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(text = "No pages yet", style = MaterialTheme.typography.headlineSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Scan pages with your camera or import from gallery to build your PDF.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onLaunchCameraAt(0) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            )
                        ) {
                            Icon(Icons.Filled.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan Pages")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingPhotoInsertIndex = 0
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        ) {
                            Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("From Gallery")
                        }
                    }
                }
            } else {
                val columns = when {
                    maxWidth >= 900.dp -> 4
                    maxWidth >= 600.dp -> 3
                    else -> 2
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
                        PageSheetCard(
                            page = page,
                            index = index,
                            totalPages = pages.size,
                            isReorderMode = isReorderMode,
                            isSplitMode = isSplitMode,
                            isSelectedForSplit = page.id in selectedSplitIds,
                            onToggleSplitSelection = {
                                selectedSplitIds = if (page.id in selectedSplitIds) {
                                    selectedSplitIds - page.id
                                } else {
                                    selectedSplitIds + page.id
                                }
                            },
                            onCrop = { onCropPage(page.id) },
                            onEditFilters = { onOpenPageEditor(page.id) },
                            onMarkup = { onMarkupPage(page.id) },
                            onMoveLeft = { onMovePage(index, index - 1) },
                            onMoveRight = { onMovePage(index, index + 1) },
                            onOpenMoveDialog = { moveDialogPageIndex = index },
                            onInsertAfter = { insertTargetIndex = index + 1 },
                            onDelete = { onDeletePage(page.id) }
                        )
                    }
                }
            }
        }
    }

    // Insert Page Position & Source Bottom Sheet (Camera, Device Gallery, or ID Card 2-in-1)
    insertTargetIndex?.let { initialSlot ->
        var chosenSlot by remember(initialSlot) { mutableIntStateOf(initialSlot.coerceIn(0, pages.size)) }
        ModalBottomSheet(
            onDismissRequest = { insertTargetIndex = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(text = "Insert Page in Document", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Choose where to place the new page(s):",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(pages.size + 1) { slot ->
                        val label = when {
                            pages.isEmpty() -> "Page 1"
                            slot == 0 -> "Before P1"
                            slot == pages.size -> "After P${pages.size}"
                            else -> "Between P$slot & P${slot + 1}"
                        }
                        FilterChip(
                            selected = chosenSlot == slot,
                            onClick = { chosenSlot = slot },
                            label = { Text(label) },
                            modifier = Modifier.testTag("insert_slot_$slot")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Auto-Crop gallery images", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Detect document borders automatically on imported photos",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoCropGalleryImport,
                        onCheckedChange = { autoCropGalleryImport = it },
                        modifier = Modifier.testTag("insert_auto_crop_switch")
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            insertTargetIndex = null
                            onLaunchCameraAt(chosenSlot)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("insert_via_camera_button")
                    ) {
                        Icon(Icons.Filled.AddAPhoto, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Camera")
                    }

                    OutlinedButton(
                        onClick = {
                            pendingPhotoInsertIndex = chosenSlot
                            insertTargetIndex = null
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 13.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("insert_via_photos_button")
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Device Gallery")
                    }
                }

                FilledTonalButton(
                    onClick = {
                        insertTargetIndex = null
                        onLaunchIdCardAt(chosenSlot)
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("insert_via_id_card_button")
                ) {
                    Icon(Icons.Filled.Badge, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("ID Card 2-in-1 (Front + Back on 1 Page)")
                }
            }
        }
    }

    // Folder Picker Dialog
    if (showFolderPicker) {
        AlertDialog(
            onDismissRequest = { showFolderPicker = false },
            title = { Text("Move to Folder") },
            text = {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DocumentFolders.defaultFolders) { tag ->
                        FilterChip(
                            selected = folderTag == tag,
                            onClick = {
                                onChangeFolderTag(tag)
                                showFolderPicker = false
                            },
                            label = { Text(tag) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFolderPicker = false }) { Text("Close") }
            }
        )
    }

    // Split Confirmation Dialog
    if (showSplitConfirmDialog) {
        var splitTitle by remember(docTitle) { mutableStateOf("$docTitle (Part 2)") }
        var removeFromOriginal by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showSplitConfirmDialog = false },
            title = { Text("Extract ${selectedSplitIds.size} Pages") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = splitTitle,
                        onValueChange = { splitTitle = it },
                        label = { Text("New document title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { removeFromOriginal = !removeFromOriginal }
                    ) {
                        Checkbox(
                            checked = removeFromOriginal,
                            onCheckedChange = { removeFromOriginal = it }
                        )
                        Text(
                            text = "Remove extracted pages from original",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSplitPages(selectedSplitIds, splitTitle, removeFromOriginal)
                        showSplitConfirmDialog = false
                        isSplitMode = false
                        selectedSplitIds = emptySet()
                    }
                ) {
                    Text("Create PDF")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSplitConfirmDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Move to Exact Slot Dialog
    moveDialogPageIndex?.let { currentIdx ->
        AlertDialog(
            onDismissRequest = { moveDialogPageIndex = null },
            title = { Text("Move Page ${currentIdx + 1} to…") },
            text = {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(pages.size) { targetIdx ->
                        FilterChip(
                            selected = targetIdx == currentIdx,
                            onClick = {
                                onMovePage(currentIdx, targetIdx)
                                moveDialogPageIndex = null
                            },
                            label = { Text("Page ${targetIdx + 1}") }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { moveDialogPageIndex = null }) { Text("Close") }
            }
        )
    }

    if (showRenameDialog) {
        var draftTitle by remember(docTitle) { mutableStateOf(docTitle) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Document") },
            text = {
                OutlinedTextField(
                    value = draftTitle,
                    onValueChange = { draftTitle = it },
                    label = { Text("Document name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_document_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameDocument(draftTitle)
                        showRenameDialog = false
                    },
                    modifier = Modifier.testTag("rename_document_save")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PageSheetCard(
    page: ScanPageEntity,
    index: Int,
    totalPages: Int,
    isReorderMode: Boolean,
    isSplitMode: Boolean,
    isSelectedForSplit: Boolean,
    onToggleSplitSelection: () -> Unit,
    onCrop: () -> Unit,
    onEditFilters: () -> Unit,
    onMarkup: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onOpenMoveDialog: () -> Unit,
    onInsertAfter: () -> Unit,
    onDelete: () -> Unit
) {
    val preset = FilterPreset.fromName(page.filterPreset)
    val isCropped = !page.toCropQuad().isFullFrame()
    val hasMarkup = !page.toAnnotations().isEmpty

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = BorderStroke(
            width = if (isReorderMode || isSelectedForSplit) 2.5.dp else 1.dp,
            color = when {
                isSelectedForSplit -> MaterialTheme.colorScheme.tertiary
                isReorderMode -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (isReorderMode || isSelectedForSplit) 3.dp else 1.dp
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("page_card_${page.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.73f)
                    .clickable(
                        onClick = when {
                            isSplitMode -> onToggleSplitSelection
                            isReorderMode -> onOpenMoveDialog
                            else -> onEditFilters
                        }
                    )
            ) {
                FilteredPageImage(
                    imagePath = page.imagePath,
                    filterConfig = page.toFilterConfig(),
                    contentDescription = "Scanned page ${index + 1}",
                    maxDimension = 520,
                    modifier = Modifier.fillMaxSize()
                )

                // Top-left Monospace Page Number Pill
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.90f),
                    shape = RoundedCornerShape(bottomEnd = 10.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clickable(enabled = totalPages > 1 && !isSplitMode, onClick = onOpenMoveDialog)
                ) {
                    Text(
                        text = String.format("%02d", index + 1),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }

                // Split Selection Checkmark OR Filter/Markup Badge
                if (isSplitMode) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = if (isSelectedForSplit) "Selected" else "Not selected",
                        tint = if (isSelectedForSplit) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.outline.copy(alpha = 0.65f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(26.dp)
                    )
                } else if (hasMarkup || preset != FilterPreset.ORIGINAL || isCropped) {
                    val badgeText = when {
                        hasMarkup -> "MARKUP"
                        preset != FilterPreset.ORIGINAL -> preset.shortBadge
                        else -> "CROP"
                    }
                    Surface(
                        color = if (page.isAutoAdjusted) MaterialTheme.colorScheme.secondary
                        else MaterialTheme.colorScheme.tertiary,
                        shape = RoundedCornerShape(bottomStart = 10.dp),
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            when {
                isReorderMode -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onMoveLeft,
                            enabled = index > 0,
                            modifier = Modifier.testTag("move_left_${page.id}")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Move page earlier")
                        }
                        TextButton(
                            onClick = onOpenMoveDialog,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(text = "#${index + 1}", style = MaterialTheme.typography.labelMedium)
                        }
                        IconButton(
                            onClick = onMoveRight,
                            enabled = index < totalPages - 1,
                            modifier = Modifier.testTag("move_right_${page.id}")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Move page later")
                        }
                    }
                }
                isSplitMode -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onToggleSplitSelection)
                            .padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isSelectedForSplit) "Selected for Split" else "Tap to Select",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelectedForSplit) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                else -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onCrop,
                            modifier = Modifier.testTag("page_crop_${page.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Crop,
                                contentDescription = "Crop page ${index + 1}",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = onMarkup,
                            modifier = Modifier.testTag("page_markup_${page.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Draw,
                                contentDescription = "Sign and markup page ${index + 1}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = onInsertAfter,
                            modifier = Modifier.testTag("page_insert_after_${page.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AddPhotoAlternate,
                                contentDescription = "Insert page after page ${index + 1}",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("page_delete_${page.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Delete page ${index + 1}",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
