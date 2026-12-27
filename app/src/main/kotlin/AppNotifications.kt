package com.amresalehin.emregallery

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Notification channels and formatting helpers for File Explorer and Rclone transfer services.
 */
object AppNotifications {
    private const val TAG = "AppNotifications"

    const val BRAND_ACCENT_COLOR = 0xFF202020.toInt()
    const val CHANNEL_SYSTEM_TASKS = "media_system_tasks"

    fun trimTitle(raw: String, maxLen: Int = 40): String {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.length <= maxLen) return clean
        return clean.take(maxLen - 1).trimEnd() + "…"
    }

    fun formatCompactBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val appCtx = context.applicationContext
        val manager = appCtx.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_SYSTEM_TASKS,
            "File & cloud transfers",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Live progress and controls for local file and Rclone cloud transfers"
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        runCatching { manager.createNotificationChannel(channel) }
            .onFailure { err -> Log.w(TAG, "Failed to register channel: ${err.message}") }
    }

    fun canPostNotifications(context: Context): Boolean {
        val appCtx = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
        }
        return runCatching { NotificationManagerCompat.from(appCtx).areNotificationsEnabled() }.getOrDefault(true)
    }

    fun isChannelEnabled(context: Context, channelId: String): Boolean {
        if (!canPostNotifications(context)) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        val manager = context.applicationContext.getSystemService(NotificationManager::class.java) ?: return true
        val channel = manager.getNotificationChannel(channelId) ?: return true
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }
}
