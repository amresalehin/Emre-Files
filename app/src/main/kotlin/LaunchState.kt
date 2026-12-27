package com.amresalehin.emregallery

import android.content.Context

/**
 * Tiny startup snapshot so the first frame paints the saved theme without waiting on DataStore.
 */
object LaunchState {
    const val PREFS_NAME = "emre_gallery_prefs"
    private const val KEY_THEME = "theme"

    @Volatile
    var theme: String = "system"
        private set

    fun warm(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        theme = prefs.getString(KEY_THEME, "system") ?: "system"
    }

    fun persistTheme(context: Context, value: String) {
        theme = value
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME, value)
            .apply()
    }
}
