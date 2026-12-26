package com.easeaudio.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object CuratedStationsService {
    private const val TAG = "CuratedStationsService"

    @Volatile
    private var cachedLiveSomaStations: List<RadioStation> = emptyList()

    /** Returns live-fetched curated channels currently cached in memory (no hardcoded sample data). */
    fun getCachedStations(): List<RadioStation> = cachedLiveSomaStations

    suspend fun getCuratedStations(): List<RadioStation> = withContext(Dispatchers.IO) {
        val cached = cachedLiveSomaStations
        if (cached.isNotEmpty()) {
            return@withContext cached
        }

        val dynamicList = mutableListOf<RadioStation>()
        var connection: HttpURLConnection? = null
        try {
            val url = URL("https://api.somafm.com/channels.json")
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "NeoTune/4.9 (Android; Radio/Podcast)")
                setRequestProperty("Accept", "application/json")
            }

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val jsonText = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(jsonText)
                val channels = json.getJSONArray("channels")

                for (i in 0 until channels.length()) {
                    val ch = channels.getJSONObject(i)
                    val chId = ch.optString("id", "").trim()
                    val title = ch.optString("title", "").trim()
                    val genre = ch.optString("genre", "").replace("|", " • ").trim()
                    val img = ch.optString("largeimage", ch.optString("image", "")).trim()

                    if (chId.isNotBlank() && title.isNotBlank()) {
                        val streamUrl = "https://ice6.somafm.com/$chId-256-mp3"
                        dynamicList.add(
                            RadioStation(
                                id = "curated_soma_$chId",
                                name = "SomaFM: $title",
                                genre = genre.ifBlank { "Ambient" },
                                country = "United States",
                                streamUrl = streamUrl,
                                imageUrl = img,
                                bitrate = "256 kbps",
                                codec = "MP3"
                            )
                        )
                    }
                }
                if (dynamicList.isNotEmpty()) {
                    cachedLiveSomaStations = dynamicList
                    Log.i(TAG, "Successfully fetched ${dynamicList.size} live stations from SomaFM")
                }
                return@withContext dynamicList
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load live SomaFM channels: ${e.message}")
        } finally {
            try { connection?.disconnect() } catch (_: Exception) {}
        }

        return@withContext emptyList()
    }
}
