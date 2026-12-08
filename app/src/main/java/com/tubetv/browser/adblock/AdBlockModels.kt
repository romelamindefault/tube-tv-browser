package com.tubetv.browser.adblock

/**
 * Represents a filter list subscription (bundled, uBlock Origin built-in preset, or user-added URL).
 */
data class FilterListSubscription(
    val id: String,
    val name: String,
    val url: String,
    val isBundled: Boolean = false,
    val isEnabled: Boolean = true,
    val ruleCount: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val lastError: String? = null,
    val uBlockKey: String? = null
)

/**
 * Result of checking a single network request URL against the compiled AdBlock engine.
 */
data class BlockDecision(
    val blocked: Boolean,
    val isVideoAd: Boolean = false,
    val matchedRule: String? = null
)

/**
 * Live AdBlock statistics exposed to the TV HUD and AdBlock modal.
 */
data class AdBlockStats(
    val sessionBlocked: Int = 0,
    val pageBlocked: Int = 0,
    val totalRules: Int = 0
)
