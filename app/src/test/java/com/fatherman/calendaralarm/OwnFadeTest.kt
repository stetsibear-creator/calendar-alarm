package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

/** One fade for sound, vibration and flashlight, or each its own. */
class OwnFadeTest {
    @Test
    fun sharedOrEachItsOwn() {
        val own = Ring(soundFade = 5, buzzFade = 10, flashFade = 20, vibrate = "pulse", strobe = "slow")
        assertEquals(listOf(5, 10, 20, 20), listOf(own.soundIn, own.buzzIn, own.flashIn, own.slowest))
        val shared = own.sync(15)
        assertEquals(listOf(15, 15, 15), listOf(shared.soundIn, shared.buzzIn, shared.flashIn))
        assertEquals(10, shared.sync(0).buzzIn)
        // One that only ever shared keeps fading as it did.
        assertEquals(15, Ring(fade = 15).sync(0).buzzIn)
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
        org.junit.Assert.assertEquals(r.upRing, RingJson.parse(RingJson.write(r).toString())!!.upRing)
    }
}
