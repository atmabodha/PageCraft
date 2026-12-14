package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Approval
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FilterBAndW
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Rectangle
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.SavedSignatureEntity
import com.example.data.local.ScanPageEntity
import com.example.data.model.FilterPreset
import com.example.data.model.MarkupKind
import com.example.data.model.NormalizedPoint
import com.example.data.model.OverlayStamp
import com.example.data.model.PageAnnotations
import com.example.data.model.PageCropQuad
import com.example.data.model.PageFilterConfig
import com.example.imaging.DocumentImageProcessor
import com.example.ui.components.FilteredPageImage
import com.example.ui.components.InteractiveCropCanvas
import com.example.ui.components.InteractiveMarkupCanvas
import com.example.ui.components.SignaturePadDialog
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageEditorScreen(
    page: ScanPageEntity,
    pageNumber: Int,
    totalPages: Int,
    initialTab: Int = 1, // 0 = Crop, 1 = Filters, 2 = Adjust, 3 = Markup/Sign
    savedSignatures: List<SavedSignatureEntity>,
    onBack: () -> Unit,
    onSavePage: (ScanPageEntity) -> Unit,
    onApplyToAll: (ScanPageEntity) -> Unit,
    onExtractOcr: (ScanPageEntity) -> Unit,
    onCreateSignature: (List<List<NormalizedPoint>>, Int, (SavedSignatureEntity) -> Unit) -> Unit,
    onDeleteSignature: (SavedSignatureEntity) -> Unit
) {
    val scope = rememberCoroutineScope()

    var draftConfig by remember(page.id) { mutableStateOf(page.toFilterConfig()) }
    var selectedTab by remember(page.id, initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) }
    var compareOriginal by remember { mutableStateOf(false) }
    var previewCroppedResult by remember { mutableStateOf(false) }
    var cropStatusHint by remember { mutableStateOf<String?>(null) }
    var isProcessing by remember { mutableStateOf(false) }

    // Markup / Sign / Redact state
    var activeMarkupTool by remember { mutableStateOf(MarkupKind.HIGHLIGHT) }
    var activeHighlightColor by remember { mutableIntStateOf(Color(0xFFFFEB3B).toArgb()) }
    var activePenColor by remember { mutableIntStateOf(Color(0xFF162B4D).toArgb()) }
    var selectedOverlayId by remember { mutableStateOf<String?>(null) }
    var showSignatureDialog by remember { mutableStateOf(false) }

    val activeInkColor = if (activeMarkupTool == MarkupKind.HIGHLIGHT) activeHighlightColor else activePenColor

    val displayedConfig = if (compareOriginal) {
        PageFilterConfig(
            preset = FilterPreset.ORIGINAL,
            brightness = 0f,
            contrast = 1.0f,
            saturation = 1.0f,
            sharpness = 0f,
            rotationDegrees = draftConfig.rotationDegrees,
            isAutoAdjusted = false,
            cropQuad = PageCropQuad.FULL,
            annotations = PageAnnotations.EMPTY
        )
    } else {
        draftConfig
    }

    Scaffold(
        containerColor = Color(0xFF10141B),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color(0xFF10141B),
                        titleContentColor = Color.White,
                        navigationIconContentColor = Color.White,
                        actionIconContentColor = Color.White
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("editor_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to document"
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = when (selectedTab) {
                                    0 -> "Crop & Straighten"
                                    3 -> "Sign & Markup"
                                    else -> "Page Studio"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Page $pageNumber of $totalPages",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.65f)
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { onExtractOcr(page.withFilterConfig(draftConfig)) },
                            modifier = Modifier.testTag("editor_ocr_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.TextFields,
                                contentDescription = "Extract text (OCR)"
                            )
                        }
                        IconButton(
                            onClick = {
                                draftConfig = draftConfig.copy(
                                    rotationDegrees = (draftConfig.rotationDegrees + 90) % 360,
                                    cropQuad = draftConfig.cropQuad.rotated90Clockwise()
                                )
                            },
                            modifier = Modifier.testTag("editor_rotate_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.RotateRight,
                                contentDescription = "Rotate 90 degrees"
                            )
                        }
                        if (totalPages > 1 && (selectedTab == 1 || selectedTab == 2)) {
                            TextButton(
                                onClick = {
                                    val updated = page.withFilterConfig(draftConfig)
                                    onSavePage(updated)
                                    onApplyToAll(updated)
                                },
                                modifier = Modifier.testTag("editor_apply_all_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = null,
                                    tint = Color(0xFFA8C7FA),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "All",
                                    color = Color(0xFFA8C7FA),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                        Button(
                            onClick = {
                                onSavePage(page.withFilterConfig(draftConfig))
                                onBack()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = Color.White
                            ),
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            modifier = Modifier
                                .padding(end = 10.dp)
                                .testTag("editor_save_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                )
                if (isProcessing) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Main Viewport: Crop Canvas / Interactive Markup Canvas / Filtered Preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    selectedTab == 0 && !previewCroppedResult -> {
                        InteractiveCropCanvas(
                            imagePath = page.imagePath,
                            filterConfig = draftConfig,
                            cropQuad = draftConfig.cropQuad,
                            onCropQuadChange = { newQuad ->
                                cropStatusHint = null
                                draftConfig = draftConfig.copy(cropQuad = newQuad)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        )
                    }
                    selectedTab == 3 -> {
                        InteractiveMarkupCanvas(
                            imagePath = page.imagePath,
                            filterConfig = draftConfig,
                            annotations = draftConfig.annotations,
                            activeTool = activeMarkupTool,
                            activeInkColorArgb = activeInkColor,
                            selectedOverlayId = selectedOverlayId,
                            onSelectOverlay = { selectedOverlayId = it },
                            onAnnotationsChange = { newAnn ->
                                draftConfig = draftConfig.copy(annotations = newAnn)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        )
                    }
                    else -> {
                        FilteredPageImage(
                            imagePath = page.imagePath,
                            filterConfig = displayedConfig,
                            contentDescription = "Edited page preview",
                            maxDimension = 1080,
                            applyCrop = !compareOriginal,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                        )
                    }
                }

                // Floating Viewport Corner Pill
                if (selectedTab == 0) {
                    Surface(
                        onClick = { previewCroppedResult = !previewCroppedResult },
                        color = if (previewCroppedResult) MaterialTheme.colorScheme.tertiary
                        else Color.Black.copy(alpha = 0.68f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                            .testTag("crop_preview_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (previewCroppedResult) Icons.Filled.Crop else Icons.Filled.Visibility,
                                contentDescription = "Toggle cropped result preview",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (previewCroppedResult) "Edit Corners" else "Preview Crop",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                } else if (selectedTab == 1 || selectedTab == 2) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!draftConfig.cropQuad.isFullFrame() && !compareOriginal) {
                            Surface(
                                onClick = {
                                    draftConfig = draftConfig.copy(cropQuad = PageCropQuad.FULL)
                                    cropStatusHint = "Restored full uncropped photo."
                                },
                                color = Color.Black.copy(alpha = 0.68f),
                                shape = CircleShape,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                                modifier = Modifier.testTag("editor_reset_crop_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Fullscreen,
                                        contentDescription = "Reset crop to full photo",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Reset Crop",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = { compareOriginal = !compareOriginal },
                            color = if (compareOriginal) MaterialTheme.colorScheme.secondary
                            else Color.Black.copy(alpha = 0.65f),
                            shape = CircleShape,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                            modifier = Modifier.testTag("editor_compare_toggle")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Compare,
                                    contentDescription = "Toggle full original photo comparison",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (compareOriginal) "Original Photo" else "Compare",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Studio Controls Deck
            Surface(
                color = Color(0xFF181E27),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(top = 14.dp, bottom = 14.dp)
                ) {
                    // Mode Tabs Row: Crop | Filters | Adjust | Markup | Auto-Adjust
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            StudioModeChip(
                                selected = selectedTab == 0,
                                label = "Crop",
                                icon = Icons.Filled.Crop,
                                testTag = "editor_tab_crop",
                                onClick = {
                                    selectedTab = 0
                                    previewCroppedResult = false
                                    compareOriginal = false
                                }
                            )
                        }
                        item {
                            StudioModeChip(
                                selected = selectedTab == 1,
                                label = "Filters",
                                icon = Icons.Outlined.AutoFixHigh,
                                testTag = "editor_tab_filters",
                                onClick = {
                                    selectedTab = 1
                                    previewCroppedResult = false
                                }
                            )
                        }
                        item {
                            StudioModeChip(
                                selected = selectedTab == 2,
                                label = "Adjust",
                                icon = Icons.Filled.Tune,
                                testTag = "editor_tab_adjust",
                                onClick = {
                                    selectedTab = 2
                                    previewCroppedResult = false
                                }
                            )
                        }
                        item {
                            StudioModeChip(
                                selected = selectedTab == 3,
                                label = "Sign & Markup",
                                icon = Icons.Filled.Draw,
                                testTag = "editor_tab_markup",
                                onClick = {
                                    selectedTab = 3
                                    previewCroppedResult = false
                                    compareOriginal = false
                                }
                            )
                        }
                        item {
                            Button(
                                onClick = {
                                    scope.launch {
                                        isProcessing = true
                                        compareOriginal = false
                                        val effectiveQuad = if (draftConfig.cropQuad.isFullFrame()) {
                                            val detection = DocumentImageProcessor.detectDocumentQuad(
                                                imagePath = page.imagePath,
                                                rotationDegrees = draftConfig.rotationDegrees
                                            )
                                            if (detection.bordersDetected) {
                                                cropStatusHint = "Auto-cropped & balanced lighting — drag corners if needed."
                                            }
                                            detection.quad
                                        } else {
                                            draftConfig.cropQuad
                                        }
                                        val auto = DocumentImageProcessor.computeAutoAdjust(
                                            imagePath = page.imagePath,
                                            currentRotation = draftConfig.rotationDegrees,
                                            cropQuad = effectiveQuad
                                        ).copy(annotations = draftConfig.annotations)
                                        draftConfig = auto
                                        if (selectedTab == 0) {
                                            previewCroppedResult = true
                                        }
                                        isProcessing = false
                                    }
                                },
                                enabled = !isProcessing,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier.testTag("editor_auto_adjust_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.action_auto_adjust),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    Spacer(modifier = Modifier.height(12.dp))

                    when (selectedTab) {
                        0 -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = cropStatusHint
                                        ?: "Drag any corner to straighten tilted pages, or drag an edge handle to trim borders.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.76f)
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                isProcessing = true
                                                previewCroppedResult = false
                                                val detection = DocumentImageProcessor.detectDocumentQuad(
                                                    imagePath = page.imagePath,
                                                    rotationDegrees = draftConfig.rotationDegrees
                                                )
                                                if (detection.bordersDetected) {
                                                    draftConfig = draftConfig.copy(cropQuad = detection.quad)
                                                    cropStatusHint = "Document borders detected — drag corners to fine-tune."
                                                } else {
                                                    draftConfig = draftConfig.copy(cropQuad = PageCropQuad.FULL)
                                                    cropStatusHint = "Page fills the frame — showing full photo. Drag corners to crop manually."
                                                }
                                                isProcessing = false
                                            }
                                        },
                                        enabled = !isProcessing,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.tertiary,
                                            contentColor = Color.White
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(vertical = 12.dp),
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .testTag("editor_auto_crop_button")
                                    ) {
                                        Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Auto-Crop", style = MaterialTheme.typography.labelLarge)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            previewCroppedResult = false
                                            draftConfig = draftConfig.copy(cropQuad = PageCropQuad.FULL)
                                            cropStatusHint = "Reset to full uncropped photo."
                                        },
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                        shape = RoundedCornerShape(12.dp),
                                        contentPadding = PaddingValues(vertical = 12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_full_page_button")
                                    ) {
                                        Icon(Icons.Filled.Fullscreen, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Full Page", style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        1 -> {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(FilterPreset.entries, key = { it.name }) { preset ->
                                    val isSelected = draftConfig.preset == preset
                                    val previewConfig = remember(
                                        preset,
                                        draftConfig.rotationDegrees,
                                        draftConfig.cropQuad,
                                        draftConfig.annotations
                                    ) {
                                        PageFilterConfig(
                                            preset = preset,
                                            brightness = preset.defaultBrightness,
                                            contrast = preset.defaultContrast,
                                            saturation = preset.defaultSaturation,
                                            sharpness = preset.defaultSharpness,
                                            rotationDegrees = draftConfig.rotationDegrees,
                                            isAutoAdjusted = preset == FilterPreset.AUTO_ENHANCE,
                                            cropQuad = draftConfig.cropQuad,
                                            annotations = draftConfig.annotations
                                        )
                                    }
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                compareOriginal = false
                                                if (preset == FilterPreset.AUTO_ENHANCE) {
                                                    scope.launch {
                                                        isProcessing = true
                                                        draftConfig = DocumentImageProcessor.computeAutoAdjust(
                                                            imagePath = page.imagePath,
                                                            currentRotation = draftConfig.rotationDegrees,
                                                            cropQuad = draftConfig.cropQuad
                                                        ).copy(annotations = draftConfig.annotations)
                                                        isProcessing = false
                                                    }
                                                } else {
                                                    draftConfig = previewConfig
                                                }
                                            }
                                            .padding(4.dp)
                                            .testTag("preset_${preset.name.lowercase()}")
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 68.dp, height = 88.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .border(
                                                    width = if (isSelected) 2.5.dp else 1.dp,
                                                    color = if (isSelected) MaterialTheme.colorScheme.secondary
                                                    else Color.White.copy(alpha = 0.2f),
                                                    shape = RoundedCornerShape(10.dp)
                                                )
                                        ) {
                                            FilteredPageImage(
                                                imagePath = page.imagePath,
                                                filterConfig = previewConfig,
                                                contentDescription = preset.label,
                                                maxDimension = 180,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }

                        2 -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(224.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 18.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FilterBAndW,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.85f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Grayscale Mode",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Color.White
                                        )
                                        Switch(
                                            checked = draftConfig.saturation <= 0.02f,
                                            onCheckedChange = { enabled ->
                                                compareOriginal = false
                                                draftConfig = draftConfig.copy(
                                                    saturation = if (enabled) 0f else 1f,
                                                    preset = if (enabled) FilterPreset.GRAYSCALE else FilterPreset.ORIGINAL
                                                )
                                            },
                                            modifier = Modifier.testTag("editor_grayscale_switch")
                                        )
                                    }

                                    TextButton(
                                        onClick = {
                                            compareOriginal = false
                                            draftConfig = PageFilterConfig(
                                                rotationDegrees = draftConfig.rotationDegrees,
                                                cropQuad = draftConfig.cropQuad,
                                                annotations = draftConfig.annotations
                                            )
                                        },
                                        modifier = Modifier.testTag("editor_reset_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.RestartAlt,
                                            contentDescription = null,
                                            tint = Color(0xFFFF8A70),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Reset", color = Color(0xFFFF8A70))
                                    }
                                }

                                StudioSliderRow(
                                    label = "Brightness",
                                    valueLabel = "${if (draftConfig.brightness >= 0) "+" else ""}${draftConfig.brightness.roundToInt()}",
                                    value = draftConfig.brightness,
                                    range = -80f..80f,
                                    testTag = "slider_brightness",
                                    onValueChange = {
                                        compareOriginal = false
                                        draftConfig = draftConfig.copy(brightness = it)
                                    }
                                )

                                StudioSliderRow(
                                    label = "Contrast",
                                    valueLabel = "${(draftConfig.contrast * 100).roundToInt()}%",
                                    value = draftConfig.contrast,
                                    range = 0.5f..2.2f,
                                    testTag = "slider_contrast",
                                    onValueChange = {
                                        compareOriginal = false
                                        draftConfig = draftConfig.copy(contrast = it)
                                    }
                                )

                                StudioSliderRow(
                                    label = "Color Saturation",
                                    valueLabel = "${(draftConfig.saturation * 100).roundToInt()}%",
                                    value = draftConfig.saturation,
                                    range = 0f..1.6f,
                                    testTag = "slider_saturation",
                                    onValueChange = {
                                        compareOriginal = false
                                        draftConfig = draftConfig.copy(saturation = it)
                                    }
                                )

                                StudioSliderRow(
                                    label = "Text Crispness",
                                    valueLabel = "${(draftConfig.sharpness * 100).roundToInt()}%",
                                    value = draftConfig.sharpness,
                                    range = 0f..1f,
                                    testTag = "slider_sharpness",
                                    onValueChange = {
                                        compareOriginal = false
                                        draftConfig = draftConfig.copy(sharpness = it)
                                    }
                                )
                            }
                        }

                        else -> {
                            // Tab 3: Sign, Stamp, Highlight, Pen, Redact Controls
                            MarkupToolDeck(
                                activeTool = activeMarkupTool,
                                annotations = draftConfig.annotations,
                                selectedOverlayId = selectedOverlayId,
                                activeHighlightColor = activeHighlightColor,
                                activePenColor = activePenColor,
                                onSelectTool = { tool ->
                                    activeMarkupTool = tool
                                    if (tool == MarkupKind.SIGNATURE) {
                                        showSignatureDialog = true
                                    }
                                },
                                onHighlightColorSelected = { activeHighlightColor = it },
                                onPenColorSelected = { activePenColor = it },
                                onAddStamp = { label, colorArgb ->
                                    val stamp = OverlayStamp(
                                        id = "st_${UUID.randomUUID()}",
                                        isSignature = false,
                                        labelText = label,
                                        colorArgb = colorArgb,
                                        centerX = 0.5f,
                                        centerY = 0.78f,
                                        widthNorm = 0.34f,
                                        heightNorm = 0.085f
                                    )
                                    draftConfig = draftConfig.copy(
                                        annotations = draftConfig.annotations.copy(
                                            overlays = draftConfig.annotations.overlays + stamp
                                        )
                                    )
                                    selectedOverlayId = stamp.id
                                    activeMarkupTool = MarkupKind.STAMP
                                },
                                onResizeSelectedOverlay = { newWidthNorm ->
                                    val id = selectedOverlayId ?: return@MarkupToolDeck
                                    val updated = draftConfig.annotations.overlays.map { ov ->
                                        if (ov.id == id) {
                                            val ratio = ov.heightNorm / ov.widthNorm.coerceAtLeast(0.05f)
                                            ov.copy(
                                                widthNorm = newWidthNorm,
                                                heightNorm = (newWidthNorm * ratio).coerceIn(0.04f, 0.35f)
                                            )
                                        } else ov
                                    }
                                    draftConfig = draftConfig.copy(
                                        annotations = draftConfig.annotations.copy(overlays = updated)
                                    )
                                },
                                onDeleteSelectedOverlay = {
                                    val id = selectedOverlayId ?: return@MarkupToolDeck
                                    draftConfig = draftConfig.copy(
                                        annotations = draftConfig.annotations.copy(
                                            overlays = draftConfig.annotations.overlays.filterNot { it.id == id }
                                        )
                                    )
                                    selectedOverlayId = null
                                },
                                onUndoLast = {
                                    val ann = draftConfig.annotations
                                    val updated = when {
                                        ann.overlays.isNotEmpty() && (activeMarkupTool == MarkupKind.SIGNATURE || activeMarkupTool == MarkupKind.STAMP) ->
                                            ann.copy(overlays = ann.overlays.dropLast(1))
                                        ann.redactions.isNotEmpty() && activeMarkupTool == MarkupKind.REDACT ->
                                            ann.copy(redactions = ann.redactions.dropLast(1))
                                        ann.strokes.isNotEmpty() ->
                                            ann.copy(strokes = ann.strokes.dropLast(1))
                                        ann.redactions.isNotEmpty() ->
                                            ann.copy(redactions = ann.redactions.dropLast(1))
                                        ann.overlays.isNotEmpty() ->
                                            ann.copy(overlays = ann.overlays.dropLast(1))
                                        else -> ann
                                    }
                                    draftConfig = draftConfig.copy(annotations = updated)
                                },
                                onClearAll = {
                                    draftConfig = draftConfig.copy(annotations = PageAnnotations.EMPTY)
                                    selectedOverlayId = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSignatureDialog) {
        SignaturePadDialog(
            savedSignatures = savedSignatures,
            onDismiss = { showSignatureDialog = false },
            onSelectSaved = { saved ->
                val overlay = OverlayStamp(
                    id = "sig_${UUID.randomUUID()}",
                    isSignature = true,
                    imagePath = saved.imagePath,
                    centerX = 0.5f,
                    centerY = 0.78f,
                    widthNorm = 0.38f,
                    heightNorm = 0.14f
                )
                draftConfig = draftConfig.copy(
                    annotations = draftConfig.annotations.copy(
                        overlays = draftConfig.annotations.overlays + overlay
                    )
                )
                selectedOverlayId = overlay.id
                activeMarkupTool = MarkupKind.SIGNATURE
                showSignatureDialog = false
            },
            onDeleteSaved = onDeleteSignature,
            onSaveNewSignature = { strokes, colorArgb ->
                onCreateSignature(strokes, colorArgb) { saved ->
                    val overlay = OverlayStamp(
                        id = "sig_${UUID.randomUUID()}",
                        isSignature = true,
                        imagePath = saved.imagePath,
                        centerX = 0.5f,
                        centerY = 0.78f,
                        widthNorm = 0.38f,
                        heightNorm = 0.14f
                    )
                    draftConfig = draftConfig.copy(
                        annotations = draftConfig.annotations.copy(
                            overlays = draftConfig.annotations.overlays + overlay
                        )
                    )
                    selectedOverlayId = overlay.id
                    activeMarkupTool = MarkupKind.SIGNATURE
                    showSignatureDialog = false
                }
            }
        )
    }
}

@Composable
private fun StudioModeChip(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
        },
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = Color.White.copy(alpha = 0.78f),
            iconColor = Color.White.copy(alpha = 0.78f),
            selectedContainerColor = Color(0xFF283750),
            selectedLabelColor = Color.White,
            selectedLeadingIconColor = Color(0xFFA8C7FA)
        ),
        modifier = Modifier.testTag(testTag)
    )
}

@Composable
private fun MarkupToolDeck(
    activeTool: MarkupKind,
    annotations: PageAnnotations,
    selectedOverlayId: String?,
    activeHighlightColor: Int,
    activePenColor: Int,
    onSelectTool: (MarkupKind) -> Unit,
    onHighlightColorSelected: (Int) -> Unit,
    onPenColorSelected: (Int) -> Unit,
    onAddStamp: (label: String, colorArgb: Int) -> Unit,
    onResizeSelectedOverlay: (Float) -> Unit,
    onDeleteSelectedOverlay: () -> Unit,
    onUndoLast: () -> Unit,
    onClearAll: () -> Unit
) {
    val todayLabel = remember {
        SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date()).uppercase()
    }
    val highlightColors = remember {
        listOf(
            Color(0xFFFFEB3B).toArgb(), // Yellow
            Color(0xFF69F0AE).toArgb(), // Mint
            Color(0xFFFF80AB).toArgb()  // Rose
        )
    }
    val penColors = remember {
        listOf(
            Color(0xFF162B4D).toArgb(), // Navy
            Color(0xFFD94E34).toArgb(), // Vermilion
            Color(0xFF111111).toArgb()  // Black
        )
    }
    val selectedOverlay = annotations.overlays.firstOrNull { it.id == selectedOverlayId }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Primary Tool Bar
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            item {
                StudioModeChip(
                    selected = activeTool == MarkupKind.SIGNATURE,
                    label = "Sign",
                    icon = Icons.Filled.Draw,
                    testTag = "markup_tool_sign",
                    onClick = { onSelectTool(MarkupKind.SIGNATURE) }
                )
            }
            item {
                StudioModeChip(
                    selected = activeTool == MarkupKind.STAMP,
                    label = "Stamp",
                    icon = Icons.Filled.Approval,
                    testTag = "markup_tool_stamp",
                    onClick = { onSelectTool(MarkupKind.STAMP) }
                )
            }
            item {
                StudioModeChip(
                    selected = activeTool == MarkupKind.HIGHLIGHT,
                    label = "Highlight",
                    icon = Icons.Filled.Highlight,
                    testTag = "markup_tool_highlight",
                    onClick = { onSelectTool(MarkupKind.HIGHLIGHT) }
                )
            }
            item {
                StudioModeChip(
                    selected = activeTool == MarkupKind.PEN,
                    label = "Pen",
                    icon = Icons.Filled.Edit,
                    testTag = "markup_tool_pen",
                    onClick = { onSelectTool(MarkupKind.PEN) }
                )
            }
            item {
                StudioModeChip(
                    selected = activeTool == MarkupKind.REDACT,
                    label = "Redact",
                    icon = Icons.Filled.Rectangle,
                    testTag = "markup_tool_redact",
                    onClick = { onSelectTool(MarkupKind.REDACT) }
                )
            }
        }

        // Contextual Tool Sub-Controls
        when {
            selectedOverlay != null -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Size",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.8f)
                    )
                    Slider(
                        value = selectedOverlay.widthNorm.coerceIn(0.15f, 0.75f),
                        onValueChange = onResizeSelectedOverlay,
                        valueRange = 0.15f..0.75f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFFFF8A70)
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDeleteSelectedOverlay) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Remove selected stamp",
                            tint = Color(0xFFFF8A70)
                        )
                    }
                }
            }
            activeTool == MarkupKind.STAMP -> {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val stamps = listOf(
                        todayLabel to Color(0xFF162B4D).toArgb(),
                        "APPROVED" to Color(0xFF1E6F5C).toArgb(),
                        "SIGNED" to Color(0xFF162B4D).toArgb(),
                        "CONFIDENTIAL" to Color(0xFFB91C1C).toArgb()
                    )
                    items(stamps) { (label, colorArgb) ->
                        OutlinedButton(
                            onClick = { onAddStamp(label, colorArgb) },
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            activeTool == MarkupKind.HIGHLIGHT || activeTool == MarkupKind.PEN -> {
                val palette = if (activeTool == MarkupKind.HIGHLIGHT) highlightColors else penColors
                val current = if (activeTool == MarkupKind.HIGHLIGHT) activeHighlightColor else activePenColor
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        palette.forEach { argb ->
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (current == argb) 3.dp else 1.dp,
                                        color = if (current == argb) Color.White else Color.White.copy(alpha = 0.3f),
                                        shape = CircleShape
                                    )
                                    .clickable {
                                        if (activeTool == MarkupKind.HIGHLIGHT) onHighlightColorSelected(argb)
                                        else onPenColorSelected(argb)
                                    }
                            )
                        }
                    }
                    Text(
                        text = if (activeTool == MarkupKind.HIGHLIGHT) "Drag across lines to highlight"
                        else "Draw callouts directly on page",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
            }
            activeTool == MarkupKind.REDACT -> {
                Text(
                    text = "Drag across sensitive info (account numbers, addresses) to black it out permanently.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
            else -> {
                Text(
                    text = "Tap Sign to add a signature, then drag it anywhere on the page.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f)
                )
            }
        }

        // Undo / Clear Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (annotations.isEmpty) "No markups yet"
                else "${annotations.totalCount} ${if (annotations.totalCount == 1) "markup" else "markups"} on page",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(
                    onClick = onUndoLast,
                    enabled = !annotations.isEmpty,
                    modifier = Modifier.testTag("markup_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = null,
                        tint = if (!annotations.isEmpty) Color(0xFFA8C7FA) else Color.Gray,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Undo", color = if (!annotations.isEmpty) Color(0xFFA8C7FA) else Color.Gray)
                }
                TextButton(
                    onClick = onClearAll,
                    enabled = !annotations.isEmpty,
                    modifier = Modifier.testTag("markup_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.BorderColor,
                        contentDescription = null,
                        tint = if (!annotations.isEmpty) Color(0xFFFF8A70) else Color.Gray,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear", color = if (!annotations.isEmpty) Color(0xFFFF8A70) else Color.Gray)
                }
            }
        }
    }
}

@Composable
private fun StudioSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFA8C7FA)
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color(0xFFFF8A70),
                inactiveTrackColor = Color.White.copy(alpha = 0.18f)
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
