package com.amresalehin.emrex.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.amresalehin.emrex.core.preferences.PreferencesRepository
import com.amresalehin.emrex.core.ui.rememberGalleryFlingBehavior
import kotlinx.coroutines.launch

private enum class SettingsSubScreen {
    STORAGE,
    ABOUT
}

@Composable
fun SettingsScreen(
    isVisible: Boolean,
    currentTheme: String,
    bottomContentPadding: Dp,
    onThemeChanged: (String) -> Unit,
    onSubScreenVisibilityChanged: (Boolean) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) { PreferencesRepository.getInstance(context) }

    var activeSubScreen by remember { mutableStateOf<SettingsSubScreen?>(null) }

    LaunchedEffect(activeSubScreen, isVisible) {
        onSubScreenVisibilityChanged(isVisible && activeSubScreen != null)
    }

    BackHandler(enabled = isVisible && activeSubScreen != null) {
        activeSubScreen = null
    }

    when (activeSubScreen) {
        SettingsSubScreen.STORAGE -> {
            StorageAndDataScreen(
                onBack = { activeSubScreen = null },
                onShowMessage = onShowMessage
            )
            return
        }
        SettingsSubScreen.ABOUT -> {
            AboutScreen(onBack = { activeSubScreen = null })
            return
        }
        null -> Unit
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
                bottom = bottomContentPadding + 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "appearance") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Theme",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val themeOptions = listOf(
                                Triple("system", "System theme", Icons.Filled.AutoAwesome to Icons.Outlined.AutoAwesome),
                                Triple("light", "Light theme", Icons.Filled.LightMode to Icons.Outlined.LightMode),
                                Triple("dark", "Dark theme", Icons.Filled.DarkMode to Icons.Outlined.DarkMode)
                            )
                            themeOptions.forEach { (key, description, icons) ->
                                val selected = currentTheme == key
                                Surface(
                                    onClick = {
                                        onThemeChanged(key)
                                        scope.launch { preferences.setTheme(key) }
                                    },
                                    shape = CircleShape,
                                    color = if (selected) MaterialTheme.colorScheme.inverseSurface
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (selected) MaterialTheme.colorScheme.inverseOnSurface
                                    else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (selected) icons.first else icons.second,
                                            contentDescription = description,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "storage") {
                SettingsNavCard(
                    title = "Storage & Cache",
                    onClick = { activeSubScreen = SettingsSubScreen.STORAGE }
                )
            }

            item(key = "about") {
                SettingsNavCard(
                    title = "About",
                    onClick = { activeSubScreen = SettingsSubScreen.ABOUT }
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
                    text = "Settings",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsNavCard(
    title: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
