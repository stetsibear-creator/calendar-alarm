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

    private val load = Loadout("a", "Work", readyAt = 6 * 60 + 55)

    private fun plan(somewhere: Boolean = false) = Planner.build(load, at(1, 12, 6, 55), somewhere)

    private fun List<Planned>.time(role: String) = first { it.role == role }.at

    @Test fun gapsAreMeasuredBackFromWakeUpNow() {
        assertEquals(listOf(30, 19, 11, 4, 0), Planner.offsets(listOf(11, 8, 7, 4)))
        assertEquals(listOf(0), Planner.offsets(emptyList()))
    }

    @Test fun readyTimeCountsBeingEarlyAndGettingReady() {
        val p = plan()
        assertEquals(at(1, 12, 6, 50), p.time(Planner.LEAVE))
        assertEquals(at(1, 12, 6, 30), p.time(Planner.WAKE_FINAL))
        assertEquals(at(1, 12, 6, 0), p.time(Planner.WAKE))
        assertEquals(at(1, 12, 6, 45), p.time(Planner.LEAVE_SOON))
        assertEquals(at(1, 11, 21, 30), p.time(Planner.BEDTIME))
        assertEquals(at(1, 11, 20, 45), p.time(Planner.BED_WIND))
        assertEquals(at(1, 11, 20, 30), p.time(Planner.BED_WARN))
    }

    @Test fun havingToBeSomewhereAddsGettingReadyTime() {
        assertEquals(at(1, 12, 6, 15), plan(true).time(Planner.WAKE_FINAL))
        assertEquals(at(1, 12, 6, 50), plan(true).time(Planner.LEAVE))
    }

    @Test fun theNextMorningIsChosenByItself() {
        assertEquals(at(1, 12, 6, 55), Planner.nextReady(at(1, 11, 20, 0), load, load.readyAt, false, zone))
        // 6:30 is when he would have to get up, so from 6:31 on it means the day after.
        assertEquals(at(1, 13, 6, 55), Planner.nextReady(at(1, 12, 6, 31), load, load.readyAt, false, zone))
    }

    @Test fun onlyWakeUpNowHasAPuzzleAndNoSnooze() {
        val mine = load.copy(reads = mapOf(Planner.BEDTIME to listOf("r1")))
        val alarms = Planner.toAlarms(mine, Planner.build(mine, at(1, 12, 6, 55), false), at(1, 11, 12, 0), zone)
        assertEquals(listOf(Planner.WAKE_FINAL), alarms.filter { it.puzzle.isNotEmpty() }.map { it.role })
        assertEquals(listOf(Planner.BEDTIME), alarms.filter { it.read.isNotEmpty() }.map { it.role })
        val last = alarms.first { it.role == Planner.WAKE_FINAL }
        assertFalse(AlarmLogic.canSnooze(listOf(last), Ring(snoozes = 3)))
        assertTrue(AlarmLogic.canSnooze(listOf(alarms.first { it.role == Planner.WAKE }), Ring(snoozes = 3)))
        assertEquals(alarms.size, alarms.map { it.id }.toSet().size)
        assertEquals(setOf("plan:2027-1-12"), alarms.map { it.group }.toSet())
        assertTrue(alarms.first { it.role == Planner.LEAVE_SOON }.quiet)
    }

    @Test fun theComingMorningIsTomorrowAfterNoon() {
        assertEquals("plan:2027-1-12", Planner.comingMorning(at(1, 11, 20, 0), zone))
        assertEquals("plan:2027-1-12", Planner.comingMorning(at(1, 12, 1, 0), zone))
    }

    @Test fun chosenDaysSkipTheOthers() {
        // Jan 15 2027 is a Friday; weekdays only.
        val friday = at(1, 15, 7, 0)
        val alarm = Alarm("r@1", Alarm.SOURCE_REMINDER, "Work", "", friday, friday, repeatDays = 1, repeatAt = 420, days = 0b0111110)
        assertEquals(at(1, 18, 7, 0), AlarmLogic.nextRepeat(alarm, friday, zone)!!.fireAt)
        assertEquals(at(1, 18, 7, 0), AlarmLogic.firstOnDay(at(1, 16, 9, 0), 420, 0b0111110, zone))
    }

    @Test fun oldReminderIdsBecomeTheirWordsAndNewLinesAreKept() {
        val saved = listOf(Reminder("0a1b2c3d", "Take out the trash"))
        assertEquals(
            listOf("Take out the trash", "Call mom, then eat"),
            Reminders.resolve(saved, listOf("0a1b2c3d", "ffffffff", "Call mom, then eat"))
        )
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
        assertTrue(Puzzles.progress("  i'm up,  NOW ", "I\u2019m up now.", 0).done)
        assertFalse(Puzzles.progress("im up", "I'm up now.", 0).done)
    }

    @Test fun oneMissedLetterDoesNotSpoilTheRestOfTheLine() {
        val p = Puzzles.progress("tke out the", "Take out the trash", 10)
        assertEquals("take out the".length, p.reached)
        assertEquals(setOf(1), p.wrong)
        assertTrue(Puzzles.progress("tke out the trash", "Take out the trash", 10).done)
        assertFalse(Puzzles.progress("tke out the trash", "Take out the trash", 0).done)
    }

    @Test fun allowedMistakesDoNotEndTheLineEarly() {
        val line = "Feet on the floor, lights on, no going back."
        assertFalse(Puzzles.progress("Feet on the floor lights on no going ba", line, 20).done)
        assertTrue(Puzzles.progress("Feet on the floor lights on no going back", line, 20).done)
    }

    @Test fun eachTypingChoiceAsksForItsOwnWords() {
        val lines = listOf("Breathe slowly.", "Take out the trash")
        assertEquals(lines, Puzzles.targets(Puzzles.ALL, lines, Random(1)))
        assertEquals(listOf("Breathe", "trash"), Puzzles.targets(Puzzles.ENDS, lines, Random(1)))
        assertEquals(1, Puzzles.targets(Puzzles.ONE, lines, Random(1)).size)
        assertEquals(3, Puzzles.targets(Puzzles.WORDS, lines, Random(1)).size)
    }

    @Test fun lightFadeEndsAtTheTargetAndStaysWithinLimits() {
        val steps = Fade.steps(1, 80, 600)
        assertEquals(60, steps.size)
        assertEquals(80, steps.last().brightness)
        assertEquals(600_000L, steps.last().atMs)
        assertTrue(steps.zipWithNext().all { (a, b) -> b.atMs - a.atMs >= 8_000L && b.brightness >= a.brightness })
        assertEquals(1, Fade.steps(1, 80, 0).size)
    }

    @Test fun easyMathStaysSmall() {
        for (seed in 0..50) {
            assertTrue(Puzzles.math("math", Random(seed)).answer in 4..18)
            assertTrue(Puzzles.math("math:easy:sub", Random(seed)).answer > 0)
            assertTrue(Puzzles.math("math:medium:mix", Random(seed)).answer > 0)
        }
        assertEquals(Puzzles.MATH, Puzzles.type("math:hard:mix"))
        assertEquals("Math", Puzzles.name("math:hard:mix"))
    }

    @Test fun removingAWarningKeepsTheOthersSettings() {
        val l = Loadout(
            "x", "x", warnGaps = listOf(1, 2, 3),
            rings = mapOf(Planner.warning(0) to Ring(loudness = 10), Planner.warning(1) to Ring(loudness = 20),
                Planner.warning(2) to Ring(loudness = 30), Planner.LEAVE to Ring(loudness = 40))
        ).withoutWarning(1)
        assertEquals(listOf(1, 3), l.warnGaps)
        assertEquals(10, l.ringAt(Planner.warning(0))?.loudness)
        assertEquals(30, l.ringAt(Planner.warning(1))?.loudness)
        assertNull(l.ringAt(Planner.warning(2)))
        assertEquals(40, l.ringAt(Planner.LEAVE)?.loudness)
    }

    @Test fun aWarningWithoutItsOwnChoiceUsesTheSharedOne() {
        val l = Loadout("x", "x", puzzles = mapOf(Planner.WAKE to "math", Planner.warning(1) to ""))
        assertEquals("math", l.puzzleAt(Planner.warning(0)))
        assertEquals("", l.puzzleAt(Planner.warning(1)))
    }

    @Test fun puzzleLevelsAndRepeats() {
        // Choices saved before levels and repeats existed keep working as they did.
        assertEquals("easy", Puzzles.level("math"))
        assertEquals(3, Puzzles.repeats("math:hard:mix"))
        assertEquals("medium", Puzzles.level("memory"))
        assertEquals(3, Puzzles.repeats("memory"))
        assertEquals(1, Puzzles.repeats("tiles"))
        assertEquals(1, Puzzles.repeats("type:ends:20"))
        val m = Puzzles.with("math:hard:mix", repeats = 7)
        assertEquals(7, Puzzles.repeats(m))
        assertEquals("hard", Puzzles.level(m))
        assertEquals("mix", Puzzles.kind(m))
        val t = Puzzles.with("type:ends:20", repeats = 2)
        assertEquals(20, Puzzles.mistakes(t))
        assertEquals(Puzzles.ENDS, Puzzles.mode(t))
        assertEquals(2, Puzzles.repeats(t))
        val h = Puzzles.with("memory", level = "hard")
        val b = Puzzles.memory(h)
        assertEquals(5, b.side)
        assertEquals(b.squares, Puzzles.pattern(size = b.squares, cells = b.side * b.side).size)
        assertEquals(3, Puzzles.repeats(h))
    }

    @Test fun warningsAreNumberedAndNamesCanChange() {
        val l = load.copy(warnGaps = listOf(5, 6, 7))
        assertEquals("Wake-up warning 1/3", l.nameOf(Planner.warning(0)))
        assertEquals("Wake-up warning 2/2", l.withoutWarning(0).nameOf(Planner.warning(1)))
        val named = l.copy(names = mapOf(Planner.warning(1) to "Nudge", Planner.LEAVE to "Go"))
        assertEquals("Nudge", named.withoutWarning(0).nameOf(Planner.warning(0)))
        assertEquals("Go", named.nameOf(Planner.LEAVE))
    }

    @Test fun deletingAStepLeavesTheOthersWhereTheyWere() {
        val l = load.without(Planner.BED_WIND).without(Planner.WAKE_FINAL)
        val p = Planner.build(l, at(1, 12, 6, 55), false)
        assertTrue(p.none { it.role == Planner.BED_WIND })
        assertEquals(at(1, 11, 20, 30), p.time(Planner.BED_WARN))
        assertEquals(at(1, 12, 6, 30), p.time(Planner.WAKE_FINAL))
        assertEquals(plan().size - 1, p.size)
    }

    @Test fun hisOwnAlarmsAreMeasuredFromTheirNeighbour() {
        val a = Added("1", "Brush teeth", Planner.BED_WIND, -10)
        val b = Added("2", "Eat", Planner.WAKE_FINAL, 5)
        val l = load.copy(added = listOf(a, b), rings = mapOf(b.key to Ring(loudness = 40)))
        val alarms = Planner.toAlarms(l, Planner.build(l, at(1, 12, 6, 55), false), at(1, 11, 12, 0), zone)
        assertEquals(at(1, 11, 20, 35), alarms.first { it.title == "Brush teeth" }.fireAt)
        val eat = alarms.first { it.title == "Eat" }
        assertEquals(at(1, 12, 6, 35), eat.fireAt)
        assertEquals(40, eat.ring?.loudness)
        assertEquals(alarms.size, alarms.map { it.id }.toSet().size)
        assertTrue(l.without(a.key).added == listOf(b))
    }
}

