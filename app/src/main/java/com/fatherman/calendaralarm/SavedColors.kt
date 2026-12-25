package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.View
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
 * the button itself.
 */
fun Ui.savedColors(use: (Int) -> Unit, undo: () -> Unit) {
    label("SAVED COLORS")
    val per = SavedColors.COUNT / 2
    for (line in 0..1) {
        val r = hrow(if (line == 0) 8 else 6)
        for (k in 0 until per) {
            val at = line * per + k
            val v = View(act)
            fun paint() {
                val c = SavedColors.all(act)[at]
                v.background = pressable(rounded(c, 12, Hex.POINTED).apply { setStroke(dp(2), Theme.fineLine, Hex.FINE) }, Theme.ink(c))
                v.contentDescription = "Saved color ${at + 1}, " + String.format("#%06X", c and 0xFFFFFF) + ", double tap to change"
                v.twice(!SavedColors.waiting(at))
            }
            val over = Runnable { v.twice(!SavedColors.waiting(at)) }
            paint()
            if (SavedColors.waiting(at)) v.postDelayed(over, TwoTaps.WAIT)
            v.tag = ::paint
            SavedColors.shown[v] = at
            v.setOnClickListener {
                val first = SavedColors.last
                if (first != null && SavedColors.waiting(at)) {
                    SavedColors.last = null
                    v.twice(true)
                    first.undo()
                    pickColor("Saved color ${at + 1}", SavedColors.all(act)[at], saved = false) { SavedColors.set(act, at, it) }
                } else {
                    SavedColors.last = SavedColors.Tap(at, SystemClock.uptimeMillis(), undo)
                    v.twice(false)
                    v.postDelayed(over, TwoTaps.WAIT + 10)
                    use(SavedColors.all(act)[at])
                }
            }
            r.addView(v, LinearLayout.LayoutParams(0, dp(38), 1f).also { if (k > 0) it.marginStart = dp(6) })
        }
    }
}
