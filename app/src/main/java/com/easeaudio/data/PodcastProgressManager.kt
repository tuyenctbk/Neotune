package com.easeaudio.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PodcastPlaybackProgress(
    val stationIdOrUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val episodeTitle: String = "",
    val lastPlayedTimestamp: Long = System.currentTimeMillis()
) {
    val progressPercentage: Float
        get() = PodcastProgressLogic.computeProgressFraction(positionMs, durationMs)
}

object PodcastProgressLogic {
    const val AUTO_FINISH_THRESHOLD = 0.95f
    const val AUTO_FINISH_REMAINING_MS = 15_000L

    fun computeProgressFraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L || positionMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun shouldAutoMarkFinished(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L || positionMs <= 0L) return false
        val fraction = computeProgressFraction(positionMs, durationMs)
        val remaining = (durationMs - positionMs).coerceAtLeast(0L)
        return fraction >= AUTO_FINISH_THRESHOLD || (durationMs >= 60_000L && remaining <= AUTO_FINISH_REMAINING_MS)
    }

    fun computeRemainingMs(positionMs: Long, durationMs: Long): Long {
        if (durationMs <= 0L) return 0L
        return (durationMs - positionMs).coerceAtLeast(0L)
    }

    fun formatCompactDuration(ms: Long): String {
        val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        return when {
            hours > 0L && minutes > 0L -> "${hours}h ${minutes}m"
            hours > 0L -> "${hours}h"
            minutes > 0L -> "${minutes}m"
            else -> "<1m"
        }
    }
}

object PodcastProgressManager {

    private const val PREFS_NAME = "neotune_podcast_progress_prefs"
    private const val PREFIX_POS = "pos_"
    private const val PREFIX_DUR = "dur_"
    private const val PREFIX_TITLE = "title_"
    private const val PREFIX_TIME = "time_"
    private const val KEY_FINISHED_IDS = "finished_episode_ids"

    @Volatile
    private var initialized = false

    private val _progressMap = MutableStateFlow<Map<String, PodcastPlaybackProgress>>(emptyMap())
    val progressMap: StateFlow<Map<String, PodcastPlaybackProgress>> = _progressMap.asStateFlow()

    private val _finishedIds = MutableStateFlow<Set<String>>(emptySet())
    val finishedIds: StateFlow<Set<String>> = _finishedIds.asStateFlow()

