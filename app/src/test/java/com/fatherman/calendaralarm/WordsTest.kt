package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

/** A waiting alarm never words itself as if it were ringing. */
class WordsTest {
    @Test
    fun aWaitingCalendarAlarmSaysWhenItRings() {
        assertEquals("When it starts", AlarmLogic.whenItRings("Starting now"))
        assertEquals("10 minutes before", AlarmLogic.whenItRings("10 minutes until event"))
        assertEquals("All-day event", AlarmLogic.whenItRings("All-day event"))
    }
}
