package com.easeaudio.data

import android.content.Context
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class DownloadedEpisode(
    val episode: PodcastEpisode,
    val show: RadioStation,
    val localFilePath: String,
    val fileSizeBytes: Long,
    val downloadedAt: Long = System.currentTimeMillis()
)

object PodcastDownloadLogic {
    fun buildSafeFileName(episodeId: String, audioUrl: String): String {
        val hash = episodeId.hashCode().toUInt().toString(16)
        val cleanId = episodeId
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .take(40)
            .ifBlank { "ep" }
        val lowerUrl = audioUrl.substringBefore("?").lowercase(Locale.US)
        val ext = when {
            lowerUrl.endsWith(".m4a") -> "m4a"
            lowerUrl.endsWith(".aac") -> "aac"
            lowerUrl.endsWith(".ogg") -> "ogg"
            lowerUrl.endsWith(".opus") -> "opus"
            lowerUrl.endsWith(".wav") -> "wav"
            else -> "mp3"
        }
        return "${cleanId}_${hash}.$ext"
    }

    fun computeProgress(bytesRead: Long, totalBytes: Long): Float {
        if (totalBytes <= 0L) return -1f // indeterminate
        return (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }
}

class PodcastDownloadManager private constructor(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val downloadsDir: File by lazy {
        File(appContext.filesDir, "podcast_downloads").apply {
            if (!exists()) mkdirs()
        }
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val persistLock = Any()

    private val _downloads = MutableStateFlow<Map<String, DownloadedEpisode>>(loadDownloads())
    val downloads: StateFlow<Map<String, DownloadedEpisode>> = _downloads.asStateFlow()

    /** Map of episodeId -> progress in 0f..1f (or -1f when server omits Content-Length). */
    private val _activeProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val activeProgress: StateFlow<Map<String, Float>> = _activeProgress.asStateFlow()

    fun isDownloaded(episodeId: String): Boolean {
        val entry = _downloads.value[episodeId] ?: return false
        return File(entry.localFilePath).exists()
    }

    fun getLocalFileUri(episodeId: String): String? {
        val entry = _downloads.value[episodeId] ?: return null
        val file = File(entry.localFilePath)
        if (!file.exists() || file.length() <= 0L) {
            removeEntryMetadataOnly(episodeId)
            return null
        }
        return Uri.fromFile(file).toString()
    }

    fun downloadEpisode(
        show: RadioStation,
        episode: PodcastEpisode,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        if (episode.audioUrl.isBlank()) {
            onComplete?.invoke(false)
            return
        }
        if (isDownloaded(episode.id)) {
            onComplete?.invoke(true)
            return
        }
        if (activeJobs.containsKey(episode.id)) return

        val job = scope.launch {
            val fileName = PodcastDownloadLogic.buildSafeFileName(episode.id, episode.audioUrl)
            val tempFile = File(downloadsDir, "$fileName.part")
            val finalFile = File(downloadsDir, fileName)
            var connection: HttpURLConnection? = null
            try {
                updateProgress(episode.id, 0.01f)
                var currentUrl = episode.audioUrl
                var redirects = 0
                while (redirects < 5) {
                    val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "NeoTune/4.7 (Android)")
                    }
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val location = conn.getHeaderField("Location")
                        conn.disconnect()
                        if (location.isNullOrBlank()) break
                        currentUrl = URL(URL(currentUrl), location).toString()
                        redirects++
                    } else {
                        connection = conn
                        break
                    }
                }

                val conn = connection ?: throw IllegalStateException("No HTTP connection")
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }

                val totalBytes = conn.contentLengthLong
                var totalRead = 0L
                var lastReportedProgress = 0f

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            totalRead += read
                            val prog = PodcastDownloadLogic.computeProgress(totalRead, totalBytes)
                            if (prog < 0f || prog - lastReportedProgress >= 0.03f || prog >= 1f) {
                                lastReportedProgress = prog.coerceAtLeast(0f)
                                updateProgress(episode.id, prog)
                            }
                        }
                        output.flush()
                    }
                }

                if (totalRead <= 0L) {
                    tempFile.delete()
                    throw IllegalStateException("Empty download stream")
                }

                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }

                val downloaded = DownloadedEpisode(
                    episode = episode,
                    show = show,
                    localFilePath = finalFile.absolutePath,
                    fileSizeBytes = finalFile.length(),
                    downloadedAt = System.currentTimeMillis()
                )
                synchronized(persistLock) {
                    val updatedMap = _downloads.value.toMutableMap().apply {
                        put(episode.id, downloaded)
                    }
                    _downloads.value = updatedMap
                    persistDownloads(updatedMap)
                }
                withContext(Dispatchers.Main) { onComplete?.invoke(true) }
            } catch (ce: CancellationException) {
                tempFile.delete()
                throw ce
            } catch (e: Exception) {
                Log.w(TAG, "Failed to download episode '${episode.title}': ${e.message}")
                tempFile.delete()
                withContext(Dispatchers.Main) { onComplete?.invoke(false) }
            } finally {
                try { connection?.disconnect() } catch (_: Exception) {}
                activeJobs.remove(episode.id)
                clearProgress(episode.id)
            }
        }
        activeJobs[episode.id] = job
    }

    fun cancelDownload(episodeId: String) {
        activeJobs.remove(episodeId)?.cancel()
        clearProgress(episodeId)
    }

    fun deleteDownload(episodeId: String): Boolean {
        cancelDownload(episodeId)
        val entry = _downloads.value[episodeId]
        val deletedFile = entry?.localFilePath?.let { File(it).delete() } ?: false
        removeEntryMetadataOnly(episodeId)
        return deletedFile || entry != null
    }

    fun totalDownloadedBytes(): Long {
        return _downloads.value.values.sumOf { it.fileSizeBytes }
    }

    private fun updateProgress(episodeId: String, progress: Float) {
        _activeProgress.update { current ->
            current.toMutableMap().apply { put(episodeId, progress) }
        }
    }

    private fun clearProgress(episodeId: String) {
        _activeProgress.update { current ->
            if (current.containsKey(episodeId)) {
                current.toMutableMap().apply { remove(episodeId) }
            } else {
                current
            }
        }
    }

    private fun removeEntryMetadataOnly(episodeId: String) {
        synchronized(persistLock) {
            if (_downloads.value.containsKey(episodeId)) {
                val updated = _downloads.value.toMutableMap().apply { remove(episodeId) }
                _downloads.value = updated
                persistDownloads(updated)
            }
        }
    }

    private fun loadDownloads(): Map<String, DownloadedEpisode> {
        val raw = prefs.getString(KEY_DOWNLOADS_JSON, null) ?: return emptyMap()
        return try {
            val arr = JSONArray(raw)
            val result = linkedMapOf<String, DownloadedEpisode>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val localPath = obj.optString("localFilePath")
                val file = File(localPath)
                if (localPath.isBlank() || !file.exists() || file.length() <= 0L) continue
                val epObj = obj.optJSONObject("episode") ?: continue
                val showObj = obj.optJSONObject("show") ?: continue
                val showId = epObj.optString("showId").ifBlank { showObj.optString("id") }
                val episode = PodcastEpisode(
                    id = epObj.optString("id"),
                    showId = showId,
                    title = epObj.optString("title"),
                    description = epObj.optString("description"),
                    audioUrl = epObj.optString("audioUrl"),
                    pubDate = epObj.optString("pubDate"),
                    durationMs = epObj.optLong("durationMs", 0L),
                    artworkUrl = epObj.optString("artworkUrl"),
                    chaptersUrl = epObj.optString("chaptersUrl").ifBlank { null },
                    transcriptUrl = epObj.optString("transcriptUrl").ifBlank { null }
                )
                val show = RadioStation(
                    id = showObj.optString("id"),
                    name = showObj.optString("name"),
                    genre = showObj.optString("genre").ifBlank { "Podcast" },
                    country = showObj.optString("country"),
                    streamUrl = showObj.optString("streamUrl"),
                    imageUrl = showObj.optString("imageUrl"),
                    bitrate = showObj.optString("bitrate").ifBlank { "Podcast" },
                    codec = showObj.optString("codec").ifBlank { "RSS" }
                )
                if (episode.id.isNotBlank()) {
                    result[episode.id] = DownloadedEpisode(
                        episode = episode,
                        show = show,
                        localFilePath = localPath,
                        fileSizeBytes = file.length(),
                        downloadedAt = obj.optLong("downloadedAt", System.currentTimeMillis())
                    )
                }
            }
            result
        } catch (e: Exception) {
            Log.w(TAG, "Failed to restore downloaded episodes: ${e.message}")
            emptyMap()
        }
    }

    private fun persistDownloads(map: Map<String, DownloadedEpisode>) {
        try {
            val arr = JSONArray()
            map.values.forEach { item ->
                val epObj = JSONObject().apply {
                    put("id", item.episode.id)
                    put("showId", item.episode.showId)
                    put("title", item.episode.title)
                    put("description", item.episode.description)
                    put("audioUrl", item.episode.audioUrl)
                    put("pubDate", item.episode.pubDate)
                    put("durationMs", item.episode.durationMs)
                    put("artworkUrl", item.episode.artworkUrl)
                    put("chaptersUrl", item.episode.chaptersUrl ?: "")
                    put("transcriptUrl", item.episode.transcriptUrl ?: "")
                }
                val showObj = JSONObject().apply {
                    put("id", item.show.id)
                    put("name", item.show.name)
                    put("genre", item.show.genre)
                    put("country", item.show.country)
                    put("streamUrl", item.show.streamUrl)
                    put("imageUrl", item.show.imageUrl)
                    put("bitrate", item.show.bitrate)
                    put("codec", item.show.codec)
                }
                val wrapper = JSONObject().apply {
                    put("episode", epObj)
                    put("show", showObj)
                    put("localFilePath", item.localFilePath)
                    put("fileSizeBytes", item.fileSizeBytes)
                    put("downloadedAt", item.downloadedAt)
                }
                arr.put(wrapper)
            }
            prefs.edit().putString(KEY_DOWNLOADS_JSON, arr.toString()).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to persist downloads metadata: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "PodcastDownloadMgr"
        private const val PREFS_NAME = "neotune_podcast_downloads_prefs"
        private const val KEY_DOWNLOADS_JSON = "downloads_v1"

        @Volatile
        private var instance: PodcastDownloadManager? = null

        fun getInstance(context: Context): PodcastDownloadManager {
            return instance ?: synchronized(this) {
                instance ?: PodcastDownloadManager(context.applicationContext).also { instance = it }
            }
        }
    }
}
