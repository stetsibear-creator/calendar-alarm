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

    @Test fun aPastedListBecomesSingleReminders() {
        val three = listOf("Side of head", "Facial hair, all of it", "Eyebrows")
        for (t in listOf(
            "Side of head\nFacial hair, all of it\nEyebrows", "-Side of head\r\n-Facial hair, all of it\r\n\r\n-Eyebrows",
            "\u2022 Side of head\n\u2022 Facial hair, all of it\n\u2022 Eyebrows\n", "\u2022 Side of head \u2022 Facial hair, all of it \u2022 Eyebrows",
            "- Side of head - Facial hair, all of it - Eyebrows", "-Side of head -Facial hair, all of it -Eyebrows",
            "1. Side of head\n2. Facial hair, all of it\n3) Eyebrows", "1. Side of head 2. Facial hair, all of it 3. Eyebrows",
            "[ ] Side of head\n[x] Facial hair, all of it\n* Eyebrows\nEyebrows"
        )) assertEquals(t, three, Reminders.fromText(t))
        // A dash inside a sentence parts nothing.
        assertEquals(listOf("Call mom - she is back", "Eat 2 eggs"), Reminders.fromText("Call mom - she is back\n- Eat 2 eggs"))
        assertEquals(listOf("Call mom - she is back"), Reminders.fromText("Call mom - she is back"))
        assertEquals(emptyList<String>(), Reminders.fromText(" \n - \n"))
    }

    @Test fun aSkippedWordCountsWhenTypedAtTheEnd() {
        fun p(typed: String, line: String = "This is a test") = Puzzles.progress(typed, line, 0)
        // Skipped: only that word is red, one mistake for each of its letters.
        val skipped = p("This a test ")
        assertEquals(2, skipped.mistakes)
        assertEquals(setOf(5, 6), skipped.wrong)
        assertFalse(skipped.done)
        // Typed at the end, with or without a space, it is no mistake.
        for (t in listOf("This a test is", "This a testis", "This a test  is  ", "This test is a", "This test a is")) {
            assertEquals(t, 0, p(t).mistakes)
            assertTrue(t, p(t).done)
            assertEquals(t, emptySet<Int>(), p(t).wrong)
        }
        // Spelled wrong it does not count.
        assertFalse(p("This a test iz").done)
        assertFalse(p("Take the trash uot", "Take out the trash").done)
        assertTrue(p("Take the trash out", "Take out the trash").done)
    }

    @Test fun aWordTooManyIsOneMistake() {
        val line = "Take out the trash"
        assertEquals(1, Puzzles.progress("Take out wonderful the trash", line, 10).mistakes)
        assertTrue(Puzzles.progress("Take out wonderful the trash", line, 10).done)
        assertEquals(1, Puzzles.progress("Take out the trash wonderful", line, 10).mistakes)
        assertEquals(2, Puzzles.progress("Take many out wonderful the trash", line, 10).mistakes)
        // A missing or extra space is one too.
        assertEquals(1, Puzzles.progress("Takeout the trash", line, 10).mistakes)
        assertEquals(1, Puzzles.progress("Take out the tra sh", line, 10).mistakes)
        // On the way there, a word that is only begun is no mistake.
        for (n in 1..line.length) assertEquals(line.take(n), 0, Puzzles.progress(line.take(n), line, 0).mistakes)
        for (n in 1 until line.length) assertFalse(line.take(n), Puzzles.progress(line.take(n), line, 0).done)
        assertTrue(Puzzles.progress(line, line, 0).done)
    }

    @Test fun eachTypingChoiceAsksForItsOwnWords() {
        val lines = listOf("Breathe slowly.", "Take out the trash")
        fun ask(spec: String) = Puzzles.pieces(spec, lines, Random(1))
        assertEquals(lines.map { Puzzles.Piece(it, typed = true) }, ask("type:all:10"))
        assertEquals(lines.map { Puzzles.Piece(it, followed = true) }, ask("type:follow:10"))
        assertEquals(lines, ask("type:one:10").map { it.text })
        assertEquals(1, ask("type:one:10").count { it.asks })
        // As many random ones as he likes, and at most all; other changes keep the number.
        val some = Puzzles.typeSpec(Puzzles.ONE, 10, 1, many = 3)
        assertEquals(3, Puzzles.many(Puzzles.with(some, repeats = 2)))
        assertEquals(2, ask(some).count { it.typed })
        assertEquals(3, Puzzles.pieces(some, (1..9).map { "Number $it" }, Random(1)).count { it.typed })
        val both = Puzzles.typeSpec(Puzzles.ONE, 10, 1, setOf("ab"), 4)
        assertEquals(setOf("ab") to 4, Puzzles.picks(both) to Puzzles.many(both))
        // Only the ticked one is typed, wherever it stands; other changes keep the tick.
        val spec = Puzzles.typeSpec(Puzzles.PICK, 10, 1, setOf(Puzzles.mark(lines[1])))
        assertEquals(listOf(false, true), ask(Puzzles.with(spec, repeats = 3)).map { it.typed })
        assertEquals(listOf(true, false), Puzzles.pieces(spec, lines.reversed()).map { it.typed })
        assertEquals(listOf(spec, "math"), Puzzles.split(Puzzles.join(listOf(spec, "math"))))
        assertEquals(1, ask(spec).count { it.asks })
        // None ticked: there is still something to do.
        assertTrue(ask("type:pick:10").all { it.followed })
        // Two choices that are gone.
        assertEquals(Puzzles.FOLLOW, Puzzles.mode("type:ends:0"))
        assertEquals(Puzzles.FOLLOW, Puzzles.mode("type:words:0"))
    }

    @Test fun followingTakesAsLongAsReading() {
        val f = Puzzles.Follow("Take out the trash tonight, all of it, before you go to bed")
        // A finger that jumps to the end moves nothing.
        assertFalse((0L..60_000L step 30L).any { f.on(f.words.size - 1, 1_000L + it) })
        assertEquals(0, f.reached)
        // One that stays with the light gets there at about 240 words a minute.
        var now = 100_000L
        val from = now
        while (!f.done) {
            f.on(minOf(f.reached + 1, f.words.size - 1), now)
            now += 30L
            assertTrue(now - from < 20_000L)
        }
        assertTrue("" + (now - from), now - from in 2_300L..4_500L)
        // A finger that rests on one word gets no further than it.
        val g = Puzzles.Follow("One two three")
        for (t in 0L..5_000L step 30L) g.on(0, 1_000L + t)
        assertEquals(1, g.reached)
        assertEquals(1, g.wordAt(4))
    }

    @Test fun lightFadeEndsAtTheTargetAndStaysWithinLimits() {
        val steps = Fade.steps(1, 80, 600)
        assertTrue(steps.size in 40..60)
        assertEquals(80, steps.last().brightness)
        assertEquals(600_000L, steps.last().atMs)
        assertTrue(steps.zipWithNext().all { (a, b) -> b.atMs - a.atMs >= 8_000L && b.brightness >= a.brightness })
        assertEquals(1, Fade.steps(1, 80, 0).size)
        // Two thirds through, the bulb is only near half, so the end does not come early to the eye.
        val six = Fade.steps(1, 100, 360)
        assertTrue(six.last { it.atMs <= 240_000 }.brightness in 35..55)
        assertEquals(360_000L, six.last().atMs)
        assertTrue(six.count { it.atMs < 60_000 } <= 6)
        assertEquals(1, Fade.steps(100, 1, 360).last().brightness)
        assertTrue(Fade.steps(50, 50, 360).isEmpty())
        // A change of a minute never needs more than 10 commands, whatever it took to get the bulb ready.
        for (color in listOf(false, true)) for (used in 0..4) for (s in listOf(10, 30, 60)) {
            val n = Fade.steps(1, 100, s, color, Fade.gap(s, color, used)).size * (if (color) 2 else 1)
            assertTrue("$s $color $used", n + used <= 10)
        }
        // Over Bluetooth a step is never more than 2 percent, asked for every 150 ms over a minute.
        val fine = (0..400).map { Fade.level(1, 100, it / 400f) }
        assertTrue(fine.zipWithNext().all { (a, b) -> b - a in 0..2 })
        assertEquals(100, fine.last())
        assertEquals(listOf(80, 1), listOf(Fade.level(80, 1, 0f), Fade.level(80, 1, 1f)))
    }

    @Test fun lowLightHasFineSteps() {
        fun light(l: Float) = Fade.split(l).let { (b, share) -> b * Fade.strongest(Fade.darker(0xFF8040, share)) / 255f }
        for ((from, to) in listOf(Fade.DARKEST to 100f, 100f to 1f, 100f to Fade.DARKEST)) {
            val all = (0..300).map { light(Fade.fine(from, to, it / 300f)) }
            val steps = all.zipWithNext().filter { (a, b) -> minOf(a, b) >= 1f }
            // In half a minute no step is more than an eighth of the light there is.
            assertTrue(steps.all { (a, b) -> maxOf(a, b) / minOf(a, b) < 1.125f })
            // Even to the eye: half way it is near a fifth of full light, not near one end.
            assertTrue("$from $to " + all[150], all[150] in 18f..36f)
        }
        assertEquals(100 to 1f, Fade.split(100f))
    }

    /** Against commands of a real phone and light, published by egold555/Govee-Reverse-Engineering. */
    @Test fun bulbCommandsAreAsGoveeWritesThem() {
        fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val key = BulbWire.sessionKey(hex("9e6122db157166686c5d658a2de1cdfbc9202c8e"))!!
        org.junit.Assert.assertArrayEquals(hex("3ced005c862462cb58c0fa5753826089c5128c78"), BulbWire.seal(key, BulbWire.power(false)))
        org.junit.Assert.assertArrayEquals(hex("9eea057b3a50524ada34503afca43690c5128c8e"), BulbWire.seal(key, BulbWire.color(0xFF0000)))
        val f = BulbWire.white(2700)
        org.junit.Assert.assertArrayEquals(f, BulbWire.open(key, BulbWire.seal(key, f)))
        assertTrue(BulbWire.valid(f))
        assertEquals(2700, (f[6].toInt() and 255 shl 8) or (f[7].toInt() and 255))
        assertEquals("C5:32:32:36:72:4E", BulbWire.address("1f:80:c5:32:32:36:72:4e"))
        assertEquals(null, BulbWire.address("123456"))
    }

    @Test fun lightsChangeWhenChosen() {
        val a = Alarm("x", Alarm.SOURCE_REMINDER, "", "", 1_000_000L, 1_000_000L)
        val r = Ring(scene = "s")
        assertEquals(null, LightTimes.change(a, r, 360))
        assertEquals(null, LightTimes.change(a, r.copy(lightWhen = Ring.LIGHTS_DISMISS), 360))
        val end = LightTimes.change(a, r.copy(lightWhen = Ring.LIGHTS_END), 360)!!
        assertEquals(640_000L to 1_000_000L, end.start to end.end)
        val later = LightTimes.change(a, r.copy(lightWhen = Ring.LIGHTS_LATER, lightEnd = 10), 360)!!
        assertEquals(1_240_000L to 1_600_000L, later.start to later.end)
        assertEquals(null, LightTimes.change(a, Ring(lightWhen = Ring.LIGHTS_END), 360))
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
        assertEquals(Puzzles.FOLLOW, Puzzles.mode(t))
        assertEquals(2, Puzzles.repeats(t))
        val h = Puzzles.with("memory", level = "hard")
        val b = Puzzles.memory(h)
        assertEquals(5, b.side)
        assertEquals(b.squares, Puzzles.pattern(size = b.squares, cells = b.side * b.side).size)
        assertEquals(3, Puzzles.repeats(h))
    }



}

class FadeTest {
    @org.junit.Test
    fun goesUpOrDownInEvenSteps() {
        val up = Fade.steps(1, 100, 80)
        org.junit.Assert.assertTrue(up.size in 9..10)
        org.junit.Assert.assertEquals(100, up.last().brightness)
        val down = Fade.steps(100, 20, 80)
        org.junit.Assert.assertTrue(down.zipWithNext().all { (a, b) -> b.brightness < a.brightness })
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
        val picks = setOf(Planner.BED_WIND, Planner.BEDTIME, Planner.WAKE_FINAL)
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
        // Since build 69 it is noted in the alarms themselves.
        val noted = all.map { it.copy(count = it.role == "wake") }
        assertEquals("wake", next(noted, 0))
        assertEquals(null, next(noted, 30_000))
    }
}
