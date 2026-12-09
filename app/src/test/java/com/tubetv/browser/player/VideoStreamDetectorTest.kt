package com.tubetv.browser.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoStreamDetectorTest {

    @Test
    fun parsesResolutionsAndFiltersPreviewsAndAds() {
        assertEquals(2160, VideoQualityParser.parseHeightPx("2160p 4K"))
        assertEquals(1440, VideoQualityParser.parseHeightPx("1440p QHD"))
        assertEquals(1080, VideoQualityParser.parseHeightPx("https://cdn.site.com/v/1080p.mp4"))
        assertEquals(720, VideoQualityParser.parseHeightPx("720"))
        assertEquals(480, VideoQualityParser.parseHeightPx("480p"))

        // Rejects thumbnails, segments, and ads
        assertNull(VideoQualityParser.inspectNetworkUrl("https://cdn.site.com/thumb_720p.mp4"))
        assertNull(VideoQualityParser.inspectNetworkUrl("https://cdn.site.com/seg-12.ts"))
        assertNull(VideoQualityParser.inspectNetworkUrl("https://cdn.site.com/poster.jpg"))
        assertNull(VideoQualityParser.inspectNetworkUrl("https://ads.site.com/preroll_1080p.mp4"))

        val validMp4 = VideoQualityParser.inspectNetworkUrl("https://cdn.site.com/videos/clip_1080p.mp4")
        assertNotNull(validMp4)
        assertEquals(1080, validMp4!!.heightPx)
        assertEquals(false, validMp4.isAdaptive)

        val validHls = VideoQualityParser.inspectNetworkUrl("https://cdn.site.com/hls/master.m3u8?token=abc")
        assertNotNull(validHls)
        assertTrue(validHls!!.isAdaptive)
    }

    @Test
    fun sortsStreamsHighestQualityFirstAndDeduplicates() {
        val collection = StreamCollection()
        collection.add(VideoStream("https://cdn.site.com/v_480p.mp4", label = "480p", heightPx = 480))
        collection.add(VideoStream("https://cdn.site.com/v_2160p.mp4", label = "2160p", heightPx = 2160))
        collection.add(VideoStream("https://cdn.site.com/v_1080p.mp4", label = "1080p", heightPx = 1080))
        // Duplicate 1080p with extra title metadata
        collection.add(VideoStream("https://cdn.site.com/v_1080p.mp4", label = "1080p HD", heightPx = 1080, title = "Sample Clip"))

        val sorted = collection.getSorted()
        assertEquals(3, sorted.size)
        assertEquals(2160, sorted[0].heightPx)
        assertEquals(1080, sorted[1].heightPx)
        assertEquals("Sample Clip", sorted[1].title)
        assertEquals(480, sorted[2].heightPx)

        // Adding adaptive master HLS stream places it first above low-res 480p sub-playlists and MP4s
        collection.add(VideoStream("https://cdn.site.com/480p/index.m3u8", label = "480p", heightPx = 480, isAdaptive = true))
        collection.add(VideoStream("https://cdn.site.com/master.m3u8", label = "Adaptive", isAdaptive = true))
        val best = collection.bestPrimary()!!
        assertTrue(best.isAdaptive)
        assertEquals("https://cdn.site.com/master.m3u8", best.url)
    }

    @Test
    fun detectsExtensionlessStreamByMimeType() {
        val obfuscated = VideoQualityParser.inspectDomStream(
            url = "https://cdn.site.com/stream/abc123?token=xyz",
            mimeType = "application/vnd.apple.mpegurl"
        )
        assertNotNull(obfuscated)
        assertTrue(obfuscated!!.isAdaptive)
        assertEquals("application/vnd.apple.mpegurl", obfuscated.mimeType)
    }

    @Test
    fun rejectsNonVideoApiUrlsAndPreviewsAndSanitizesEscapes() {
        assertNull(
            VideoQualityParser.inspectDomStream(
                url = "https://www.site.com/video/get_media?s=eyJhIjoxfQ==",
                rawLabel = "1080"
            )
        )
        assertNull(
            VideoQualityParser.inspectDomStream(
                url = "https://www.site.com/video/get_media?s=clip_1080p.mp4",
                rawLabel = "1080"
            )
        )
        assertNull(
            VideoQualityParser.inspectDomStream(
                url = "https://cdn.site.com/media/videopreview/clip_720p.mp4"
            )
        )

        val cleaned = VideoQualityParser.sanitizeStreamUrl(
            """https:\/\/cdn.site.com\/v\/1080p.mp4?a=1\u0026b=2&amp;c=3\"]}"""
        )
        assertEquals("https://cdn.site.com/v/1080p.mp4?a=1&b=2&c=3", cleaned)
        val parsed = VideoQualityParser.inspectDomStream(
            url = """https:\/\/cdn.site.com\/v\/1080p.mp4?a=1\u0026b=2\""",
            rawLabel = "1080p"
        )
        assertNotNull(parsed)
        assertEquals("https://cdn.site.com/v/1080p.mp4?a=1&b=2", parsed!!.url)
        assertEquals(1080, parsed.heightPx)
    }

    @Test
    fun ranksNetworkStreamsFirstAndMergesHeadersCaseInsensitively() {
        val collection = StreamCollection()
        collection.add(
            VideoQualityParser.inspectDomStream(
                url = "https://cdn.site.com/v_1080p.mp4?token=1",
                rawLabel = "1080p",
                headers = mapOf("user-agent" to "OldUA", "referer" to "https://site.com/old"),
                fromNetwork = false
            )!!
        )
        collection.add(
            VideoQualityParser.inspectDomStream(
                url = "https://cdn.site.com/v_720p.mp4?token=2",
                rawLabel = "720p",
                headers = mapOf("User-Agent" to "LiveUA", "Cookie" to "sid=abc"),
                fromNetwork = true
            )!!
        )

        val sorted = collection.getSorted()
        assertEquals(2, sorted.size)
        assertEquals("https://cdn.site.com/v_720p.mp4?token=2", sorted[0].url)

        // Now network-verified headers arrive for the 1080p stream
        collection.add(
            VideoQualityParser.inspectDomStream(
                url = "https://cdn.site.com/v_1080p.mp4?token=1",
                rawLabel = "1080p",
                headers = mapOf("User-Agent" to "LiveUA", "Referer" to "https://site.com/new"),
                fromNetwork = true
            )!!
        )
        val updated = collection.bestPrimary()!!
        assertEquals("https://cdn.site.com/v_1080p.mp4?token=1", updated.url)
        assertTrue(updated.fromNetwork)
        assertEquals(1, updated.headers.keys.count { it.equals("user-agent", ignoreCase = true) })
        assertEquals(1, updated.headers.keys.count { it.equals("referer", ignoreCase = true) })
        assertEquals("LiveUA", updated.headers.entries.first { it.key.equals("User-Agent", ignoreCase = true) }.value)
        assertEquals("https://site.com/new", updated.headers.entries.first { it.key.equals("Referer", ignoreCase = true) }.value)
    }
}
