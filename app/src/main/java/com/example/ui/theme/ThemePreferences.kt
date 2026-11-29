package com.example.ui.theme

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.themeDataStore by preferencesDataStore(name = "kitmit_theme_prefs")

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AppColorPalette(
    val label: String,
    val primaryPreviewHex: Long,
    val secondaryPreviewHex: Long
) {
    CYAN_MINT("Electric Cyan", 0xFF00E5C3, 0xFF7C6BFF),
    INDIGO_VIOLET("Cosmic Indigo", 0xFF6366F1, 0xFF06B6D4),
    EMERALD_FOREST("Emerald Mint", 0xFF10B981, 0xFF3B82F6),
    AMBER_SUNSET("Amber Glow", 0xFFF59E0B, 0xFFEC4899),
    ROSE_CRIMSON("Coral Rose", 0xFFF43F5E, 0xFF8B5CF6)
}

data class ThemeSettings(
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val palette: AppColorPalette = AppColorPalette.CYAN_MINT,
    val lowDataMode: Boolean = false,
    val controllerProviderId: String? = null
)

class ThemePreferencesRepository(private val context: Context) {

    val settingsFlow: Flow<ThemeSettings> = context.themeDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs ->
            val modeName = prefs[KEY_THEME_MODE]
            val paletteName = prefs[KEY_COLOR_PALETTE]
            val lowData = prefs[KEY_LOW_DATA_MODE] ?: false
            val controllerId = prefs[KEY_CONTROLLER_PROVIDER_ID]?.takeIf { it.isNotBlank() }
            ThemeSettings(
                mode = ThemeMode.entries.firstOrNull { it.name == modeName } ?: ThemeMode.SYSTEM,
                palette = AppColorPalette.entries.firstOrNull { it.name == paletteName } ?: AppColorPalette.CYAN_MINT,
                lowDataMode = lowData,
                controllerProviderId = controllerId
            )
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.themeDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setColorPalette(palette: AppColorPalette) {
        context.themeDataStore.edit { prefs ->
            prefs[KEY_COLOR_PALETTE] = palette.name
        }
    }

    suspend fun setLowDataMode(enabled: Boolean) {
        context.themeDataStore.edit { prefs ->
            prefs[KEY_LOW_DATA_MODE] = enabled
        }
    }

    suspend fun setControllerProviderId(providerId: String?) {
        context.themeDataStore.edit { prefs ->
            if (providerId.isNullOrBlank()) {
                prefs.remove(KEY_CONTROLLER_PROVIDER_ID)
            } else {
                prefs[KEY_CONTROLLER_PROVIDER_ID] = providerId
            }
        }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_COLOR_PALETTE = stringPreferencesKey("color_palette")
        private val KEY_LOW_DATA_MODE = booleanPreferencesKey("low_data_mode")
        private val KEY_CONTROLLER_PROVIDER_ID = stringPreferencesKey("controller_provider_id")
    }
}
