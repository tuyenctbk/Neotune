package com.easeaudio.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyListeningEntry(
    val dateKey: String,
    val dayLabel: String,
    val minutes: Int,
    val isToday: Boolean = false
)

data class WeeklyListeningSummary(
    val totalMinutes: Int,
    val activeDays: Int,
    val averageDailyMinutes: Int,
    val peakDay: DailyListeningEntry?,
    val maxMinutes: Int
)

data class GenreListeningStat(
    val genre: String,
    val playCount: Int,
    val shareFraction: Float
)

object PodcastAudioLogic {
    val VALID_SKIP_BACK_SECONDS = listOf(10, 15, 30)
    val VALID_SKIP_FORWARD_SECONDS = listOf(15, 30, 45, 60)
    const val DEFAULT_SKIP_BACK_SECONDS = 15
    const val DEFAULT_SKIP_FORWARD_SECONDS = 30

    fun sanitizeSkipBackSeconds(seconds: Int): Int {
        return if (seconds in VALID_SKIP_BACK_SECONDS) seconds else DEFAULT_SKIP_BACK_SECONDS
    }

    fun sanitizeSkipForwardSeconds(seconds: Int): Int {
        return if (seconds in VALID_SKIP_FORWARD_SECONDS) seconds else DEFAULT_SKIP_FORWARD_SECONDS
    }

    fun computeSeekTarget(currentMs: Long, deltaMs: Long, durationMs: Long): Long {
        val raw = currentMs + deltaMs
        return if (durationMs > 0L) raw.coerceIn(0L, durationMs) else raw.coerceAtLeast(0L)
    }
}

object ListeningInsightsLogic {

    fun summarize7Days(entries: List<DailyListeningEntry>): WeeklyListeningSummary {
        if (entries.isEmpty()) {
            return WeeklyListeningSummary(
                totalMinutes = 0,
                activeDays = 0,
                averageDailyMinutes = 0,
                peakDay = null,
                maxMinutes = 0
            )
        }
        val total = entries.sumOf { it.minutes.coerceAtLeast(0) }
        val activeDays = entries.count { it.minutes > 0 }
        val peak = entries.maxByOrNull { it.minutes }?.takeIf { it.minutes > 0 }
        val maxMinutes = entries.maxOf { it.minutes.coerceAtLeast(0) }
        val avg = total / entries.size
        return WeeklyListeningSummary(
            totalMinutes = total,
            activeDays = activeDays,
            averageDailyMinutes = avg,
            peakDay = peak,
            maxMinutes = maxMinutes
        )
    }

    fun computeBarFraction(minutes: Int, maxMinutes: Int): Float {
        if (minutes <= 0 || maxMinutes <= 0) return 0f
        return (minutes.toFloat() / maxMinutes.toFloat()).coerceIn(0.08f, 1f)
    }

    fun rankTopStations(stations: List<RadioStation>, limit: Int = 5): List<RadioStation> {
        return stations
            .distinctBy { it.id }
            .filter { it.playCount > 0 || it.lastListenedTimestamp > 0L }
            .sortedWith(
                compareByDescending<RadioStation> { it.playCount }
                    .thenByDescending { it.lastListenedTimestamp }
            )
            .take(limit.coerceAtLeast(1))
    }

