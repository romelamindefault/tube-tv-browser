package com.tubetv.browser.adblock

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe, lock-free AdBlock engine designed for WebView `shouldInterceptRequest` IO threads.
 */
class AdBlockEngine {

    private val ruleSetRef = AtomicReference(CompiledRuleSet())
    private val sessionBlockedCount = AtomicInteger(0)
    private val pageBlockedCount = AtomicInteger(0)

    private val _stats = MutableStateFlow(AdBlockStats())
    val stats: StateFlow<AdBlockStats> = _stats.asStateFlow()

    fun updateRules(newRuleSet: CompiledRuleSet) {
        ruleSetRef.set(newRuleSet)
        publishStats()
    }

    fun resetPageBlockedCount() {
        pageBlockedCount.set(0)
        publishStats()
    }

    fun recordManualBlock() {
        sessionBlockedCount.incrementAndGet()
        pageBlockedCount.incrementAndGet()
        publishStats()
    }

    fun getTotalRuleCount(): Int = ruleSetRef.get().totalRuleCount

    fun getDomainsSnapshot(limit: Int = 2000): Pair<List<String>, List<String>> {
        val rules = ruleSetRef.get()
        return rules.blockedDomains.take(limit) to rules.thirdPartyBlockedDomains.take(limit)
    }

    /**
     * Evaluates whether [requestUrl] initiated from [pageUrl] should be blocked.
     */
    fun shouldBlock(requestUrl: String, pageUrl: String?): BlockDecision {
        val rules = ruleSetRef.get()
        if (rules.totalRuleCount == 0) return NOT_BLOCKED

        val lowerUrl = requestUrl.lowercase()
        val reqHost = extractHost(lowerUrl)
        val pageHost = pageUrl?.let { extractHost(it.lowercase()) }

        // 1. Check domain exceptions first
        if (reqHost != null && matchesDomainSet(reqHost, rules.exceptionDomains)) {
            return NOT_BLOCKED
        }

        val isVideoAd = isVideoAdUrl(lowerUrl)

        // 2. Direct domain match (fastest O(labels) lookup)
        if (reqHost != null) {
            if (matchesDomainSet(reqHost, rules.blockedDomains)) {
                return BlockDecision(blocked = true, isVideoAd = isVideoAd, matchedRule = reqHost)
            }

            val isThirdParty = isThirdParty(reqHost, pageHost)
            if (isThirdParty && matchesDomainSet(reqHost, rules.thirdPartyBlockedDomains)) {
                return BlockDecision(blocked = true, isVideoAd = isVideoAd, matchedRule = "$reqHost (3p)")
            }

            // 3. Domain-restricted rules ($domain=...)
            if (pageHost != null && rules.domainRestrictedRules.isNotEmpty()) {
                for (restricted in rules.domainRestrictedRules) {
                    if (hostMatchesSuffix(reqHost, restricted.blockedDomain) &&
                        matchesDomainSet(pageHost, restricted.pageDomains)
                    ) {
                        return BlockDecision(
                            blocked = true,
                            isVideoAd = isVideoAd,
                            matchedRule = restricted.rawRule
                        )
                    }
                }
            }
        }

        // 4. Token-indexed URL pattern rules
        val isThirdParty = reqHost != null && isThirdParty(reqHost, pageHost)
        if (rules.urlKeywords.isNotEmpty()) {
            var tokenStart = -1
            for (i in lowerUrl.indices) {
                val c = lowerUrl[i]
                val isToken = (c in 'a'..'z') || (c in '0'..'9')
                if (isToken) {
                    if (tokenStart < 0) tokenStart = i
                } else if (tokenStart >= 0) {
                    if (i - tokenStart >= 3) {
                        val token = lowerUrl.substring(tokenStart, i)
                        val candidates = rules.urlKeywords[token]
                        if (candidates != null) {
                            for (rule in candidates) {
                                if (matchesPatternRule(rule, lowerUrl, reqHost, pageHost, isThirdParty)) {
                                    return BlockDecision(
                                        blocked = true,
                                        isVideoAd = isVideoAd,
                                        matchedRule = rule.rawRule
                                    )
                                }
                            }
                        }
                    }
                    tokenStart = -1
                }
            }
            if (tokenStart >= 0 && lowerUrl.length - tokenStart >= 3) {
                val token = lowerUrl.substring(tokenStart)
                val candidates = rules.urlKeywords[token]
                if (candidates != null) {
                    for (rule in candidates) {
                        if (matchesPatternRule(rule, lowerUrl, reqHost, pageHost, isThirdParty)) {
                            return BlockDecision(
                                blocked = true,
                                isVideoAd = isVideoAd,
                                matchedRule = rule.rawRule
                            )
                        }
                    }
                }
            }
        }

        // 5. Fallback non-indexed patterns
        for (rule in rules.fallbackPatterns) {
            if (matchesPatternRule(rule, lowerUrl, reqHost, pageHost, isThirdParty)) {
                return BlockDecision(
                    blocked = true,
                    isVideoAd = isVideoAd,
                    matchedRule = rule.rawRule
                )
            }
        }

        return NOT_BLOCKED
    }

    /**
     * Checks and increments counters when blocking inside WebViewClient.
     */
    fun evaluateAndRecord(requestUrl: String, pageUrl: String?): BlockDecision {
        val decision = shouldBlock(requestUrl, pageUrl)
        if (decision.blocked) {
            sessionBlockedCount.incrementAndGet()
            pageBlockedCount.incrementAndGet()
            publishStats()
        }
        return decision
    }

