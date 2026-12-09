package com.tubetv.browser.adblock

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Manages bundled, remote, and user-added AdBlock filter lists + custom manual rules.
 * Compiles enabled lists into [AdBlockEngine] on a background dispatcher.
 */
class FilterListRepository(
    private val context: Context,
    private val engine: AdBlockEngine
) {
    private val rootDir = File(context.filesDir, "adblock")
    private val listsDir = File(rootDir, "lists")
    private val subscriptionsFile = File(rootDir, "subscriptions.json")
    private val customRulesFile = File(rootDir, "custom_rules.txt")
    private val mutex = Mutex()

    private val _subscriptions = MutableStateFlow<List<FilterListSubscription>>(emptyList())
    val subscriptions: StateFlow<List<FilterListSubscription>> = _subscriptions.asStateFlow()

    private val _customRules = MutableStateFlow<List<String>>(emptyList())
    val customRules: StateFlow<List<String>> = _customRules.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    suspend fun initialize() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                rootDir.mkdirs()
                listsDir.mkdirs()

                val defaults = defaultSubscriptions()
                val loaded = loadSubscriptionsFromDisk()
                if (loaded.isEmpty()) {
                    saveSubscriptionsToDisk(defaults)
                    _subscriptions.value = defaults
                } else {
                    val defaultsById = defaults.associateBy { it.id }
                    val merged = loaded.map { existing ->
                        val def = defaultsById[existing.id]
                        if (def != null &&
                            (existing.uBlockKey == null || existing.uBlockKey == "fanboy-annoyance") &&
                            def.uBlockKey != null
                        ) {
                            existing.copy(uBlockKey = def.uBlockKey)
                        } else {
                            existing
                        }
                    } + defaults.filter { def -> loaded.none { it.id == def.id } }
                    _subscriptions.value = merged
                    saveSubscriptionsToDisk(merged)
                }

                _customRules.value = loadCustomRulesFromDisk()
                recompileLocked()
            }
        }
    }

    suspend fun toggleSubscription(id: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = _subscriptions.value.map { sub ->
                    if (sub.id == id) sub.copy(isEnabled = enabled) else sub
                }
                _subscriptions.value = updated
                saveSubscriptionsToDisk(updated)
            }
        }
        // If user just enabled a remote list that hasn't been downloaded yet, fetch it
        val target = _subscriptions.value.firstOrNull { it.id == id }
        if (target != null && enabled && !target.isBundled && !listFileFor(id).exists()) {
            updateSubscription(id)
        } else {
            withContext(Dispatchers.IO) {
                mutex.withLock { recompileLocked() }
            }
        }
    }

    suspend fun addSubscription(name: String, rawUrl: String): Result<FilterListSubscription> {
        val normalizedUrl = normalizeUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid http(s) filter list URL"))

        val cleanName = name.trim().ifEmpty {
            normalizedUrl.substringAfter("://").substringBefore('/')
        }
        val newSub = FilterListSubscription(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            url = normalizedUrl,
            isBundled = false,
            isEnabled = true
        )

        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = _subscriptions.value + newSub
                _subscriptions.value = updated
                saveSubscriptionsToDisk(updated)
            }
        }

        val downloadResult = updateSubscription(newSub.id)
        return downloadResult.map {
            _subscriptions.value.firstOrNull { it.id == newSub.id } ?: newSub
        }
    }

    suspend fun editSubscription(id: String, newName: String, rawUrl: String): Result<FilterListSubscription> {
        val existing = _subscriptions.value.firstOrNull { it.id == id }
            ?: return Result.failure(IllegalArgumentException("Filter list not found"))
        if (existing.isBundled) {
            return Result.failure(IllegalArgumentException("Built-in list cannot be modified"))
        }
        val normalizedUrl = normalizeUrl(rawUrl)
            ?: return Result.failure(IllegalArgumentException("Enter a valid http(s) filter list URL"))

        val cleanName = newName.trim().ifEmpty {
            normalizedUrl.substringAfter("://").substringBefore('/')
        }
        val urlChanged = normalizedUrl != existing.url

        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (urlChanged) {
                    listFileFor(id).delete()
                }
                val updated = _subscriptions.value.map { sub ->
                    if (sub.id == id) {
                        sub.copy(
                            name = cleanName,
                            url = normalizedUrl,
                            lastError = null
                        )
                    } else sub
                }
                _subscriptions.value = updated
                saveSubscriptionsToDisk(updated)
            }
        }

        val downloadResult = updateSubscription(id)
        return downloadResult.map {
            _subscriptions.value.firstOrNull { it.id == id } ?: existing.copy(name = cleanName, url = normalizedUrl)
        }
    }

    suspend fun downloadMissingEnabled() {
        val missing = _subscriptions.value.filter {
            it.isEnabled && !it.isBundled && !listFileFor(it.id).exists()
        }
        for (sub in missing) {
            updateSubscription(sub.id)
        }
    }

    suspend fun removeSubscription(id: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val target = _subscriptions.value.firstOrNull { it.id == id } ?: return@withLock
                if (target.isBundled) return@withLock
                listFileFor(id).delete()
                val updated = _subscriptions.value.filterNot { it.id == id }
                _subscriptions.value = updated
                saveSubscriptionsToDisk(updated)
                recompileLocked()
            }
        }
    }

    suspend fun updateSubscription(id: String): Result<Int> = withContext(Dispatchers.IO) {
        val target = _subscriptions.value.firstOrNull { it.id == id }
            ?: return@withContext Result.failure(IllegalArgumentException("Filter list not found"))

        if (target.isBundled) {
            mutex.withLock { recompileLocked() }
            return@withContext Result.success(target.ruleCount)
        }

        _isBusy.value = true
        try {
            val content = downloadText(target.url)
            val lines = content.lineSequence().toList()
            val ruleCount = AdBlockRuleParser.compile(lines.asSequence()).totalRuleCount
            listFileFor(id).writeText(content)

            mutex.withLock {
                val updated = _subscriptions.value.map { sub ->
                    if (sub.id == id) {
                        sub.copy(
                            ruleCount = ruleCount,
                            lastUpdatedMs = System.currentTimeMillis(),
                            lastError = null
                        )
                    } else sub
                }
                _subscriptions.value = updated
                saveSubscriptionsToDisk(updated)
                recompileLocked()
            }
            Result.success(ruleCount)
        } catch (t: Throwable) {
            val msg = t.message ?: "Download failed"
            mutex.withLock {
                val updated = _subscriptions.value.map { sub ->
                    if (sub.id == id) sub.copy(lastError = msg) else sub
                }
                _subscriptions.value = updated
                saveSubscriptionsToDisk(updated)
            }
            Result.failure(t)
        } finally {
            _isBusy.value = false
        }
    }

    suspend fun updateAllEnabled() {
        val enabledRemote = _subscriptions.value.filter { it.isEnabled && !it.isBundled }
        for (sub in enabledRemote) {
            updateSubscription(sub.id)
        }
    }

    suspend fun addCustomRule(rawRule: String) {
        val rule = rawRule.trim()
        if (rule.isEmpty()) return
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val current = _customRules.value
                if (rule in current) return@withLock
                val updated = current + rule
                _customRules.value = updated
                saveCustomRulesToDisk(updated)
                recompileLocked()
            }
        }
    }

    suspend fun removeCustomRule(rule: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val updated = _customRules.value.filterNot { it == rule }
                _customRules.value = updated
                saveCustomRulesToDisk(updated)
                recompileLocked()
            }
        }
    }

    private fun recompileLocked() {
        val subs = _subscriptions.value
        val sequences = ArrayList<Sequence<String>>(subs.size + 1)
        val updatedCounts = HashMap<String, Int>()

        for (sub in subs) {
            if (!sub.isEnabled) continue
            if (sub.isBundled) {
                val bundledText = readBundledAsset()
                val lines = bundledText.lines()
                sequences.add(lines.asSequence())
                if (sub.ruleCount == 0) {
                    updatedCounts[sub.id] = AdBlockRuleParser.compile(lines.asSequence()).totalRuleCount
                }
            } else {
                val file = listFileFor(sub.id)
                if (file.exists()) {
                    val lines = file.readLines()
                    sequences.add(lines.asSequence())
                    if (sub.ruleCount == 0) {
                        updatedCounts[sub.id] = AdBlockRuleParser.compile(lines.asSequence()).totalRuleCount
                    }
                }
            }
        }

        val custom = _customRules.value
        if (custom.isNotEmpty()) {
            sequences.add(custom.asSequence())
        }

        val compiled = AdBlockRuleParser.compile(
            sequence {
                for (seq in sequences) yieldAll(seq)
            }
        )
        engine.updateRules(compiled)

        if (updatedCounts.isNotEmpty()) {
            val refreshed = subs.map { sub ->
                val count = updatedCounts[sub.id]
                if (count != null) sub.copy(ruleCount = count) else sub
            }
            _subscriptions.value = refreshed
            saveSubscriptionsToDisk(refreshed)
        }
    }

    private fun readBundledAsset(): String {
        return context.assets.open(BUNDLED_ASSET_PATH).bufferedReader().use { it.readText() }
    }

    private fun listFileFor(id: String): File = File(listsDir, "$id.txt")

    private fun downloadText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "TubeTV-AdBlock/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val bytes = conn.inputStream.use { input ->
                val buffer = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var total = 0
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    total += n
                    if (total > MAX_DOWNLOAD_BYTES) {
                        throw IllegalStateException("Filter list exceeds 15 MB limit")
                    }
                    out.write(buffer, 0, n)
                }
                out.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    private fun loadSubscriptionsFromDisk(): List<FilterListSubscription> {
        if (!subscriptionsFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(subscriptionsFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        FilterListSubscription(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            url = obj.optString("url", ""),
                            isBundled = obj.optBoolean("isBundled", false),
                            isEnabled = obj.optBoolean("isEnabled", true),
                            ruleCount = obj.optInt("ruleCount", 0),
                            lastUpdatedMs = obj.optLong("lastUpdatedMs", 0L),
                            lastError = obj.optString("lastError", "").ifEmpty { null },
                            uBlockKey = obj.optString("uBlockKey", "").ifEmpty { null }
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveSubscriptionsToDisk(list: List<FilterListSubscription>) {
        val arr = JSONArray()
        for (sub in list) {
            arr.put(
                JSONObject().apply {
                    put("id", sub.id)
                    put("name", sub.name)
                    put("url", sub.url)
                    put("isBundled", sub.isBundled)
                    put("isEnabled", sub.isEnabled)
                    put("ruleCount", sub.ruleCount)
                    put("lastUpdatedMs", sub.lastUpdatedMs)
                    put("lastError", sub.lastError ?: "")
                    put("uBlockKey", sub.uBlockKey ?: "")
                }
            )
        }
        subscriptionsFile.writeText(arr.toString(2))
    }

    /**
     * Builds the configuration payload for uBlock Origin's native bridge:
     * (selected stock uBO keys, external filter list URLs, merged user filters text).
     */
    fun buildUBlockSyncPayload(): Triple<List<String>, List<String>, String> {
        val subs = _subscriptions.value
        val stockKeys = LinkedHashSet<String>()
        val externalUrls = LinkedHashSet<String>()

        for (sub in subs) {
            if (!sub.isEnabled) continue
            val key = sub.uBlockKey
            if (!key.isNullOrBlank()) {
                val resolvedKey = if (key == "fanboy-annoyance") "easylist-annoyances" else key
                stockKeys.add(resolvedKey)
                if (resolvedKey == "ublock-filters") {
                    stockKeys.add("ublock-badware")
                    stockKeys.add("ublock-privacy")
                    stockKeys.add("ublock-quick-fixes")
                    stockKeys.add("ublock-unbreak")
                } else if (resolvedKey == "easylist-annoyances") {
                    stockKeys.add("ublock-annoyances")
                    stockKeys.add("easylist-chat")
                    stockKeys.add("easylist-notifications")
                }
            } else if (!sub.isBundled && sub.url.startsWith("http", ignoreCase = true)) {
                externalUrls.add(sub.url)
            }
        }

        val userFilters = buildString {
            val bundled = runCatching { readBundledAsset() }.getOrDefault("")
            if (bundled.isNotBlank()) {
                append(bundled.trim())
                append("\n")
            }
            val custom = _customRules.value
            if (custom.isNotEmpty()) {
                append("! --- TubeTV Custom Rules ---\n")
                append(custom.joinToString("\n"))
                append("\n")
            }
        }
        return Triple(stockKeys.toList(), externalUrls.toList(), userFilters)
    }

    fun buildHelperBlocklists(): Pair<List<String>, List<String>> = engine.getDomainsSnapshot(2000)

    private fun loadCustomRulesFromDisk(): List<String> {
        if (!customRulesFile.exists()) return emptyList()
        return customRulesFile.readLines().map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun saveCustomRulesToDisk(rules: List<String>) {
        customRulesFile.writeText(rules.joinToString("\n"))
    }

    private fun defaultSubscriptions(): List<FilterListSubscription> = listOf(
        FilterListSubscription(
            id = "bundled_core",
            name = "TubeTV & uBlock Core Filters (Built-in)",
            url = "asset://$BUNDLED_ASSET_PATH",
            isBundled = true,
            isEnabled = true,
            uBlockKey = "ublock-filters"
        ),
        FilterListSubscription(
            id = "easylist",
            name = "EasyList (General Ads & Popups)",
            url = "https://easylist.to/easylist/easylist.txt",
            isBundled = false,
            isEnabled = true,
            uBlockKey = "easylist"
        ),
        FilterListSubscription(
            id = "easyprivacy",
            name = "EasyPrivacy (Trackers)",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            isBundled = false,
            isEnabled = true,
            uBlockKey = "easyprivacy"
        ),
        FilterListSubscription(
            id = "fanboy_annoyance",
            name = "Fanboy's / EasyList Annoyance List (Popups & Overlays)",
            url = "https://secure.fanboy.co.nz/fanboy-annoyance.txt",
            isBundled = false,
            isEnabled = true,
            uBlockKey = "easylist-annoyances"
        ),
        FilterListSubscription(
            id = "peter_lowe",
            name = "Peter Lowe's Ad & Tracking Servers",
            url = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=adblockplus&showintro=0&mimetype=plaintext",
            isBundled = false,
            isEnabled = true,
            uBlockKey = "plowe-0"
        ),
        FilterListSubscription(
            id = "fanboy_social",
            name = "Fanboy's Social Blocking List",
            url = "https://easylist.to/easylist/fanboy-social.txt",
            isBundled = false,
            isEnabled = false,
            uBlockKey = "fanboy-social"
        ),
        FilterListSubscription(
            id = "fanboy_cookie",
            name = "EasyList / Fanboy Cookie Notices",
            url = "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt",
            isBundled = false,
            isEnabled = false,
            uBlockKey = "fanboy-cookiemonster"
        ),
        FilterListSubscription(
            id = "hagezi_light",
            name = "HaGeZi Multi Light (Hosts)",
            url = "https://cdn.jsdelivr.net/gh/hagezi/dns-blocklists@latest/adblock/light.txt",
            isBundled = false,
            isEnabled = false
        )
    )

    private fun normalizeUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        return try {
            val u = URL(withScheme)
            if (u.host.isNullOrBlank()) null else withScheme
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val BUNDLED_ASSET_PATH = "adblock/core_tube_adblock.txt"
        private const val MAX_DOWNLOAD_BYTES = 15 * 1024 * 1024
    }
}
