package com.amresalehin.emregallery.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.amresalehin.emregallery.files.explorer.*
import com.amresalehin.emregallery.files.rclone.RcloneIcons
import com.amresalehin.emregallery.files.rclone.RcloneScreen
import com.amresalehin.emregallery.files.tools.FileToolsHubScreen
import com.amresalehin.emregallery.settings.SettingsScreen
import kotlinx.coroutines.launch

private enum class RootTab(
    val label: String,
    val icon: ImageVector,
    val testTag: String
) {
    FILES("Files", Icons.Outlined.Folder, "nav_tab_files"),
    RCLONE("Rclone", RcloneIcons.RcloneLogo, "nav_tab_rclone"),
    TOOLS("Tools", Icons.Outlined.Build, "nav_tab_tools"),
    SETTINGS("Settings", Icons.Outlined.Settings, "nav_tab_settings")
}

@Composable
fun EmreApp(
    currentTheme: String,
    onThemeSelected: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableStateOf(RootTab.FILES) }
    var filesScrollToTopNonce by remember { mutableIntStateOf(0) }
    var filesRefreshNonce by remember { mutableIntStateOf(0) }
    var revealFilePath by remember { mutableStateOf<String?>(null) }
    var revealFileNonce by remember { mutableIntStateOf(0) }

    var filesWantsNavVisible by remember { mutableStateOf(true) }
    var toolsInSubScreen by remember { mutableStateOf(false) }
    var settingsInSubScreen by remember { mutableStateOf(false) }

    var activeFileViewer by remember { mutableStateOf<FileViewerRequest?>(null) }
    var activeMediaViewer by remember { mutableStateOf<QuickMediaViewerRequest?>(null) }

    // Keep tabs warm once visited so switching between Files, Rclone, Tools, and Settings is instant.
    var visitedRclone by remember { mutableStateOf(false) }
    var visitedTools by remember { mutableStateOf(false) }
    var visitedSettings by remember { mutableStateOf(false) }

    LaunchedEffect(activeTab) {
        when (activeTab) {
            RootTab.RCLONE -> visitedRclone = true
            RootTab.TOOLS -> visitedTools = true
            RootTab.SETTINGS -> visitedSettings = true
            RootTab.FILES -> Unit
        }
    }

    val primaryStorageRoot = remember { FileExplorerEngine.primaryStorageRootPath() }

    val showMessage: (String) -> Unit = remember(scope, snackbarHostState) {
        { msg ->
            if (msg.isNotBlank()) {
                scope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(
                        message = msg,
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }

    val hasTopOverlay = activeFileViewer != null || activeMediaViewer != null
    val showBottomBar = !hasTopOverlay && when (activeTab) {
        RootTab.FILES -> filesWantsNavVisible
        RootTab.RCLONE -> true
        RootTab.TOOLS -> !toolsInSubScreen
        RootTab.SETTINGS -> !settingsInSubScreen
    }

    val navBarBottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomBarHeight = 76.dp + navBarBottomPadding

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. File Explorer (always warm, initial screen)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(if (activeTab == RootTab.FILES) 1f else 0f)
                .alpha(if (activeTab == RootTab.FILES) 1f else 0f)
        ) {
            FilesScreen(
                isVisible = activeTab == RootTab.FILES && !hasTopOverlay,
                isBackActive = activeTab == RootTab.FILES && !hasTopOverlay,
                externalRefreshNonce = filesRefreshNonce,
                scrollToTopNonce = filesScrollToTopNonce,
                revealFilePath = revealFilePath,
                revealFileNonce = revealFileNonce,
                onConsumeRevealFile = { revealFilePath = null },
                bottomContentPadding = bottomBarHeight,
                onOpenMenu = { activeTab = RootTab.SETTINGS },
                onGlobalNavigationVisibilityChanged = { visible -> filesWantsNavVisible = visible },
                onOpenMediaInViewer = { item, list ->
                    activeMediaViewer = QuickMediaViewerRequest(initialItem = item, items = list)
                },
                onOpenFileInViewer = { entry, mode ->
                    activeFileViewer = FileViewerRequest(entry = entry, mode = mode)
                },
                onNotifyMediaStoreChanged = { filesRefreshNonce++ },
                onShowMessage = showMessage,
                onBack = {}
            )
        }

        // 2. Rclone Cloud Remotes
        if (visitedRclone) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (activeTab == RootTab.RCLONE) 1f else 0f)
                    .alpha(if (activeTab == RootTab.RCLONE) 1f else 0f)
                    .padding(bottom = if (showBottomBar && activeTab == RootTab.RCLONE) bottomBarHeight else 0.dp)
            ) {
                RcloneScreen(
                    localStorageRoot = primaryStorageRoot,
                    isVisible = activeTab == RootTab.RCLONE && !hasTopOverlay,
                    onOpenMediaInViewer = { item, list ->
                        activeMediaViewer = QuickMediaViewerRequest(initialItem = item, items = list)
                    },
                    onOpenFileInViewer = { entry, mode ->
                        activeFileViewer = FileViewerRequest(entry = entry, mode = mode)
                    },
                    onMessage = showMessage,
                    onBack = { activeTab = RootTab.FILES }
                )
            }
        }

        // 3. File Tools Hub
        if (visitedTools) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (activeTab == RootTab.TOOLS) 1f else 0f)
                    .alpha(if (activeTab == RootTab.TOOLS) 1f else 0f)
            ) {
                FileToolsHubScreen(
                    isVisible = activeTab == RootTab.TOOLS && !hasTopOverlay,
                    bottomContentPadding = bottomBarHeight,
                    onJumpToFolder = { dirPath ->
                        revealFilePath = dirPath
                        revealFileNonce++
                        activeTab = RootTab.FILES
                    },
                    onOpenMediaInViewer = { item, list ->
                        activeMediaViewer = QuickMediaViewerRequest(initialItem = item, items = list)
                    },
                    onOpenFileInViewer = { entry, mode ->
                        activeFileViewer = FileViewerRequest(entry = entry, mode = mode)
                    },
                    onToolFullScreenChanged = { full -> toolsInSubScreen = full },
                    onShowMessage = showMessage
                )
            }
        }

        // 4. Settings
        if (visitedSettings) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(if (activeTab == RootTab.SETTINGS) 1f else 0f)
                    .alpha(if (activeTab == RootTab.SETTINGS) 1f else 0f)
            ) {
                SettingsScreen(
                    isVisible = activeTab == RootTab.SETTINGS && !hasTopOverlay,
                    currentTheme = currentTheme,
                    bottomContentPadding = bottomBarHeight,
                    onThemeChanged = onThemeSelected,
                    onSubScreenVisibilityChanged = { inSub -> settingsInSubScreen = inSub },
                    onShowMessage = showMessage
                )
            }
        }

        // Floating monochrome pill bottom navigation bar
        AnimatedVisibility(
            visible = showBottomBar,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(10f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            FloatingExplorerNavBar(
                activeTab = activeTab,
                onSelectTab = { tab ->
                    if (tab == RootTab.FILES && activeTab == RootTab.FILES) {
                        filesScrollToTopNonce++
                    } else {
                        activeTab = tab
                    }
                }
            )
        }

        // Top-level File Viewer overlay
        activeFileViewer?.let { viewerReq ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(20f)
            ) {
                FileViewerScreen(
                    request = viewerReq,
                    onBack = { activeFileViewer = null },
                    onShowMessage = showMessage,
                    onFilesChanged = { filesRefreshNonce++ }
                )
            }
        }

        // Top-level Quick Media Viewer overlay
        activeMediaViewer?.let { mediaReq ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(21f)
            ) {
                QuickMediaViewerScreen(
                    request = mediaReq,
                    onBack = { activeMediaViewer = null },
                    onShowMessage = showMessage
                )
            }
        }

        // Centered monochrome floating snackbar
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(30f)
                .navigationBarsPadding()
                .padding(bottom = if (showBottomBar) 82.dp else 18.dp, start = 24.dp, end = 24.dp)
        ) { data ->
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp
            ) {
                Text(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun FloatingExplorerNavBar(
    activeTab: RootTab,
    onSelectTab: (RootTab) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RootTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.inverseSurface
                    else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (selected) MaterialTheme.colorScheme.inverseOnSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onSelectTab(tab) }
                        )
                        .testTag(tab.testTag)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}