class FadeTest {
    @org.junit.Test
    fun goesUpOrDownInEvenSteps() {
        val up = Fade.steps(1, 100, 80)
        org.junit.Assert.assertEquals(10, up.size)
        org.junit.Assert.assertEquals(100, up.last().brightness)
        val down = Fade.steps(100, 20, 80)
        org.junit.Assert.assertEquals(92, down.first().brightness)
        org.junit.Assert.assertEquals(20, down.last().brightness)
        org.junit.Assert.assertEquals(80_000L, down.last().atMs)
        org.junit.Assert.assertTrue(Fade.steps(50, 50, 80).isEmpty())
        org.junit.Assert.assertEquals(4, Fade.steps(50, 50, 60, true).size)
    }

    @Test fun twelveCanBeWrittenAsZero() {
        fun all() = listOf(30, 750, 780, 1439).map { clockText(it) }
        assertEquals(listOf("12:30 AM", "12:30 PM", "1:00 PM", "11:59 PM"), all())
        Hours.zero = true
        try {
            assertEquals(listOf("00:30 AM", "00:30 PM", "1:00 PM", "11:59 PM"), all())
            val c = java.util.Calendar.getInstance()
            c.set(2027, 0, 12, 0, 5, 0)
            assertEquals("Tue 00:05 AM", ClockFormat("EEE h:mm a").format(c.time))
            c.set(2027, 0, 12, 10, 5, 0)
            assertEquals("Tue 10:05 AM", ClockFormat("EEE h:mm a").format(c.time))
            assertEquals("00:07:01 AM", Hours.shown("12:07:01 AM"))
        } finally {
            Hours.zero = false
        }
    }

