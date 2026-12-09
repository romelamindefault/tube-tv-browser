package com.tubetv.browser.player

import com.tubetv.browser.adblock.AdBlockEngine

/**
 * Pure Kotlin helper for inspecting network/DOM media URLs, filtering thumbnails/ads,
 * parsing resolution labels, and ordering streams highest-quality first.
 */
object VideoQualityParser {

    private val RESOLUTION_REGEX = Regex("""(?<!\d)(2160|1440|1080|720|540|480|360|240|144)p?(?!\d)""", RegexOption.IGNORE_CASE)
    private val NON_VIDEO_EXTENSIONS = arrayOf(
        ".jpg", ".jpeg", ".png", ".webp", ".gif", ".svg", ".vtt", ".srt",
        ".css", ".js", ".woff", ".woff2", ".ico", ".json", ".xml"
    )
    private val PREVIEW_HINTS = arrayOf(
        "preview", "thumb", "thumbnail", "sprite", "storyboard", "hover",
        "teaser", "trailer_mini", "_tiny", "small_preview", "mosaic",
        "preroll", "vast", "vmap", "doubleclick", "exoclick", "trafficjunky", "juicyads"
    )
    private val SEGMENT_HINTS = arrayOf(".ts", ".m4s", ".cmfv", ".cmfa", "seg-", "chunk-", "fragment")

    /**
     * Checks if a network request URL looks like a playable master playlist or full video file.
     * Excludes HLS/DASH segments (`.ts`, `.m4s`) and thumbnail/ad clips.
     */
    fun inspectNetworkUrl(url: String, headers: Map<String, String> = emptyMap()): VideoStream? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val lower = url.lowercase()
        val pathOnly = lower.substringBefore('?').substringBefore('#')

        for (ext in NON_VIDEO_EXTENSIONS) {
            if (pathOnly.endsWith(ext)) return null
        }
        for (seg in SEGMENT_HINTS) {
            if (pathOnly.endsWith(seg) || (seg.endsWith("-") && lower.contains(seg))) return null
        }
        if (AdBlockEngine.isVideoAdUrl(lower)) return null
        for (hint in PREVIEW_HINTS) {
            if (lower.contains(hint)) return null
        }

