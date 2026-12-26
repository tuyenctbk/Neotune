package com.easeaudio.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AlarmScheduleLogicTest {

    private fun makeTime(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun oneShotAlarm_futureToday_schedulesSameDay() {
        val now = makeTime(2026, Calendar.MAY, 4, 6, 30) // Monday 06:30
        val trigger = AlarmScheduleLogic.computeNextTriggerTimeMillis(now, 7, 15, emptySet())
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(4, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, cal.get(Calendar.MINUTE))
    }

    @Test
    fun oneShotAlarm_pastTimeToday_schedulesTomorrow() {
        val now = makeTime(2026, Calendar.MAY, 4, 8, 0) // Monday 08:00
        val trigger = AlarmScheduleLogic.computeNextTriggerTimeMillis(now, 7, 15, emptySet())
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertEquals(5, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.TUESDAY, cal.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun repeatingAlarm_weekdaysFromFridayEvening_jumpsToMonday() {
        val fridayEvening = makeTime(2026, Calendar.MAY, 8, 20, 0) // Friday 20:00
        val weekdays = setOf(
            Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
            Calendar.THURSDAY, Calendar.FRIDAY
        )
        val trigger = AlarmScheduleLogic.computeNextTriggerTimeMillis(fridayEvening, 7, 0, weekdays)
        val cal = Calendar.getInstance().apply { timeInMillis = trigger }
        assertTrue(trigger > fridayEvening)
        assertEquals(Calendar.MONDAY, cal.get(Calendar.DAY_OF_WEEK))
        assertEquals(11, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }
}
