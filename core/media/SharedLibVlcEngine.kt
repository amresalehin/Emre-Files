package com.amresalehin.emregallery.core.media

import android.content.Context
import android.util.Log
import org.videolan.libvlc.LibVLC

/**
 * One LibVLC core per app process.
 *
 * Pre-verifies native libraries before constructing [LibVLC] so an unsupported ABI or
 * missing .so can never trigger LibVLC's internal System.exit(1) process termination.
 */
object SharedLibVlcEngine {
    private const val TAG = "SharedLibVlcEngine"
    internal const val LOCAL_FILE_CACHING_MS = 300
    internal const val NETWORK_CACHING_MS = 600

    @Volatile
    private var instance: LibVLC? = null

    @Volatile
    private var nativeLibsChecked = false

    @Volatile
    private var nativeLibsAvailable = false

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
                        "--network-caching=$NETWORK_CACHING_MS"
                    )
                )
            }.onFailure { err ->
                Log.w(TAG, "LibVLC initialization failed: ${err.message}")
            }.getOrNull()?.also { instance = it }
        }
    }

    /** Called from a deferred IO coroutine so the first video avoids cold-init cost. */
    fun warmUp(context: Context) {
        getOrNull(context.applicationContext)
    }
}
