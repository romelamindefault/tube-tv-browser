package com.tubetv.browser.adblock

/**
 * Compiled, immutable rule set optimized for fast concurrent lookups on WebView IO threads.
 */
data class CompiledRuleSet(
    val blockedDomains: Set<String> = emptySet(),
    val thirdPartyBlockedDomains: Set<String> = emptySet(),
    val exceptionDomains: Set<String> = emptySet(),
    val urlKeywords: Map<String, List<UrlPatternRule>> = emptyMap(),
    val fallbackPatterns: List<UrlPatternRule> = emptyList(),
    val domainRestrictedRules: List<DomainRestrictedRule> = emptyList(),
    val globalCosmeticSelectors: List<String> = emptyList(),
    val domainCosmeticSelectors: Map<String, List<String>> = emptyMap(),
    val totalRuleCount: Int = 0
)

data class UrlPatternRule(
    val rawRule: String,
    val patternLower: String,
    val wildcardSegments: List<String>,
    val thirdPartyOnly: Boolean = false,
    val firstPartyOnly: Boolean = false,
    val anchorHost: String? = null,
    val allowedPageDomains: Set<String> = emptySet()
)

data class DomainRestrictedRule(
    val blockedDomain: String,
    val pageDomains: Set<String>,
    val rawRule: String
)

/**
 * Parses standard Adblock Plus / EasyList, hosts-file, plain-domain, and cosmetic rules
 * into a token-indexed [CompiledRuleSet] with zero external dependencies.
 */
object AdBlockRuleParser {

    private const val MAX_GLOBAL_COSMETIC_SELECTORS = 600
    private val NON_DOMAIN_HOSTS = setOf(
        "0.0.0.0",
        "127.0.0.1",
        "::1",
        "localhost",
        "localhost.localdomain",
        "local",
        "broadcasthost"
    )

    fun compile(ruleSources: Sequence<String>): CompiledRuleSet {
        val blockedDomains = HashSet<String>(8192)
        val thirdPartyBlockedDomains = HashSet<String>(4096)
        val exceptionDomains = HashSet<String>(512)
        val urlKeywords = HashMap<String, MutableList<UrlPatternRule>>(2048)
        val fallbackPatterns = ArrayList<UrlPatternRule>(256)
        val domainRestrictedRules = ArrayList<DomainRestrictedRule>(128)
        val globalCosmeticSelectors = LinkedHashSet<String>(256)
        val domainCosmeticSelectors = HashMap<String, MutableList<String>>(128)
        var totalRules = 0

        for (rawLine in ruleSources) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("!") || line.startsWith("[Adblock")) continue

            // Cosmetic rules: ##selector or domain1,domain2##selector
            val cosmeticIdx = line.indexOf("##")
            if (cosmeticIdx >= 0) {
                // Skip exception cosmetic (#@#), scriptlets (#%#), extended (#?#), style (#$#)
                if (line.contains("#@#") || line.contains("#?#") || line.contains("#$#") || line.contains("#%#")) {
                    continue
                }
                val selector = line.substring(cosmeticIdx + 2).trim()
                if (selector.isEmpty() || selector.length > 200) continue
                if (cosmeticIdx == 0) {
                    if (globalCosmeticSelectors.size < MAX_GLOBAL_COSMETIC_SELECTORS) {
                        globalCosmeticSelectors.add(selector)
                        totalRules++
                    }
                } else {
                    val domainsPart = line.substring(0, cosmeticIdx)
                    val domains = domainsPart.split(',')
                    for (dom in domains) {
                        val clean = dom.trim().lowercase()
                        if (clean.isNotEmpty() && !clean.startsWith("~") && isLikelyHost(clean)) {
                            domainCosmeticSelectors.getOrPut(clean) { ArrayList(4) }.add(selector)
                        }
                    }
                    totalRules++
                }
                continue
            }

            // Skip cosmetic exceptions / procedural rules that don't use ##
            if (line.startsWith("#") && !line.startsWith("# ") && !line.startsWith("#\t")) {
                // Plain `#` comment vs hosts comment
                if (!line.contains('.')) continue
            }
            if (line.startsWith("#")) continue
            if (line.contains("#@#") || line.contains("#?#") || line.contains("#$#")) continue

