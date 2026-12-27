package com.amresalehin.emregallery

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.amresalehin.emregallery.core.storage.AppStorageCleanupManager
import com.amresalehin.emregallery.core.storage.OkHttpDownloader
import com.amresalehin.emregallery.core.ui.UiResponsivenessCoordinator
import com.amresalehin.emregallery.core.media.SharedLibVlcEngine
import com.amresalehin.emregallery.files.explorer.FileExplorerEngine
import com.amresalehin.emregallery.files.explorer.FileExplorerThumbnailFetcher
import com.amresalehin.emregallery.files.explorer.FilePreviewKeyer
import com.arjun.gander.GanderRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class EmreApplication : Application() {

    private val deferredWarmupsStarted = AtomicBoolean(false)
    private val deferredStartupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun attachBaseContext(base: Context) {
        if (GanderRuntime.isIsolatedProcess()) {
            super.attachBaseContext(base)
            return
        }
        val savedTheme = runCatching {
            base.getSharedPreferences(LaunchState.PREFS_NAME, Context.MODE_PRIVATE)
                .getString("theme", "system")
        }.getOrNull()
        val nightMode = when (savedTheme) {
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            "light" -> Configuration.UI_MODE_NIGHT_NO
            else -> null
        }
        if (nightMode == null) {
            super.attachBaseContext(base)
            return
        }
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        super.attachBaseContext(base.createConfigurationContext(config))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun onCreate() {
        super.onCreate()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch { SharedLibVlcEngine.warmUp(this@EmreApplication) }
        if (GanderRuntime.isIsolatedProcess()) return

        LaunchState.warm(this)
        AppNotifications.ensureChannels(this)

        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice ?: false
        val cachePercent = if (isLowRam) 0.18 else 0.28
        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(4)
        val imageIoDispatcher = Dispatchers.IO.limitedParallelism(if (isLowRam) 4 else cpuCores.coerceIn(4, 8))
        val imageComputeDispatcher = Dispatchers.Default.limitedParallelism(if (isLowRam) 2 else (cpuCores / 2).coerceIn(2, 4))

        val imageLoader = ImageLoader.Builder(this)
            .okHttpClient { OkHttpDownloader.client }
            .fetcherDispatcher(imageIoDispatcher)
            .decoderDispatcher(imageComputeDispatcher)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(cachePercent)
                    .strongReferencesEnabled(true)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "image_cache"))
                    .maxSizePercent(0.02)
                    .minimumMaxSizeBytes(10L * 1024 * 1024)
                    .maximumMaxSizeBytes(if (isLowRam) 96L * 1024 * 1024 else 192L * 1024 * 1024)
                    .build()
            }
            .components {
                add(FilePreviewKeyer())
                add(FileExplorerThumbnailFetcher.Factory(this@EmreApplication))
                add(VideoFrameDecoder.Factory())
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory(enforceMinimumFrameDelay = true))
                } else {
                    add(GifDecoder.Factory(enforceMinimumFrameDelay = true))
                }
            }
            .apply {
                if (isLowRam) {
                    bitmapConfig(Bitmap.Config.RGB_565)
                }
            }
            .allowRgb565(true)
            .allowHardware(true)
            .crossfade(false)
            .respectCacheHeaders(false)
            .build()
        Coil.setImageLoader(imageLoader)

        startDeferredWarmups()
    }

    private fun startDeferredWarmups() {
        if (!deferredWarmupsStarted.compareAndSet(false, true)) return
        deferredStartupScope.launch {
            delay(350L)
            UiResponsivenessCoordinator.awaitUiIdle()
            launch {
                FileExplorerEngine.prewarmPersistentIndex(this@EmreApplication)
            }
            launch {
                delay(500L)
                UiResponsivenessCoordinator.awaitUiIdle()
                AppStorageCleanupManager.pruneWebViewCachesIfOverBudget(this@EmreApplication)
                GanderRuntime.warmUpWebView(this@EmreApplication)
                AppStorageCleanupManager.pruneCrashOrphanedTempFiles(this@EmreApplication)
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        runCatching {
            val coilCache = Coil.imageLoader(this).memoryCache
            when {
                level >= TRIM_MEMORY_MODERATE || level == TRIM_MEMORY_RUNNING_CRITICAL -> {
                    coilCache?.clear()
                    FileExplorerEngine.trimMemoryCache()
                }
                level >= TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_RUNNING_LOW -> {
                    coilCache?.trimMemory(level)
                }
            }
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching {
            Coil.imageLoader(this).memoryCache?.clear()
            FileExplorerEngine.trimMemoryCache()
        }
    }
}
