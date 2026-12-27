package com.amresalehin.emregallery.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "emre_settings")

class PreferencesRepository private constructor(private val context: Context) {

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme")

        @Volatile
        private var instance: PreferencesRepository? = null

        fun getInstance(context: Context): PreferencesRepository {
            return instance ?: synchronized(this) {
                instance ?: PreferencesRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    val theme: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[KEY_THEME] ?: "system"
    }

    suspend fun setTheme(value: String) {
        val normalized = when (value) {
            "light", "dark", "system" -> value
            else -> "system"
        }
        context.dataStore.edit { prefs ->
            prefs[KEY_THEME] = normalized
        }
    }
}
