package com.amresalehin.emrex.core.media

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.MediaPlayer as VlcMediaPlayer
import java.util.concurrent.Executors

/**
 * One LibVLC core per app process.
 *
 * Pre-verifies native libraries before constructing [LibVLC] so an unsupported ABI or
 * missing .so can never trigger LibVLC's internal System.exit(1) process termination.
 */
object SharedLibVlcEngine {
    private const val TAG = "SharedLibVlcEngine"
    internal const val LOCAL_FILE_CACHING_MS = 300
    internal const val NETWORK_CACHING_MS = 1500

    private val cleanupExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "emrex-libvlc-cleanup").apply { isDaemon = true }
    }

    @Volatile
    private var instance: LibVLC? = null

    @Volatile
    private var nativeLibsChecked = false

    @Volatile
    private var nativeLibsAvailable = false

    fun peekOrNull(): LibVLC? = instance

    fun isAvailable(): Boolean {
        if (nativeLibsChecked) return nativeLibsAvailable
        return synchronized(this) {
            if (nativeLibsChecked) return nativeLibsAvailable
            val ok = runCatching {
                System.loadLibrary("c++_shared")
                System.loadLibrary("vlc")
                System.loadLibrary("vlcjni")
                true
            }.onFailure { err ->
                Log.w(TAG, "LibVLC native libraries unavailable on this device/ABI: ${err.message}")
            }.getOrDefault(false)
            nativeLibsAvailable = ok
            nativeLibsChecked = true
            ok
        }
    }

    fun getOrNull(context: Context): LibVLC? {
        if (!isAvailable()) return null
        instance?.let { return it }
        return synchronized(this) {
            instance ?: runCatching {
                LibVLC(
                    context.applicationContext,
                    arrayListOf(
                        "--no-video-title-show",
                        "--no-stats",
                        "--no-osd",
                        "--avcodec-fast",
                        "--avcodec-threads=0",
                        "--drop-late-frames",
                        "--skip-frames",
                        "--input-fast-seek",
                        "--audio-time-stretch",
                        "--file-caching=$LOCAL_FILE_CACHING_MS",
                        "--network-caching=$NETWORK_CACHING_MS",
                        "--live-caching=$NETWORK_CACHING_MS"
                    )
                )
            }.onFailure { err ->
                Log.w(TAG, "LibVLC initialization failed: ${err.message}")
            }.getOrNull()?.also { instance = it }
        }
    }

    /** Offloads cold native library loading & LibVLC construction off the UI thread. */
    suspend fun getOrNullAsync(context: Context): LibVLC? {
        instance?.let { return it }
        val appContext = context.applicationContext
        return withContext(Dispatchers.IO) {
            getOrNull(appContext)
        }
    }

    /**
     * Stops and releases a [VlcMediaPlayer] off the main thread so swiping or closing
     * a video never stalls UI rendering while native decoder/network threads join.
     * Callers must detach views on the main thread before invoking this method.
     */
    fun releasePlayerAsync(player: VlcMediaPlayer) {
        cleanupExecutor.execute {
            runCatching { player.stop() }
            runCatching { player.release() }
        }
    }

    /** Called from a deferred IO coroutine so the first video avoids cold-init cost. */
    fun warmUp(context: Context) {
        getOrNull(context.applicationContext)
    }
}