        val isAdaptive = pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".mpd") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mpd?") ||
            lower.contains("format=hls") ||
            lower.contains("format=dash")

        val isDirectVideo = pathOnly.endsWith(".mp4") ||
            pathOnly.endsWith(".webm") ||
            pathOnly.endsWith(".mkv") ||
            pathOnly.endsWith(".mov") ||
            lower.contains(".mp4?") ||
            lower.contains("mime=video")

        if (!isAdaptive && !isDirectVideo) return null

        val height = parseHeightPx(lower)
        val label = formatQualityLabel(height, isAdaptive)
        return VideoStream(
            url = url,
            label = label,
            heightPx = height,
            isAdaptive = isAdaptive,
            headers = headers
        )
    }

    /**
     * Inspects a URL reported from DOM `<video>` / `<source>` / JS hooks (may have explicit label).
     */
    fun inspectDomStream(
        url: String,
        rawLabel: String = "",
        title: String? = null,
        headers: Map<String, String> = emptyMap(),
        mimeType: String? = null
    ): VideoStream? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val lower = url.lowercase()
        val pathOnly = lower.substringBefore('?').substringBefore('#')
        for (ext in NON_VIDEO_EXTENSIONS) {
            if (pathOnly.endsWith(ext)) return null
        }
        if (AdBlockEngine.isVideoAdUrl(lower)) return null
        for (hint in PREVIEW_HINTS) {
            if (lower.contains(hint)) return null
        }

        val mimeLower = mimeType?.lowercase().orEmpty()
        val isAdaptive = pathOnly.endsWith(".m3u8") ||
            pathOnly.endsWith(".mpd") ||
            lower.contains(".m3u8?") ||
            lower.contains(".mpd?") ||
            mimeLower.contains("mpegurl") ||
            mimeLower.contains("dash+xml")

        val height = maxOf(parseHeightPx(rawLabel), parseHeightPx(lower))
        val label = if (rawLabel.isNotBlank()) {
            normalizeLabel(rawLabel, height, isAdaptive)
        } else {
            formatQualityLabel(height, isAdaptive)
        }

        return VideoStream(
            url = url,
            label = label,
            heightPx = height,
            isAdaptive = isAdaptive,
            headers = headers,
            title = title?.trim()?.takeIf { it.isNotEmpty() },
            mimeType = mimeType?.trim()?.takeIf { it.isNotEmpty() }
        )
    }

    fun parseHeightPx(text: String): Int {
        if (text.isBlank()) return 0
        val lower = text.lowercase()
        if (lower.contains("4k") || lower.contains("uhd") || lower.contains("2160")) return 2160
        if (lower.contains("2k") || lower.contains("qhd") || lower.contains("1440")) return 1440
        if (lower.contains("fhd") || lower.contains("1080")) return 1080
        if (lower.contains("720")) return 720
        val match = RESOLUTION_REGEX.find(lower)
        if (match != null) {
            return match.groupValues[1].toIntOrNull() ?: 0
        }
        if (lower.contains("hd") && !lower.contains("uhd") && !lower.contains("fhd")) return 720
        if (lower.contains("sd")) return 480
        return 0
    }

    fun formatQualityLabel(heightPx: Int, isAdaptive: Boolean): String = when {
        heightPx >= 2160 -> "2160p 4K"
        heightPx >= 1440 -> "1440p QHD"
        heightPx >= 1080 -> "1080p HD"
        heightPx >= 720 -> "720p HD"
        heightPx > 0 -> "${heightPx}p"
        isAdaptive -> "Adaptive"
        else -> "Stream"
    }

    private fun normalizeLabel(raw: String, parsedHeight: Int, isAdaptive: Boolean): String {
        val clean = raw.trim()
        return when {
            parsedHeight >= 2160 && !clean.contains("4K", ignoreCase = true) -> "${parsedHeight}p 4K"
            parsedHeight > 0 && clean.all { it.isDigit() } -> "${parsedHeight}p"
            clean.equals("auto", ignoreCase = true) && isAdaptive -> "Adaptive"
            else -> clean
        }
    }
}

/**
 * Thread-safe per-page stream accumulator that deduplicates variants and picks the highest quality first.
 */
class StreamCollection {
    private val byUrl = LinkedHashMap<String, VideoStream>()

    @Synchronized
    fun clear() {
        byUrl.clear()
    }

    @Synchronized
    fun add(stream: VideoStream): List<VideoStream> {
        val existing = byUrl[stream.url]
        if (existing == null) {
            byUrl[stream.url] = stream
        } else {
            byUrl[stream.url] = existing.copy(
                heightPx = maxOf(existing.heightPx, stream.heightPx),
                isAdaptive = existing.isAdaptive || stream.isAdaptive,
                label = if (stream.heightPx >= existing.heightPx && stream.label.isNotBlank()) stream.label else existing.label,
                headers = existing.headers + stream.headers,
                title = stream.title ?: existing.title,
                mimeType = stream.mimeType ?: existing.mimeType
            )
        }
        return sortedStreamsLocked()
    }

    @Synchronized
    fun getSorted(): List<VideoStream> = sortedStreamsLocked()

    @Synchronized
    fun bestPrimary(): VideoStream? = sortedStreamsLocked().firstOrNull()

    private fun sortedStreamsLocked(): List<VideoStream> {
        return byUrl.values.sortedWith(
            compareByDescending<VideoStream> { isMasterPlaylist(it) }
                .thenByDescending { it.heightPx }
                .thenByDescending { it.isAdaptive }
                .thenByDescending { it.url.contains("2160") || it.url.contains("1080") }
        )
    }

    private fun isMasterPlaylist(stream: VideoStream): Boolean {
        if (!stream.isAdaptive) return false
        val low = stream.url.lowercase()
        if (low.contains("master.m3u8") || low.contains("playlist.m3u8") || low.endsWith(".mpd")) {
            return true
        }
        return stream.heightPx == 0
    }
}
