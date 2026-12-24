package com.fatherman.calendaralarm

import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Pieces several screens share. */

/** One row of a timeline: the clock time on the left, what happens on the right. */
fun Ui.line(left: String, right: String, under: String = "", onClick: (() -> Unit)? = null) {
    val r = LinearLayout(act)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(0, dp(7), 0, dp(7))
    val t = TextView(act)
    t.text = Theme.ampm(left, back)
    t.textSize = 16f
    t.setTextColor(Theme.fit(Theme.accent, back))
    t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    r.addView(t, LinearLayout.LayoutParams(dp(92), LinearLayout.LayoutParams.WRAP_CONTENT))
    val col = LinearLayout(act)
    col.orientation = LinearLayout.VERTICAL
    val main = TextView(act)
    main.text = right
    main.textSize = 16f
    main.setTextColor(Theme.fit(Theme.text, back))
    col.addView(main)
    if (under.isNotEmpty()) {
        val small = TextView(act)
        small.text = under
        small.textSize = 13f
        small.setTextColor(Theme.fit(Theme.dim, back))
        col.addView(small)
    }
    r.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    if (onClick != null) {
        r.background = pressable(frame(), Theme.ink(back))
        r.setPadding(dp(12), dp(8), dp(8), dp(8))
        r.setOnClickListener { onClick() }
    }
    box.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
        if (onClick != null) it.topMargin = dp(6)
    })
}

/** A panel with a title that opens and closes; [key] keeps two panels with one title apart. */
fun Ui.fold(
    key: String, title: String, under: String, open: MutableSet<String>, redraw: () -> Unit,
    tag: TextView? = null, good: String = "", build: Ui.() -> Unit
) = card {
    foldHead(key, title, under, open, redraw, tag, good)
    if (key in open) build()
}

/** The same, inside another panel. */
fun Ui.subfold(key: String, title: String, open: MutableSet<String>, redraw: () -> Unit, build: Ui.() -> Unit) = innerCard {
    foldHead(key, title, "", open, redraw, null, "")
    if (key in open) build()
}

private fun Ui.foldHead(
    key: String, title: String, under: String, open: MutableSet<String>, redraw: () -> Unit, tag: TextView?, good: String
) {
    val r = hrow()
    r.minimumHeight = dp(46)
    // Closed, the panel's own border is enough.
    r.background = pressable(if (key in open) frame() else null, Theme.ink(back))
    r.setPadding(dp(12), dp(6), dp(12), dp(6))
    val col = vcolumn(r)
    val top = LinearLayout(act)
    top.gravity = Gravity.CENTER_VERTICAL
    top.addView(label2(title, 17f))
    if (good.isNotEmpty()) top.addView(label2(good, 13f, Theme.good).also { it.setPadding(dp(10), 0, 0, 0) })
    col.addView(top)
    if (under.isNotEmpty()) col.addView(label2(under, 13f, Theme.dim))
    if (tag != null) r.addView(tag, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(10) })
    r.addView(label2(if (key in open) "\u25BE" else "\u25B8", 20f, Theme.dim))
    r.setOnClickListener {
        if (!open.remove(key)) open.add(key)
        redraw()
    }
}

fun afterText(change: (String) -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: android.text.Editable?) = change(s?.toString() ?: "")
}

/**
 * The small "rings in" number of an alarm: green within a day, red beyond it. A calendar alarm's is
 * black on a light tag. It goes inside a line that is there anyway, so no card grows for it.
 */
fun Ui.badge(at: Long, calendar: Boolean = false): TextView {
    val t = label2("", 13f, Theme.text)
    // Keeps itself current while it is on screen, so the minutes count down.
    val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val minutes = ((at - now + 59_999L) / 60_000L).coerceAtLeast(0L)
            val seconds = ((at - now + 999L) / 1_000L).coerceAtLeast(0L)
            val (count, unit, word) = when {
                seconds <= 60 -> Triple(seconds.toString(), "s", "seconds")
                minutes <= 60 -> Triple(minutes.toString(), "min", "minutes")
                // Past a day it is days, to a tenth.
                seconds > 86_400L -> Triple(String.format(java.util.Locale.getDefault(), "%.1f", seconds / 86_400.0), "days", "days")
                else -> Triple(AlarmLogic.hoursUntil(now, at).toString(), "h", "hours")
            }
            t.text = "\u23F1 $count $unit"
            t.contentDescription = "Rings in $count $word"
            if (!calendar) t.setTextColor(if (at - now < 24 * AlarmLogic.HOUR) Theme.good else Theme.bad)
            t.removeCallbacks(this)
            if (t.isAttachedToWindow) t.postDelayed(this, if (seconds <= 75) 250L else 5_000L)
        }
    }
    t.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: android.view.View) = tick.run()
        override fun onViewDetachedFromWindow(v: android.view.View) {
            v.removeCallbacks(tick)
        }
    })
    tick.run()
    t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    t.includeFontPadding = false
    if (calendar) {
        t.setTextColor(android.graphics.Color.BLACK)
        t.setShadowLayer(0f, 0f, 0f, 0)
        t.background = rounded(android.graphics.Color.parseColor("#E9E9EE"), 10, Hex.POINTED)
        t.setPadding(dp(10), dp(2), dp(10), dp(2))
    }
    return t
}

fun hoursText(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
