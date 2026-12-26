package com.easeaudio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastDownloadAndProgressLogicTest {

    @Test
    fun buildSafeFileName_sanitizesIdAndDetectsExtension() {
        val mp3Name = PodcastDownloadLogic.buildSafeFileName("ep/123:abc", "https://cdn.example.com/audio.mp3?token=xyz")
        assertTrue(mp3Name.endsWith(".mp3"))
        assertFalse(mp3Name.contains("/"))
        assertFalse(mp3Name.contains(":"))

        val m4aName = PodcastDownloadLogic.buildSafeFileName("ep2", "https://cdn.example.com/show/ep2.M4A")
        assertTrue(m4aName.endsWith(".m4a"))
    }

    @Test
    fun formatFileSize_formatsKbMbGbProperly() {
        assertEquals("0 KB", PodcastDownloadLogic.formatFileSize(0L))
        assertEquals("512 KB", PodcastDownloadLogic.formatFileSize(512L * 1024L))
        assertEquals("14.5 MB", PodcastDownloadLogic.formatFileSize((14.5 * 1024 * 1024).toLong()))
    }

    @Test
    fun computeProgress_handlesKnownAndUnknownContentLength() {
        assertEquals(0.5f, PodcastDownloadLogic.computeProgress(500L, 1000L), 0.001f)
        assertEquals(-1f, PodcastDownloadLogic.computeProgress(500L, -1L), 0.001f)
    }

    @Test
    fun podcastProgressLogic_autoFinishAndRemainingTimeWork() {
        val tenMin = 600_000L
        assertEquals(0.5f, PodcastProgressLogic.computeProgressFraction(300_000L, tenMin), 0.001f)
        assertFalse(PodcastProgressLogic.shouldAutoMarkFinished(300_000L, tenMin))
        assertTrue(PodcastProgressLogic.shouldAutoMarkFinished(575_000L, tenMin))
        assertTrue(PodcastProgressLogic.shouldAutoMarkFinished(590_000L, tenMin))

        assertEquals("5m", PodcastProgressLogic.formatCompactDuration(300_000L))
        assertEquals("1h 15m", PodcastProgressLogic.formatCompactDuration(75L * 60_000L))
        assertEquals("<1m", PodcastProgressLogic.formatCompactDuration(20_000L))
    }
}
