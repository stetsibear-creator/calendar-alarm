package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

/** One fade for sound, vibration and flashlight, or each its own. */
class OwnFadeTest {
    @Test
    fun sharedOrEachItsOwn() {
        val own = Ring(soundFade = 5, buzzFade = 10, flashFade = 20, vibrate = "pulse", strobe = "slow")
        assertEquals(listOf(5, 10, 20, 20), listOf(own.soundIn, own.buzzIn, own.flashIn, own.slowest))
        val shared = own.share(true).copy(fade = 15)
        assertEquals(listOf(15, 15, 15), listOf(shared.soundIn, shared.buzzIn, shared.flashIn))
        assertEquals(10, shared.share(false).buzzIn)
        // One that only ever shared keeps fading as it did.
        assertEquals(15, Ring(fade = 15).share(false).buzzIn)
        // Switched on, it starts from the longest, and one of 0 is still shared.
        assertEquals(20, own.share(true).soundIn)
        assertEquals(0, own.copy(synced = true, fade = 0).flashIn)
    }
}

/** Following with a finger: how fast, and which reminders. */
class FollowPickTest {
    @Test
    fun speedAndTicks() {
        val lines = listOf("one two", "three four")
        val spec = Puzzles.typeSpec(Puzzles.FOLLOW, 10, 2, speed = 100, skip = setOf(Puzzles.mark(lines[1])))
        assertEquals(100, Puzzles.speed(spec))
        assertEquals(listOf(true, false), Puzzles.pieces(spec, lines).map { it.followed })
        // Changing how often it is solved keeps both.
        assertEquals(spec.replace(":10:2", ":10:3"), Puzzles.with(spec, repeats = 3))
        // As before when neither was touched.
        assertEquals("type:follow:10:1", Puzzles.typeSpec(Puzzles.FOLLOW, 10))
    }
}

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
class UpSoundTest {
    @org.junit.Test
    fun theSoundOfAreYouUpIsKept() {
        val r = Ring(up = 5, upRing = Ring(sound = "n_chime", loudness = 40, fade = 3))
        val one = Ring(soundFade = 5, synced = true)
        org.junit.Assert.assertEquals(one, RingJson.parse(RingJson.write(one).toString()))
        org.junit.Assert.assertEquals(r.upRing, RingJson.parse(RingJson.write(r).toString())!!.upRing)
    }
}

class NextWordsTest {
    private val m = AlarmLogic.MINUTE
    private fun plan(i: Int, at: Long, title: String, label: String = "x", on: Boolean = true) =
        Alarm("2026-12-31:wake:$i:$at", Alarm.SOURCE_PLAN, title, label, at, at, group = "2026-12-31", enabled = on)

    @org.junit.Test
    fun countedFromNowAndTrueWhenLate() {
        val a = plan(0, 100 * m, "Sleep time")
        val b = plan(1, 620 * m, "Wake-up warning 1/3")
        org.junit.Assert.assertEquals("Wake-up warning 1/3 in 8 h 40 min", AlarmLogic.nextWords(a, listOf(a, b), 100 * m))
        org.junit.Assert.assertEquals("Wake-up warning 1/3 in 8 h 20 min", AlarmLogic.nextWords(a, listOf(a, b), 120 * m))
        org.junit.Assert.assertEquals("", AlarmLogic.nextWords(a, listOf(a, b), 700 * m))
        val last = plan(2, 100 * m, "Leave", "You will be 5 min early")
        org.junit.Assert.assertEquals("You will be 3 min early", AlarmLogic.nextWords(last, listOf(last), 102 * m))
        org.junit.Assert.assertEquals("", AlarmLogic.nextWords(last, listOf(last), 110 * m))
    }

    @org.junit.Test
    fun theCubeSidesDiffer() {
        for (turn in 0 until 360 step 15) {
            val all = Shapes.cubeFacing.map { Shapes.cubeLight(it, turn.toDouble()) }
            org.junit.Assert.assertTrue("$turn $all", all.max() - all.min() > 0.35f && all.all { it in 0.4f..1.4f })
        }
    }
}
