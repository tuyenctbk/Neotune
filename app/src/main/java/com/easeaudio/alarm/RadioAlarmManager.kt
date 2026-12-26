package com.easeaudio.alarm

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.easeaudio.R
import java.util.Calendar

object AlarmScheduleLogic {
    /**
     * Computes the next trigger timestamp (epoch millis) for an alarm at [hour]:[minute].
     * [repeatDays] uses [Calendar.SUNDAY] (1) through [Calendar.SATURDAY] (7).
     * When [repeatDays] is empty, schedules the next one-shot occurrence (today if in the future, else tomorrow).
     */
    fun computeNextTriggerTimeMillis(
        nowMillis: Long,
        hour: Int,
        minute: Int,
        repeatDays: Set<Int>
    ): Long {
        val validDays = repeatDays.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
        val candidate = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (validDays.isEmpty()) {
            if (candidate.timeInMillis <= nowMillis) {
                candidate.add(Calendar.DAY_OF_YEAR, 1)
            }
            return candidate.timeInMillis
        }

        // Check up to 8 days ahead (including today if still in the future)
        for (offset in 0..7) {
            val check = (candidate.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, offset)
            }
            val dow = check.get(Calendar.DAY_OF_WEEK)
            if (validDays.contains(dow) && check.timeInMillis > nowMillis) {
                return check.timeInMillis
            }
        }
        // Fallback: next week same day
        candidate.add(Calendar.DAY_OF_YEAR, 7)
        return candidate.timeInMillis
    }
}

object RadioAlarmManager {

    private const val TAG = "RadioAlarmManager"
    private const val PREFS_NAME = "radio_alarm_prefs"
    private const val KEY_ALARM_ENABLED = "alarm_enabled"
    private const val KEY_ALARM_HOUR = "alarm_hour"
    private const val KEY_ALARM_MINUTE = "alarm_minute"
    private const val KEY_STATION_ID = "alarm_station_id"
    private const val KEY_STATION_NAME = "alarm_station_name"
    private const val KEY_STATION_URL = "alarm_station_url"
    private const val KEY_REPEAT_DAYS = "alarm_repeat_days"
    private const val KEY_FADE_IN_SECONDS = "alarm_fade_in_seconds"

    data class AlarmConfig(
        val isEnabled: Boolean,
        val hour: Int,
        val minute: Int,
        val stationId: String,
        val stationName: String,
        val stationUrl: String,
        val repeatDays: Set<Int> = emptySet(),
        val fadeInSeconds: Int = 30
    )

    fun getAlarmConfig(context: Context): AlarmConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val rawDays = prefs.getStringSet(KEY_REPEAT_DAYS, emptySet()) ?: emptySet()
        val parsedDays = rawDays.mapNotNull { it.toIntOrNull() }
            .filter { it in Calendar.SUNDAY..Calendar.SATURDAY }
            .toSet()
        return AlarmConfig(
            isEnabled = prefs.getBoolean(KEY_ALARM_ENABLED, false),
            hour = prefs.getInt(KEY_ALARM_HOUR, 7),
            minute = prefs.getInt(KEY_ALARM_MINUTE, 0),
            stationId = prefs.getString(KEY_STATION_ID, "") ?: "",
            stationName = prefs.getString(KEY_STATION_NAME, null) ?: context.getString(R.string.nav_radio),
            stationUrl = prefs.getString(KEY_STATION_URL, "") ?: "",
            repeatDays = parsedDays,
            fadeInSeconds = prefs.getInt(KEY_FADE_IN_SECONDS, 30).coerceIn(0, 60)
        )
    }

    @SuppressLint("ScheduleExactAlarm", "MissingPermission")
    fun setAlarm(
        context: Context,
        enabled: Boolean,
        hour: Int,
        minute: Int,
        stationId: String,
        stationName: String,
        stationUrl: String,
        repeatDays: Set<Int> = emptySet(),
        fadeInSeconds: Int = 30
    ) {
        val cleanDays = repeatDays.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.toSet()
        val cleanFade = fadeInSeconds.coerceIn(0, 60)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean(KEY_ALARM_ENABLED, enabled)
            .putInt(KEY_ALARM_HOUR, hour)
            .putInt(KEY_ALARM_MINUTE, minute)
            .putString(KEY_STATION_ID, stationId)
            .putString(KEY_STATION_NAME, stationName)
            .putString(KEY_STATION_URL, stationUrl)
            .putStringSet(KEY_REPEAT_DAYS, cleanDays.map { it.toString() }.toSet())
            .putInt(KEY_FADE_IN_SECONDS, cleanFade)
            .apply()

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra("station_id", stationId)
            putExtra("station_name", stationName)
            putExtra("station_url", stationUrl)
            putExtra("fade_in_seconds", cleanFade)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        if (enabled) {
            val triggerAtMillis = AlarmScheduleLogic.computeNextTriggerTimeMillis(
                nowMillis = System.currentTimeMillis(),
                hour = hour,
                minute = minute,
                repeatDays = cleanDays
            )

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                }
                Log.i(TAG, "Radio Alarm scheduled for ${java.util.Date(triggerAtMillis)} (repeat=$cleanDays, fadeIn=${cleanFade}s)")
            } catch (e: Exception) {
                Log.e(TAG, "Failed exact alarm, trying fallback: ${e.message}")
                try {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } catch (e2: Exception) {
                    Log.e(TAG, "Fallback alarm failed: ${e2.message}")
                }
            }
        } else {
            alarmManager.cancel(pendingIntent)
            Log.i(TAG, "Radio Alarm canceled.")
        }
    }

    /**
     * Called after the alarm triggers: if repeat days are set, schedules the next matching day;
     * otherwise marks the one-shot alarm disabled so UI reflects its state accurately.
     */
    fun onAlarmFired(context: Context) {
        val config = getAlarmConfig(context)
        if (!config.isEnabled) return
        if (config.repeatDays.isNotEmpty()) {
            setAlarm(
                context = context,
                enabled = true,
                hour = config.hour,
                minute = config.minute,
                stationId = config.stationId,
                stationName = config.stationName,
                stationUrl = config.stationUrl,
                repeatDays = config.repeatDays,
                fadeInSeconds = config.fadeInSeconds
            )
        } else {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ALARM_ENABLED, false)
                .apply()
        }
    }

    /**
     * Updates the configured wake-up station from quick actions (e.g. TrackActionSheet).
     * If the alarm is currently enabled, reschedules it with the new station while preserving
     * repeat days and fade-in settings.
     */
    fun setWakeUpStation(
        context: Context,
        stationId: String,
        stationName: String,
        stationUrl: String
    ) {
        val current = getAlarmConfig(context)
        if (current.isEnabled) {
            setAlarm(
                context = context,
                enabled = true,
                hour = current.hour,
                minute = current.minute,
                stationId = stationId,
                stationName = stationName,
                stationUrl = stationUrl,
                repeatDays = current.repeatDays,
                fadeInSeconds = current.fadeInSeconds
            )
        } else {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_STATION_ID, stationId)
                .putString(KEY_STATION_NAME, stationName)
                .putString(KEY_STATION_URL, stationUrl)
                .apply()
        }
    }
}
