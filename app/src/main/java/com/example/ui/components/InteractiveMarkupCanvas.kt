package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.model.MarkupKind
import com.example.data.model.NormalizedPoint
import com.example.data.model.OverlayStamp
import com.example.data.model.PageAnnotations
import com.example.data.model.PageFilterConfig
import com.example.data.model.RedactionRect
import com.example.data.model.StrokeAnnotation
import com.example.imaging.DocumentImageProcessor
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun InteractiveMarkupCanvas(
    imagePath: String,
    filterConfig: PageFilterConfig,
    annotations: PageAnnotations,
    activeTool: MarkupKind,
    activeInkColorArgb: Int,
    selectedOverlayId: String?,
    onSelectOverlay: (String?) -> Unit,
    onAnnotationsChange: (PageAnnotations) -> Unit,
    modifier: Modifier = Modifier
) {
    val baseKey = remember(imagePath, filterConfig) {
        "$imagePath|${filterConfig.cacheKey(includeCrop = true, includeAnnotations = false)}|1080"
    }
    var baseBitmap by remember(imagePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(baseKey) {
        baseBitmap = DocumentImageProcessor.loadProcessedPreview(
            imagePath = imagePath,
            config = filterConfig,
            maxDimension = 1080,
            applyCrop = true,
            applyAnnotations = false
        )
    }

    // Cache decoded signature bitmaps for crisp live dragging
    val signatureBitmaps = remember(annotations.overlays) {
        annotations.overlays
            .filter { it.isSignature && !it.imagePath.isNullOrBlank() }
            .associate { overlay ->
                val path = overlay.imagePath!!
                val file = File(path)
                overlay.id to if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
            }
    }

    val currentAnnotations by rememberUpdatedState(annotations)
    val currentTool by rememberUpdatedState(activeTool)
    val currentColor by rememberUpdatedState(activeInkColorArgb)
    val currentSelectedId by rememberUpdatedState(selectedOverlayId)
    val currentOnSelect by rememberUpdatedState(onSelectOverlay)
    val currentOnChange by rememberUpdatedState(onAnnotationsChange)

    var draftStrokePoints by remember { mutableStateOf<List<NormalizedPoint>>(emptyList()) }
    var draftRedactStart by remember { mutableStateOf<NormalizedPoint?>(null) }
    var draftRedactEnd by remember { mutableStateOf<NormalizedPoint?>(null) }
    var draggingOverlayId by remember { mutableStateOf<String?>(null) }

    val density = LocalDensity.current
    val accentColor = MaterialTheme.colorScheme.secondary

    BoxWithConstraints(
        modifier = modifier
            .background(Color(0xFF0D1117))
            .testTag("interactive_markup_canvas"),
        contentAlignment = Alignment.Center
    ) {
        val bmp = baseBitmap
        if (bmp == null || bmp.isRecycled) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.5.dp,
                color = accentColor
            )
            return@BoxWithConstraints
        }

        val containerW = with(density) { maxWidth.toPx() }
        val containerH = with(density) { maxHeight.toPx() }
        val fitScale = min(containerW / bmp.width.toFloat(), containerH / bmp.height.toFloat())
        val drawW = bmp.width * fitScale
        val drawH = bmp.height * fitScale
        val imgLeft = (containerW - drawW) / 2f
        val imgTop = (containerH - drawH) / 2f
        val imageRect = Rect(imgLeft, imgTop, imgLeft + drawW, imgTop + drawH)

        fun toNorm(offset: Offset): NormalizedPoint = NormalizedPoint(
            x = ((offset.x - imageRect.left) / imageRect.width.coerceAtLeast(1f)).coerceIn(0f, 1f),
            y = ((offset.y - imageRect.top) / imageRect.height.coerceAtLeast(1f)).coerceIn(0f, 1f)
        )

        Box(modifier = Modifier.fillMaxSize()) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Page markup canvas",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(imageRect) {
                        detectTapGestures { tapOffset ->
                            val pt = toNorm(tapOffset)
                            val hit = hitTestOverlay(pt, currentAnnotations.overlays)
                            currentOnSelect(hit?.id)
                        }
                    }
                    .pointerInput(imageRect) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                val pt = toNorm(startOffset)
                                val hit = hitTestOverlay(pt, currentAnnotations.overlays)
                                if (hit != null && (currentTool == MarkupKind.SIGNATURE || currentTool == MarkupKind.STAMP || hit.id == currentSelectedId)) {
                                    draggingOverlayId = hit.id
                                    currentOnSelect(hit.id)
                                } else {
                                    draggingOverlayId = null
                                    when (currentTool) {
                                        MarkupKind.HIGHLIGHT, MarkupKind.PEN -> {
                                            currentOnSelect(null)
                                            draftStrokePoints = listOf(pt)
                                        }
                                        MarkupKind.REDACT -> {
                                            currentOnSelect(null)
                                            draftRedactStart = pt
                                            draftRedactEnd = pt
                                        }
                                        MarkupKind.SIGNATURE, MarkupKind.STAMP -> {
                                            val fallback = currentAnnotations.overlays.lastOrNull()
                                            if (fallback != null) {
                                                draggingOverlayId = fallback.id
                                                currentOnSelect(fallback.id)
                                            }
                                        }
                                    }
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val dragId = draggingOverlayId
                                if (dragId != null) {
                                    val dx = dragAmount.x / imageRect.width.coerceAtLeast(1f)
                                    val dy = dragAmount.y / imageRect.height.coerceAtLeast(1f)
                                    val updatedOverlays = currentAnnotations.overlays.map { ov ->
                                        if (ov.id == dragId) {
                                            ov.copy(
                                                centerX = (ov.centerX + dx).coerceIn(0.06f, 0.94f),
                                                centerY = (ov.centerY + dy).coerceIn(0.06f, 0.94f)
                                            )
                                        } else {
                                            ov
                                        }
                                    }
                                    currentOnChange(currentAnnotations.copy(overlays = updatedOverlays))
                                } else {
                                    val pt = toNorm(change.position)
                                    when (currentTool) {
                                        MarkupKind.HIGHLIGHT, MarkupKind.PEN -> {
                                            draftStrokePoints = draftStrokePoints + pt
                                        }
                                        MarkupKind.REDACT -> {
                                            draftRedactEnd = pt
                                        }
                                        else -> Unit
                                    }
                                }
                            },
                            onDragEnd = {
                                if (draggingOverlayId != null) {
                                    draggingOverlayId = null
                                    return@detectDragGestures
                                }
                                when (currentTool) {
                                    MarkupKind.HIGHLIGHT, MarkupKind.PEN -> {
                                        if (draftStrokePoints.isNotEmpty()) {
                                            val stroke = StrokeAnnotation(
                                                isHighlighter = currentTool == MarkupKind.HIGHLIGHT,
                                                colorArgb = currentColor,
                                                widthNorm = if (currentTool == MarkupKind.HIGHLIGHT) 0.042f else 0.0085f,
                                                points = draftStrokePoints
                                            )
                                            currentOnChange(
                                                currentAnnotations.copy(
                                                    strokes = currentAnnotations.strokes + stroke
                                                )
                                            )
                                        }
                                        draftStrokePoints = emptyList()
                                    }
                                    MarkupKind.REDACT -> {
                                        val s = draftRedactStart
                                        val e = draftRedactEnd
                                        if (s != null && e != null && (kotlin.math.abs(e.x - s.x) > 0.015f || kotlin.math.abs(e.y - s.y) > 0.015f)) {
                                            val box = RedactionRect(
                                                left = min(s.x, e.x),
                                                top = min(s.y, e.y),
                                                right = max(s.x, e.x),
                                                bottom = max(s.y, e.y)
                                            )
                                            currentOnChange(
                                                currentAnnotations.copy(
                                                    redactions = currentAnnotations.redactions + box
                                                )
                                            )
                                        }
                                        draftRedactStart = null
                                        draftRedactEnd = null
                                    }
                                    else -> Unit
                                }
                            },
                            onDragCancel = {
                                draggingOverlayId = null
                                draftStrokePoints = emptyList()
                                draftRedactStart = null
                                draftRedactEnd = null
                            }
                        )
                    }
            ) {
                val scale = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                val aw = bmp.width * scale
                val ah = bmp.height * scale
                val left = (size.width - aw) / 2f
                val top = (size.height - ah) / 2f
                val baseDim = min(aw, ah)

                fun sx(nx: Float) = left + nx * aw
                fun sy(ny: Float) = top + ny * ah

                // 1. Committed & draft strokes
                val allStrokes = buildList {
                    addAll(currentAnnotations.strokes)
                    if (draftStrokePoints.isNotEmpty()) {
                        add(
                            StrokeAnnotation(
                                isHighlighter = currentTool == MarkupKind.HIGHLIGHT,
                                colorArgb = currentColor,
                                widthNorm = if (currentTool == MarkupKind.HIGHLIGHT) 0.042f else 0.0085f,
                                points = draftStrokePoints
                            )
                        )
                    }
                }
                allStrokes.forEach { stroke ->
                    if (stroke.points.isEmpty()) return@forEach
                    val rawColor = Color(stroke.colorArgb)
                    val drawColor = if (stroke.isHighlighter) rawColor.copy(alpha = 0.38f) else rawColor
                    val sw = (stroke.widthNorm * baseDim).coerceAtLeast(3f)
                    if (stroke.points.size == 1) {
                        drawCircle(
                            color = drawColor,
                            radius = sw / 2f,
                            center = Offset(sx(stroke.points[0].x), sy(stroke.points[0].y))
                        )
                    } else {
                        val path = Path().apply {
                            moveTo(sx(stroke.points[0].x), sy(stroke.points[0].y))
                            for (i in 1 until stroke.points.size) {
                                lineTo(sx(stroke.points[i].x), sy(stroke.points[i].y))
                            }
                        }
                        drawPath(
                            path = path,
                            color = drawColor,
                            style = Stroke(
                                width = sw,
                                cap = if (stroke.isHighlighter) StrokeCap.Square else StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }

                // 2. Solid Opaque Blackout Redactions
                currentAnnotations.redactions.forEach { box ->
                    val rLeft = sx(min(box.left, box.right))
                    val rTop = sy(min(box.top, box.bottom))
                    val rW = (sx(max(box.left, box.right)) - rLeft).coerceAtLeast(2f)
                    val rH = (sy(max(box.top, box.bottom)) - rTop).coerceAtLeast(2f)
                    drawRect(
                        color = Color.Black,
                        topLeft = Offset(rLeft, rTop),
                        size = Size(rW, rH)
                    )
                }

                // Live draft redaction preview
                val rs = draftRedactStart
                val re = draftRedactEnd
                if (rs != null && re != null) {
                    val rLeft = sx(min(rs.x, re.x))
                    val rTop = sy(min(rs.y, re.y))
                    val rW = (sx(max(rs.x, re.x)) - rLeft).coerceAtLeast(2f)
                    val rH = (sy(max(rs.y, re.y)) - rTop).coerceAtLeast(2f)
                    drawRect(
                        color = Color.Black.copy(alpha = 0.85f),
                        topLeft = Offset(rLeft, rTop),
                        size = Size(rW, rH)
                    )
                    drawRect(
                        color = accentColor,
                        topLeft = Offset(rLeft, rTop),
                        size = Size(rW, rH),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                    )
                }

                // 3. Placed Signatures & Text/Date Stamps
                currentAnnotations.overlays.forEach { overlay ->
                    val boxW = overlay.widthNorm * aw
                    val boxH = overlay.heightNorm * ah
                    val boxLeft = sx(overlay.centerX) - boxW / 2f
                    val boxTop = sy(overlay.centerY) - boxH / 2f

                    if (overlay.isSignature) {
                        val sigBmp = signatureBitmaps[overlay.id]
                        if (sigBmp != null && !sigBmp.isRecycled) {
                            val sigScale = min(boxW / sigBmp.width.toFloat(), boxH / sigBmp.height.toFloat())
                            val dw = (sigBmp.width * sigScale).roundToInt().coerceAtLeast(1)
                            val dh = (sigBmp.height * sigScale).roundToInt().coerceAtLeast(1)
                            val dl = (sx(overlay.centerX) - dw / 2f).roundToInt()
                            val dt = (sy(overlay.centerY) - dh / 2f).roundToInt()
                            drawImage(
                                image = sigBmp.asImageBitmap(),
                                dstOffset = IntOffset(dl, dt),
                                dstSize = IntSize(dw, dh)
                            )
                        }
                    } else if (!overlay.labelText.isNullOrBlank()) {
                        val stampColor = Color(overlay.colorArgb)
                        val radius = (baseDim * 0.014f).coerceAtLeast(6f)
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.86f),
                            topLeft = Offset(boxLeft, boxTop),
                            size = Size(boxW, boxH),
                            cornerRadius = CornerRadius(radius, radius)
                        )
                        drawRoundRect(
                            color = stampColor,
                            topLeft = Offset(boxLeft, boxTop),
                            size = Size(boxW, boxH),
                            cornerRadius = CornerRadius(radius, radius),
                            style = Stroke(width = (baseDim * 0.0045f).coerceAtLeast(2f))
                        )
                        val nativePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = overlay.colorArgb
                            textAlign = android.graphics.Paint.Align.CENTER
                            isFakeBoldText = true
                            typeface = android.graphics.Typeface.MONOSPACE
                            textSize = (boxH * 0.44f)
                                .coerceAtMost((boxW * 0.86f) / (overlay.labelText.length.coerceAtLeast(4) * 0.62f))
                        }
                        val fm = nativePaint.fontMetrics
                        val textY = boxTop + boxH / 2f - (fm.ascent + fm.descent) / 2f
                        drawContext.canvas.nativeCanvas.drawText(
                            overlay.labelText,
                            boxLeft + boxW / 2f,
                            textY,
                            nativePaint
                        )
                    }

                    // Active selection dashed box around dragged/selected signature or stamp
                    if (overlay.id == currentSelectedId) {
                        drawRect(
                            color = accentColor,
                            topLeft = Offset(boxLeft - 4.dp.toPx(), boxTop - 4.dp.toPx()),
                            size = Size(boxW + 8.dp.toPx(), boxH + 8.dp.toPx()),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                            )
                        )
                    }
                }
            }
        }
    }
}

private fun hitTestOverlay(pt: NormalizedPoint, overlays: List<OverlayStamp>): OverlayStamp? {
    for (ov in overlays.asReversed()) {
        val halfW = (ov.widthNorm / 2f).coerceAtLeast(0.08f)
        val halfH = (ov.heightNorm / 2f).coerceAtLeast(0.06f)
        if (pt.x in (ov.centerX - halfW)..(ov.centerX + halfW) &&
            pt.y in (ov.centerY - halfH)..(ov.centerY + halfH)
        ) {
            return ov
        }
    }
    return null
}
