package com.tubetv.browser.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelLogicTest {

    @Test
    fun bulkImportParsesNamedAndBareUrls() {
        val input = """
            # My Tube Channels
            Channel One | https://siteone.com/videos
            Channel Two, site-two.tv
            baretube.org/trending

            ! ignored comment
        """.trimIndent()

        val parsed = ChannelCatalogHelper.parseBulkImport(input)
        assertEquals(3, parsed.size)
        assertEquals("Channel One", parsed[0].name)
        assertEquals("https://siteone.com/videos", parsed[0].url)
        assertEquals("Channel Two", parsed[1].name)
        assertEquals("https://site-two.tv", parsed[1].url)
        assertEquals("Baretube", parsed[2].name)
        assertEquals("https://baretube.org/trending", parsed[2].url)
    }

    @Test
    fun zapsNextAndPrevWithWrapAround() {
        val channels = listOf(
            Channel(id = "1", name = "One", url = "https://one.com"),
            Channel(id = "2", name = "Two", url = "https://two.com"),
            Channel(id = "3", name = "Three", url = "https://three.com")
        )

        assertEquals("2", ChannelCatalogHelper.nextChannel(channels, "1")?.id)
        assertEquals("1", ChannelCatalogHelper.nextChannel(channels, "3")?.id)
        assertEquals("3", ChannelCatalogHelper.prevChannel(channels, "1")?.id)
        assertEquals("2", ChannelCatalogHelper.prevChannel(channels, "3")?.id)
    }
}
