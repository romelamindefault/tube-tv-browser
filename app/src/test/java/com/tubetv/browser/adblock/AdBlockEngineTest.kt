package com.tubetv.browser.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdBlockEngineTest {

    @Test
    fun blocksDomainRulesAndSubdomains() {
        val rules = AdBlockRuleParser.compile(
            sequenceOf(
                "! Comment line",
                "||exoclick.com^",
                "||trafficjunky.net^",
                "0.0.0.0 popads.net",
                "ads.customdomain.org"
            )
        )
        val engine = AdBlockEngine().apply { updateRules(rules) }

        assertTrue(engine.shouldBlock("https://main.exoclick.com/banner.js", "https://tube.example.com").blocked)
        assertTrue(engine.shouldBlock("https://trafficjunky.net/ads?id=1", "https://tube.example.com").blocked)
        assertTrue(engine.shouldBlock("https://s1.popads.net/pop.js", "https://tube.example.com").blocked)
        assertTrue(engine.shouldBlock("https://ads.customdomain.org/pixel", "https://tube.example.com").blocked)
        assertFalse(engine.shouldBlock("https://cdn.tube.example.com/video.mp4", "https://tube.example.com").blocked)
    }

    @Test
    fun enforcesThirdPartyAndExceptions() {
        val rules = AdBlockRuleParser.compile(
            sequenceOf(
                "||partner-site.com^\$third-party",
                "||doubleclick.net^",
                "@@||safe.doubleclick.net^"
            )
        )
        val engine = AdBlockEngine().apply { updateRules(rules) }

        // First-party request should NOT be blocked by $third-party rule
        assertFalse(
            engine.shouldBlock("https://cdn.partner-site.com/thumb.jpg", "https://www.partner-site.com/watch").blocked
        )
        // Third-party request SHOULD be blocked
        assertTrue(
            engine.shouldBlock("https://cdn.partner-site.com/banner.js", "https://other-tube.com/").blocked
        )
        // Exception rule overrides block
        assertFalse(
            engine.shouldBlock("https://safe.doubleclick.net/ok.js", "https://other-tube.com/").blocked
        )
        assertTrue(
            engine.shouldBlock("https://pubads.g.doubleclick.net/gampad/ads", "https://other-tube.com/").blocked
        )
    }

    @Test
    fun detectsVideoAdTagsAndCosmeticSelectors() {
        val rules = AdBlockRuleParser.compile(
            sequenceOf(
                "/vast.xml",
                "*preroll.mp4*",
                "##.preroll-overlay",
                "tube.example.com##.site-banner"
            )
        )
        val engine = AdBlockEngine().apply { updateRules(rules) }

        val vastDecision = engine.shouldBlock("https://cdn.example.net/ads/vast.xml?v=3", "https://tube.example.com")
        assertTrue(vastDecision.blocked)
        assertTrue(vastDecision.isVideoAd)

        val prerollDecision = engine.shouldBlock("https://media.example.net/v1/preroll.mp4", "https://tube.example.com")
        assertTrue(prerollDecision.blocked)
        assertTrue(prerollDecision.isVideoAd)

        val cssForTube = engine.buildCosmeticCss("https://www.tube.example.com/video/123")
        assertTrue(cssForTube.contains(".preroll-overlay"))
        assertTrue(cssForTube.contains(".site-banner"))

        val cssForOther = engine.buildCosmeticCss("https://another.org/")
        assertTrue(cssForOther.contains(".preroll-overlay"))
        assertFalse(cssForOther.contains(".site-banner"))
    }

    @Test
    fun evaluatesTenThousandRequestsUnderSpeedBudget() {
        val rulesList = buildList {
            for (i in 0 until 2000) {
                add("||adnetwork$i.example.com^")
            }
            add("/vast/")
            add("*popunder*")
        }
        val compiled = AdBlockRuleParser.compile(rulesList.asSequence())
        val engine = AdBlockEngine().apply { updateRules(compiled) }
        assertEquals(2002, engine.getTotalRuleCount())

        val sampleUrls = listOf(
            "https://cdn.videotube.org/hls/1080p/index.m3u8",
            "https://adnetwork42.example.com/banner.js",
            "https://static.videotube.org/assets/app.js",
            "https://ads.other.com/vast/tag.xml"
        )

        val startNs = System.nanoTime()
        var blocked = 0
        for (i in 0 until 10_000) {
            val res = engine.shouldBlock(sampleUrls[i % sampleUrls.size], "https://videotube.org/watch")
            if (res.blocked) blocked++
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertEquals(5000, blocked)
        assertTrue("Expected 10k evaluations < 500ms, took ${elapsedMs}ms", elapsedMs < 500L)
    }
}
