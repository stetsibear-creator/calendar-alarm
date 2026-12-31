package com.fatherman.calendaralarm

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SnoozeButtonsTest {
    @Test
    fun shortestFirstAndCustomLast() {
        assertEquals(listOf(5, 30, 90, 1440, Ring.ASK), Ring.ordered(listOf(30, Ring.ASK, 1440, 5, Ring.ASK, 90)))
        assertEquals(listOf(5, 30), Ring.ordered(listOf(30, 5)))
    }

    @Test
    fun everythingIsSavedWithTheAlarm() {
        val r = Ring(times = listOf(3, 9, Ring.ASK), snoozeSet = 8, twoSet = 45, twoStop = true, upSet = 7, spare = "math:hard:add+shake:easy", spareRead = listOf("a", "b"))
        assertEquals(r, RingJson.read(JSONObject(RingJson.write(r).toString())))
    }

    @Test
    fun aSwitchedOffSettingStartsFromTheDefaults() {
        val two = Ring(loudness = 33)
        val base = Ring(snoozeMinutes = 0, snoozeSet = 12, twoSet = 45, stepTwo = two, twoStop = true, up = 0, upSet = 9)
        val old = Ring(snoozeMinutes = 0)
        assertEquals(12, old.withDefault(true, base).snoozeMinutes)
        assertEquals(listOf(45, two, true), old.withTwo(true, base).let { listOf(it.twoAfter, it.stepTwo, it.twoStop) })
        assertEquals(9, old.upLength(base, 5))
        // Its own come first, and come back after being switched off.
        val mine = Ring(snoozeMinutes = 20, twoAfter = 60, stepTwo = Ring())
        assertEquals(20, mine.withDefault(false, base).also { assertEquals(0, it.snoozeMinutes) }.withDefault(true, base).snoozeMinutes)
        assertEquals(60, mine.withTwo(false, base).also { assertEquals(0, it.twoAfter) }.withTwo(true, base).twoAfter)
        assertEquals(120, Ring().withTwo(true, null).twoAfter)
        assertNull(Puzzles.spare("math:easy", Puzzles.SHAKE))
    }
}
