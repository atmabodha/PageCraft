package com.example.ui.components

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.DocumentWithPages
import com.example.data.model.PdfPageSize
import com.example.data.model.PdfQuality
import com.example.pdf.PdfExportEngine
import com.example.ui.PdfExportUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportPdfSheet(
    documentWithPages: DocumentWithPages,
    exportState: PdfExportUiState,
    onDismiss: () -> Unit,
    onGeneratePdf: (
        title: String,
        pageSize: PdfPageSize,
        quality: PdfQuality,
        watermarkText: String,
        showPageNumbers: Boolean
    ) -> Unit,
    onSaveToSafUri: (Uri) -> Unit
) {
    val context = LocalContext.current
    val doc = documentWithPages.document

    var filename by remember(doc.id) { mutableStateOf(doc.title) }
    var pageSize by remember(doc.id) { mutableStateOf(PdfPageSize.fromName(doc.pageSize)) }
    var quality by remember(doc.id) { mutableStateOf(PdfQuality.fromName(doc.quality)) }
    var watermarkText by remember(doc.id) { mutableStateOf(doc.watermarkText) }
    var showPageNumbers by remember(doc.id) { mutableStateOf(doc.showPageNumbers) }

    val watermarkPresets = remember { listOf("", "CONFIDENTIAL", "COPY", "DRAFT", "SAMPLE") }

    // Auto-build PDF cleanly whenever layout/stamp options change
    LaunchedEffect(doc.id, pageSize, quality, watermarkText, showPageNumbers) {
        onGeneratePdf(filename, pageSize, quality, watermarkText, showPageNumbers)
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            onSaveToSafUri(uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PictureAsPdf,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.export_sheet_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "${documentWithPages.pages.size} ${if (documentWithPages.pages.size == 1) "page" else "pages"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Filename Editor
            OutlinedTextField(
                value = filename,
                onValueChange = { filename = it },
                label = { Text("PDF File Name") },
                suffix = { Text(".pdf", style = MaterialTheme.typography.labelMedium) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("export_filename_input")
            )

            // Page Size & Quality Options
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Page Size",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdfPageSize.entries.forEach { size ->
                        FilterChip(
                            selected = pageSize == size,
                            onClick = { pageSize = size },
                            label = { Text(size.label) },
                            modifier = Modifier.testTag("export_size_${size.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "PDF Quality",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PdfQuality.entries.forEach { q ->
                        FilterChip(
                            selected = quality == q,
                            onClick = { quality = q },
                            label = { Text(q.label) },
                            modifier = Modifier.testTag("export_quality_${q.name.lowercase()}")
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    if (exportState is PdfExportUiState.Ready && filename.trim() != exportState.documentTitle) {
                        Button(
                            onClick = {
                                onGeneratePdf(filename, pageSize, quality, watermarkText, showPageNumbers)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Update", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Watermark & Page Numbers Controls
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Page Numbers",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Add \"Page 1 of ${documentWithPages.pages.size}\" footer",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = showPageNumbers,
                            onCheckedChange = { showPageNumbers = it },
                            modifier = Modifier.testTag("export_page_numbers_switch")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        text = "Diagonal Watermark",
                        style = MaterialTheme.typography.titleSmall
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(watermarkPresets) { preset ->
                            FilterChip(
                                selected = watermarkText.equals(preset, ignoreCase = true),
                                onClick = { watermarkText = preset },
                                label = { Text(if (preset.isEmpty()) "None" else preset) },
                                modifier = Modifier.testTag("watermark_preset_${preset.ifEmpty { "none" }.lowercase()}")
                            )
                        }
                    }
                    OutlinedTextField(
                        value = watermarkText,
                        onValueChange = { watermarkText = it.take(28) },
                        placeholder = { Text("Custom watermark (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_watermark_input")
                    )
                }
            }

            // Generation Status Banner
            when (exportState) {
                is PdfExportUiState.Idle,
                is PdfExportUiState.Generating -> {
                    val progressText = if (exportState is PdfExportUiState.Generating) {
                        "Rendering page ${exportState.currentPage} of ${exportState.totalPages}…"
                    } else {
                        "Preparing multi-page PDF…"
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp
                            )
                            Text(
                                text = progressText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
                is PdfExportUiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = exportState.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
                is PdfExportUiState.Ready -> {
                    val pdfFile = exportState.result.file
                    val safeTitle = PdfExportEngine.sanitizeFilename(filename.ifBlank { exportState.documentTitle })

                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$safeTitle.pdf",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${exportState.result.pageCount} pages • ${
                                        PdfExportEngine.formatFileSize(exportState.result.fileSizeBytes)
                                    } • ${pageSize.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                                )
                            }
                            Surface(
                                onClick = {
                                    val opened = PdfExportEngine.openPdfPreview(context, pdfFile)
                                    if (!opened) {
                                        Toast.makeText(
                                            context,
                                            "No PDF viewer app found on this device.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                modifier = Modifier.testTag("export_preview_pdf_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.OpenInNew,
                                        contentDescription = "Preview PDF",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Open",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Text(
                        text = "Cloud Storage & Device",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = { createDocumentLauncher.launch("$safeTitle.pdf") },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 14.dp, horizontal = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_save_cloud_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.Start) {
                            Text(
                                text = stringResource(R.string.export_save_cloud),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                text = stringResource(R.string.export_save_cloud_sub),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                            )
                        }
                    }

                    Text(
                        text = "Quick Share",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ShareActionTile(
                            icon = Icons.Filled.CloudUpload,
                            label = stringResource(R.string.export_google_drive),
                            tint = Color(0xFF1A73E8),
                            testTag = "export_google_drive_tile",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val direct = PdfExportEngine.sharePdfToGoogleDrive(context, pdfFile, safeTitle)
                                if (!direct) {
                                    Toast.makeText(
                                        context,
                                        "Google Drive app not installed — opened share sheet",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                        ShareActionTile(
                            icon = Icons.Outlined.Chat,
                            label = stringResource(R.string.export_whatsapp),
                            tint = Color(0xFF1F9D55),
                            testTag = "export_whatsapp_tile",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val direct = PdfExportEngine.sharePdfToWhatsApp(context, pdfFile, safeTitle)
                                if (!direct) {
                                    Toast.makeText(
                                        context,
                                        "WhatsApp not installed — opened share sheet",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                        ShareActionTile(
                            icon = Icons.Filled.Email,
                            label = stringResource(R.string.export_email),
                            tint = MaterialTheme.colorScheme.secondary,
                            testTag = "export_email_tile",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                PdfExportEngine.sharePdfViaEmail(context, pdfFile, safeTitle)
                            }
                        )
                        ShareActionTile(
                            icon = Icons.Filled.Share,
                            label = stringResource(R.string.export_more_apps),
                            tint = MaterialTheme.colorScheme.primary,
                            testTag = "export_more_tile",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                PdfExportEngine.sharePdfGeneral(context, pdfFile, safeTitle)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShareActionTile(
    icon: ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
