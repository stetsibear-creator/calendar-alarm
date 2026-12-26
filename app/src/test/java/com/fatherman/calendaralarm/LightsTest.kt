package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

class LightsTest {
    @Test
    fun afterAGapTheFadeCatchesUpGently() {
        // On time, it follows the clock.
        assertEquals(0.5f, Fade.ease(0.49f, 0.5f, 250, 30_000), 0.0001f)
        // Five seconds lost: a quarter second moves it by two and a half quarter seconds, not the whole gap.
        assertEquals(0.3f + 2.5f * 250 / 30_000, Fade.ease(0.3f, 0.47f, 250, 30_000), 0.0001f)
    }
}
