package com.amresalehin.emregallery.files.tools

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.amresalehin.emregallery.core.catalog.MediaItem
import com.amresalehin.emregallery.core.ui.CollectionTile
import com.amresalehin.emregallery.core.ui.LocalScreenBackActive
import com.amresalehin.emregallery.core.ui.rememberGalleryFlingBehavior
import com.amresalehin.emregallery.files.explorer.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class ToolsHubDestination {
    SCAN,
    TREE,
    CONVERT,
    APP_MANAGER,
    BIN,
    SAF
}

/**
 * Dedicated top-level File Tools hub giving 1-tap access to all storage analysis,
 * duplicate/similar/junk scanners, format converters, App Manager, Recycle Bin, and SAF mounts.
 */
@Composable
fun FileToolsHubScreen(
    isVisible: Boolean,
    bottomContentPadding: Dp,
    onJumpToFolder: (String) -> Unit,
    onOpenMediaInViewer: (MediaItem, List<MediaItem>) -> Unit,
    onOpenFileInViewer: (FileEntry, FileViewerMode) -> Unit,
    onToolFullScreenChanged: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val primaryRoot = remember { FileExplorerEngine.primaryStorageRootPath() }

    var activeTool by remember { mutableStateOf<ToolsHubDestination?>(null) }
    var activeScanMode by remember { mutableStateOf(KrokietScanMode.DUPLICATES) }
    var convertTitle by remember { mutableStateOf("File Converter") }
    var convertCategories by remember { mutableStateOf<List<ConvertCategory>?>(null) }
    var convertInitialPaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var storageVolumes by remember {
        mutableStateOf(
            FileExplorerEngine.peekCachedStorageVolumes()
                ?: FileExplorerEngine.buildInitialPrimaryVolume()
        )
    }
    var trashCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeTool, isVisible) {
        onToolFullScreenChanged(isVisible && activeTool != null)
    }

    LaunchedEffect(isVisible, activeTool) {
        if (isVisible && activeTool == null) {
            val (vols, binCount) = withContext(Dispatchers.IO) {
                val v = FileExplorerEngine.discoverStorageVolumes(context)
                val b = FileExplorerToolsEngine.listTrash(context).size
                v to b
            }
            storageVolumes = vols
            trashCount = binCount
        }
    }

    val safMountLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
            SafStorageBridge.persistTreeUri(context, treeUri)
            onShowMessage("Mounted storage folder")
        }
    }

    fun openEntry(entry: FileEntry) {
        if (entry.isDirectory) {
            activeTool = null
            onJumpToFolder(entry.path)
            return
        }
        when (FileExplorerHardening.resolveOpenStrategy(entry)) {
            FileOpenStrategy.GALLERY_VIEWER -> {
                val item = FileExplorerEngine.toMediaItem(entry)
                onOpenMediaInViewer(item, listOf(item))
            }
            FileOpenStrategy.PDF_VIEWER,
            FileOpenStrategy.GANDER_VIEWER -> onOpenFileInViewer(entry, FileViewerMode.DOCUMENT)
            FileOpenStrategy.AUDIO_PLAYER -> onOpenFileInViewer(entry, FileViewerMode.AUDIO)
            FileOpenStrategy.ZIP_BROWSER -> onOpenFileInViewer(entry, FileViewerMode.ZIP)
            FileOpenStrategy.APK_INSPECTOR -> onOpenFileInViewer(entry, FileViewerMode.APK)
            FileOpenStrategy.TEXT_EDITOR -> onOpenFileInViewer(entry, FileViewerMode.TEXT)
            FileOpenStrategy.HEX_OR_EXTERNAL -> {
                onOpenFileInViewer(entry, FileViewerMode.HEX)
            }
        }
    }

    BackHandler(enabled = isVisible && activeTool != null) {
        activeTool = null
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (activeTool == null) {
            val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
            val pillBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            LazyColumn(
                flingBehavior = rememberGalleryFlingBehavior(),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("file_tools_hub_screen"),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = statusBarTop + 68.dp,
                    bottom = bottomContentPadding + 24.dp
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {

                item(key = "storage_utilities") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CollectionTile(
                            title = "Recycle Bin",
                            count = if (trashCount > 0) "$trashCount ${if (trashCount == 1) "item" else "items"}" else "Empty",
                            icon = Icons.Outlined.DeleteOutline,
                            iconTint = MaterialTheme.colorScheme.onSurface,
                            iconBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                            onClick = { activeTool = ToolsHubDestination.BIN },
                            modifier = Modifier.weight(1f)
                        )
                        CollectionTile(
                            title = "Storage Access",
                            count = "SD & USB SAF",
                            icon = Icons.Outlined.Storage,
                            iconTint = MaterialTheme.colorScheme.onSurface,
                            iconBg = MaterialTheme.colorScheme.surfaceContainerHigh,
                            onClick = { activeTool = ToolsHubDestination.SAF },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                item(key = "quick_tools") {
                    FilesQuickToolsRow(
                        onOpenScanTool = { mode ->
                            activeScanMode = mode
                            activeTool = ToolsHubDestination.SCAN
                        },
                        onOpenAppManager = { activeTool = ToolsHubDestination.APP_MANAGER },
                        onOpenTree = { activeTool = ToolsHubDestination.TREE },
                        onOpenConvertTool = { title, categories ->
                            convertInitialPaths = emptyList()
                            convertTitle = title
                            convertCategories = categories
                            activeTool = ToolsHubDestination.CONVERT
                        }
                    )
                }
            }

            // Floating Top Pill Header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                    border = pillBorder
                ) {
                    Text(
                        text = "Tools",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
            }
        } else {
            CompositionLocalProvider(LocalScreenBackActive provides isVisible) {
                when (activeTool) {
                    ToolsHubDestination.SCAN -> {
                        DuplicateFinderScreen(
                            rootPath = primaryRoot,
                            showHidden = FilesPreferencesStore.loadShowHidden(context),
                            onDeletePaths = { paths ->
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        FileExplorerToolsEngine.moveToTrash(context, paths)
                                    }
                                    onShowMessage(res.message)
                                }
                            },
                            onOpenEntry = { entry -> openEntry(entry) },
                            onJumpToFolder = { dirPath ->
                                activeTool = null
                                onJumpToFolder(dirPath)
                            },
                            onRefreshExplorer = {},
                            onMessage = onShowMessage,
                            screenTitle = activeScanMode.label,
                            allowedModes = listOf(activeScanMode),
                            initialMode = activeScanMode,
                            onBack = { activeTool = null }
                        )
                    }
                    ToolsHubDestination.TREE -> {
                        DiskTreeScreen(
                            rootPath = primaryRoot,
                            volumes = storageVolumes,
                            showHidden = FilesPreferencesStore.loadShowHidden(context),
                            onOpenEntry = { entry -> openEntry(entry) },
                            onJumpToFolder = { dirPath ->
                                activeTool = null
                                onJumpToFolder(dirPath)
                            },
                            onConvertPaths = { paths ->
                                convertInitialPaths = paths
                                convertTitle = "File Converter"
                                convertCategories = null
                                activeTool = ToolsHubDestination.CONVERT
                            },
                            onRefreshExplorer = {},
                            onMessage = onShowMessage,
                            onBack = { activeTool = null }
                        )
                    }
                    ToolsHubDestination.CONVERT -> {
                        FileConverterScreen(
                            rootPath = primaryRoot,
                            initialPaths = convertInitialPaths,
                            showHidden = FilesPreferencesStore.loadShowHidden(context),
                            isVisible = isVisible,
                            allowedCategories = convertCategories,
                            screenTitle = convertTitle,
                            onOpenEntry = { entry -> openEntry(entry) },
                            onJumpToFolder = { dirPath ->
                                activeTool = null
                                onJumpToFolder(dirPath)
                            },
                            onRefreshExplorer = {},
                            onMessage = onShowMessage,
                            onBack = { activeTool = null }
                        )
                    }
                    ToolsHubDestination.APP_MANAGER -> {
                        val backupDir = File(primaryRoot, "Downloads/Emre/APK Backups").absolutePath
                        AppManagerScreen(
                            backupDestinationDir = backupDir,
                            onBackupComplete = { msg -> onShowMessage(msg) },
                            onBack = { activeTool = null }
                        )
                    }
                    ToolsHubDestination.BIN -> {
                        FilesRecycleBinScreen(
                            onRestore = { ids ->
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        FileExplorerToolsEngine.restoreFromTrash(context, ids)
                                    }
                                    onShowMessage(res.message)
                                }
                            },
                            onDeletePermanently = { ids ->
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        FileExplorerToolsEngine.deleteFromTrashPermanently(context, ids)
                                    }
                                    onShowMessage(res.message)
                                }
                            },
                            onEmptyTrash = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        FileExplorerToolsEngine.emptyTrash(context)
                                    }
                                    onShowMessage(res.message)
                                }
                            },
                            onBack = { activeTool = null }
                        )
                    }
                    ToolsHubDestination.SAF -> {
                        StorageAccessScreen(
                            onRequestMountSaf = { safMountLauncher.launch(null) },
                            onOpenSafRoot = { root ->
                                activeTool = null
                                onJumpToFolder(SafStorageBridge.rootSafPath(root) ?: SafStorageBridge.encodeSafPath(root.treeUri, ""))
                            },
                            onUnmountSafRoot = { root ->
                                SafStorageBridge.unmountTreeUri(context, root.treeUri)
                                onShowMessage("Unmounted ${root.label}")
                            },
                            onBack = { activeTool = null }
                        )
                    }
                    null -> Unit
                }
            }
        }
    }
}
