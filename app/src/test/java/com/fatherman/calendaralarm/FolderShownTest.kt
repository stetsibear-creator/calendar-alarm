package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderShownTest {
    private fun a(name: String, role: String, at: Long, shown: Boolean? = null) =
        Alarm(name, Alarm.SOURCE_PLAN, name, "", at, at, role = role, onFolder = shown)

    @Test fun oldNightsShowGetInBedAndWakeUp() {
        assertEquals(true, a("b", Planner.BED_WIND, 1L).shown)
        assertEquals(false, a("s", Planner.BEDTIME, 1L).shown)
        assertEquals(false, a("b", Planner.BED_WIND, 1L, false).shown)
    }

    @Test fun theNightEndsAtTheLastNamedAlarm() {
        val list = listOf(a("wake", Planner.WAKE_FINAL, 1L, false), a("sleep", Planner.BEDTIME, 2L, true), a("leave", Planner.LEAVE, 3L, false))
        assertEquals("sleep", Planner.nightEnd(list)!!.title)
        assertEquals("leave", Planner.nightEnd(list.map { it.copy(onFolder = false) })!!.title)
    }

    @Test fun aNewLoadoutNamesGetInBedAndWakeUp() {
        assertEquals(listOf(Planner.BED_WIND, Planner.WAKE_FINAL), Planner.usual.filter { it.onFolder }.map { it.id })
    }
}
