package com.tubetv.browser.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * SharedPreferences-backed global settings repository.
 */
class SettingsRepository(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        _settings.value = updated
        prefs.edit()
            .putBoolean(KEY_ADBLOCK_GLOBAL, updated.adBlockGlobalEnabled)
            .putBoolean(KEY_AUTO_NATIVE_PLAYER, updated.autoNativePlayer)
            .putBoolean(KEY_DEFAULT_HIGHEST_QUALITY, updated.defaultHighestQuality)
            .putBoolean(KEY_INCOGNITO_MODE, updated.incognitoMode)
            .putBoolean(KEY_CLEAR_DATA_ON_EXIT, updated.clearDataOnExit)
            .putBoolean(KEY_DEFAULT_CURSOR_MODE, updated.defaultCursorMode)
            .putBoolean(KEY_USE_TEXTURE_SURFACE, updated.useTextureVideoSurface)
            .apply()
    }

    private fun readSettings(): AppSettings {
        if (!prefs.getBoolean(KEY_AUTO_NATIVE_MIGRATED_V3, false)) {
            prefs.edit()
                .putBoolean(KEY_AUTO_NATIVE_PLAYER, true)
                .putBoolean(KEY_AUTO_NATIVE_MIGRATED_V3, true)
                .apply()
        }
        return AppSettings(
            adBlockGlobalEnabled = prefs.getBoolean(KEY_ADBLOCK_GLOBAL, true),
            autoNativePlayer = prefs.getBoolean(KEY_AUTO_NATIVE_PLAYER, true),
            defaultHighestQuality = prefs.getBoolean(KEY_DEFAULT_HIGHEST_QUALITY, true),
            incognitoMode = prefs.getBoolean(KEY_INCOGNITO_MODE, true),
            clearDataOnExit = prefs.getBoolean(KEY_CLEAR_DATA_ON_EXIT, true),
            defaultCursorMode = prefs.getBoolean(KEY_DEFAULT_CURSOR_MODE, true),
            useTextureVideoSurface = prefs.getBoolean(KEY_USE_TEXTURE_SURFACE, false)
        )
    }

    companion object {
        private const val PREFS_NAME = "tubetv_settings"
        private const val KEY_ADBLOCK_GLOBAL = "adblock_global"
        private const val KEY_AUTO_NATIVE_PLAYER = "auto_native_player"
        private const val KEY_AUTO_NATIVE_MIGRATED_V3 = "auto_native_migrated_v3"
        private const val KEY_DEFAULT_HIGHEST_QUALITY = "default_highest_quality"
        private const val KEY_INCOGNITO_MODE = "incognito_mode"
        private const val KEY_CLEAR_DATA_ON_EXIT = "clear_data_on_exit"
        private const val KEY_DEFAULT_CURSOR_MODE = "default_cursor_mode"
        private const val KEY_USE_TEXTURE_SURFACE = "use_texture_surface"
    }
}
