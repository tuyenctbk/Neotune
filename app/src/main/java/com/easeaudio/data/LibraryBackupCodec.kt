package com.easeaudio.data

import com.easeaudio.alarm.RadioAlarmManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

data class BackupPodcastProgressItem(
    val episodeId: String,
    val positionMs: Long,
    val durationMs: Long,
    val episodeTitle: String = "",
    val lastPlayedTimestamp: Long = 0L
)

data class BackupAlarmConfig(
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
    val stationId: String,
    val stationName: String,
    val stationUrl: String,
    val repeatDays: Set<Int> = emptySet(),
    val fadeInSeconds: Int = 30
)

data class BackupPayloadV3(
    val version: String = CURRENT_VERSION,
    val stations: List<RadioStation> = emptyList(),
    val listenLater: List<RadioStation> = emptyList(),
    val eqPreset: String? = null,
    val eqBandGains: List<Float>? = null,
    val sleepFadeOutSeconds: Int? = null,
    val skipSilenceEnabled: Boolean? = null,
    val voiceBoostEnabled: Boolean? = null,
    val skipBackSeconds: Int? = null,
    val skipForwardSeconds: Int? = null,
    val podcastProgress: List<BackupPodcastProgressItem> = emptyList(),
    val finishedEpisodeIds: Set<String> = emptySet(),
    val alarmConfig: BackupAlarmConfig? = null
) {
    val totalLibraryItems: Int
        get() = stations.size + listenLater.size

    val totalPodcastRecords: Int
        get() = podcastProgress.size + finishedEpisodeIds.size

    val hasRestorableContent: Boolean
        get() = totalLibraryItems > 0 ||
            totalPodcastRecords > 0 ||
            eqPreset != null ||
            sleepFadeOutSeconds != null ||
            skipSilenceEnabled != null ||
            voiceBoostEnabled != null ||
            skipBackSeconds != null ||
            skipForwardSeconds != null ||
            alarmConfig != null

    companion object {
        const val CURRENT_VERSION = "3.0"
    }
}

/**
 * Pure Kotlin validation & sanitization rules for Library Backup v3 payloads.
 */
object LibraryBackupSanitizer {

    fun sanitizeEqBands(rawBands: List<Float>?): List<Float>? {
        if (rawBands == null || rawBands.size != 5) return null
        return rawBands.map { it.coerceIn(-12f, 12f) }
    }

    fun sanitizeSleepFadeSeconds(raw: Int?): Int? = raw?.coerceIn(0, 60)

    fun sanitizeAlarmConfig(raw: BackupAlarmConfig?): BackupAlarmConfig? {
        if (raw == null) return null
        if (raw.stationUrl.isBlank() && !raw.enabled && raw.repeatDays.isEmpty()) {
            // Still valid if user customized time/fade; keep sanitized
        }
        return raw.copy(
            hour = raw.hour.coerceIn(0, 23),
            minute = raw.minute.coerceIn(0, 59),
            stationName = raw.stationName.trim().ifBlank { "Radio" },
            stationUrl = raw.stationUrl.trim(),
            repeatDays = raw.repeatDays.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet(),
            fadeInSeconds = raw.fadeInSeconds.coerceIn(0, 60)
        )
    }

    fun sanitizePodcastProgress(items: List<BackupPodcastProgressItem>): List<BackupPodcastProgressItem> {
        return items
            .filter { it.episodeId.isNotBlank() && it.positionMs > 0L }
            .distinctBy { it.episodeId }
            .map { item ->
                item.copy(
                    episodeId = item.episodeId.trim(),
                    positionMs = item.positionMs.coerceAtLeast(0L),
                    durationMs = item.durationMs.coerceAtLeast(0L)
                )
            }
    }

    fun sanitizeFinishedIds(ids: Set<String>): Set<String> {
        return ids.map { it.trim() }.filter { it.isNotBlank() }.toSet()
    }
}

object LibraryBackupCodec {

