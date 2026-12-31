package com.fatherman.calendaralarm

import android.graphics.Canvas
import android.graphics.Paint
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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val on = Theme.fit(Theme.accent, ui.back)
    private val off = Theme.buttonFill(ui.back)
    private val side = 18 * d
    private var holding = 0
    private var grab = 0f
    private val handle = ui.rounded(on, 10, Hex.REGULAR).apply { setStroke((2 * d).toInt(), Theme.fineLine, Hex.FINE) }

    init {
        tell()
    }

    private fun tell() {
        contentDescription = "$name, $from to $to"
    }

    private fun x(v: Int) = side + (width - 2 * side) * (v - least) / (most - least).toFloat()

    override fun onDraw(c: Canvas) {
        val y = height / 2f
        paint.color = off
        c.drawRoundRect(side, y - 5 * d, width - side, y + 5 * d, 5 * d, 5 * d, paint)
        paint.color = on
        c.drawRect(x(from), y - 5 * d, x(to), y + 5 * d, paint)
        for (at in listOf(x(from), x(to))) {
            handle.setBounds((at - 13 * d).toInt(), (y - 13 * d).toInt(), (at + 13 * d).toInt(), (y + 13 * d).toInt())
            handle.draw(c)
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
