package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NotesTest {
    @Test
    fun quietTimeComesFromTheAlarmThenTheDefault() {
        assertEquals(45, Notes.seconds(45, 90))
        assertEquals(90, Notes.seconds(0, 90))
        assertEquals(30, Notes.seconds(0, 0))
        assertEquals("30 s", Notes.length(30))
        assertEquals("2 min", Notes.length(120))
        assertEquals("1 min 30 s", Notes.length(90))
    }

    @Test
    fun aBulletStartsOnAnEmptyLineOrANewOne() {
        assertEquals("\u2022 " to 2, Notes.bullet("", 0))
        assertEquals("keys\n\u2022 " to 7, Notes.bullet("keys", 2))
        assertEquals("a\n\u2022 \nb" to 4, Notes.bullet("a\n\nb", 2))
    }

    @Test
    fun oneBackspaceTakesTheWholeBullet() {
        assertEquals("a\n", Notes.erased("a\n\u2022 ", "a\n\u2022", 3))
        assertEquals("milk", Notes.erased("\u2022 milk", "\u2022milk", 1))
        assertNull(Notes.erased("a b", "ab", 1))
        assertNull(Notes.erased("\u2022 milk", "\u2022 mil", 5))
    }
}
