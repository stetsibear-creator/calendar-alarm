package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

/** One fade for sound, vibration and flashlight, or each its own. */
class FadeTest {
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
