package com.easeaudio.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Open podcast directory search provider using live directory endpoints.
 */
object PodcastIndexService {

    private const val TAG = "PodcastIndexService"

    /**
     * Search podcasts in the live open directory.
     */
    suspend fun searchOpenPodcasts(
        query: String,
        limit: Int = 30
    ): List<RadioStation> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        val results = mutableListOf<RadioStation>()
        var conn: HttpURLConnection? = null
        try {
            val encodedTerm = URLEncoder.encode(cleanQuery, "UTF-8")
            val url = URL("https://itunes.apple.com/search?term=$encodedTerm&entity=podcast&limit=$limit")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "NeoTune/4.9 (Open Podcast Directory)")
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode == 200) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(text)
                val jsonResults = json.optJSONArray("results")
                if (jsonResults != null) {
                    for (i in 0 until jsonResults.length()) {
                        val item = jsonResults.getJSONObject(i)
                        val collectionName = item.optString("collectionName", "").trim()
                        val feedUrl = item.optString("feedUrl", "").trim()
                        val artwork = item.optString("artworkUrl600", item.optString("artworkUrl100", "")).trim()
                        val primaryGenre = item.optString("primaryGenreName", "Podcast").trim()
                        val countryStr = item.optString("country", "Global").trim()

                        if (feedUrl.isNotBlank() && collectionName.isNotBlank()) {
                            val stationId = "podcast_${feedUrl.hashCode()}"
                            if (results.none { it.id == stationId || it.streamUrl == feedUrl }) {
                                results.add(
                                    RadioStation(
                                        id = stationId,
                                        name = collectionName,
                                        genre = primaryGenre,
                                        country = countryStr,
                                        streamUrl = feedUrl,
                                        imageUrl = artwork,
                                        bitrate = "Podcast",
                                        codec = "RSS"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Open podcast query error: ${e.message}")
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }

        return@withContext results.take(limit)
    }
}
