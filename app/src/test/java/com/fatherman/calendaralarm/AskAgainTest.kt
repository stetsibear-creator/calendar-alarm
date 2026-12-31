package com.fatherman.calendaralarm

import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class AskAgainTest {
    private val zone = TimeZone.getTimeZone("America/Denver")
    private fun at(month: Int, day: Int) = Calendar.getInstance(zone).apply { clear(); set(2026, month, day, 17, 5) }.timeInMillis

    private fun alarm(id: String, at: Long, fire: Long, every: Int) =
        Alarm(id, Alarm.SOURCE_REMINDER, "Trim", "", fire, at, repeatDays = every)

    @Test
    fun onlyACopyOfARepeatingAlarmIsATab() {
        val today = at(Calendar.DECEMBER, 23)
        val copy = alarm("rem:a@1", today, today + 24 * AlarmLogic.HOUR, 0)
        val series = alarm("rem:a@2", at(Calendar.DECEMBER, 30), at(Calendar.DECEMBER, 30), 7)
        val once = alarm("rem:b@1", today, today + 24 * AlarmLogic.HOUR, 0)
        assertEquals(mapOf("rem:a" to listOf(copy)), AlarmLogic.askedAgain(listOf(copy, series, once)))
    }

    @Test
    fun aWeekAwayShowsTheDate() {
        val now = at(Calendar.DECEMBER, 1)
        assertEquals("Mon", AlarmLogic.tabDay(at(Calendar.DECEMBER, 7), now, zone))
        assertEquals("Dec 8", AlarmLogic.tabDay(at(Calendar.DECEMBER, 8), now, zone))
    }
}