    @Test fun theCountdownGoesFromStepToStep() {
        fun a(role: String, at: Long, ringing: Boolean = false, snoozed: Int = 0) =
            Alarm("p:$role$at", Alarm.SOURCE_PLAN, role, "", at, at, group = "plan:1", role = role, ringing = ringing, snoozeCount = snoozed)
        val all = listOf(a(Planner.BED_WARN, 5_000), a(Planner.BED_WIND, 10_000), a(Planner.BEDTIME, 20_000), a("wake", 30_000), a(Planner.WAKE_FINAL, 40_000))
        val picks = Loadout("x", "X").countTo
        fun next(list: List<Alarm>, now: Long, p: Set<String> = picks) = Countdown.next(list, now) { p }?.role
        assertEquals(Planner.BED_WIND, next(all, 0))
        assertEquals(Planner.BEDTIME, next(all, 10_000))
        assertEquals(Planner.WAKE_FINAL, next(all, 20_000))
        assertEquals(null, next(all, 40_000))
        // Ringing or snoozed, it makes way for the next one.
        assertEquals(Planner.BEDTIME, next(all.map { if (it.role == Planner.BED_WIND) it.copy(ringing = true) else it }, 0))
        assertEquals(Planner.BEDTIME, next(all.map { if (it.role == Planner.BED_WIND) it.copy(snoozeCount = 1) else it }, 0))
        assertEquals(Planner.WAKE_FINAL, next(all, 0, setOf(Planner.WAKE_FINAL)))
        assertEquals(null, next(all, 0, emptySet()))
    }
}
