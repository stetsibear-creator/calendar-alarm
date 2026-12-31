package com.fatherman.calendaralarm

import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class PuzzleSetTest {
    @Test fun noneOneOrSeveral() {
        assertEquals("", Puzzles.toggle("math:hard:mix:2", Puzzles.MATH, false))
        val two = Puzzles.toggle("math:hard:mix:2", Puzzles.SHAKE, true)
        assertEquals(listOf("math:hard:mix:2", "shake"), Puzzles.split(two))
        assertEquals("Math + Shake phone", Puzzles.name(two))
        assertEquals("None", Puzzles.name(""))
        assertEquals("math:easy:add:3+shake", Puzzles.replace(two, "math:easy:add:3"))
        // An alarm from before has one puzzle, and that still counts.
        assertEquals(listOf("tiles"), Puzzles.steps("tiles", false))
    }

    @Test fun remindersAreTypedOnce() {
        assertEquals(listOf("type:follow:0:1", "math", "shake"), Puzzles.steps("math+shake", true))
        assertEquals(listOf("math", "type:all:10:1"), Puzzles.steps("math+type:all:10:1", true))
        assertEquals(emptyList<String>(), Puzzles.steps("", false))
    }

    @Test fun scanSettings() {
        assertEquals("memory:hard:4", Puzzles.backup("scan"))
        assertEquals(4, Puzzles.repeats(Puzzles.backup("scan")))
        assertEquals("hard", Puzzles.level(Puzzles.backup("scan")))
        assertEquals(5, Puzzles.wait("scan"))
        val s = Puzzles.scanSpec(listOf("a", "b"), 9, "math:hard:mix:2")
        assertEquals(listOf(s), Puzzles.split(s))
        assertEquals(listOf("a", "b"), Puzzles.codes(s))
        assertEquals(9, Puzzles.wait(s))
        assertEquals("math:hard:mix:2", Puzzles.backup(s))
        val saved = listOf(Code("a", "Soap", "1"), Code("c", "Door", "2"))
        assertEquals(listOf("Soap"), Codes.of(saved, s).map { it.name })
        assertEquals(2, Codes.of(saved, Puzzles.scanSpec(listOf("gone"))).size)
        assertTrue(Codes.same("0036000291452", "036000291452"))
        assertFalse(Codes.same("036000291452", "036000291453"))
    }

    /** A picture as the camera gives it, with a code in it, upright or on its side. */
    private fun read(what: String, format: BarcodeFormat, side: Boolean): String? {
        val m = MultiFormatWriter().encode(what, format, 500, 300)
        val w = 1280
        val h = 960
        val grey = ByteArray(w * h) { -30 }
        for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y)) {
            val (px, py) = if (side) 400 + y to 200 + x else 300 + x to 300 + y
            grey[py * w + px] = 20
        }
        return Codes.read(grey, w, h)
    }

    @Test fun readsCodesHoweverHeld() {
        for (side in listOf(false, true)) {
            assertEquals("https://example.com/bathroom", read("https://example.com/bathroom", BarcodeFormat.QR_CODE, side))
            assertEquals("4006381333931", read("4006381333931", BarcodeFormat.EAN_13, side))
            assertTrue(Codes.same("036000291452", read("036000291452", BarcodeFormat.UPC_A, side)!!))
            assertEquals("ABC-123", read("ABC-123", BarcodeFormat.CODE_128, side))
        }
        assertNull(Codes.read(ByteArray(640 * 480) { 90 }, 640, 480))
    }

    private fun shakes(force: Float, wave: Float, perSecond: Double): Int {
        val s = Puzzles.Shaking(force)
        return (0 until 500).count { i -> s.add((wave * sin(i * 0.02 * perSecond * 2 * Math.PI)).toFloat(), 0f, 9.81f, i * 20L) }
    }

    @Test fun countsRealShakesOnly() {
        // 10 seconds, 3 times back and forth a second: each turn is a shake.
        assertTrue(shakes(16f, 28f, 3.0) in 45..62)
        assertEquals(0, shakes(16f, 0f, 1.0))
        // Walking, or the phone's own buzzing on the table.
        assertEquals(0, shakes(11f, 6f, 2.0))
        assertEquals(0, shakes(24f, 18f, 3.0))
    }
}