            // Exception rules: @@||domain^
            if (line.startsWith("@@")) {
                val ex = line.substring(2)
                val (patternPart, _) = splitOptions(ex)
                if (patternPart.startsWith("||")) {
                    val host = extractAnchoredHost(patternPart.substring(2))
                    if (host != null && patternPart.substring(2).removePrefix(host).let { it.isEmpty() || it == "^" || it == "/" }) {
                        exceptionDomains.add(host)
                        totalRules++
                    }
                }
                continue
            }

            // Hosts file format: `0.0.0.0 ad.example.com` or `127.0.0.1 ad.example.com`
            if (line.startsWith("0.0.0.0 ") || line.startsWith("0.0.0.0\t") ||
                line.startsWith("127.0.0.1 ") || line.startsWith("127.0.0.1\t")
            ) {
                val stripped = line.substringBefore('#').trim()
                val parts = stripped.split(WhitespaceRegex)
                if (parts.size >= 2) {
                    val host = parts[1].lowercase()
                    if (host !in NON_DOMAIN_HOSTS && isLikelyHost(host)) {
                        blockedDomains.add(host)
                        totalRules++
                    }
                }
                continue
            }

            val (patternRaw, optionsRaw) = splitOptions(line)
            if (patternRaw.isEmpty()) continue

            // Skip regex literals (/.../) containing regex metacharacters; keep simple path segments like /vast/
            if (patternRaw.startsWith("/") && patternRaw.endsWith("/") && patternRaw.length > 2 &&
                patternRaw.any { it == '\\' || it == '[' || it == '(' || it == ')' || it == '+' || it == '?' || it == '{' || it == '^' || it == '|' }
            ) {
                continue
            }

            val parsedOpts = parseOptions(optionsRaw)
            if (parsedOpts.unsupported) continue

            // Pure domain anchor: ||example.com^ (or ||example.com)
            if (patternRaw.startsWith("||")) {
                val body = patternRaw.substring(2)
                val host = extractAnchoredHost(body)
                if (host != null) {
                    val remainder = body.substring(host.length)
                    if (remainder.isEmpty() || remainder == "^" || remainder == "/") {
                        if (parsedOpts.allowedPageDomains.isNotEmpty()) {
                            domainRestrictedRules.add(
                                DomainRestrictedRule(
                                    blockedDomain = host,
                                    pageDomains = parsedOpts.allowedPageDomains,
                                    rawRule = line
                                )
                            )
                        } else if (parsedOpts.thirdPartyOnly) {
                            thirdPartyBlockedDomains.add(host)
                        } else {
                            blockedDomains.add(host)
                        }
                        totalRules++
                        continue
                    } else {
                        val rule = buildPatternRule(
                            rawRule = line,
                            pattern = remainder.lowercase(),
                            anchorHost = host,
                            opts = parsedOpts
                        )
                        if (rule != null) {
                            indexPatternRule(rule, urlKeywords, fallbackPatterns)
                            totalRules++
                        }
                        continue
                    }
                }
            }

            // Plain domain line: e.g. `ads.example.com`
            val cleanPlain = patternRaw.lowercase().trimEnd('^')
            if (optionsRaw == null && isLikelyHost(cleanPlain) && !cleanPlain.contains('/') && !cleanPlain.contains('*')) {
                blockedDomains.add(cleanPlain)
                totalRules++
                continue
            }