    fun ensureLoaded(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val all = prefs.all
            val loadedProgress = mutableMapOf<String, PodcastPlaybackProgress>()
            all.keys.forEach { key ->
                if (key.startsWith(PREFIX_POS)) {
                    val id = key.removePrefix(PREFIX_POS)
                    val pos = prefs.getLong(key, 0L)
                    if (pos > 0L) {
                        val dur = prefs.getLong("$PREFIX_DUR$id", 0L)
                        val title = prefs.getString("$PREFIX_TITLE$id", "") ?: ""
                        val time = prefs.getLong("$PREFIX_TIME$id", 0L)
                        loadedProgress[id] = PodcastPlaybackProgress(
                            stationIdOrUrl = id,
                            positionMs = pos,
                            durationMs = dur,
                            episodeTitle = title,
                            lastPlayedTimestamp = time
                        )
                    }
                }
            }
            _progressMap.value = loadedProgress
            _finishedIds.value = prefs.getStringSet(KEY_FINISHED_IDS, emptySet())?.toSet() ?: emptySet()
            initialized = true
        }
    }

    fun saveProgress(
        context: Context,
        stationIdOrUrl: String,
        positionMs: Long,
        durationMs: Long,
        episodeTitle: String = ""
    ) {
        if (stationIdOrUrl.isBlank() || positionMs <= 0L) return
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong("$PREFIX_POS$stationIdOrUrl", positionMs)
            .putLong("$PREFIX_DUR$stationIdOrUrl", durationMs)
            .putString("$PREFIX_TITLE$stationIdOrUrl", episodeTitle)
            .putLong("$PREFIX_TIME$stationIdOrUrl", now)
            .apply()

        val updated = PodcastPlaybackProgress(
            stationIdOrUrl = stationIdOrUrl,
            positionMs = positionMs,
            durationMs = durationMs,
            episodeTitle = episodeTitle,
            lastPlayedTimestamp = now
        )
        _progressMap.value = _progressMap.value.toMutableMap().apply {
            put(stationIdOrUrl, updated)
        }

        if (PodcastProgressLogic.shouldAutoMarkFinished(positionMs, durationMs)) {
            markFinished(context, stationIdOrUrl, finished = true)
        }
    }

    fun getProgress(context: Context, stationIdOrUrl: String): PodcastPlaybackProgress? {
        if (stationIdOrUrl.isBlank()) return null
        ensureLoaded(context)
        _progressMap.value[stationIdOrUrl]?.let { return it }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val pos = prefs.getLong("$PREFIX_POS$stationIdOrUrl", 0L)
        if (pos <= 0L) return null
        val dur = prefs.getLong("$PREFIX_DUR$stationIdOrUrl", 0L)
        val title = prefs.getString("$PREFIX_TITLE$stationIdOrUrl", "") ?: ""
        val time = prefs.getLong("$PREFIX_TIME$stationIdOrUrl", 0L)
        return PodcastPlaybackProgress(
            stationIdOrUrl = stationIdOrUrl,
            positionMs = pos,
            durationMs = dur,
            episodeTitle = title,
            lastPlayedTimestamp = time
        )
    }

    fun isFinished(context: Context, episodeId: String): Boolean {
        if (episodeId.isBlank()) return false
        ensureLoaded(context)
        return _finishedIds.value.contains(episodeId)
    }

    fun markFinished(context: Context, episodeId: String, finished: Boolean = true) {
        if (episodeId.isBlank()) return
        ensureLoaded(context)
        val updatedSet = _finishedIds.value.toMutableSet().apply {
            if (finished) add(episodeId) else remove(episodeId)
        }
        _finishedIds.value = updatedSet
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putStringSet(KEY_FINISHED_IDS, updatedSet).apply()
        if (finished) {
            clearProgress(context, episodeId)
        }
    }

    fun clearProgress(context: Context, stationIdOrUrl: String) {
        if (stationIdOrUrl.isBlank()) return
        ensureLoaded(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove("$PREFIX_POS$stationIdOrUrl")
            .remove("$PREFIX_DUR$stationIdOrUrl")
            .remove("$PREFIX_TITLE$stationIdOrUrl")
            .remove("$PREFIX_TIME$stationIdOrUrl")
            .apply()
        if (_progressMap.value.containsKey(stationIdOrUrl)) {
            _progressMap.value = _progressMap.value.toMutableMap().apply { remove(stationIdOrUrl) }
        }
    }

    fun restoreBackupProgress(
        context: Context,
        progressItems: List<BackupPodcastProgressItem>,
        finishedIds: Set<String>
    ) {
        if (progressItems.isEmpty() && finishedIds.isEmpty()) return
        ensureLoaded(context)
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()

        val updatedProgress = _progressMap.value.toMutableMap()
        val updatedFinished = _finishedIds.value.toMutableSet()

        finishedIds.forEach { id ->
            if (id.isNotBlank()) updatedFinished.add(id)
        }

        progressItems.forEach { item ->
            if (item.episodeId.isNotBlank() && item.positionMs > 0L && item.episodeId !in updatedFinished) {
                val ts = if (item.lastPlayedTimestamp > 0L) item.lastPlayedTimestamp else System.currentTimeMillis()
                editor.putLong("$PREFIX_POS${item.episodeId}", item.positionMs)
                editor.putLong("$PREFIX_DUR${item.episodeId}", item.durationMs)
                editor.putString("$PREFIX_TITLE${item.episodeId}", item.episodeTitle)
                editor.putLong("$PREFIX_TIME${item.episodeId}", ts)
                updatedProgress[item.episodeId] = PodcastPlaybackProgress(
                    stationIdOrUrl = item.episodeId,
                    positionMs = item.positionMs,
                    durationMs = item.durationMs,
                    episodeTitle = item.episodeTitle,
                    lastPlayedTimestamp = ts
                )
            }
        }

        editor.putStringSet(KEY_FINISHED_IDS, updatedFinished)
        editor.apply()

        _progressMap.value = updatedProgress
        _finishedIds.value = updatedFinished
    }
}
