package com.fatherman.calendaralarm

import android.graphics.Canvas
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** One bar with two handles for a range that is picked from at random, with its average in bold over it. */
fun Ui.rangeBar(name: String, from: Int, to: Int, least: Int, most: Int, unit: String, change: (Int, Int) -> Unit) {
    val words = text("", Theme.text, 15f)
    fun say(a: Int, b: Int) {
        val average = "average ${(a + b) / 2} $unit"
        val all = "$name: $a to $b $unit, $average"
        words.text = SpannableString(all).also { it.setSpan(StyleSpan(Typeface.BOLD), all.length - average.length, all.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }
    say(from, to)
    val bar = RangeBar(this, name, from, to, least, most) { a, b ->
        say(a, b)
        change(a, b)
    }
    box.addView(bar, LinearLayout.LayoutParams(-1, dp(44)))
}

private class RangeBar(ui: Ui, private val name: String, a: Int, b: Int, private val least: Int, private val most: Int, private val change: (Int, Int) -> Unit) : View(ui.act) {
    private val d = resources.displayMetrics.density
    private var from = a.coerceIn(least, most)
    private var to = b.coerceIn(from, most)
    private val on = Theme.fit(Theme.accent, ui.back)
    private val off = Theme.buttonFill(ui.back)
    private val side = 18 * d
    private var holding = 0
    private var grab = 0f
    // Drawn like the app's other sliders.
    private val track = ui.rounded(off, 10, Hex.POINTED).apply { setStroke(ui.dp(2), ui.edge(), Hex.FINE) }
    private val picked = ui.rounded(on, 0, Hex.POINTED).apply { setStroke(ui.dp(2), ui.edge(), Hex.FINE) }
    private val handle = ui.rounded(on, 10, Hex.REGULAR).apply { setStroke(ui.dp(3), Theme.ink(on), Hex.FINE) }

    init {
        tell()
    }

    private fun tell() {
        contentDescription = "$name, $from to $to"
    }

    private fun x(v: Int) = side + (width - 2 * side) * (v - least) / (most - least).toFloat()

    override fun onDraw(c: Canvas) {
        val y = height / 2f
        fun put(what: android.graphics.drawable.Drawable, a: Float, b: Float, high: Int) {
            what.setBounds(a.toInt(), (y - high * d / 2).toInt(), b.toInt(), (y + high * d / 2).toInt())
            what.draw(c)
        }
        put(track, side, width - side, 14)
        put(picked, x(from), x(to), 14)
        for (at in listOf(x(from), x(to))) {
            put(handle, at - 15 * d, at + 15 * d, 32)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val a = abs(e.x - x(from))
                val b = abs(e.x - x(to))
                // Only the handles move, so scrolling over the bar changes nothing.
                if (minOf(a, b) > 28 * d) return false
                holding = if (a == b) (if (e.x < x(from) || from == most) 1 else 2) else if (a < b) 1 else 2
                grab = e.x - x(if (holding == 1) from else to)
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> holding = 0
        }
        if (holding == 0) return true
        val v = (least + (e.x - grab - side) / (width - 2 * side) * (most - least)).roundToInt().coerceIn(least, most)
        if (holding == 1) from = minOf(v, to) else to = maxOf(v, from)
        tell()
        change(from, to)
        invalidate()
        return true
    }
}
