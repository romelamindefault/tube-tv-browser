package com.tubetv.browser.data

/**
 * Represents a browsable TV "Channel" (a tube site or video hub).
 */
data class Channel(
    val id: String,
    val name: String,
    val url: String,
    val category: String = "Tube",
    val accentColorHex: Long = 0xFF00E5FF,
    val desktopMode: Boolean = true,
    val adBlockEnabled: Boolean = true,
    val autoNativePlayer: Boolean = true
)
