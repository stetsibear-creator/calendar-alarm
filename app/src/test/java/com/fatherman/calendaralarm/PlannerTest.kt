package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

class PlannerTest {
    private val zone = TimeZone.getTimeZone("America/Chicago")

    private fun at(month: Int, day: Int, hour: Int, minute: Int) = Calendar.getInstance(zone).run {
        clear()
        set(2027, month - 1, day, hour, minute, 0)
        timeInMillis
    }

    private val load = Loadout("a", "Work", doneAt = 17 * 60)

    private fun plan(arrive: Long? = null) = Planner.build(load, at(1, 12, 6, 30), arrive, zone)

    @Test fun wakeAlarmsGetCloserTogether() {
        assertEquals(listOf(30, 19, 11, 4, 0), Planner.wakeOffsets(30, 5, ""))
        assertEquals(listOf(0), Planner.wakeOffsets(30, 1, ""))
        assertEquals(listOf(0), Planner.wakeOffsets(0, 5, ""))
        assertEquals(listOf(40, 10, 0), Planner.wakeOffsets(30, 5, "10, 40"))
    }

    @Test fun bedtimeIsEightAndAHalfHoursBeforeTheFirstWakeAlarm() {
        val p = plan()
        assertEquals(at(1, 11, 21, 30), p.first { it.role == Planner.BEDTIME }.at)
        assertEquals(at(1, 11, 20, 45), p.first { it.role == Planner.BED_WIND }.at)
        assertEquals(at(1, 11, 20, 30), p.first { it.role == Planner.BED_WARN }.at)
        assertEquals(at(1, 12, 6, 0), p.first { it.role == Planner.WAKE }.at)
        assertEquals(at(1, 12, 6, 30), p.first { it.role == Planner.WAKE_FINAL }.at)
    }

    @Test fun leavingCountsTravelAndBeingEarly() {
        val p = plan(at(1, 12, 8, 0))
        assertEquals(at(1, 12, 7, 40), p.first { it.role == Planner.LEAVE }.at)
        assertEquals(at(1, 12, 7, 35), p.first { it.role == Planner.LEAVE_SOON }.at)
        assertTrue(p.first { it.role == Planner.LEAVE_SOON }.quiet)
        assertEquals(at(1, 12, 7, 20), p.first { it.role == Planner.GET_READY }.at)
        assertTrue(plan().none { it.role == Planner.LEAVE })
    }

    @Test fun endOfDayAlarmsAreOnTheWakeDay() {
        val p = plan()
        assertEquals(at(1, 12, 17, 0), p.first { it.role == Planner.DONE_WORK }.at)
        assertEquals(at(1, 12, 20, 0), p.first { it.role == Planner.TOMORROW }.at)
    }

    @Test fun onlyTheLastWakeUpHasAPuzzleAndNoSnooze() {
        val alarms = Planner.toAlarms(load, plan(), at(1, 12, 6, 30), at(1, 11, 12, 0), zone)
        assertEquals(listOf(Planner.WAKE_FINAL), alarms.filter { it.puzzle.isNotEmpty() }.map { it.role })
        val last = alarms.first { it.role == Planner.WAKE_FINAL }
        assertFalse(AlarmLogic.canSnooze(listOf(last), 3))
        assertTrue(AlarmLogic.canSnooze(listOf(alarms.first { it.role == Planner.WAKE }), 3))
        assertEquals(alarms.size, alarms.map { it.id }.toSet().size)
        assertEquals(setOf("plan:2027-1-12"), alarms.map { it.group }.toSet())
    }

    @Test fun timesAlreadyPastAreLeftOut() {
        val alarms = Planner.toAlarms(load, plan(), at(1, 12, 6, 30), at(1, 11, 23, 0), zone)
        assertTrue(alarms.none { it.role == Planner.BEDTIME })
        assertTrue(alarms.any { it.role == Planner.WAKE_FINAL })
    }

