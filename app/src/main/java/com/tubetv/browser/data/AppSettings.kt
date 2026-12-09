package com.tubetv.browser.data

/**
 * Global browser and playback preferences.
 */
data class AppSettings(
    val adBlockGlobalEnabled: Boolean = true,
    val autoNativePlayer: Boolean = true,
    val defaultHighestQuality: Boolean = true,
    val incognitoMode: Boolean = true,
    val clearDataOnExit: Boolean = true,
    val defaultCursorMode: Boolean = true,
    val useTextureVideoSurface: Boolean = false
)
