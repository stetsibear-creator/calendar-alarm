package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

class BulbPairTest {
    private fun bulb(tail: String, brightness: Int = 100) = Bulb("H6006", "0A:0B:D4:AD:FC:11:$tail", tail, "white", brightness = brightness)
    private fun at(vararg tails: String) = tails.associate { "D4:AD:FC:11:$it" to "ihoment_H6006_" + it.replace(":", "") }

    @Test fun sameAddressIsSure() {
        val m = BulbWire.pair(listOf(bulb("22:33")), at("22:33"), emptyMap())
        assertEquals("D4:AD:FC:11:22:33", m.sure.values.single())
    }

    @Test fun aFewNumbersAwayIsSure() {
        val a = bulb("22:30"); val b = bulb("55:60")
        val m = BulbWire.pair(listOf(a, b), at("55:62", "22:32"), emptyMap())
        assertEquals("D4:AD:FC:11:22:32", m.sure[a.device])
        assertEquals("D4:AD:FC:11:55:62", m.sure[b.device])
    }

    @Test fun farAwayLightsSetTheSameAreGuessed() {
        val m = BulbWire.pair(listOf(bulb("10:00"), bulb("20:00")), at("E0:05", "AB:FD"), emptyMap())
        assertEquals(0, m.sure.size)
        assertEquals(2, m.guessed.values.toSet().size)
    }

    @Test fun differentLightsAreNeverGuessed() {
        val m = BulbWire.pair(listOf(bulb("10:00"), bulb("20:00", 5)), at("E0:05", "AB:FD"), emptyMap())
        assertEquals(0, m.all.size)
    }

    @Test fun notGuessedWithMoreBulbsThanLights() {
        assertEquals(0, BulbWire.pair(listOf(bulb("10:00")), at("E0:05", "AB:FD"), emptyMap()).all.size)
    }

    @Test fun whatWorkedBeforeWins() {
        val a = bulb("10:00")
        val m = BulbWire.pair(listOf(a), at("E0:05", "AB:FD"), mapOf(a.device to "D4:AD:FC:11:AB:FD"))
        assertEquals("D4:AD:FC:11:AB:FD", m.sure[a.device])
    }
}
