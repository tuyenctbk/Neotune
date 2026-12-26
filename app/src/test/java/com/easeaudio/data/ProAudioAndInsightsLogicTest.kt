package com.easeaudio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ProAudioAndInsightsLogicTest {

    @Test
    fun podcastAudioLogic_sanitizesSkipIntervalsAndComputesSeekTarget() {
        assertEquals(10, PodcastAudioLogic.sanitizeSkipBackSeconds(10))
        assertEquals(15, PodcastAudioLogic.sanitizeSkipBackSeconds(99))
        assertEquals(45, PodcastAudioLogic.sanitizeSkipForwardSeconds(45))
        assertEquals(30, PodcastAudioLogic.sanitizeSkipForwardSeconds(-5))

        assertEquals(0L, PodcastAudioLogic.computeSeekTarget(5_000L, -15_000L, 60_000L))
        assertEquals(60_000L, PodcastAudioLogic.computeSeekTarget(50_000L, 30_000L, 60_000L))
        assertEquals(45_000L, PodcastAudioLogic.computeSeekTarget(15_000L, 30_000L, 120_000L))
    }

    @Test
    fun listeningInsightsLogic_summarizes7DaysAndComputesBarFractions() {
        val entries = listOf(
            DailyListeningEntry("20261220", "Sun", 0, false),
            DailyListeningEntry("20261221", "Mon", 20, false),
            DailyListeningEntry("20261222", "Tue", 60, false),
            DailyListeningEntry("20261223", "Wed", 15, false),
            DailyListeningEntry("20261224", "Thu", 0, false),
            DailyListeningEntry("20261225", "Fri", 45, false),
            DailyListeningEntry("20261226", "Sat", 35, true)
        )
        val summary = ListeningInsightsLogic.summarize7Days(entries)
        assertEquals(175, summary.totalMinutes)
        assertEquals(5, summary.activeDays)
        assertEquals(25, summary.averageDailyMinutes)
        assertEquals("Tue", summary.peakDay?.dayLabel)
        assertEquals(60, summary.maxMinutes)

        assertEquals(0f, ListeningInsightsLogic.computeBarFraction(0, 60), 0.001f)
        assertEquals(1f, ListeningInsightsLogic.computeBarFraction(60, 60), 0.001f)
        assertEquals(0.5f, ListeningInsightsLogic.computeBarFraction(30, 60), 0.001f)
    }

    @Test
    fun listeningInsightsLogic_ranksTopStationsAndGenres() {
        val s1 = RadioStation("1", "Jazz FM", "Jazz, Smooth", "US", "https://a", "", playCount = 12, lastListenedTimestamp = 200L)
        val s2 = RadioStation("2", "Lo-Fi Cafe", "Lo-Fi", "JP", "https://b", "", playCount = 5, lastListenedTimestamp = 300L)
        val s3 = RadioStation("3", "News 24", "News", "UK", "https://c", "", playCount = 0, lastListenedTimestamp = 0L)
        val s4 = RadioStation("4", "Classic Jazz", "Jazz", "FR", "https://d", "", playCount = 8, lastListenedTimestamp = 100L)

        val topStations = ListeningInsightsLogic.rankTopStations(listOf(s1, s2, s3, s4, s1), limit = 3)
        assertEquals(listOf("1", "4", "2"), topStations.map { it.id })

        val topGenres = ListeningInsightsLogic.rankTopGenres(listOf(s1, s2, s3, s4), limit = 3)
        assertEquals("Jazz", topGenres.first().genre)
        assertEquals(20, topGenres.first().playCount)
        assertEquals(0.8f, topGenres.first().shareFraction, 0.001f)
    }

    @Test
    fun libraryBackupSanitizer_clampsAndCleansV3Fields() {
        val bands = LibraryBackupSanitizer.sanitizeEqBands(listOf(-20f, 3.5f, 0f, 15f, -1f))
        assertEquals(listOf(-12f, 3.5f, 0f, 12f, -1f), bands)
        assertNull(LibraryBackupSanitizer.sanitizeEqBands(listOf(0f, 1f)))

        val alarm = LibraryBackupSanitizer.sanitizeAlarmConfig(
            BackupAlarmConfig(
                enabled = true,
                hour = 29,
                minute = -4,
                stationId = "st1",
                stationName = "  ",
                stationUrl = " https://stream.example.com ",
                repeatDays = setOf(Calendar.MONDAY, 99, Calendar.FRIDAY),
                fadeInSeconds = 120
            )
        )
        assertEquals(23, alarm?.hour)
        assertEquals(0, alarm?.minute)
        assertEquals("Radio", alarm?.stationName)
        assertEquals("https://stream.example.com", alarm?.stationUrl)
        assertEquals(setOf(Calendar.MONDAY, Calendar.FRIDAY), alarm?.repeatDays)
        assertEquals(60, alarm?.fadeInSeconds)

        val progress = LibraryBackupSanitizer.sanitizePodcastProgress(
            listOf(
                BackupPodcastProgressItem("ep1", 45_000L, 120_000L, "Episode 1"),
                BackupPodcastProgressItem("ep1", 10_000L, 120_000L, "Duplicate"),
                BackupPodcastProgressItem("", 5_000L, 10_000L, "Blank ID"),
                BackupPodcastProgressItem("ep2", 0L, 60_000L, "Zero pos")
            )
        )
        assertEquals(1, progress.size)
        assertEquals("ep1", progress.first().episodeId)
        assertTrue(BackupPayloadV3(finishedEpisodeIds = setOf("ep9")).hasRestorableContent)
    }
}
