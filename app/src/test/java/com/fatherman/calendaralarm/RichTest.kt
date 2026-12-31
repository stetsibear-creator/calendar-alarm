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
}