            // General URL substring / wildcard rule
            val rule = buildPatternRule(
                rawRule = line,
                pattern = patternRaw.lowercase(),
                anchorHost = null,
                opts = parsedOpts
            )
            if (rule != null) {
                indexPatternRule(rule, urlKeywords, fallbackPatterns)
                totalRules++
            }
        }

        return CompiledRuleSet(
            blockedDomains = blockedDomains,
            thirdPartyBlockedDomains = thirdPartyBlockedDomains,
            exceptionDomains = exceptionDomains,
            urlKeywords = urlKeywords,
            fallbackPatterns = fallbackPatterns,
            domainRestrictedRules = domainRestrictedRules,
            globalCosmeticSelectors = globalCosmeticSelectors.toList(),
            domainCosmeticSelectors = domainCosmeticSelectors,
            totalRuleCount = totalRules
        )
    }

    private data class ParsedOptions(
        val thirdPartyOnly: Boolean = false,
        val firstPartyOnly: Boolean = false,
        val allowedPageDomains: Set<String> = emptySet(),
        val unsupported: Boolean = false
    )

    private fun splitOptions(rule: String): Pair<String, String?> {
        val idx = rule.lastIndexOf('$')
        if (idx <= 0) return rule to null
        val opts = rule.substring(idx + 1)
        // Guard against URLs containing `$` in query parameters if they look like paths without option tokens
        if (opts.contains('/') || opts.contains('?')) return rule to null
        return rule.substring(0, idx) to opts
    }

    private fun parseOptions(optionsRaw: String?): ParsedOptions {
        if (optionsRaw.isNullOrBlank()) return ParsedOptions()
        var thirdPartyOnly = false
        var firstPartyOnly = false
        val pageDomains = HashSet<String>()

        for (token in optionsRaw.lowercase().split(',')) {
            val opt = token.trim()
            if (opt.isEmpty()) continue
            when {
                opt == "third-party" || opt == "3p" -> thirdPartyOnly = true
                opt == "~third-party" || opt == "1p" || opt == "first-party" -> firstPartyOnly = true
                opt.startsWith("domain=") -> {
                    val list = opt.removePrefix("domain=").split('|')
                    for (d in list) {
                        val clean = d.trim()
                        if (clean.isNotEmpty() && !clean.startsWith("~") && isLikelyHost(clean)) {
                            pageDomains.add(clean)
                        }
                    }
                }
                opt.startsWith("csp=") || opt.startsWith("redirect") || opt.startsWith("removeparam") -> {
                    return ParsedOptions(unsupported = true)
                }
            }
        }
        return ParsedOptions(
            thirdPartyOnly = thirdPartyOnly,
            firstPartyOnly = firstPartyOnly,
            allowedPageDomains = pageDomains
        )
    }

    private fun extractAnchoredHost(body: String): String? {
        val end = body.indexOfAny(charArrayOf('^', '/', '*', '?', '='))
        val candidate = (if (end >= 0) body.substring(0, end) else body).lowercase()
        return if (isLikelyHost(candidate)) candidate else null
    }

    private fun buildPatternRule(
        rawRule: String,
        pattern: String,
        anchorHost: String?,
        opts: ParsedOptions
    ): UrlPatternRule? {
        val cleaned = pattern.trim('|').trim()
        if (cleaned.length < 4 && anchorHost == null) return null
        val normalized = cleaned.replace('^', '/')
        val segments = normalized.split('*').filter { it.isNotEmpty() }
        if (segments.isEmpty() && anchorHost == null) return null

        return UrlPatternRule(
            rawRule = rawRule,
            patternLower = normalized,
            wildcardSegments = segments,
            thirdPartyOnly = opts.thirdPartyOnly,
            firstPartyOnly = opts.firstPartyOnly,
            anchorHost = anchorHost,
            allowedPageDomains = opts.allowedPageDomains
        )
    }

    private fun indexPatternRule(
        rule: UrlPatternRule,
        urlKeywords: HashMap<String, MutableList<UrlPatternRule>>,
        fallbackPatterns: MutableList<UrlPatternRule>
    ) {
        val key = if (rule.anchorHost != null) {
            extractBestToken(rule.anchorHost)
        } else {
            extractBestToken(rule.patternLower)
        }
        if (key != null) {
            urlKeywords.getOrPut(key) { ArrayList(4) }.add(rule)
        } else {
            fallbackPatterns.add(rule)
        }
    }

    internal fun extractBestToken(input: String): String? {
        var best: String? = null
        var start = -1
        for (i in input.indices) {
            val c = input[i]
            val isTokenChar = (c in 'a'..'z') || (c in '0'..'9')
            if (isTokenChar) {
                if (start < 0) start = i
            } else {
                if (start >= 0) {
                    val len = i - start
                    if (len >= 3 && (best == null || len > best.length)) {
                        best = input.substring(start, i)
                    }
                    start = -1
                }
            }
        }
        if (start >= 0) {
            val len = input.length - start
            if (len >= 3 && (best == null || len > best.length)) {
                best = input.substring(start)
            }
        }
        return best
    }

    internal fun isLikelyHost(candidate: String): Boolean {
        if (candidate.length < 3 || candidate.length > 253) return false
        if (!candidate.contains('.')) return false
        if (candidate.startsWith('.') || candidate.endsWith('.')) return false
        for (c in candidate) {
            val valid = (c in 'a'..'z') || (c in '0'..'9') || c == '.' || c == '-' || c == '_'
            if (!valid) return false
        }
        return true
    }

    private val WhitespaceRegex = Regex("\\s+")
}
