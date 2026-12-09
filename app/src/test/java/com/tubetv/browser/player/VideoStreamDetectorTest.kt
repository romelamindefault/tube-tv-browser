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
}
