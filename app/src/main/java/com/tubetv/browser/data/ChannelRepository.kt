package com.tubetv.browser.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Pure Kotlin helper functions for channel JSON encoding, bulk list parsing, and wrap-around zapping.
 */
object ChannelCatalogHelper {

    private val PALETTE = longArrayOf(
        0xFF00E5FF, // Cyan
        0xFFFFB300, // Amber
        0xFF69F0AE, // Mint
        0xFFFF4D6D, // Coral
        0xFFB388FF, // Violet
        0xFF40C4FF  // Sky
    )

    fun normalizeChannelUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun inferNameFromUrl(url: String): String {
        val host = url.substringAfter("://", url)
            .substringBefore('/')
            .substringBefore('?')
            .removePrefix("www.")
        val base = host.substringBefore('.')
        return base.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            .ifEmpty { host.ifEmpty { "Channel" } }
    }

    /**
     * Parses multi-line channel lists supporting:
     * - `Name | https://example.com`
     * - `Name, https://example.com`
     * - `https://example.com` or `example.com`
     * Ignores empty lines and `#` / `!` comments.
     */
    fun parseBulkImport(text: String, startColorIndex: Int = 0): List<Channel> {
        val result = ArrayList<Channel>()
        var colorIdx = startColorIndex
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) continue

            val separator = when {
                line.contains('|') -> '|'
                line.contains(',') -> ','
                else -> null
            }

            val (namePart, urlPart) = if (separator != null) {
                val left = line.substringBefore(separator).trim()
                val right = line.substringAfter(separator).trim()
                if (right.contains('.') || right.startsWith("http", ignoreCase = true)) {
                    left to right
                } else {
                    "" to line
                }
            } else {
                "" to line
            }

            val normalizedUrl = normalizeChannelUrl(urlPart)
            if (normalizedUrl.isEmpty() || !normalizedUrl.contains('.')) continue

            val finalName = namePart.ifEmpty { inferNameFromUrl(normalizedUrl) }
            val color = PALETTE[colorIdx % PALETTE.size]
            colorIdx++

            result.add(
                Channel(
                    id = "ch_${UUID.randomUUID().toString().take(8)}",
                    name = finalName,
                    url = normalizedUrl,
                    category = "Custom",
                    accentColorHex = color
                )
            )
        }
        return result
    }

    fun nextChannel(channels: List<Channel>, currentId: String?): Channel? {
        if (channels.isEmpty()) return null
        val idx = channels.indexOfFirst { it.id == currentId }
        if (idx < 0) return channels.first()
        return channels[(idx + 1) % channels.size]
    }

    fun prevChannel(channels: List<Channel>, currentId: String?): Channel? {
        if (channels.isEmpty()) return null
        val idx = channels.indexOfFirst { it.id == currentId }
        if (idx < 0) return channels.last()
        return channels[(idx - 1 + channels.size) % channels.size]
    }

    fun toJson(channels: List<Channel>): String {
        val arr = JSONArray()
        for (ch in channels) {
            arr.put(
                JSONObject().apply {
                    put("id", ch.id)
                    put("name", ch.name)
                    put("url", ch.url)
                    put("category", ch.category)
                    put("accentColorHex", ch.accentColorHex)
                    put("desktopMode", ch.desktopMode)
                    put("adBlockEnabled", ch.adBlockEnabled)
                    put("autoNativePlayer", ch.autoNativePlayer)
                }
            )
        }
        return arr.toString(2)
    }

    fun fromJson(json: String): List<Channel> {
        val arr = JSONArray(json)
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    Channel(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        url = obj.getString("url"),
                        category = obj.optString("category", "Tube"),
                        accentColorHex = obj.optLong("accentColorHex", 0xFF00E5FF),
                        desktopMode = obj.optBoolean("desktopMode", true),
                        adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
                        autoNativePlayer = obj.optBoolean("autoNativePlayer", true)
                    )
                )
            }
        }
    }

    fun starterChannels(): List<Channel> = listOf(
        Channel(
            id = "starter_peertube",
            name = "PeerTube Explore",
            url = "https://peertube.tv/videos/trending",
            category = "HD Streams",
            accentColorHex = 0xFF00E5FF,
            desktopMode = true,
            adBlockEnabled = true,
            autoNativePlayer = true
        ),
        Channel(
            id = "starter_blender",
            name = "Blender Studio",
            url = "https://studio.blender.org/films/",
            category = "4K Showcase",
            accentColorHex = 0xFFFFB300,
            desktopMode = true,
            adBlockEnabled = true,
            autoNativePlayer = true
        ),
        Channel(
            id = "starter_archive",
            name = "Internet Archive TV",
            url = "https://archive.org/details/movies",
            category = "Classic Tube",
            accentColorHex = 0xFF69F0AE,
            desktopMode = true,
            adBlockEnabled = true,
            autoNativePlayer = true
        ),
        Channel(
            id = "starter_search",
            name = "DuckDuckGo Search",
            url = "https://duckduckgo.com/",
            category = "Quick Search",
            accentColorHex = 0xFFB388FF,
            desktopMode = true,
            adBlockEnabled = true,
            autoNativePlayer = true
        )
    )
}

