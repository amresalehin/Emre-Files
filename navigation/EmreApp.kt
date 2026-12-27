package com.amresalehin.emrex.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.zIndex
import com.amresalehin.emrex.files.explorer.*
import com.amresalehin.emrex.files.rclone.RcloneIcons
import com.amresalehin.emrex.files.rclone.RcloneScreen
import com.amresalehin.emrex.files.tools.FileToolsHubScreen
import com.amresalehin.emrex.settings.SettingsScreen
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
                .rootTabVisibility(isActive = activeTab == RootTab.FILES)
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
                    .rootTabVisibility(isActive = activeTab == RootTab.RCLONE)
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
                    .rootTabVisibility(isActive = activeTab == RootTab.TOOLS)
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
                    .rootTabVisibility(isActive = activeTab == RootTab.SETTINGS)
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
    onSelectTab: (RootTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 6.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .testTag("floating_navigation_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RootTab.entries.forEach { tab ->
                val selected = tab == activeTab
                val interactionSource = remember { MutableInteractionSource() }
                val isPressed by interactionSource.collectIsPressedAsState()
                val pillWidth by animateDpAsState(
                    targetValue = if (selected) 52.dp else 36.dp,
                    animationSpec = snap(),
                    label = "nav_pill_width"
                )
                val pillColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    animationSpec = snap(),
                    label = "nav_pill_color"
                )
                val iconTint by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = snap(),
                    label = "nav_icon_tint"
                )
                val scale by animateFloatAsState(
                    targetValue = if (isPressed) 0.94f else 1.0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessHigh
                    ),
                    label = "nav_item_press"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(
                            interactionSource = interactionSource,
                            indication = ripple(bounded = true, radius = 32.dp),
                            onClick = { onSelectTab(tab) }
                        )
                        .padding(vertical = 4.dp)
                        .testTag(tab.testTag),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = pillColor,
                            modifier = Modifier
                                .height(30.dp)
                                .width(pillWidth)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}


private fun Modifier.rootTabVisibility(isActive: Boolean): Modifier =
    this
        .zIndex(if (isActive) 1f else 0f)
        .then(if (isActive) Modifier else Modifier.clearAndSetSemantics {})
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                if (isActive) {
                    placeable.placeRelative(0, 0)
                }
            }
        }
