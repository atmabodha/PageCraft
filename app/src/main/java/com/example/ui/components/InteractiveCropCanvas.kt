package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.PageCropQuad
import com.example.data.model.PageFilterConfig
import com.example.imaging.DocumentImageProcessor
import kotlin.math.hypot
import kotlin.math.min

private enum class CropHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_RIGHT,
    BOTTOM_LEFT,
    EDGE_TOP,
    EDGE_RIGHT,
    EDGE_BOTTOM,
    EDGE_LEFT
}

@Composable
fun InteractiveCropCanvas(
    imagePath: String,
    filterConfig: PageFilterConfig,
    cropQuad: PageCropQuad,
    onCropQuadChange: (PageCropQuad) -> Unit,
    modifier: Modifier = Modifier
) {
    val uncroppedKey = remember(imagePath, filterConfig) {
        "$imagePath|${filterConfig.cacheKey(includeCrop = false)}|1080"
    }
    var uncroppedBitmap by remember(imagePath) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uncroppedKey) {
        uncroppedBitmap = DocumentImageProcessor.loadProcessedPreview(
            imagePath = imagePath,
            config = filterConfig,
            maxDimension = 1080,
            applyCrop = false
        )
    }

    val currentQuad by rememberUpdatedState(cropQuad)
    val currentOnChange by rememberUpdatedState(onCropQuadChange)
    val accentColor = MaterialTheme.colorScheme.secondary
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .background(Color(0xFF0D1117))
            .testTag("interactive_crop_canvas"),
        contentAlignment = Alignment.Center
    ) {
        val bmp = uncroppedBitmap
        if (bmp == null || bmp.isRecycled) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.5.dp,
                color = accentColor
            )
            return@BoxWithConstraints
        }

        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }

        val scale = min(
            containerWidthPx / bmp.width.toFloat(),
            containerHeightPx / bmp.height.toFloat()
        )
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val imgLeft = (containerWidthPx - drawW) / 2f
        val imgTop = (containerHeightPx - drawH) / 2f
        val imageRect = Rect(imgLeft, imgTop, imgLeft + drawW, imgTop + drawH)

        var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
        val hitRadiusPx = with(density) { 36.dp.toPx() }

        Box(modifier = Modifier.fillMaxSize()) {
            // Render the uncropped document image inside the exact fitted rect
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Uncropped page for manual corner adjustment",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF0D1117))
            )

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(imageRect) {
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                activeHandle = findNearestHandle(
                                    touch = startOffset,
                                    quad = currentQuad,
                                    rect = imageRect,
                                    maxDistancePx = hitRadiusPx
                                )
                            },
                            onDragEnd = { activeHandle = null },
                            onDragCancel = { activeHandle = null },
                            onDrag = { change, dragAmount ->
                                val handle = activeHandle ?: return@detectDragGestures
                                change.consume()
                                val dx = dragAmount.x / imageRect.width.coerceAtLeast(1f)
                                val dy = dragAmount.y / imageRect.height.coerceAtLeast(1f)
                                val updated = updateQuadWithDrag(currentQuad, handle, dx, dy)
                                currentOnChange(updated)
                            }
                        )
                    }
            ) {
                // Re-compute exact image rect inside DrawScope to guarantee 1:1 pixel match with ContentScale.Fit
                val fitScale = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                val actualW = bmp.width * fitScale
                val actualH = bmp.height * fitScale
                val left = (size.width - actualW) / 2f
                val top = (size.height - actualH) / 2f
                val drawRect = Rect(left, top, left + actualW, top + actualH)

                val tl = toScreenOffset(currentQuad.topLeftX, currentQuad.topLeftY, drawRect)
                val tr = toScreenOffset(currentQuad.topRightX, currentQuad.topRightY, drawRect)
                val br = toScreenOffset(currentQuad.bottomRightX, currentQuad.bottomRightY, drawRect)
                val bl = toScreenOffset(currentQuad.bottomLeftX, currentQuad.bottomLeftY, drawRect)

                val quadPath = Path().apply {
                    moveTo(tl.x, tl.y)
                    lineTo(tr.x, tr.y)
                    lineTo(br.x, br.y)
                    lineTo(bl.x, bl.y)
                    close()
                }

                // Dim outside the selected crop region
                clipPath(quadPath, clipOp = ClipOp.Difference) {
                    drawRect(color = Color.Black.copy(alpha = 0.56f))
                }

                // Perspective-interpolated 3x3 drafting grid inside the crop quadrilateral
                val gridColor = Color.White.copy(alpha = 0.30f)
                val gridStroke = 1.dp.toPx()
                for (i in 1..2) {
                    val t = i / 3f
                    val topPt = lerpOffset(tl, tr, t)
                    val bottomPt = lerpOffset(bl, br, t)
                    drawLine(gridColor, topPt, bottomPt, strokeWidth = gridStroke)

                    val leftPt = lerpOffset(tl, bl, t)
                    val rightPt = lerpOffset(tr, br, t)
                    drawLine(gridColor, leftPt, rightPt, strokeWidth = gridStroke)
                }

                // Crisp polygon outline
                drawPath(
                    path = quadPath,
                    color = accentColor,
                    style = Stroke(
                        width = 2.5.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                // Edge Midpoint Handles (pill markers)
                val edgeHandles = listOf(
                    CropHandle.EDGE_TOP to lerpOffset(tl, tr, 0.5f),
                    CropHandle.EDGE_RIGHT to lerpOffset(tr, br, 0.5f),
                    CropHandle.EDGE_BOTTOM to lerpOffset(bl, br, 0.5f),
                    CropHandle.EDGE_LEFT to lerpOffset(tl, bl, 0.5f)
                )
                edgeHandles.forEach { (handle, pt) ->
                    val isDragging = activeHandle == handle
                    val r = if (isDragging) 8.dp.toPx() else 6.dp.toPx()
                    drawCircle(color = Color.White, radius = r, center = pt)
                    drawCircle(
                        color = accentColor,
                        radius = r,
                        center = pt,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                // 4 Corner Handles (bold tactile grips)
                val corners = listOf(
                    CropHandle.TOP_LEFT to tl,
                    CropHandle.TOP_RIGHT to tr,
                    CropHandle.BOTTOM_RIGHT to br,
                    CropHandle.BOTTOM_LEFT to bl
                )
                corners.forEach { (handle, pt) ->
                    val isDragging = activeHandle == handle
                    val outerR = if (isDragging) 17.dp.toPx() else 12.dp.toPx()
                    if (isDragging) {
                        drawCircle(
                            color = accentColor.copy(alpha = 0.28f),
                            radius = 28.dp.toPx(),
                            center = pt
                        )
                    }
                    drawCircle(color = Color.White, radius = outerR, center = pt)
                    drawCircle(
                        color = accentColor,
                        radius = outerR,
                        center = pt,
                        style = Stroke(width = 3.dp.toPx())
                    )
                    drawCircle(
                        color = accentColor,
                        radius = 3.5.dp.toPx(),
                        center = pt
                    )
                }
            }
        }
    }
}

private fun toScreenOffset(nx: Float, ny: Float, rect: Rect): Offset =
    Offset(rect.left + nx * rect.width, rect.top + ny * rect.height)

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

private fun findNearestHandle(
    touch: Offset,
    quad: PageCropQuad,
    rect: Rect,
    maxDistancePx: Float
): CropHandle? {
    val tl = toScreenOffset(quad.topLeftX, quad.topLeftY, rect)
    val tr = toScreenOffset(quad.topRightX, quad.topRightY, rect)
    val br = toScreenOffset(quad.bottomRightX, quad.bottomRightY, rect)
    val bl = toScreenOffset(quad.bottomLeftX, quad.bottomLeftY, rect)

    // Prioritize corners slightly over edges when close
    val candidates = listOf(
        CropHandle.TOP_LEFT to tl,
        CropHandle.TOP_RIGHT to tr,
        CropHandle.BOTTOM_RIGHT to br,
        CropHandle.BOTTOM_LEFT to bl,
        CropHandle.EDGE_TOP to lerpOffset(tl, tr, 0.5f),
        CropHandle.EDGE_RIGHT to lerpOffset(tr, br, 0.5f),
        CropHandle.EDGE_BOTTOM to lerpOffset(bl, br, 0.5f),
        CropHandle.EDGE_LEFT to lerpOffset(tl, bl, 0.5f)
    )

    var bestHandle: CropHandle? = null
    var bestDist = maxDistancePx
    for ((handle, pt) in candidates) {
        val d = hypot(touch.x - pt.x, touch.y - pt.y)
        if (d < bestDist) {
            bestDist = d
            bestHandle = handle
        }
    }
    return bestHandle
}

private fun updateQuadWithDrag(
    q: PageCropQuad,
    handle: CropHandle,
    dx: Float,
    dy: Float
): PageCropQuad {
    val minGap = 0.12f
    return when (handle) {
        CropHandle.TOP_LEFT -> {
            val maxX = min(q.topRightX, q.bottomRightX) - minGap
            val maxY = min(q.bottomLeftY, q.bottomRightY) - minGap
            q.copy(
                topLeftX = (q.topLeftX + dx).coerceIn(0f, maxX.coerceAtLeast(0f)),
                topLeftY = (q.topLeftY + dy).coerceIn(0f, maxY.coerceAtLeast(0f))
            )
        }
        CropHandle.TOP_RIGHT -> {
            val minX = maxOf(q.topLeftX, q.bottomLeftX) + minGap
            val maxY = min(q.bottomRightY, q.bottomLeftY) - minGap
            q.copy(
                topRightX = (q.topRightX + dx).coerceIn(minX.coerceAtMost(1f), 1f),
                topRightY = (q.topRightY + dy).coerceIn(0f, maxY.coerceAtLeast(0f))
            )
        }
        CropHandle.BOTTOM_RIGHT -> {
            val minX = maxOf(q.bottomLeftX, q.topLeftX) + minGap
            val minY = maxOf(q.topRightY, q.topLeftY) + minGap
            q.copy(
                bottomRightX = (q.bottomRightX + dx).coerceIn(minX.coerceAtMost(1f), 1f),
                bottomRightY = (q.bottomRightY + dy).coerceIn(minY.coerceAtMost(1f), 1f)
            )
        }
        CropHandle.BOTTOM_LEFT -> {
            val maxX = min(q.bottomRightX, q.topRightX) - minGap
            val minY = maxOf(q.topLeftY, q.topRightY) + minGap
            q.copy(
                bottomLeftX = (q.bottomLeftX + dx).coerceIn(0f, maxX.coerceAtLeast(0f)),
                bottomLeftY = (q.bottomLeftY + dy).coerceIn(minY.coerceAtMost(1f), 1f)
            )
        }
        CropHandle.EDGE_TOP -> {
            val newTlY = (q.topLeftY + dy).coerceIn(0f, (q.bottomLeftY - minGap).coerceAtLeast(0f))
            val newTrY = (q.topRightY + dy).coerceIn(0f, (q.bottomRightY - minGap).coerceAtLeast(0f))
            q.copy(topLeftY = newTlY, topRightY = newTrY)
        }
        CropHandle.EDGE_BOTTOM -> {
            val newBlY = (q.bottomLeftY + dy).coerceIn((q.topLeftY + minGap).coerceAtMost(1f), 1f)
            val newBrY = (q.bottomRightY + dy).coerceIn((q.topRightY + minGap).coerceAtMost(1f), 1f)
            q.copy(bottomLeftY = newBlY, bottomRightY = newBrY)
        }
        CropHandle.EDGE_LEFT -> {
            val newTlX = (q.topLeftX + dx).coerceIn(0f, (q.topRightX - minGap).coerceAtLeast(0f))
            val newBlX = (q.bottomLeftX + dx).coerceIn(0f, (q.bottomRightX - minGap).coerceAtLeast(0f))
            q.copy(topLeftX = newTlX, bottomLeftX = newBlX)
        }
        CropHandle.EDGE_RIGHT -> {
            val newTrX = (q.topRightX + dx).coerceIn((q.topLeftX + minGap).coerceAtMost(1f), 1f)
            val newBrX = (q.bottomRightX + dx).coerceIn((q.bottomLeftX + minGap).coerceAtMost(1f), 1f)
            q.copy(topRightX = newTrX, bottomRightX = newBrX)
        }
    }
}
