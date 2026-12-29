package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rules of the Sleep page that its words and code must keep. */
class SleepPageTest {
    private val page = File("src/main/assets/lucid/index.html").readText()

    @Test
    fun quickButtonsAreShort() {
        val words = Regex("<button[^>]*class=\"chip\"[^>]*data-(?:set|ctk)=[^>]*>([^<]*)<").findAll(page).map { it.groupValues[1] }.toList()
        assertTrue(words.size > 12)
        assertEquals(emptyList<String>(), words.filter { "Best" in it || "min" in it || ":" in it })
    }

    /** Nothing under 3 hours asleep is saved to the sleep graph, and older ones are cleared when read. */
    @Test
    fun sleepGraphStartsAtThreeHours() {
        assertTrue("var GRMIN=3*3600e3;" in page)
        assertTrue("!(sleptMs>=GRMIN))return;" in page)
        assertTrue("n.slept>=GRMIN" in page)
        assertEquals(false, "5 hours or more" in page)
    }

    /** A bar whose box is off is only dimmed: using it ticks the box. */
    @Test
    fun cueBarsStayUsable() {
        assertEquals(false, "x.disabled=!on" in page)
        assertTrue("addEventListener('input',ckWake)" in page)
    }
}
