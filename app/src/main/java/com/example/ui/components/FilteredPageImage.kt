package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.data.model.PageFilterConfig
import com.example.imaging.DocumentImageProcessor

@Composable
fun FilteredPageImage(
    imagePath: String,
    filterConfig: PageFilterConfig,
    contentDescription: String,
    modifier: Modifier = Modifier,
    maxDimension: Int = 560,
    applyCrop: Boolean = true,
    contentScale: ContentScale = ContentScale.Crop
) {
    val cacheKey = remember(imagePath, filterConfig, maxDimension, applyCrop) {
        "$imagePath|${filterConfig.cacheKey(includeCrop = applyCrop)}|$maxDimension"
    }
    var bitmap by remember(imagePath) { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember(imagePath) { mutableStateOf(true) }

    LaunchedEffect(cacheKey) {
        if (bitmap == null) {
            isLoading = true
        }
        val loaded = DocumentImageProcessor.loadProcessedPreview(
            imagePath = imagePath,
            config = filterConfig,
            maxDimension = maxDimension,
            applyCrop = applyCrop
        )
        bitmap = loaded
        isLoading = false
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center
    ) {
        val currentBitmap = bitmap
        if (currentBitmap != null && !currentBitmap.isRecycled) {
            Image(
                bitmap = currentBitmap.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(22.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Description,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}
