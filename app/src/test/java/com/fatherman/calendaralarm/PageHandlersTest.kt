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

    /** Only what the page's settings name at the start is read back; the reality checks' own sounds were once left out. */
    @Test
    fun everythingSavedIsReadBack() {
        val short = page.lines().filter { it.length < 30_000 }.joinToString("\n")
        val named = Regex("(?<=[{,])[A-Za-z]\\w*(?=:)").findAll(short.substringAfter("  var S={dcSnd").let { "{dcSnd$it" }.substringBefore("};")).map { it.value }.toSet()
        val set = Regex("\\bS\\.([A-Za-z]\\w*)\\s*=[^=]").findAll(short).map { it.groupValues[1] }.toSet()
        assertEquals(emptySet<String>(), set - named)
    }

    @Test
    fun noRawCodesInTheWords() {
        val body = page.substringBefore("<script type=\"application/json\"")
        assertEquals(emptyList<String>(), Regex("\\\\u[0-9a-fA-F]{4}").findAll(body).map { it.value }.toList())
    }
}
