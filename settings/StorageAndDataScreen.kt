package com.amresalehin.emregallery.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.amresalehin.emregallery.core.media.formatBytes
import com.amresalehin.emregallery.core.storage.AppStorageBreakdown
import com.amresalehin.emregallery.core.storage.AppStorageCleanupManager
import com.amresalehin.emregallery.core.storage.StorageCleanupCategory
import com.amresalehin.emregallery.core.storage.StorageSyncEvents
import com.amresalehin.emregallery.core.ui.rememberGalleryFlingBehavior
import kotlinx.coroutines.launch

@Composable
fun StorageAndDataScreen(
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val storageVersion by StorageSyncEvents.storageVersion.collectAsState()

    var breakdown by remember { mutableStateOf(AppStorageCleanupManager.getCachedBreakdown()) }
    var isScanning by remember { mutableStateOf(breakdown == null) }
    var isClearing by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    LaunchedEffect(storageVersion) {
        isScanning = true
        breakdown = AppStorageCleanupManager.inspectStorage(context)
        isScanning = false
    }

    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val pillBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            flingBehavior = rememberGalleryFlingBehavior(),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = statusBarTop + 68.dp,
                bottom = 32.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "summary") {
                val data = breakdown
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "App Caches",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = when {
                                        isScanning && data == null -> "Calculating..."
                                        data != null -> "${formatBytes(data.totalClearableBytes)} · ${data.totalClearableFiles} files"
                                        else -> "0 B"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                onClick = {
                                    if (!isClearing) {
                                        scope.launch {
                                            isClearing = true
                                            val res = AppStorageCleanupManager.clearAllCaches(context)
                                            breakdown = AppStorageCleanupManager.inspectStorage(context)
                                            isClearing = false
                                            onShowMessage("Cleared ${formatBytes(res.bytesFreed)}")
                                        }
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.inverseSurface,
                                contentColor = MaterialTheme.colorScheme.inverseOnSurface
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Outlined.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = if (isClearing) "Clearing..." else "Clear all",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }

                        if (data != null && data.deviceTotalBytes > 0L) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Text(
                                text = "Device free: ${formatBytes(data.deviceAvailableBytes)} of ${formatBytes(data.deviceTotalBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            breakdown?.let { data ->
                item(key = "categories") {
                    StorageCategoryListCard(
                        breakdown = data,
                        isClearing = isClearing,
                        onClearCategory = { category ->
                            scope.launch {
                                isClearing = true
                                val res = AppStorageCleanupManager.clearCategory(context, category)
                                breakdown = AppStorageCleanupManager.inspectStorage(context)
                                isClearing = false
                                onShowMessage("Cleared ${formatBytes(res.bytesFreed)}")
                            }
                        }
                    )
                }
            }
        }

        // Floating Top Pill Header matching AboutScreen
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                border = pillBorder,
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
                border = pillBorder
            ) {
                Text(
                    text = "Storage & Cache",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            }

            Spacer(Modifier.size(44.dp))
        }
    }
}

@Composable
private fun StorageCategoryListCard(
    breakdown: AppStorageBreakdown,
    isClearing: Boolean,
    onClearCategory: (StorageCleanupCategory) -> Unit
) {
    val rows = listOf(
        Triple("Thumbnails & Image Cache", breakdown.imageAndThumbnailCache.bytes, StorageCleanupCategory.IMAGE_AND_THUMBNAIL_CACHE),
        Triple("Preview & Rclone Temp Cache", breakdown.tempAndPreviewCache.bytes, StorageCleanupCategory.TEMP_AND_PREVIEW_CACHE),
        Triple("Document Viewer Cache", breakdown.webViewCache.bytes, StorageCleanupCategory.WEBVIEW_CACHE)
    )
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEachIndexed { index, (label, bytes, category) ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (bytes > 0L) formatBytes(bytes) else "Empty",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        onClick = { if (!isClearing) onClearCategory(category) },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        Text(
                            text = "Clear",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}
