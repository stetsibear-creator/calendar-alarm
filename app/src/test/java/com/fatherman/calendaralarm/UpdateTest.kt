package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateTest {
    @Test
    fun saysWhenThisOneIsBehind() {
        assertEquals(111, Update.build("Clock - build 111"))
        assertEquals(0, Update.build("something else"))
        assertEquals("v 11.0 / v 11.2\n(Old version)", Update.label(110, 112))
        assertEquals("v 11.0", Update.label(110, 110))
        assertEquals("v 11.0", Update.label(110, 0))
    }
}