    fun rankTopGenres(stations: List<RadioStation>, limit: Int = 5): List<GenreListeningStat> {
        val played = stations
            .distinctBy { it.id }
            .filter { it.playCount > 0 || it.lastListenedTimestamp > 0L }
        if (played.isEmpty()) return emptyList()

        val counts = linkedMapOf<String, Int>()
        played.forEach { st ->
            val primaryGenre = st.genre
                .split(",", "/", "•", "|")
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                ?.ifBlank { "Radio" }
                ?: "Radio"
            val weight = st.playCount.coerceAtLeast(1)
            counts[primaryGenre] = (counts[primaryGenre] ?: 0) + weight
        }
        val total = counts.values.sum().coerceAtLeast(1)
        return counts.entries
            .sortedByDescending { it.value }
            .take(limit.coerceAtLeast(1))
            .map { (genre, count) ->
                GenreListeningStat(
                    genre = genre,
                    playCount = count,
                    shareFraction = (count.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                )
            }
    }
}

class AudioComfortManager private constructor(context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("audio_comfort_prefs", Context.MODE_PRIVATE)

    private val _isVolumeSafetyEnabled = MutableStateFlow(prefs.getBoolean(KEY_VOLUME_SAFETY, false))
    val isVolumeSafetyEnabled: StateFlow<Boolean> = _isVolumeSafetyEnabled.asStateFlow()

    private val _isNightAudioModeEnabled = MutableStateFlow(prefs.getBoolean(KEY_NIGHT_MODE, false))
    val isNightAudioModeEnabled: StateFlow<Boolean> = _isNightAudioModeEnabled.asStateFlow()

    // Pro Podcast & Voice Audio settings (persisted on-device)
    private val _isSkipSilenceEnabled = MutableStateFlow(prefs.getBoolean(KEY_SKIP_SILENCE, false))
    val isSkipSilenceEnabled: StateFlow<Boolean> = _isSkipSilenceEnabled.asStateFlow()

    private val _isVoiceBoostEnabled = MutableStateFlow(prefs.getBoolean(KEY_VOICE_BOOST, false))
    val isVoiceBoostEnabled: StateFlow<Boolean> = _isVoiceBoostEnabled.asStateFlow()

    private val _skipBackSeconds = MutableStateFlow(
        PodcastAudioLogic.sanitizeSkipBackSeconds(
            prefs.getInt(KEY_SKIP_BACK_SEC, PodcastAudioLogic.DEFAULT_SKIP_BACK_SECONDS)
        )
    )
    val skipBackSeconds: StateFlow<Int> = _skipBackSeconds.asStateFlow()

    private val _skipForwardSeconds = MutableStateFlow(
        PodcastAudioLogic.sanitizeSkipForwardSeconds(
            prefs.getInt(KEY_SKIP_FORWARD_SEC, PodcastAudioLogic.DEFAULT_SKIP_FORWARD_SECONDS)
        )
    )
    val skipForwardSeconds: StateFlow<Int> = _skipForwardSeconds.asStateFlow()

    // Listening streak and 7-day habit stats (100% on-device)
    private val _todayListeningMinutes = MutableStateFlow(prefs.getInt(getTodayKey(), 0))
    val todayListeningMinutes: StateFlow<Int> = _todayListeningMinutes.asStateFlow()

    private val _currentStreakDays = MutableStateFlow(prefs.getInt(KEY_STREAK_DAYS, 1))
    val currentStreakDays: StateFlow<Int> = _currentStreakDays.asStateFlow()

    private val _last7DaysListening = MutableStateFlow(readLast7DaysListening())
    val last7DaysListening: StateFlow<List<DailyListeningEntry>> = _last7DaysListening.asStateFlow()

    fun setVolumeSafetyEnabled(enabled: Boolean) {
        _isVolumeSafetyEnabled.value = enabled
        prefs.edit().putBoolean(KEY_VOLUME_SAFETY, enabled).apply()
    }

    fun setNightAudioModeEnabled(enabled: Boolean) {
        _isNightAudioModeEnabled.value = enabled
        prefs.edit().putBoolean(KEY_NIGHT_MODE, enabled).apply()
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        _isSkipSilenceEnabled.value = enabled
        prefs.edit().putBoolean(KEY_SKIP_SILENCE, enabled).apply()
    }

    fun setVoiceBoostEnabled(enabled: Boolean) {
        _isVoiceBoostEnabled.value = enabled
        prefs.edit().putBoolean(KEY_VOICE_BOOST, enabled).apply()
    }

    fun setSkipBackSeconds(seconds: Int) {
        val clean = PodcastAudioLogic.sanitizeSkipBackSeconds(seconds)
        _skipBackSeconds.value = clean
        prefs.edit().putInt(KEY_SKIP_BACK_SEC, clean).apply()
    }

    fun setSkipForwardSeconds(seconds: Int) {
        val clean = PodcastAudioLogic.sanitizeSkipForwardSeconds(seconds)
        _skipForwardSeconds.value = clean
        prefs.edit().putInt(KEY_SKIP_FORWARD_SEC, clean).apply()
    }

    fun addListeningTime(seconds: Int) {
        if (seconds <= 0) return
        val todayKey = getTodayKey()
        val currentSeconds = prefs.getInt(todayKey + "_sec", 0) + seconds
        val currentMinutes = currentSeconds / 60

        prefs.edit()
            .putInt(todayKey + "_sec", currentSeconds)
            .putInt(todayKey, currentMinutes)
            .apply()

        _todayListeningMinutes.value = currentMinutes
        _last7DaysListening.value = readLast7DaysListening()
        updateStreak()
    }

    fun refreshWeeklyListening() {
        _todayListeningMinutes.value = prefs.getInt(getTodayKey(), 0)
        _last7DaysListening.value = readLast7DaysListening()
    }

    private fun readLast7DaysListening(): List<DailyListeningEntry> {
        val keyFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
        val labelFormat = SimpleDateFormat("EEE", Locale.getDefault())
        val cal = Calendar.getInstance()
        val entries = mutableListOf<DailyListeningEntry>()
        for (offset in 6 downTo 0) {
            val dayCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val dateStr = keyFormat.format(dayCal.time)
            val label = labelFormat.format(dayCal.time)
            val mins = prefs.getInt("listening_min_$dateStr", 0).coerceAtLeast(0)
            entries.add(
                DailyListeningEntry(
                    dateKey = dateStr,
                    dayLabel = label,
                    minutes = mins,
                    isToday = offset == 0
                )
            )
        }
        return entries
    }

    private fun updateStreak() {
        val todayStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val lastDateStr = prefs.getString(KEY_LAST_ACTIVE_DATE, null)

        if (lastDateStr == todayStr) return // Already recorded today — nothing to update

        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(yesterdayCal.time)

        val newStreak = when {
            lastDateStr == null || lastDateStr.isBlank() -> 1          // First launch ever
            lastDateStr == yesterdayStr -> prefs.getInt(KEY_STREAK_DAYS, 1) + 1  // Consecutive day
            else -> 1                                                   // Missed one or more days — reset
        }
        prefs.edit()
            .putString(KEY_LAST_ACTIVE_DATE, todayStr)
            .putInt(KEY_STREAK_DAYS, newStreak)
            .apply()
        _currentStreakDays.value = newStreak
    }

    private fun getTodayKey(): String {
        val dateStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "listening_min_$dateStr"
    }

    companion object {
        private const val KEY_VOLUME_SAFETY = "key_volume_safety_lock"
        private const val KEY_NIGHT_MODE = "key_night_audio_mode"
        private const val KEY_SKIP_SILENCE = "key_skip_silence"
        private const val KEY_VOICE_BOOST = "key_voice_boost"
        private const val KEY_SKIP_BACK_SEC = "key_skip_back_seconds"
        private const val KEY_SKIP_FORWARD_SEC = "key_skip_forward_seconds"
        private const val KEY_STREAK_DAYS = "key_streak_days"
        private const val KEY_LAST_ACTIVE_DATE = "key_last_active_date"

        const val VOLUME_SAFETY_CAP = 0.85f

        @Volatile
        private var INSTANCE: AudioComfortManager? = null

        fun getInstance(context: Context): AudioComfortManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AudioComfortManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
