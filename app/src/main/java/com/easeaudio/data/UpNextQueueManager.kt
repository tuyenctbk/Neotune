package com.easeaudio.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class QueuedEpisode(
    val show: RadioStation,
    val episode: PodcastEpisode,
    val addedTimestamp: Long = System.currentTimeMillis()
)

/**
 * Pure Kotlin queue operations and auto-advance resolution logic.
 * Kept free of Android framework types for fast deterministic JVM unit testing.
 */
object UpNextQueueLogic {

    fun enqueue(queue: List<QueuedEpisode>, item: QueuedEpisode): Pair<List<QueuedEpisode>, Boolean> {
        if (queue.any { it.episode.id == item.episode.id }) {
            return queue to false
        }
        return (queue + item) to true
    }

    fun playNext(queue: List<QueuedEpisode>, item: QueuedEpisode): List<QueuedEpisode> {
        val withoutDup = queue.filterNot { it.episode.id == item.episode.id }
        return listOf(item) + withoutDup
    }

    fun remove(queue: List<QueuedEpisode>, episodeId: String): List<QueuedEpisode> {
        return queue.filterNot { it.episode.id == episodeId }
    }

    fun moveUp(queue: List<QueuedEpisode>, index: Int): List<QueuedEpisode> {
        if (index <= 0 || index >= queue.size) return queue
        val mutable = queue.toMutableList()
        val tmp = mutable[index - 1]
        mutable[index - 1] = mutable[index]
        mutable[index] = tmp
        return mutable
    }

    fun moveDown(queue: List<QueuedEpisode>, index: Int): List<QueuedEpisode> {
        if (index < 0 || index >= queue.lastIndex) return queue
        val mutable = queue.toMutableList()
        val tmp = mutable[index + 1]
        mutable[index + 1] = mutable[index]
        mutable[index] = tmp
        return mutable
    }

    fun popNext(queue: List<QueuedEpisode>): Pair<QueuedEpisode?, List<QueuedEpisode>> {
        if (queue.isEmpty()) return null to queue
        return queue.first() to queue.drop(1)
    }

    /**
     * Resolves the next episode to play in the same show when the manual Up Next queue is empty.
     * Episodes are displayed top-to-bottom, so advancing picks the next item in the list.
     */
    fun findNextShowEpisode(
        showEpisodes: List<PodcastEpisode>,
        currentEpisodeId: String?
    ): PodcastEpisode? {
        if (showEpisodes.isEmpty() || currentEpisodeId.isNullOrBlank()) return null
        val idx = showEpisodes.indexOfFirst { it.id == currentEpisodeId }
        if (idx < 0 || idx + 1 >= showEpisodes.size) return null
        return showEpisodes[idx + 1]
    }
}

class UpNextQueueManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _queue = MutableStateFlow(loadQueueFromPrefs())
    val queue: StateFlow<List<QueuedEpisode>> = _queue.asStateFlow()

    private val _autoAdvanceEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_ADVANCE, true))
    val autoAdvanceEnabled: StateFlow<Boolean> = _autoAdvanceEnabled.asStateFlow()

    fun enqueue(show: RadioStation, episode: PodcastEpisode): Boolean {
        val (updated, added) = UpNextQueueLogic.enqueue(_queue.value, QueuedEpisode(show, episode))
        if (added) {
            _queue.value = updated
            persistQueue(updated)
        }
        return added
    }

    fun playNext(show: RadioStation, episode: PodcastEpisode) {
        val updated = UpNextQueueLogic.playNext(_queue.value, QueuedEpisode(show, episode))
        _queue.value = updated
        persistQueue(updated)
    }

    fun remove(episodeId: String) {
        val updated = UpNextQueueLogic.remove(_queue.value, episodeId)
        if (updated.size != _queue.value.size) {
            _queue.value = updated
            persistQueue(updated)
        }
    }

    fun moveUp(index: Int) {
        val updated = UpNextQueueLogic.moveUp(_queue.value, index)
        _queue.value = updated
        persistQueue(updated)
    }

    fun moveDown(index: Int) {
        val updated = UpNextQueueLogic.moveDown(_queue.value, index)
        _queue.value = updated
        persistQueue(updated)
    }

    fun clear() {
        _queue.value = emptyList()
        persistQueue(emptyList())
    }

    fun popNext(): QueuedEpisode? {
        val (nextItem, remaining) = UpNextQueueLogic.popNext(_queue.value)
        if (nextItem != null) {
            _queue.value = remaining
            persistQueue(remaining)
        }
        return nextItem
    }

    fun setAutoAdvanceEnabled(enabled: Boolean) {
        _autoAdvanceEnabled.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_ADVANCE, enabled).apply()
    }

    private fun persistQueue(items: List<QueuedEpisode>) {
        try {
            val arr = JSONArray()
            items.forEach { item ->
                val showObj = JSONObject().apply {
                    put("id", item.show.id)
                    put("name", item.show.name)
                    put("genre", item.show.genre)
                    put("country", item.show.country)
                    put("streamUrl", item.show.streamUrl)
                    put("imageUrl", item.show.imageUrl)
                    put("bitrate", item.show.bitrate)
                    put("codec", item.show.codec)
                    put("isFavorite", item.show.isFavorite)
                    put("isCustom", item.show.isCustom)
                }
                val epObj = JSONObject().apply {
                    put("id", item.episode.id)
                    put("showId", item.episode.showId)
                    put("title", item.episode.title)
                    put("description", item.episode.description)
                    put("audioUrl", item.episode.audioUrl)
                    put("pubDate", item.episode.pubDate)
                    put("durationMs", item.episode.durationMs)
                    put("artworkUrl", item.episode.artworkUrl)
                }
                val entryObj = JSONObject().apply {
                    put("show", showObj)
                    put("episode", epObj)
                    put("addedTimestamp", item.addedTimestamp)
                }
                arr.put(entryObj)
            }
            prefs.edit().putString(KEY_QUEUE_JSON, arr.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist Up Next queue: ${e.message}")
        }
    }

    private fun loadQueueFromPrefs(): List<QueuedEpisode> {
        val raw = prefs.getString(KEY_QUEUE_JSON, null) ?: return emptyList()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<QueuedEpisode>()
            for (i in 0 until arr.length()) {
                val entryObj = arr.optJSONObject(i) ?: continue
                val showObj = entryObj.optJSONObject("show") ?: continue
                val epObj = entryObj.optJSONObject("episode") ?: continue
                val audioUrl = epObj.optString("audioUrl", "").trim()
                if (audioUrl.isBlank()) continue
                val show = RadioStation(
                    id = showObj.optString("id", ""),
                    name = showObj.optString("name", "Podcast"),
                    genre = showObj.optString("genre", "Podcast"),
                    country = showObj.optString("country", "Global"),
                    streamUrl = showObj.optString("streamUrl", audioUrl),
                    imageUrl = showObj.optString("imageUrl", ""),
                    bitrate = showObj.optString("bitrate", "Podcast"),
                    codec = showObj.optString("codec", "RSS"),
                    isFavorite = showObj.optBoolean("isFavorite", false),
                    isCustom = showObj.optBoolean("isCustom", false)
                )
                val episode = PodcastEpisode(
                    id = epObj.optString("id", audioUrl),
                    showId = epObj.optString("showId", show.id),
                    title = epObj.optString("title", show.name),
                    description = epObj.optString("description", ""),
                    audioUrl = audioUrl,
                    pubDate = epObj.optString("pubDate", ""),
                    durationMs = epObj.optLong("durationMs", 0L),
                    artworkUrl = epObj.optString("artworkUrl", "")
                )
                result.add(
                    QueuedEpisode(
                        show = show,
                        episode = episode,
                        addedTimestamp = entryObj.optLong("addedTimestamp", System.currentTimeMillis())
                    )
                )
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Failed to restore Up Next queue: ${e.message}")
            emptyList()
        }
    }

    companion object {
        private const val TAG = "UpNextQueueManager"
        private const val PREFS_NAME = "neotune_up_next_queue"
        private const val KEY_QUEUE_JSON = "queue_json"
        private const val KEY_AUTO_ADVANCE = "auto_advance_enabled"

        @Volatile
        private var instance: UpNextQueueManager? = null

        fun getInstance(context: Context): UpNextQueueManager {
            return instance ?: synchronized(this) {
                instance ?: UpNextQueueManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
