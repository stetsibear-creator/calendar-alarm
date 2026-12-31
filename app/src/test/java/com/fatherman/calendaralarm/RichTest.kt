package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RichTest {
    /** b, i and u around what is bold, italic and underlined. */
    private fun seen(s: String) = s.replace('\uF8E1', 'B').replace('\uF8E2', 'I').replace('\uF8E3', 'U')

    @Test
    fun signsOfClaudeAndNotion() {
        assertEquals("say BhelloB to Imom now", seen(Rich.fromSigns("say **hello** to *mom* now")).replace("ImomI", "Imom"))
        assertEquals("UkeyU BIbothBI", seen(Rich.fromSigns("<u>key</u> ***both***")))
        // A bullet, a sum and a file name are no styles.
        for (plain in listOf("* milk\n* eggs", "2 * 3 * 4", "my_file_name", "a ** b")) assertEquals(plain, Rich.fromSigns(plain))
    }

    @Test
    fun pagesOfNotionAndDocs() {
        val html = "<html><head><style>p{}</style></head><ul><li><p><strong>Take</strong> out the <em>trash</em> &amp; bags</p></li>" +
            "<li><span style=\"border-bottom:0.05em solid\">Call</span> <span style='font-weight:600'>mom</span></li></ul>"
        assertEquals("BTakeB out the ItrashI & bags\nUCallU BmomB", seen(Rich.fromHtml(html)))
        assertEquals("plain BboldB", seen(Rich.fromHtml("<b style=\"font-weight:normal\"><span>plain </span><span style=\"font-weight:700\">bold</span></b>")))
    }

    @Test
    fun aPastedListKeepsThem() {
        val list = Reminders.fromText(Rich.fromSigns("- **Take** out the trash\n- Call *mom* before noon\n\n3. Water <u>plants</u>"))
        assertEquals(listOf("BTakeB out the trash", "Call ImomI before noon", "Water UplantsU"), list.map(::seen))
        // One that goes over several lines is whole in each.
        assertEquals(listOf("BoneB", "BtwoB"), Reminders.fromText(Rich.write("one\ntwo", IntArray(7) { Rich.BOLD })).map(::seen))
        // They change nothing about what has to be typed.
        assertEquals(Puzzles.mark("Take out the trash"), Puzzles.mark(list[0]))
        assertTrue(Puzzles.progress("take out the trash", Rich.clean(list[0]), 0).done)
    }

    @Test
    fun afterADashNothingIsAsked() {
        assertEquals("Buy milk", "Buy milk - 2 percent".let { it.substring(0, Puzzles.until(it, true)) })
        assertEquals("Buy milk", "Buy milk \u2014 2 percent".let { it.substring(0, Puzzles.until(it, true)) })
        assertEquals("Rest well.", "Rest well. -Some Author".let { it.substring(0, Puzzles.until(it, true)) })
        for (whole in listOf("Set the wake-up light", "- only a bullet", "Buy milk", "It is -5 out")) assertEquals(whole.length, Puzzles.until(whole, true))
        assertEquals("Buy milk - 2 percent".length, Puzzles.until("Buy milk - 2 percent", false))
        val spec = Puzzles.typeSpec(Puzzles.ALL, 10, 2, size = 30, cut = true)
        assertEquals(30 to true, Puzzles.with(spec, repeats = 3).let { Puzzles.size(it) to Puzzles.cuts(it) })
        assertEquals(Puzzles.TEXT to false, "type:all:10:1".let { Puzzles.size(it) to Puzzles.cuts(it) })
    }

    private val html = "<h2>2.0 Rest/Work</h2><ul><li><strong>2.1</strong> Skipping sleep is just a hurried &amp; mistaken form of <em>self-</em><em><strong><u>care</u></strong></em> which helps nobody.</li>" +
        "<li><p><strong>2.2</strong> <em>Rest</em> 1,000 times. -Some Author</p></li></ul><p><strong>2.2.1 Food</strong></p><ul><li><b>2.2.1.1 </b>5 working senses</li><li><b>2.2.1.2</b> rest 1,000 times -Some author</li></ul>"
    private val signs = "## 2.0 Rest/Work\n\n- **2.1** Skipping sleep is just a hurried & mistaken form of *self-****<u>care</u>*** which helps nobody.\n- **2.2** *Rest* 1,000 times. -Some Author\n\n**2.2.1 Food**\n\n- **2.2.1.1** 5 working senses\n- **2.2.1.2** rest 1,000 times -Some author"
    private val wanted = listOf("Skipping sleep is just a hurried & mistaken form of Iself-BUcareBIU which helps nobody.", "IRestI 1,000 times. -Some Author", "5 working senses")

    /** A numbered outline from Notion: a reminder for each bullet, no headings, no numbers. */
    @Test
    fun aWholeNotionPage() {
        for (t in listOf(Rich.fromHtml(html, true), Rich.fromSigns(signs))) {
            val list = Reminders.fromText(t)
            assertEquals(wanted, list.map(::seen))
            assertEquals(2, Reminders.leftOut(t))
            // What the paste box shows reads the same again.
            assertEquals(list, Reminders.fromText(Reminders.spaced(list)))
        }
        // Without bullets: what has parts of its own, or ends in 0, is a heading.
        val plain = "My page\n2.0 Rest/Work\n2.1 One thing\n2.2 Two\n2.2.1 Food\n2.2.1.1 5 working senses\n2.2.1.2 last one"
        assertEquals(listOf("One thing", "Two", "5 working senses", "last one"), Reminders.fromText(plain).map { it })
        // One line alone, and numbers that belong to the words.
        assertEquals(listOf("Sleep is care."), Reminders.fromText("6.1.3.7 Sleep is care."))
        assertEquals(listOf("1.5 cups of flour", "2.5 cups of milk", "5 eggs"), Reminders.fromText("1.5 cups of flour\n2.5 cups of milk\n5 eggs"))
        assertEquals(listOf("Rest well. -Some Author"), Reminders.fromText("- Rest well. -Some Author"))
    }

    @Test
    fun aStyleAtTheStartStays() {
        assertEquals(listOf("IWhateverI happens", "BRestB well"), Reminders.fromText(Rich.fromSigns("*Whatever* happens\n**Rest** well")).map(::seen))
        assertEquals("BaBBbB", seen(Rich.fromSigns("**a**<b>b</b>")))
        assertEquals("not *closed", Rich.fromSigns("not *closed"))
    }

    @Test
    fun savedAgainOnlyBringsItsStyles() {
        val old = listOf(Reminder("a", "Rest well.", true), Reminder("b", "Drink water"))
        val styled = Rich.fromSigns("*Rest* well.")
        val now = Reminders.mergeSaved(old, listOf(styled, "drink water", "New one"))
        assertEquals(listOf("a", "b"), now.take(2).map { it.id })
        assertEquals(listOf(styled, "Drink water", "New one"), now.map { it.text })
        assertTrue(now[0].star)
        // Plain words never take the styles away.
        assertEquals(now, Reminders.mergeSaved(now, listOf("Rest well.")))
    }
}
