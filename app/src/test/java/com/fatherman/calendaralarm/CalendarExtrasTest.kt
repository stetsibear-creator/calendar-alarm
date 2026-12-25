package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings of calendar alarms: for one date of an event that repeats, or for all of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CalendarExtrasTest {
    private val prefs = Prefs(RuntimeEnvironment.getApplication())
    private val soon = System.currentTimeMillis() / 60_000L * 60_000L + 24 * AlarmLogic.HOUR

    private fun alarm(event: Int, week: Int, before: Int): Alarm {
        val start = soon + week * 168 * AlarmLogic.HOUR
        val at = start - before * AlarmLogic.MINUTE
        return Alarm("${event}_${start}_$at", Alarm.SOURCE_CALENDAR, "Event", "", at, start)
    }

    private fun with(puzzle: String) = CalendarExtras.Extra(puzzle = puzzle)
    private fun puzzle(a: Alarm) = CalendarExtras.apply(prefs, listOf(a))[0].puzzle

    init {
        // Event 7 repeats and 8 is one of its dates, moved. Event 9 is a single one.
        CalendarExtras.keepSeries(prefs, mapOf("7" to "7", "8" to "7"))
    }

    @Test fun onlyThisDate() {
        CalendarExtras.save(prefs, alarm(7, 0, 10), true, false, with("math"))
        assertEquals("math", puzzle(alarm(7, 0, 10)))
        for (other in listOf(alarm(7, 0, 0), alarm(7, 1, 10), alarm(8, 2, 10), alarm(9, 0, 10))) assertEquals("", puzzle(other))
    }

    @Test fun allDates() {
        CalendarExtras.save(prefs, alarm(7, 1, 0), false, false, with("tiles"))
        CalendarExtras.save(prefs, alarm(7, 0, 10), true, true, with("math"))
        for (a in listOf(alarm(7, 0, 10), alarm(7, 1, 10), alarm(7, 5, 10), alarm(8, 2, 10))) assertEquals("math", puzzle(a))
        assertEquals("tiles", puzzle(alarm(7, 1, 0)))
        assertEquals("", puzzle(alarm(7, 0, 0)))
        CalendarExtras.save(prefs, alarm(8, 2, 0), false, true, with("memory"))
        for (a in listOf(alarm(7, 0, 10), alarm(7, 1, 0), alarm(8, 2, 10))) assertEquals("memory", puzzle(a))
        assertEquals("", puzzle(alarm(9, 0, 0)))
    }

    @Test fun takenAway() {
        CalendarExtras.save(prefs, alarm(7, 0, 0), false, true, with("math"))
        // One date without, while the others keep theirs.
        CalendarExtras.save(prefs, alarm(7, 1, 0), false, false, null)
        assertEquals("", puzzle(alarm(7, 1, 0)))
        assertEquals("math", puzzle(alarm(7, 2, 0)))
        CalendarExtras.save(prefs, alarm(7, 2, 0), false, true, null)
        assertEquals("", puzzle(alarm(7, 2, 0)))
        assertNull(CalendarExtras.own(prefs, alarm(7, 1, 0), false))
        assertEquals("{}", prefs.calendarExtras)
    }

    @Test fun oneThatDoesNotRepeat() {
        CalendarExtras.save(prefs, alarm(9, 0, 0), false, true, with("math"))
        CalendarExtras.save(prefs, alarm(9, 0, 10), true, true, with("tiles"))
        assertEquals("math", puzzle(alarm(9, 0, 0)))
        assertEquals("tiles", puzzle(alarm(9, 0, 10)))
        // Moved to another day it keeps them.
        assertEquals("math", puzzle(alarm(9, 1, 0)))
    }
}