/**
 * Persists user-configured TV channels to `filesDir/channels.json`.
 */
class ChannelRepository(context: Context) {

    private val channelsFile = File(context.filesDir, "channels.json")

    private val _channels = MutableStateFlow<List<Channel>>(emptyList())
    val channels: StateFlow<List<Channel>> = _channels.asStateFlow()

    suspend fun initialize() {
        withContext(Dispatchers.IO) {
            val loaded = if (channelsFile.exists()) {
                try {
                    ChannelCatalogHelper.fromJson(channelsFile.readText())
                } catch (_: Throwable) {
                    emptyList()
                }
            } else {
                emptyList()
            }

            if (loaded.isEmpty()) {
                val starters = ChannelCatalogHelper.starterChannels()
                _channels.value = starters
                saveToDisk(starters)
            } else {
                _channels.value = loaded
            }
        }
    }

    suspend fun addChannel(channel: Channel) {
        val normalized = channel.copy(
            id = channel.id.ifBlank { "ch_${UUID.randomUUID().toString().take(8)}" },
            url = ChannelCatalogHelper.normalizeChannelUrl(channel.url),
            name = channel.name.trim().ifEmpty { ChannelCatalogHelper.inferNameFromUrl(channel.url) }
        )
        updateAndSave(_channels.value + normalized)
    }

    suspend fun updateChannel(channel: Channel) {
        val normalized = channel.copy(
            url = ChannelCatalogHelper.normalizeChannelUrl(channel.url),
            name = channel.name.trim().ifEmpty { ChannelCatalogHelper.inferNameFromUrl(channel.url) }
        )
        updateAndSave(_channels.value.map { if (it.id == normalized.id) normalized else it })
    }

    suspend fun deleteChannel(id: String) {
        updateAndSave(_channels.value.filterNot { it.id == id })
    }

    suspend fun moveChannel(fromIndex: Int, toIndex: Int) {
        val current = _channels.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        updateAndSave(current)
    }

    suspend fun importChannels(newChannels: List<Channel>, replaceExisting: Boolean = false) {
        if (newChannels.isEmpty()) return
        val merged = if (replaceExisting) {
            newChannels
        } else {
            val existingUrls = _channels.value.map { it.url.lowercase() }.toSet()
            _channels.value + newChannels.filter { it.url.lowercase() !in existingUrls }
        }
        updateAndSave(merged)
    }

    fun nextChannel(currentId: String?): Channel? =
        ChannelCatalogHelper.nextChannel(_channels.value, currentId)

    fun prevChannel(currentId: String?): Channel? =
        ChannelCatalogHelper.prevChannel(_channels.value, currentId)

    private suspend fun updateAndSave(updated: List<Channel>) {
        _channels.value = updated
        withContext(Dispatchers.IO) {
            saveToDisk(updated)
        }
    }

    private fun saveToDisk(list: List<Channel>) {
        channelsFile.writeText(ChannelCatalogHelper.toJson(list))
    }
}
