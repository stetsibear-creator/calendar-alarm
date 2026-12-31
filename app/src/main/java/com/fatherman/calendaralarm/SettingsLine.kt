package com.fatherman.calendaralarm

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** What is on among an alarm's settings, in as few words as possible, the most important first. */
fun Ui.settingsWords(r: Ring, chime: Boolean = false, timer: Boolean = false, puzzle: String = "", reads: Boolean = false, up: Int = 0): String {
    val out = ArrayList<String>()
    if (chime || !r.silent) out.add("Sound ${r.loudness}%")
    if (!chime) {
        if (r.vibrate.isNotEmpty()) out.add("Vibrate")
        if (r.strobe.isNotEmpty()) out.add("Flash")
        if (r.scene.isNotEmpty() && Govee.scenes(act).any { it.id == r.scene }) out.add("Lights")
        if (r.ahead) out.add("Notify ${spanText(r.aheadMin)}")
        val count = Puzzles.split(puzzle).size
        if (count > 0 || reads) out.add(if (count > 1) "$count puzzles" else "Puzzle")
        if (!timer && r.snoozes > 0) out.add("Snooze" + if (r.snoozeMinutes > 0) " " + spanText(r.snoozeMinutes) else "")
        if (!timer && r.twoAfter > 0 && r.stepTwo != null) out.add("If not up")
        if ((if (r.up >= 0) r.up else up) > 0) out.add("Are you up")
        if (!timer && r.notesOn) out.add("Notes")
    }
    if (r.slowest > 0) out.add("Fade")
    if (!chime && r.echo.ready) out.add("Music")
    return out.joinToString(" \u00B7 ").ifEmpty { "Off" }
}

/** Words beside a title: up to two lines, only one where two would make the card higher. What does not fit ends in "...". */
class SettingsLine(context: Context, private val room: Int) : TextView(context) {
    private var most = 0

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val lines = if (2 * lineHeight <= room) 2 else 1
        if (lines != most) {
            most = lines
            maxLines = lines
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}

fun Ui.settingsLine(words: String): SettingsLine {
    val t = SettingsLine(act, dp(34))
    t.textSize = 12f
    t.typeface = Fonts.regular
    t.includeFontPadding = false
    t.gravity = Gravity.END
    t.ellipsize = android.text.TextUtils.TruncateAt.END
    paintLine(t, words)
    return t
}

/** Green, and red only for "Off". */
fun Ui.paintLine(t: TextView, words: String) {
    t.text = words
    t.setTextColor(Theme.fit(if (words == "Off") Theme.bad else Theme.good, back))
}

/** The "Settings" of one alarm, with what is on in them beside the title. What [build] is given writes that anew. */
fun Ui.settingsFold(open: MutableSet<String>, redraw: () -> Unit, words: () -> String, build: Ui.(() -> Unit) -> Unit) = innerCard {
    val line = settingsLine(words())
    foldHead("Settings", "", "settings" in open, side = line) {
        if (!open.remove("settings")) open.add("settings")
        redraw()
    }
    if ("settings" in open) build { paintLine(line, words()) }
    closeTab(box, "settings", "Settings", "settings" in open) {
        open.remove("settings")
        redraw()
    }
}
