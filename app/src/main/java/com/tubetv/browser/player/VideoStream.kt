package com.tubetv.browser.player

/**
 * Discovered video stream or variant from WebView network interception or DOM inspection.
 */
data class VideoStream(
    val url: String,
    val label: String = "",
    val heightPx: Int = 0,
    val isAdaptive: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val title: String? = null,
    val mimeType: String? = null,
    val fromNetwork: Boolean = false
) {
    val displayLabel: String
        get() = when {
            isAdaptive && label.isNotBlank() -> "$label (Adaptive)"
            isAdaptive -> "Adaptive HLS/DASH"
            label.isNotBlank() -> label
            heightPx >= 2160 -> "2160p 4K"
            heightPx > 0 -> "${heightPx}p"
            else -> "Direct Stream"
        }
}

/**
 * Selectable quality option in the Native Player D-pad Quality Picker.
 */
sealed class QualityOption {
    abstract val key: String
    abstract val label: String
    abstract val heightPx: Int

    data object AutoHighest : QualityOption() {
        override val key: String = "auto_highest"
        override val label: String = "Highest (Auto)"
        override val heightPx: Int = Int.MAX_VALUE
    }

    data class AdaptiveTrack(
        val groupIndex: Int,
        val trackIndex: Int,
        val width: Int,
        val height: Int,
        val bitrate: Int,
        override val label: String
    ) : QualityOption() {
        override val key: String = "track_${groupIndex}_${trackIndex}_${height}_$bitrate"
        override val heightPx: Int = height
    }

    data class DirectVariant(
        val stream: VideoStream
    ) : QualityOption() {
        override val key: String = "variant_${stream.url}"
        override val label: String = stream.displayLabel
        override val heightPx: Int = stream.heightPx
    }
}

/**
 * Active native playback session payload.
 */
data class PlayerSession(
    val title: String,
    val primaryStream: VideoStream,
    val variantStreams: List<VideoStream>,
    val defaultHighestQuality: Boolean = true
)
