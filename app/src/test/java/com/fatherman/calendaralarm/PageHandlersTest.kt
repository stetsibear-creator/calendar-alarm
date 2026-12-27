package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * A handler on the whole Lucid page acts on every element with the class it names. A class that is there for looks
 * sits on unrelated things too: Enter in any text box once added a dream sign. So each name such a handler goes by
 * is listed here. Before adding one, make sure it is used for nothing else.
 */
class PageHandlersTest {
    private val page = File("src/main/assets/lucid/index.html").readText()

    @Test
    fun pageWideHandlersGoByTheirOwnNames() {
        val used = page.split("document.addEventListener(").drop(1)
            // Up to where the handler ends.
            .map { it.substringBefore("\n  });").substringBefore("}});").take(900) }
            .flatMap { Regex("(?:classList\\.contains\\('|closest\\('\\.)([\\w-]+)").findAll(it).map { m -> m.groupValues[1] }.toList() }
            .toSortedSet()
        assertEquals(sortedSetOf(
            "intDel", "intEdit", "intPick", "lvBuiltC", "lvMineC", "lvPan", "lvR",
            "signAdd", "signAddRow", "signBox", "signDel", "signEdit", "signGrip", "signList", "stripBtn"
        ), used)
    }

    @Test
    fun onlyTheDreamSignBoxesAddDreamSigns() {
        val boxes = Regex("<input[^>]*class=\"[^\"]*\\bsignBox\\b[^>]*>").findAll(page).map { it.value }.toList()
        assertEquals(2, boxes.size)
        assertEquals(2, boxes.count { "Add a dream sign" in it })
    }
}
