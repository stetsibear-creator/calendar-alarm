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

    private fun mine(id: String, snoozes: Int = 0, ring: Ring? = null) =
        cal(id, 0, snoozes = snoozes, ringing = true).copy(source = Alarm.SOURCE_REMINDER, ring = ring)

    @Test fun snoozeRules() {
        val usual = Ring(snoozes = 3)
        assertTrue(AlarmLogic.canSnooze(listOf(mine("a", 2)), usual))
        assertFalse(AlarmLogic.canSnooze(listOf(mine("a", 3)), usual))
        assertFalse(AlarmLogic.canSnooze(listOf(mine("a"), mine("b", 3)), usual))
        assertFalse(AlarmLogic.canSnooze(listOf(mine("a")), Ring(snoozes = 0)))
        val s = AlarmLogic.snooze(mine("a"), now, 5, usual)
        assertEquals(now + 5 * min, s.fireAt)
        assertEquals(1, s.snoozeCount)
        assertFalse(s.ringing)
    }

    @Test fun anAlarmsOwnSettingsBeatTheUsualOnes() {
        val usual = Ring(snoozes = 0, snoozeMinutes = 5)
        val own = mine("a", ring = Ring(snoozes = 2, snoozeMinutes = 9))
        assertTrue(AlarmLogic.canSnooze(listOf(own), usual))
        assertEquals(9, AlarmLogic.snoozeMinutes(listOf(own), usual))
        assertEquals(0, Ring.of(mine("b").copy(snoozeMax = 0), Ring(snoozes = 3)).snoozes)
        assertEquals(1, Ring.of(mine("b", ring = Ring(snoozes = 1)).copy(snoozeMax = 0), usual).snoozes)
    }

    @Test fun aSnoozedCalendarAlarmSurvivesARefresh() {
        val a = cal("a", 0, ringing = true)
        val usual = Ring(snoozes = 3)
        // As they always were: any time he picks, as often as he likes, none set beforehand.
        val r = Ring.of(a, usual)
        assertEquals(listOf(true, Ring.NO_LIMIT, 0), listOf(r.choose, r.snoozes, r.snoozeMinutes))
        assertEquals(0, AlarmLogic.snoozeMinutes(listOf(a), usual))
        val later = AlarmLogic.snooze(a, now, 1440, usual)
        assertEquals(now + 1440 * min, later.fireAt)
        assertEquals(listOf(later), merge(listOf(later), listOf(cal("a", 0))))
        assertEquals(listOf(later), merge(listOf(later), emptyList()))
    }

    @Test fun pickedSnoozesHaveALimitOnlyIfSet() {
        val usual = Ring()
        val free = Ring().choosing()
        assertEquals(1, AlarmLogic.snoozable(listOf(mine("a", 50, free)), usual).size)
        assertEquals(0, AlarmLogic.snoozable(listOf(mine("a", 3, Ring(snoozes = 3, choose = true))), usual).size)
        // Beside one that can't be snoozed, only the one whose time he picks is put off.
        val hard = mine("b", 0, Ring(snoozes = 0))
        assertEquals(listOf("a"), AlarmLogic.snoozable(listOf(mine("a", 0, free), hard), usual).map { it.id })
        assertEquals(0, AlarmLogic.snoozable(listOf(mine("a", 0, Ring(snoozes = 3)), hard), usual).size)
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

    private val utc = java.util.TimeZone.getTimeZone("UTC")

    private fun own(id: String, inMin: Long, repeat: Int = 0) = Alarm(
        "$id@1", Alarm.SOURCE_REMINDER, id, "Reminder", now + inMin * min, now + inMin * min,
        repeatDays = repeat, repeatAt = if (repeat > 0) 600 else -1
    )

    @Test fun switchedOffAlarmIsNeverHandedToAndroidOrRung() {
        val off = AlarmLogic.switchAlarm(listOf(own("a", 5)), "a@1", false, now, utc)
        assertTrue(AlarmLogic.toRegister(off).isEmpty())
        assertEquals(null, AlarmLogic.guardTime(off, now))
        assertTrue(!AlarmLogic.canStartRinging(off[0], now + 6 * min))
    }

    @Test fun switchedOffAlarmIsNeverDroppedAsMissed() {
        val old = own("a", -600).copy(enabled = false)
        val s = AlarmLogic.splitMissed(listOf(old), now, false)
        assertEquals(1, s.keep.size)
        assertTrue(s.missed.isEmpty())
    }

    @Test fun switchingAPastOneTimeAlarmBackOnGivesItAComingTime() {
        val old = AlarmLogic.spent(own("a", -60))
        val on = AlarmLogic.switchAlarm(listOf(old), old.id, true, now, utc).single()
        assertTrue(on.enabled && on.fireAt > now && on.fireAt <= now + 24 * 60 * min)
        assertEquals(AlarmLogic.clockMinutes(old, utc), AlarmLogic.clockMinutes(on, utc))
    }

    @Test fun switchingARepeatingAlarmOffDropsItsSnoozedCopy() {
        val snoozed = own("a", 4).copy(snoozeCount = 1)
        val series = own("a", 1000, repeat = 1).copy(id = "a@2", pinned = true)
        val off = AlarmLogic.switchAlarm(listOf(snoozed, series), snoozed.id, false, now, utc)
        assertEquals(listOf("a@2"), off.map { it.id })
        assertTrue(!off[0].enabled && off[0].pinned)
    }

    @Test fun onlyHisOneTimeAlarmsStayInTheListAfterRinging() {
        assertTrue(AlarmLogic.staysWhenDone(own("a", 0)))
        assertTrue(!AlarmLogic.staysWhenDone(own("a", 0, repeat = 1)))
        assertTrue(AlarmLogic.staysWhenDone(own("a", 0).copy(source = Alarm.SOURCE_PLAN)))
        assertTrue(!AlarmLogic.staysWhenDone(own("a", 0).copy(role = Planner.TOMORROW)))
    }

    private val hour = AlarmLogic.HOUR
    // January 1, 2027, 23:20 UTC
    private val late = 1_798_845_600_000L

    @Test fun lateEveningAlarmRingsTonightNotTomorrow() =
        assertEquals(late + 10 * min, AlarmLogic.ringsAt(late, 23 * 60 + 30, null, utc))

    @Test fun passedTimeRingsTheNextDay() {
        assertEquals(late + 24 * hour - 20 * min, AlarmLogic.ringsAt(late, 23 * 60, null, utc))
        // Picking today for a time that is over means the same.
        assertEquals(late + 24 * hour - 20 * min, AlarmLogic.ringsAt(late, 23 * 60, late, utc))
    }

    @Test fun chosenDayIsKept() {
        val at = AlarmLogic.ringsAt(late, 23 * 60 + 30, late + 48 * hour, utc)
        assertEquals(late + 48 * hour + 10 * min, at)
        assertEquals(48L, AlarmLogic.hoursUntil(late, at))
        assertTrue(AlarmLogic.ringsAt(late, 23 * 60 + 30, late - 24 * hour, utc) < late)
    }

    @Test fun hoursLeftHaveSixths() {
        val want = mapOf(61L to "1", 64L to "1", 65L to "1 1/6", 90L to "1 3/6", 440L to "7 2/6", 444L to "7 2/6", 445L to "7 3/6", 475L to "8", 1440L to "24")
        for ((minutes, words) in want) assertEquals(words, AlarmLogic.sixths(minutes))
    }

    @Test fun repeatDaysAreShort() {
        val a = Alarm("r", Alarm.SOURCE_REMINDER, "r", "", late, late, repeatDays = 1, repeatAt = 5)
        assertEquals("Weekdays", AlarmLogic.shortRepeat(a.copy(days = 0b0111110), utc))
        assertEquals("Mon, Wed", AlarmLogic.shortRepeat(a.copy(days = 0b0001010), utc))
        assertEquals("Tue", AlarmLogic.shortRepeat(a.copy(days = 0b0000100), utc))
        assertEquals("Weekends", AlarmLogic.shortRepeat(a.copy(days = 0b1000001), utc))
        assertEquals("Mon, Wed, Fri", AlarmLogic.shortRepeat(a.copy(days = 0b0101010), utc))
        assertEquals("Custom", AlarmLogic.brief("Mon, Wed, Fri", "Mon, Wed, Fri"))
        assertEquals("Every day", AlarmLogic.shortRepeat(a, utc))
        assertEquals("Every Fri", AlarmLogic.shortRepeat(a.copy(repeatDays = 7), utc))
    }
}
