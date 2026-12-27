package com.amresalehin.emregallery

import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amresalehin.emregallery.core.preferences.PreferencesRepository
import com.amresalehin.emregallery.core.ui.theme.EmreTheme
import com.amresalehin.emregallery.core.ui.theme.applyEmreGalleryWindowTheme
import com.amresalehin.emregallery.core.ui.theme.resolveEmreGalleryDarkTheme
import com.amresalehin.emregallery.navigation.EmreApp
import kotlinx.coroutines.flow.catch

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        applyMaximumRefreshRate()

        val preferences = PreferencesRepository.getInstance(applicationContext)
        val themeFlow = preferences.theme.catch { error ->
            Log.e("MainActivity", "Unable to read saved theme; using system theme", error)
            emit("system")
        }
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        applyEmreGalleryWindowTheme(
            window = window,
            darkTheme = resolveEmreGalleryDarkTheme(LaunchState.theme, systemDark)
        )

        setContent {
            val theme by themeFlow.collectAsStateWithLifecycle(initialValue = LaunchState.theme)
            LaunchedEffect(theme) {
                if (LaunchState.theme != theme) {
                    LaunchState.persistTheme(applicationContext, theme)
                }
            }
            EmreTheme(theme = theme, window = window) {
                EmreApp(
                    currentTheme = theme,
                    onThemeSelected = { selected ->
                        LaunchState.persistTheme(applicationContext, selected)
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyMaximumRefreshRate()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyMaximumRefreshRate()
    }

    private fun applyMaximumRefreshRate() = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.setFrameRatePowerSavingsBalanced(false)
            window.setFrameRateBoostOnTouchEnabled(true)
        }
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        } ?: return@runCatching
        val supportedModes = currentDisplay.supportedModes
        val currentMode = currentDisplay.mode
        val sameResolutionModes = supportedModes.filter { mode ->
            mode.physicalWidth == currentMode.physicalWidth &&
                mode.physicalHeight == currentMode.physicalHeight
        }
        val candidateModes = sameResolutionModes.ifEmpty { supportedModes.toList() }
        val maximumMode = candidateModes.maxByOrNull { it.refreshRate } ?: return@runCatching
        val params = window.attributes
        if (params.preferredDisplayModeId == maximumMode.modeId) return@runCatching
        params.preferredDisplayModeId = maximumMode.modeId
        window.attributes = params
    }
}
