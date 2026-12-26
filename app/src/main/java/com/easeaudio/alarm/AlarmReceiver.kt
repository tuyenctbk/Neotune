package com.easeaudio.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.easeaudio.R
import com.easeaudio.data.RadioStation
import com.easeaudio.service.RadioPlayerManager

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val config = RadioAlarmManager.getAlarmConfig(context)
        val stationId = intent.getStringExtra("station_id")?.ifBlank { config.stationId } ?: config.stationId
        val stationName = intent.getStringExtra("station_name")?.ifBlank { config.stationName } ?: config.stationName
        val stationUrl = intent.getStringExtra("station_url")?.ifBlank { config.stationUrl } ?: config.stationUrl
        val fadeInSeconds = intent.getIntExtra("fade_in_seconds", config.fadeInSeconds).coerceIn(0, 60)

        Log.i("AlarmReceiver", "Radio Alarm Triggered for station: $stationName ($stationUrl), fadeIn=${fadeInSeconds}s")

        if (stationUrl.isNotBlank()) {
            val station = RadioStation(
                id = stationId.ifBlank { "alarm_station" },
                name = stationName,
                genre = context.getString(R.string.radio_alarm),
                country = "",
                streamUrl = stationUrl,
                imageUrl = ""
            )

            try {
                RadioPlayerManager.getInstance(context).playStationWithFadeIn(station, fadeInSeconds)
            } catch (e: Exception) {
                Log.e("AlarmReceiver", "Could not play alarm station: ${e.message}")
            }
        }

        // Reschedule if repeating, or disable if one-shot
        RadioAlarmManager.onAlarmFired(context)
    }
}
