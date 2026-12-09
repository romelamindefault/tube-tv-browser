package com.tubetv.browser

import com.tubetv.browser.browser.WebHistoryHelper
import org.junit.Assert.assertEquals
import org.junit.Test

class WebHistoryHelperTest {

    @Test
    fun normalListingToVideoReturnsOneStep() {
        val urls = listOf(
            "https://example.com/videos",
            "https://example.com/watch/123"
        )
        assertEquals(1, WebHistoryHelper.findBackSteps(urls, currentIndex = 1))
    }

    @Test
    fun skipsRedirectHopWithSameNormalizedKey() {
        val urls = listOf(
            "https://example.com/videos",
            "https://www.example.com/watch/123?utm_source=feed",
            "https://example.com/watch/123"
        )
        assertEquals(2, WebHistoryHelper.findBackSteps(urls, currentIndex = 2))
    }

    @Test
    fun skipsAboutBlankAndReturnsZeroAtLandingPage() {
        val urls = listOf(
            "about:blank",
            "https://example.com/videos"
        )
        assertEquals(0, WebHistoryHelper.findBackSteps(urls, currentIndex = 1))
    }

    @Test
    fun singlePageAtIndexZeroReturnsZero() {
        val urls = listOf("https://example.com/videos")
        assertEquals(0, WebHistoryHelper.findBackSteps(urls, currentIndex = 0))
    }
}
