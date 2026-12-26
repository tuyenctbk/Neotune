package com.easeaudio.service

import com.easeaudio.data.RadioBrowserService
import com.easeaudio.data.RadioStation
import com.easeaudio.util.StationLogoResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class RadioStreamTest {

    private fun isHlsStream(resolvedUrl: String): Boolean {
        val path = try { URI.create(resolvedUrl).path ?: "" } catch (_: Exception) { "" }
        return resolvedUrl.contains(".m3u8", ignoreCase = true) ||
                path.endsWith("/hls", ignoreCase = true) ||
                path.contains("/hls/", ignoreCase = true) ||
                path.contains("/zhls/", ignoreCase = true)
    }

    @Test
    fun testKiisFmIsNotDetectedAsHls() {
        // KIIS FM stream URL on iHeartRadio infrastructure
        val kiisFmUrl = "https://stream.revma.ihrhls.com/zc185"
        assertFalse(
            "KIIS FM stream should NOT be treated as HLS even though host contains 'ihrhls'",
            isHlsStream(kiisFmUrl)
        )
    }

    @Test
    fun testZ100IsNotDetectedAsHls() {
        val z100Url = "https://stream.revma.ihrhls.com/zc1469"
        assertFalse(
            "Z100 stream on ihrhls.com should NOT be treated as HLS",
            isHlsStream(z100Url)
        )
    }

    @Test
    fun testRealHlsStreamsAreDetected() {
        assertTrue(isHlsStream("https://example.com/stream.m3u8"))
        assertTrue(isHlsStream("https://example.com/live/playlist.m3u8?token=123"))
        assertTrue(isHlsStream("https://example.com/hls/live"))
        assertTrue(isHlsStream("https://example.com/zhls/playback-realtime/audio/123/audio.m3u8"))
    }

    @Test
    fun testRadioStationIsPodcastExcludesItunesLiveRadio() {
        val liveRadio = RadioStation(
            id = "itunes_radio_12345",
            name = "Sample Live FM",
            genre = "Pop",
            country = "US",
            streamUrl = "https://example.com/live.mp3",
            imageUrl = "",
            bitrate = "Live Radio",
            codec = "AAC/MP3"
        )
        val podcast = RadioStation(
            id = "itunes_podcast_67890",
            name = "Tech Show",
            genre = "Technology",
            country = "US",
            streamUrl = "https://example.com/feed.xml",
            imageUrl = "",
            bitrate = "Podcast",
            codec = "AAC/MP3"
        )
        val legacyPodcast = RadioStation(
            id = "itunes_999",
            name = "Legacy Show",
            genre = "News",
            country = "US",
            streamUrl = "https://example.com/legacy.xml",
            imageUrl = ""
        )
        assertFalse("itunes_radio_ stations must not be classified as podcasts", liveRadio.isPodcast)
        assertTrue("itunes_podcast_ stations must be classified as podcasts", podcast.isPodcast)
        assertTrue("legacy itunes_ stations must be classified as podcasts", legacyPodcast.isPodcast)
    }

    @Test
    fun testIsoToFlagEmojiValidatesAsciiLetters() {
        assertEquals("🇺🇸", RadioBrowserService.isoToFlagEmoji("US"))
        assertEquals("🇺🇸", RadioBrowserService.isoToFlagEmoji("us"))
        assertEquals("🌐", RadioBrowserService.isoToFlagEmoji("12"))
        assertEquals("🌐", RadioBrowserService.isoToFlagEmoji("--"))
        assertEquals("🌐", RadioBrowserService.isoToFlagEmoji(""))
        assertEquals("🌐", RadioBrowserService.isoToFlagEmoji("USA"))
    }

    @Test
    fun testStationLogoResolverDoesNotMatchUnrelatedBroadcasters() {
        assertEquals("", StationLogoResolver.resolveStationLogo(name = "Rain Sounds", favicon = ""))
        assertEquals("", StationLogoResolver.resolveStationLogo(name = "Internet Radio", favicon = ""))
        assertEquals("", StationLogoResolver.resolveStationLogo(name = "Brain FM", favicon = ""))
        assertEquals(
            "https://cdn.example.com/logo.png",
            StationLogoResolver.resolveStationLogo(name = "Brain FM", favicon = "https://cdn.example.com/logo.png")
        )
    }

    @Test
    fun testAutomotiveSupportIsDisabledInManifest() {
        val manifestFile = java.io.File("src/main/AndroidManifest.xml")
        if (manifestFile.exists()) {
            val content = manifestFile.readText()
            assertFalse(
                "AndroidManifest must not declare com.google.android.gms.car.application",
                content.contains("com.google.android.gms.car.application")
            )
            assertFalse(
                "AndroidManifest must not declare automotive_app_desc",
                content.contains("automotive_app_desc")
            )
            assertFalse(
                "AndroidManifest must not declare android.hardware.type.automotive",
                content.contains("android.hardware.type.automotive")
            )
        }
        val automotiveDescFile = java.io.File("src/main/res/xml/automotive_app_desc.xml")
        assertFalse(
            "automotive_app_desc.xml must be deleted to disable automotive support",
            automotiveDescFile.exists()
        )
    }
}