    fun encodeV3(
        favorites: List<RadioStation>,
        listenLater: List<ListenLaterItem>,
        activeEqPreset: String,
        eqBandGains: List<Float>,
        sleepFadeOutSeconds: Int,
        skipSilenceEnabled: Boolean,
        voiceBoostEnabled: Boolean,
        skipBackSeconds: Int,
        skipForwardSeconds: Int,
        podcastProgress: Map<String, PodcastPlaybackProgress>,
        finishedEpisodeIds: Set<String>,
        alarmConfig: RadioAlarmManager.AlarmConfig?
    ): String {
        val stationsArr = JSONArray()
        favorites.forEach { station ->
            stationsArr.put(
                JSONObject().apply {
                    put("id", station.id)
                    put("name", station.name)
                    put("genre", station.genre)
                    put("country", station.country)
                    put("streamUrl", station.streamUrl)
                    put("imageUrl", station.imageUrl)
                    put("bitrate", station.bitrate)
                    put("codec", station.codec)
                    put("isCustom", station.isCustom)
                    put("isPodcast", station.isPodcast)
                    put("isFavorite", true)
                }
            )
        }

        val laterArr = JSONArray()
        listenLater.forEach { item ->
            laterArr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("genre", item.genre)
                    put("country", item.country)
                    put("streamUrl", item.streamUrl)
                    put("imageUrl", item.imageUrl)
                    put("bitrate", item.bitrate)
                    put("codec", item.codec)
                    put("isCustom", item.isCustom)
                    put("isPodcast", item.isPodcast)
                }
            )
        }

        val bandsArr = JSONArray()
        eqBandGains.forEach { bandsArr.put(it.toDouble()) }

        val prefsObj = JSONObject().apply {
            put("eqPreset", activeEqPreset)
            put("eqBandGains", bandsArr)
            put("sleepFadeOutSeconds", sleepFadeOutSeconds)
            put("skipSilenceEnabled", skipSilenceEnabled)
            put("voiceBoostEnabled", voiceBoostEnabled)
            put("skipBackSeconds", skipBackSeconds)
            put("skipForwardSeconds", skipForwardSeconds)
        }

        val inProgressArr = JSONArray()
        podcastProgress.values.forEach { p ->
            if (p.stationIdOrUrl.isNotBlank() && p.positionMs > 0L) {
                inProgressArr.put(
                    JSONObject().apply {
                        put("episodeId", p.stationIdOrUrl)
                        put("positionMs", p.positionMs)
                        put("durationMs", p.durationMs)
                        put("episodeTitle", p.episodeTitle)
                        put("lastPlayedTimestamp", p.lastPlayedTimestamp)
                    }
                )
            }
        }
        val finishedArr = JSONArray()
        finishedEpisodeIds.sorted().forEach { id ->
            if (id.isNotBlank()) finishedArr.put(id)
        }
        val podcastObj = JSONObject().apply {
            put("inProgress", inProgressArr)
            put("finishedIds", finishedArr)
        }

        val root = JSONObject().apply {
            put("app", "NeoTune")
            put("version", BackupPayloadV3.CURRENT_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("stations", stationsArr)
            put("listenLater", laterArr)
            put("preferences", prefsObj)
            put("podcastProgress", podcastObj)
            if (alarmConfig != null) {
                val daysArr = JSONArray()
                alarmConfig.repeatDays.sorted().forEach { daysArr.put(it) }
                put(
                    "alarm",
                    JSONObject().apply {
                        put("enabled", alarmConfig.isEnabled)
                        put("hour", alarmConfig.hour)
                        put("minute", alarmConfig.minute)
                        put("stationId", alarmConfig.stationId)
                        put("stationName", alarmConfig.stationName)
                        put("stationUrl", alarmConfig.stationUrl)
                        put("repeatDays", daysArr)
                        put("fadeInSeconds", alarmConfig.fadeInSeconds)
                    }
                )
            }
        }
        return root.toString(2)
    }

    fun decode(rawJson: String): BackupPayloadV3 {
        val trimmed = rawJson.trim()
        val stationsList = mutableListOf<RadioStation>()
        val laterList = mutableListOf<RadioStation>()
        var version = "1.0"
        var eqPreset: String? = null
        var eqBands: List<Float>? = null
        var sleepFadeSeconds: Int? = null
        var skipSilence: Boolean? = null
        var voiceBoost: Boolean? = null
        var skipBack: Int? = null
        var skipForward: Int? = null
        val progressList = mutableListOf<BackupPodcastProgressItem>()
        val finishedIds = mutableSetOf<String>()
        var alarmConfig: BackupAlarmConfig? = null

        if (trimmed.startsWith("[")) {
            val array = JSONArray(trimmed)
            for (i in 0 until array.length()) {
                parseStationJson(array.getJSONObject(i), defaultFavorite = true)?.let {
                    stationsList.add(it)
                }
            }
        } else {
            val root = JSONObject(trimmed)
            version = root.optString("version", "2.0").ifBlank { "2.0" }

            val stationsArray = root.optJSONArray("stations") ?: JSONArray()
            for (i in 0 until stationsArray.length()) {
                parseStationJson(stationsArray.getJSONObject(i), defaultFavorite = true)?.let {
                    stationsList.add(it)
                }
            }

            val laterArray = root.optJSONArray("listenLater") ?: JSONArray()
            for (i in 0 until laterArray.length()) {
                parseStationJson(laterArray.getJSONObject(i), defaultFavorite = false)?.let {
                    laterList.add(it)
                }
            }

            root.optJSONObject("preferences")?.let { prefsObj ->
                val preset = prefsObj.optString("eqPreset", "")
                if (preset.isNotBlank()) eqPreset = preset

                val bandsArr = prefsObj.optJSONArray("eqBandGains")
                if (bandsArr != null && bandsArr.length() == 5) {
                    val raw = List(5) { idx -> bandsArr.optDouble(idx, 0.0).toFloat() }
                    eqBands = LibraryBackupSanitizer.sanitizeEqBands(raw)
                }

                if (prefsObj.has("sleepFadeOutSeconds")) {
                    sleepFadeSeconds = LibraryBackupSanitizer.sanitizeSleepFadeSeconds(
                        prefsObj.optInt("sleepFadeOutSeconds", 15)
                    )
                }
                if (prefsObj.has("skipSilenceEnabled")) {
                    skipSilence = prefsObj.optBoolean("skipSilenceEnabled", false)
                }
                if (prefsObj.has("voiceBoostEnabled")) {
                    voiceBoost = prefsObj.optBoolean("voiceBoostEnabled", false)
                }
                if (prefsObj.has("skipBackSeconds")) {
                    skipBack = PodcastAudioLogic.sanitizeSkipBackSeconds(
                        prefsObj.optInt("skipBackSeconds", PodcastAudioLogic.DEFAULT_SKIP_BACK_SECONDS)
                    )
                }
                if (prefsObj.has("skipForwardSeconds")) {
                    skipForward = PodcastAudioLogic.sanitizeSkipForwardSeconds(
                        prefsObj.optInt("skipForwardSeconds", PodcastAudioLogic.DEFAULT_SKIP_FORWARD_SECONDS)
                    )
                }
            }

            root.optJSONObject("podcastProgress")?.let { podObj ->
                val inProgArr = podObj.optJSONArray("inProgress") ?: JSONArray()
                for (i in 0 until inProgArr.length()) {
                    val item = inProgArr.optJSONObject(i) ?: continue
                    val epId = item.optString("episodeId", "").trim()
                    val posMs = item.optLong("positionMs", 0L)
                    if (epId.isNotBlank() && posMs > 0L) {
                        progressList.add(
                            BackupPodcastProgressItem(
                                episodeId = epId,
                                positionMs = posMs,
                                durationMs = item.optLong("durationMs", 0L),
                                episodeTitle = item.optString("episodeTitle", ""),
                                lastPlayedTimestamp = item.optLong("lastPlayedTimestamp", System.currentTimeMillis())
                            )
                        )
                    }
                }
                val finArr = podObj.optJSONArray("finishedIds") ?: JSONArray()
                for (i in 0 until finArr.length()) {
                    val id = finArr.optString(i, "").trim()
                    if (id.isNotBlank()) finishedIds.add(id)
                }
            }

            root.optJSONObject("alarm")?.let { alarmObj ->
                val daysSet = mutableSetOf<Int>()
                val daysArr = alarmObj.optJSONArray("repeatDays") ?: JSONArray()
                for (i in 0 until daysArr.length()) {
                    daysSet.add(daysArr.optInt(i, -1))
                }
                alarmConfig = LibraryBackupSanitizer.sanitizeAlarmConfig(
                    BackupAlarmConfig(
                        enabled = alarmObj.optBoolean("enabled", false),
                        hour = alarmObj.optInt("hour", 7),
                        minute = alarmObj.optInt("minute", 0),
                        stationId = alarmObj.optString("stationId", ""),
                        stationName = alarmObj.optString("stationName", "Radio"),
                        stationUrl = alarmObj.optString("stationUrl", ""),
                        repeatDays = daysSet,
                        fadeInSeconds = alarmObj.optInt("fadeInSeconds", 30)
                    )
                )
            }
        }

        return BackupPayloadV3(
            version = version,
            stations = stationsList,
            listenLater = laterList,
            eqPreset = eqPreset,
            eqBandGains = eqBands,
            sleepFadeOutSeconds = sleepFadeSeconds,
            skipSilenceEnabled = skipSilence,
            voiceBoostEnabled = voiceBoost,
            skipBackSeconds = skipBack,
            skipForwardSeconds = skipForward,
            podcastProgress = LibraryBackupSanitizer.sanitizePodcastProgress(progressList),
            finishedEpisodeIds = LibraryBackupSanitizer.sanitizeFinishedIds(finishedIds),
            alarmConfig = alarmConfig
        )
    }

    private fun parseStationJson(obj: JSONObject, defaultFavorite: Boolean): RadioStation? {
        val streamUrl = obj.optString("streamUrl", "").trim()
        if (streamUrl.isBlank()) return null
        val id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() }
        val name = obj.optString("name", "Restored Station").ifBlank { "Restored Station" }
        val isPodcastJson = obj.optBoolean("isPodcast", false)
        val rawBitrate = obj.optString("bitrate", "128 kbps")
        val resolvedBitrate = if (
            isPodcastJson &&
            !rawBitrate.equals("Podcast", ignoreCase = true) &&
            !id.startsWith("itunes_", ignoreCase = true) &&
            !id.startsWith("pi_", ignoreCase = true)
        ) {
            "Podcast"
        } else {
            rawBitrate
        }
        return RadioStation(
            id = id,
            name = name,
            genre = obj.optString("genre", "Custom").ifBlank { "Custom" },
            country = obj.optString("country", "Global").ifBlank { "Global" },
            streamUrl = streamUrl,
            imageUrl = obj.optString("imageUrl", ""),
            bitrate = resolvedBitrate,
            codec = obj.optString("codec", "AAC/MP3"),
            isFavorite = if (obj.has("isFavorite")) obj.optBoolean("isFavorite", defaultFavorite) else defaultFavorite,
            isCustom = obj.optBoolean("isCustom", false)
        )
    }
}
