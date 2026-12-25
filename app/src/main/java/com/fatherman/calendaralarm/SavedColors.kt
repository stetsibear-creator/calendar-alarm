package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import java.util.WeakHashMap

/** Ten colors of his own, the same ones wherever a color is picked. */
object SavedColors {
    const val COUNT = 10
    private val some = listOf(
        "#C62828", "#EF6C00", "#F9A825", "#2E7D32", "#00838F", "#1565C0", "#4527A0", "#AD1457", "#212121", "#E0E0E0"
    )

    /** Every button on screen and which color it shows, so that a change is seen on all of them. */
    internal val shown = WeakHashMap<View, Int>()

    /** Until he changes one they are the colors the app has now, his own first. */
    fun all(ctx: Context): List<Int> {
        val p = Prefs(ctx)
        val kept = p.savedColors.split(',').mapNotNull { it.toIntOrNull() }
        if (kept.size == COUNT) return kept
        val first = (p.ownColors() + some.map { Color.parseColor(it) }).map { it or 0xFF000000.toInt() }.distinct().take(COUNT)
        p.savedColors = first.joinToString(",")
        return first
    }

    /** The first tap, kept here because using a color draws the screen and these buttons anew. */
    internal class Tap(val at: Int, val time: Long, val undo: () -> Unit)
    internal var last: Tap? = null

    /** Whether a tap on button [at] now would be its second one. */
    internal fun waiting(at: Int) = last.let { it != null && it.at == at && SystemClock.uptimeMillis() < it.time + TwoTaps.WAIT }

    fun set(ctx: Context, at: Int, color: Int) {
        Prefs(ctx).savedColors = all(ctx).mapIndexed { i, c -> if (i == at) color or 0xFF000000.toInt() else c }.joinToString(",")
        for ((v, i) in shown.toMap()) if (i == at) (v.tag as? () -> Unit)?.invoke()
    }
}

/**
 * The ten above a color wheel. One tap hands its color to [use] at once; a second one takes that back with [undo] and opens a wheel for
 * the button itself. The button below puts the color of the wheel, [now], in the place of one of them, once he confirms which.
 */
fun Ui.savedColors(now: () -> Int, use: (Int) -> Unit, undo: () -> Unit) {
    // While he picks the one to save over, and which one he picked.
    var saving = false
    var chosen = -1
    val paints = ArrayList<() -> Unit>()
    lateinit var over: Button
    label("SAVED COLORS")
    val per = SavedColors.COUNT / 2
    for (line in 0..1) {
        val r = hrow(if (line == 0) 8 else 6)
        for (k in 0 until per) {
            val at = line * per + k
            val v = View(act)
            fun paint() {
                val c = SavedColors.all(act)[at]
                v.background = pressable(rounded(c, 12, Hex.POINTED).apply { 
                    // White says that a tap picks it; the picked one is green.
                    if (saving) setStroke(dp(3), if (at == chosen) Theme.go else Color.WHITE, Hex.THIN) else setStroke(dp(2), Theme.fineLine, Hex.FINE)
                }, Theme.ink(c))
                v.contentDescription = "Saved color ${at + 1}, " + String.format("#%06X", c and 0xFFFFFF) + ", double tap to change"
                v.twice(!saving && !SavedColors.waiting(at))
            }
            val rest = Runnable { v.twice(!saving && !SavedColors.waiting(at)) }
            paint()
            paints.add(::paint)
            if (SavedColors.waiting(at)) v.postDelayed(rest, TwoTaps.WAIT)
            v.tag = ::paint
            SavedColors.shown[v] = at
            v.setOnClickListener {
                val first = SavedColors.last
                if (saving) {
                    chosen = if (chosen == at) -1 else at
                    paints.forEach { it() }
                    dress(over, saving, chosen >= 0)
                } else if (first != null && SavedColors.waiting(at)) {
                    SavedColors.last = null
                    v.twice(true)
                    first.undo()
                    pickColor("Saved color ${at + 1}", SavedColors.all(act)[at], saved = false) { SavedColors.set(act, at, it) }
                } else {
                    SavedColors.last = SavedColors.Tap(at, SystemClock.uptimeMillis(), undo)
                    v.twice(false)
                    v.postDelayed(rest, TwoTaps.WAIT + 10)
                    use(SavedColors.all(act)[at])
                }
            }
            r.addView(v, LinearLayout.LayoutParams(0, dp(38), 1f).also { if (k > 0) it.marginStart = dp(6) })
        }
    }
    over = button("Save over a saved color") {
        if (chosen >= 0) SavedColors.set(act, chosen, now())
        // One more tap without a pick leaves everything as it was.
        saving = !saving
        chosen = -1
        SavedColors.last = null
        paints.forEach { it() }
        dress(over, saving, false)
    }
}

/** The button that saves: asks which one, then turns green to confirm. */
private fun Ui.dress(b: Button, saving: Boolean, picked: Boolean) {
    b.text = if (picked) "Confirm" else if (saving) "Cancel" else "Save over a saved color"
    val ink = if (picked) Theme.onGo else Theme.ink(Theme.raised)
    b.setTextColor(ink)
    b.background = pressable(outlined(if (picked) Theme.go else Theme.buttonFill(back), 16, style = Hex.POINTED), ink)
}

/** The code of a color, to read or to type: [typed] comes with every whole code he types. Gives back what shows another color in it. */
fun Ui.colorCode(color: Int, typed: (Int) -> Unit): (Int) -> Unit {
    fun code(c: Int) = String.format("#%06X", c and 0xFFFFFF)
    label("COLOR CODE")
    val input = field(code(color), "#FF8800")
    input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    input.setSelectAllOnFocus(true)
    // True while the wheel writes the code, so that is not read back as typing.
    var writing = false
    var last = code(color)
    input.addTextChangedListener(afterText {
        val t = it.trim().removePrefix("#").uppercase()
        if (!writing && t.matches(Regex("[0-9A-F]{6}")) && "#$t" != last) {
            last = "#$t"
            typed(t.toInt(16))
        }
    })
    return {
        last = code(it)
        if (input.text.toString() != last) {
            writing = true
            input.setText(last)
            writing = false
        }
    }
}
