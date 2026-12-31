package ru.oneklass.products

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromKey(key: String?): ThemeMode = entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

internal class ThemeSettings(private val preferences: SharedPreferences) {
    suspend fun load(): ThemeMode = withContext(Dispatchers.IO) {
        ThemeMode.fromKey(preferences.getString(THEME_KEY, null))
    }

    fun save(mode: ThemeMode) {
        preferences.edit { putString(THEME_KEY, mode.key) }
    }

    private companion object {
        const val THEME_KEY = "theme_mode"
    }
}
