package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmLogicTest {
    private val now = 1_800_000_000_000L
    private val min = AlarmLogic.MINUTE

    private fun cal(id: String, inMin: Long, title: String = id, snoozes: Int = 0, ringing: Boolean = false) =
        Alarm(id, Alarm.SOURCE_CALENDAR, title, "", now + inMin * min, now, false, snoozes, ringing, if (ringing) now else 0)

    private fun merge(old: List<Alarm>, fresh: List<Alarm>, done: Set<String> = emptySet()) =
        AlarmLogic.mergeCalendar(old, done, fresh, now)

    @Test fun newEventIsAdded() = assertEquals(listOf("a"), merge(emptyList(), listOf(cal("a", 5))).map { it.id })

    @Test fun deletedEventIsRemoved() = assertTrue(merge(listOf(cal("a", 5)), emptyList()).isEmpty())

    @Test fun renamedEventIsUpdated() =
        assertEquals("new", merge(listOf(cal("a", 5, "old")), listOf(cal("a", 5, "new"))).single().title)

    @Test fun alarmDueThisSecondSurvivesACalendarRefresh() =
        assertEquals(1, merge(listOf(cal("a", 0)), emptyList()).size)

    @Test fun snoozedAlarmSurvivesARefreshAndIsNotReset() {
        val snoozed = cal("a", 4, snoozes = 1)
        assertEquals(listOf(snoozed), merge(listOf(snoozed), listOf(cal("a", -1))))
    }

    @Test fun ringingAlarmSurvivesARefresh() =
        assertTrue(merge(listOf(cal("a", -30, ringing = true)), emptyList()).single().ringing)

    @Test fun dismissedAlarmDoesNotRingAgain() =
        assertTrue(merge(emptyList(), listOf(cal("a", -1)), setOf("a")).isEmpty())

    @Test fun lateSyncedEventStillRings() = assertEquals(1, merge(emptyList(), listOf(cal("a", -1))).size)

    @Test fun oldEventIsNotAdded() = assertTrue(merge(emptyList(), listOf(cal("a", -10))).isEmpty())

    @Test fun otherAlarmsAreNeverTouchedByTheCalendar() {
        val mine = cal("t", 60).copy(source = Alarm.SOURCE_TEST)
        assertEquals(listOf(mine), merge(listOf(mine), emptyList()))
    }

    @Test fun lateAlarmsAreKeptUpToTwoHours() {
        val s = AlarmLogic.splitMissed(listOf(cal("ok", -119), cal("old", -121), cal("next", 5)), now, false)
        assertEquals(listOf("ok", "next"), s.keep.map { it.id })
        assertEquals(listOf("old"), s.missed.map { it.id })
    }

    @Test fun longRingingAlarmIsNeverCutOffWhileRinging() {
        val a = cal("a", -600, ringing = true).copy(ringingSince = now - 600 * min)
        assertEquals(1, AlarmLogic.splitMissed(listOf(a), now, true).keep.size)
        assertEquals(1, AlarmLogic.splitMissed(listOf(a), now, false).missed.size)
    }

    @Test fun ringOnlyWhenDueAndOnlyOnce() {
        assertTrue(AlarmLogic.canStartRinging(cal("a", 0), now))
        assertTrue(AlarmLogic.canStartRinging(cal("a", -60), now))
        assertFalse(AlarmLogic.canStartRinging(cal("a", 1), now))
        assertFalse(AlarmLogic.canStartRinging(cal("a", 0, ringing = true), now))
        assertFalse(AlarmLogic.canStartRinging(null, now))
    }

    @Test fun snoozeRules() {
        assertTrue(AlarmLogic.canSnooze(listOf(cal("a", 0, snoozes = 2)), 3))
        assertFalse(AlarmLogic.canSnooze(listOf(cal("a", 0, snoozes = 3)), 3))
        assertFalse(AlarmLogic.canSnooze(listOf(cal("a", 0), cal("b", 0, snoozes = 3)), 3))
        assertFalse(AlarmLogic.canSnooze(listOf(cal("a", 0)), 0))
        val s = AlarmLogic.snooze(cal("a", 0, ringing = true), now, 5, 3)
        assertEquals(now + 5 * min, s.fireAt)
        assertEquals(1, s.snoozeCount)
        assertFalse(s.ringing)
    }

    @Test fun registersTheSoonestOnesWithinAndroidsLimit() {
        val r = AlarmLogic.toRegister((400L downTo 1L).map { cal("a$it", it) } + cal("ring", 0, ringing = true))
        assertEquals(AlarmLogic.MAX_REGISTERED, r.size)
        assertEquals("a1", r.first().id)
        assertFalse(r.any { it.ringing })
    }

    @Test fun backupCheckFollowsTheNextAlarm() {
        assertEquals(now + 5 * min + AlarmLogic.GUARD_DELAY, AlarmLogic.guardTime(listOf(cal("b", 9), cal("a", 5)), now))
        assertEquals(now + AlarmLogic.GUARD_DELAY, AlarmLogic.guardTime(listOf(cal("a", -5)), now))
        assertNull(AlarmLogic.guardTime(listOf(cal("a", 0, ringing = true)), now))
    }

    @Test fun volumeIsNeverZero() {
        assertEquals(7, AlarmLogic.volumeStep(7, 100))
        assertEquals(4, AlarmLogic.volumeStep(7, 50))
        assertEquals(1, AlarmLogic.volumeStep(7, 0))
        assertEquals(16, AlarmLogic.volumeStep(16, 100))
    }
}
