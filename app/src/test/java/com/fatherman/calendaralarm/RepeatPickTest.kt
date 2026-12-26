package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatPickTest {
    @Test fun presetsFillTheDays() {
        val p = RepeatPick(true, 0)
        p.pick(RepeatPick.WEEKDAYS)
        assertEquals(0b0111110, p.days)
        assertEquals("days", p.repeat)
        p.pick(RepeatPick.WEEKENDS)
        assertEquals(0b1000001, p.days)
        p.pick(RepeatPick.DAILY)
        assertEquals("daily", p.repeat)
    }

    @Test fun ownDaysComeBack() {
        val p = RepeatPick(false, 0b0001000)
        p.pick(RepeatPick.WEEKENDS)
        p.pick(RepeatPick.CHOSEN)
        assertEquals(0b0001000, p.days)
        assertEquals(RepeatPick.CHOSEN, p.selected)
    }

    @Test fun tappingDaysNamesThem() {
        val p = RepeatPick(false, 0b1000000)
        p.toggle(1)
        assertEquals(RepeatPick.WEEKENDS, p.selected)
        p.pick(RepeatPick.ONCE)
        assertEquals("once", p.repeat)
    }
}
