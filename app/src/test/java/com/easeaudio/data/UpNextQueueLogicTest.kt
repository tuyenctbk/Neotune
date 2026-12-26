package com.easeaudio.data

import org.junit.Assert.*
import org.junit.Test

class UpNextQueueLogicTest {

    private fun sampleShow(id: String = "itunes_1") = RadioStation(
        id = id,
        name = "Tech Daily",
        genre = "Technology Podcast",
        country = "Global",
        streamUrl = "https://example.com/feed.xml",
        imageUrl = "",
        bitrate = "Podcast",
        codec = "RSS"
    )

    private fun sampleEpisode(id: String, title: String = "Episode $id") = PodcastEpisode(
        id = id,
        showId = "itunes_1",
        title = title,
        description = "Summary for $id",
        audioUrl = "https://example.com/$id.mp3",
        pubDate = "Today",
        durationMs = 1_800_000L
    )

    @Test
    fun enqueue_addsNewEpisodeAndRejectsDuplicate() {
        val show = sampleShow()
        val ep1 = QueuedEpisode(show, sampleEpisode("ep1"), addedTimestamp = 1L)
        val ep2 = QueuedEpisode(show, sampleEpisode("ep2"), addedTimestamp = 2L)

        val (q1, added1) = UpNextQueueLogic.enqueue(emptyList(), ep1)
        assertTrue(added1)
        assertEquals(1, q1.size)

        val (q2, added2) = UpNextQueueLogic.enqueue(q1, ep2)
        assertTrue(added2)
        assertEquals(listOf("ep1", "ep2"), q2.map { it.episode.id })

        val (qDup, addedDup) = UpNextQueueLogic.enqueue(q2, ep1)
        assertFalse(addedDup)
        assertEquals(2, qDup.size)
    }

    @Test
    fun playNext_insertsAtFrontAndDeduplicates() {
        val show = sampleShow()
        val ep1 = QueuedEpisode(show, sampleEpisode("ep1"), addedTimestamp = 1L)
        val ep2 = QueuedEpisode(show, sampleEpisode("ep2"), addedTimestamp = 2L)
        val ep3 = QueuedEpisode(show, sampleEpisode("ep3"), addedTimestamp = 3L)

        val initial = listOf(ep1, ep2)
        val withEp3First = UpNextQueueLogic.playNext(initial, ep3)
        assertEquals(listOf("ep3", "ep1", "ep2"), withEp3First.map { it.episode.id })

        val movedEp2First = UpNextQueueLogic.playNext(withEp3First, ep2)
        assertEquals(listOf("ep2", "ep3", "ep1"), movedEp2First.map { it.episode.id })
    }

    @Test
    fun moveUpAndMoveDown_reorderSafelyWithinBounds() {
        val show = sampleShow()
        val q = listOf(
            QueuedEpisode(show, sampleEpisode("ep1"), 1L),
            QueuedEpisode(show, sampleEpisode("ep2"), 2L),
            QueuedEpisode(show, sampleEpisode("ep3"), 3L)
        )

        assertEquals(listOf("ep1", "ep2", "ep3"), UpNextQueueLogic.moveUp(q, 0).map { it.episode.id })
        assertEquals(listOf("ep2", "ep1", "ep3"), UpNextQueueLogic.moveUp(q, 1).map { it.episode.id })
        assertEquals(listOf("ep1", "ep3", "ep2"), UpNextQueueLogic.moveDown(q, 1).map { it.episode.id })
        assertEquals(listOf("ep1", "ep2", "ep3"), UpNextQueueLogic.moveDown(q, 2).map { it.episode.id })
    }

    @Test
    fun popNext_returnsFirstItemAndRemainingQueue() {
        val show = sampleShow()
        val q = listOf(
            QueuedEpisode(show, sampleEpisode("ep1"), 1L),
            QueuedEpisode(show, sampleEpisode("ep2"), 2L)
        )

        val (first, rest) = UpNextQueueLogic.popNext(q)
        assertEquals("ep1", first?.episode?.id)
        assertEquals(listOf("ep2"), rest.map { it.episode.id })

        val (emptyPop, stillEmpty) = UpNextQueueLogic.popNext(emptyList())
        assertNull(emptyPop)
        assertTrue(stillEmpty.isEmpty())
    }

    @Test
    fun findNextShowEpisode_advancesToNextEpisodeOrReturnsNullAtEnd() {
        val episodes = listOf(
            sampleEpisode("ep1"),
            sampleEpisode("ep2"),
            sampleEpisode("ep3")
        )

        assertEquals("ep2", UpNextQueueLogic.findNextShowEpisode(episodes, "ep1")?.id)
        assertEquals("ep3", UpNextQueueLogic.findNextShowEpisode(episodes, "ep2")?.id)
        assertNull(UpNextQueueLogic.findNextShowEpisode(episodes, "ep3"))
        assertNull(UpNextQueueLogic.findNextShowEpisode(episodes, "missing"))
    }
}