    @Test fun snoozedWakeUpsGoWhenTheLastOneIsTurnedOff() {
        val alarms = Planner.toAlarms(load, plan(), at(1, 12, 6, 30), at(1, 11, 12, 0), zone)
        val last = alarms.first { it.role == Planner.WAKE_FINAL }
        val gone = AlarmLogic.leftoverWakes(alarms - last, listOf(last))
        assertEquals(alarms.filter { it.role == Planner.WAKE }.map { it.id }.toSet(), gone)
        assertTrue(AlarmLogic.leftoverWakes(alarms, listOf(alarms.first())).isEmpty())
    }

    @Test fun repeatsKeepTheClockTimeAcrossDaylightSaving() {
        val a = Alarm("rem:x@1", Alarm.SOURCE_REMINDER, "Trash", "", at(3, 13, 7, 0), at(3, 13, 7, 0), repeatDays = 1)
        val next = AlarmLogic.nextRepeat(a, at(3, 13, 7, 0), zone)!!
        assertEquals(at(3, 14, 7, 0), next.fireAt)
        assertNotEquals(a.id, next.id)
        assertTrue(next.id.startsWith("rem:x@"))
        assertEquals(at(3, 27, 7, 0), AlarmLogic.nextRepeat(a.copy(repeatDays = 7), at(3, 21, 0, 0), zone)!!.fireAt)
        assertNull(AlarmLogic.nextRepeat(a.copy(repeatDays = 0), 0L, zone))
    }

    @Test fun aTimeThatDoesNotExistOneNightDoesNotMoveTheSeries() {
        var a = Alarm("rem:x@1", Alarm.SOURCE_REMINDER, "Pill", "", at(3, 12, 2, 30), at(3, 12, 2, 30), repeatDays = 1)
        a = AlarmLogic.nextRepeat(a, a.fireAt, zone)!!
        assertEquals(at(3, 13, 2, 30), a.fireAt)
        a = AlarmLogic.nextRepeat(a, a.fireAt, zone)!! // 2:30 AM is skipped on March 14, 2027
        a = AlarmLogic.nextRepeat(a, a.fireAt, zone)!!
        assertEquals(at(3, 15, 2, 30), a.fireAt)
    }

    @Test fun clockTimesStayPutInANewTimeZone() {
        val denver = TimeZone.getTimeZone("America/Denver")
        val t = at(1, 12, 6, 30)
        val plan = Alarm("p", Alarm.SOURCE_PLAN, "Wake", "", t, t)
        val hour = AlarmLogic.HOUR
        assertEquals(t + hour, AlarmLogic.rezone(listOf(plan), zone, denver)[0].fireAt)
        assertEquals(t, AlarmLogic.rezone(AlarmLogic.rezone(listOf(plan), zone, denver), denver, zone)[0].fireAt)
        val fixed = listOf(
            plan.copy(source = Alarm.SOURCE_CALENDAR), plan.copy(snoozeCount = 1), plan.copy(ringing = true)
        )
        assertEquals(fixed, AlarmLogic.rezone(fixed, zone, denver))
        assertEquals(listOf(plan), AlarmLogic.rezone(listOf(plan), zone, TimeZone.getTimeZone("US/Central")))
    }

    @Test fun slidingPuzzleCanAlwaysBeSolved() {
        for (seed in 0 until 200) {
            val b = Puzzles.shuffled(Random(seed))
            assertNotEquals(Puzzles.SOLVED, b)
            val tiles = b.filter { it != 0 }
            val inversions = tiles.indices.sumOf { i -> (i + 1 until tiles.size).count { tiles[it] < tiles[i] } }
            assertEquals(0, inversions % 2)
        }
        assertEquals(Puzzles.SOLVED, Puzzles.slide(Puzzles.SOLVED, 0))
    }

    @Test fun typingIgnoresCapitalsAndPunctuation() {
        assertTrue(Puzzles.matches("  i'm up,  NOW ", "I\u2019m up now."))
        assertFalse(Puzzles.matches("im up", "I'm up now."))
    }
}