    /**
     * Checks whether a popup or navigation redirect target should be suppressed.
     */
    fun isPopupOrRedirectBlocked(targetUrl: String, currentPageUrl: String?): Boolean {
        val lower = targetUrl.lowercase()
        if (lower.startsWith("intent:") || lower.startsWith("market:") || lower.startsWith("tel:") || lower.startsWith("mailto:")) {
            return true
        }
        val decision = shouldBlock(targetUrl, currentPageUrl)
        return decision.blocked
    }

    /**
     * Builds compact CSS rules for hiding ad containers and overlays on [pageUrl].
     */
    fun buildCosmeticCss(pageUrl: String?): String {
        val rules = ruleSetRef.get()
        val selectors = ArrayList<String>(rules.globalCosmeticSelectors.size + 16)
        selectors.addAll(rules.globalCosmeticSelectors)

        val host = pageUrl?.let { extractHost(it.lowercase()) }
        if (host != null && rules.domainCosmeticSelectors.isNotEmpty()) {
            var h: String? = host
            while (h != null) {
                rules.domainCosmeticSelectors[h]?.let { selectors.addAll(it) }
                val dot = h.indexOf('.')
                h = if (dot > 0) h.substring(dot + 1) else null
            }
        }

        if (selectors.isEmpty()) return ""
        return buildString(selectors.size * 24) {
            // Chunk selectors in groups of 40 so one invalid selector doesn't invalidate all
            val chunkSize = 40
            var i = 0
            while (i < selectors.size) {
                val end = minOf(i + chunkSize, selectors.size)
                for (j in i until end) {
                    if (j > i) append(',')
                    append(selectors[j])
                }
                append("{display:none!important;visibility:hidden!important;opacity:0!important;pointer-events:none!important;}\n")
                i = end
            }
        }
    }

    private fun publishStats() {
        _stats.value = AdBlockStats(
            sessionBlocked = sessionBlockedCount.get(),
            pageBlocked = pageBlockedCount.get(),
            totalRules = ruleSetRef.get().totalRuleCount
        )
    }

    private fun matchesPatternRule(
        rule: UrlPatternRule,
        lowerUrl: String,
        reqHost: String?,
        pageHost: String?,
        isThirdParty: Boolean
    ): Boolean {
        if (rule.thirdPartyOnly && !isThirdParty) return false
        if (rule.firstPartyOnly && isThirdParty) return false
        if (rule.anchorHost != null) {
            if (reqHost == null || !hostMatchesSuffix(reqHost, rule.anchorHost)) return false
        }
        if (rule.allowedPageDomains.isNotEmpty()) {
            if (pageHost == null || !matchesDomainSet(pageHost, rule.allowedPageDomains)) return false
        }
        if (rule.wildcardSegments.isEmpty()) return true

        var searchFrom = 0
        for (seg in rule.wildcardSegments) {
            val found = lowerUrl.indexOf(seg, searchFrom)
            if (found < 0) return false
            searchFrom = found + seg.length
        }
        return true
    }

    private fun matchesDomainSet(host: String, domainSet: Set<String>): Boolean {
        if (domainSet.isEmpty()) return false
        var current: String? = host
        while (current != null) {
            if (domainSet.contains(current)) return true
            val dot = current.indexOf('.')
            current = if (dot > 0) current.substring(dot + 1) else null
        }
        return false
    }

    private fun hostMatchesSuffix(host: String, target: String): Boolean {
        if (host == target) return true
        if (host.length <= target.length) return false
        return host.endsWith(target) && host[host.length - target.length - 1] == '.'
    }

    private fun isThirdParty(reqHost: String, pageHost: String?): Boolean {
        if (pageHost.isNullOrEmpty()) return false
        return baseDomain(reqHost) != baseDomain(pageHost)
    }

    companion object {
        private val NOT_BLOCKED = BlockDecision(blocked = false)

        private val VIDEO_AD_KEYWORDS = arrayOf(
            "vast", "vmap", "preroll", "pre-roll", "midroll", "mid-roll",
            "postroll", "adtag", "ima3", "imasdk", "pubads", "videoad",
            "video_ad", "spotx", "springserve", "fwmrm", "innovid"
        )

        fun isVideoAdUrl(lowerUrl: String): Boolean {
            for (kw in VIDEO_AD_KEYWORDS) {
                if (lowerUrl.contains(kw)) return true
            }
            return false
        }

        /**
         * Fast pure-Kotlin host extraction (no android.net.Uri dependency so JVM unit tests work directly).
         */
        fun extractHost(lowerUrl: String): String? {
            val schemeEnd = lowerUrl.indexOf("://")
            val start = if (schemeEnd >= 0) schemeEnd + 3 else 0
            if (start >= lowerUrl.length) return null

            var end = lowerUrl.length
            for (i in start until lowerUrl.length) {
                val c = lowerUrl[i]
                if (c == '/' || c == '?' || c == '#' || c == ':') {
                    end = i
                    break
                }
            }
            if (end <= start) return null
            var host = lowerUrl.substring(start, end)
            val atIdx = host.lastIndexOf('@')
            if (atIdx >= 0) host = host.substring(atIdx + 1)
            return host.trimEnd('.').ifEmpty { null }
        }

        /**
         * Approximate eTLD+1 comparison for 1st-party vs 3rd-party classification.
         */
        fun baseDomain(host: String): String {
            val parts = host.split('.')
            if (parts.size <= 2) return host
            val last = parts.last()
            val secondLast = parts[parts.size - 2]
            val twoLevelSuffix = last.length == 2 && secondLast in TWO_LEVEL_TLDS && parts.size >= 3
            return if (twoLevelSuffix) {
                "${parts[parts.size - 3]}.$secondLast.$last"
            } else {
                "$secondLast.$last"
            }
        }

        private val TWO_LEVEL_TLDS = setOf("co", "com", "net", "org", "gov", "edu", "ac")
    }
}
