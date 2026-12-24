package com.fatherman.calendaralarm

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** The controls that look and behave like the ones in other apps. */

/** Gives a tap the usual ripple. */
fun pressable(content: Drawable?, ink: Int): Drawable {
    val mask = (content as? Hex)?.mask() ?: Hex(Color.WHITE, 24f, Hex.CUT)
    return RippleDrawable(ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x33000000), content, mask)
}

fun Ui.label2(s: String, size: Float, color: Int = Theme.text, light: Boolean = false): TextView {
    val t = TextView(act)
    t.text = Theme.ampm(s, back)
    t.textSize = size
    t.setTextColor(Theme.fit(color, back))
    lift(t)
    if (light) t.typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
    return t
}

fun Ui.hrow(top: Int = 0): LinearLayout {
    val r = LinearLayout(act)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    box.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(top) })
    return r
}

fun Ui.vcolumn(into: LinearLayout): LinearLayout {
    val c = LinearLayout(act)
    c.orientation = LinearLayout.VERTICAL
    into.addView(c, LinearLayout.LayoutParams(0, -2, 1f))
    return c
}

/** A tinted picture that can be tapped. */
fun Ui.iconButton(res: Int, what: String, color: Int = Theme.text, size: Int = 44, onClick: () -> Unit): ImageView {
    val i = ImageView(act)
    i.setImageResource(res)
    i.setColorFilter(Theme.fit(color, back))
    i.contentDescription = what
    val pad = dp((size - 24) / 2)
    i.setPadding(pad, pad, pad, pad)
    i.background = pressable(frame(10, Hex.REGULAR), Theme.ink(back))
    i.setOnClickListener { onClick() }
    return i
}

/** A setting: its name on the left, its value on the right. It reads as a line to edit, not a button. */
fun Ui.setting(name: String, value: String, under: String = "", onClick: () -> Unit): TextView? {
    val r = hrow(8)
    r.minimumHeight = dp(52)
    r.setPadding(dp(14), dp(8), dp(10), dp(8))
    r.background = pressable(frame(), Theme.ink(back))
    val col = vcolumn(r)
    col.addView(label2(name, 16f))
    if (under.isNotEmpty()) col.addView(label2(under, 13f, Theme.dim))
    var shown: TextView? = null
    if (value.isNotEmpty()) {
        val v = label2(value, 16f, Theme.accent)
        shown = v
        v.gravity = Gravity.END
        v.maxWidth = dp(170)
        r.addView(v, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(10) })
    }
    r.addView(label2("  \u203A", 20f, Theme.dim))
    r.contentDescription = "$name, $value"
    r.setOnClickListener { onClick() }
    return shown
}

/** A number with a round minus and plus beside it. Tapping the number types it. */
fun Ui.stepper(name: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    val r = hrow()
    r.minimumHeight = dp(52)
    r.setPadding(dp(2), dp(4), 0, dp(4))
    r.addView(label2(name, 16f), LinearLayout.LayoutParams(0, -2, 1f))
    fun round(s: String, what: String, on: Boolean, to: Int) {
        val t = label2(s, 22f, Theme.text)
        t.gravity = Gravity.CENTER
        t.includeFontPadding = false
        t.background = pressable(outlined(Theme.raised, 20, style = Hex.REGULAR), Theme.ink(Theme.raised))
        t.setTextColor(Theme.ink(Theme.raised))
        t.alpha = if (on) 1f else 0.35f
        t.contentDescription = "$what $name"
        if (on) t.setOnClickListener { onChange(to) }
        r.addView(t, LinearLayout.LayoutParams(dp(40), dp(40)))
    }
    round("\u2212", "Less", value > min, value - 1)
    val n = label2(value.toString(), 20f, Theme.accent)
    n.gravity = Gravity.CENTER
    n.background = pressable(frame(8), Theme.ink(back))
    n.setOnClickListener { askNumber(name, value, min, max) { onChange(it) } }
    r.addView(n, LinearLayout.LayoutParams(dp(48), dp(40)).also { it.marginStart = dp(4); it.marginEnd = dp(4) })
    round("+", "More", value < max, value + 1)
}

/** Seven round weekday buttons; bit 0 is Sunday. */
fun Ui.weekdays(mask: Int, onToggle: (Int) -> Unit) {
    val r = hrow(8)
    AlarmLogic.dayNames.forEachIndexed { i, day ->
        val bit = 1 shl i
        val on = mask and bit != 0
        val t = TextView(act)
        t.text = day.take(1)
        t.textSize = 15f
        t.gravity = Gravity.CENTER
        t.contentDescription = day + if (on) " on" else " off"
        val fill = if (on) Theme.accent else Theme.raised
        t.background = pressable(outlined(fill, 20, on, Hex.REGULAR), Theme.ink(fill))
        t.setTextColor(if (on) Theme.onAccent else Theme.ink(Theme.raised))
        t.setOnClickListener { onToggle(bit) }
        val cell = LinearLayout(act)
        cell.gravity = Gravity.CENTER
        cell.addView(t, LinearLayout.LayoutParams(dp(44), dp(46)))
        r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
    }
}

fun Ui.styleSwitch(w: Switch, big: Boolean = false) {
    fun thumb(color: Int) = InsetDrawable(rounded(color, if (big) 22 else 12, Hex.REGULAR).apply {
        setSize(dp(if (big) 44 else 26), dp(if (big) 44 else 26))
    }, dp(if (big) 4 else 3))

    fun track(color: Int) = rounded(color, if (big) 28 else 16, Hex.POINTED).apply {
        setStroke(dp(if (big) 2 else 1), edge())
        setSize(dp(if (big) 104 else 56), dp(if (big) 56 else 32))
    }
    // Dull green when on, dull red when off.
    val green = Theme.blend(android.graphics.Color.parseColor("#35A862"), Theme.surface, 0.45f)
    val red = Theme.blend(android.graphics.Color.parseColor("#C24A45"), Theme.surface, 0.45f)
    val knob = Theme.blend(Theme.ink(Theme.surface), Theme.surface, 0.8f)
    val checked = intArrayOf(android.R.attr.state_checked)
    w.thumbDrawable = thumb(knob)
    w.trackDrawable = StateListDrawable().apply {
        addState(checked, track(green))
        addState(intArrayOf(), track(red))
    }
    w.thumbTintList = null
    w.trackTintList = null
    w.splitTrack = false
    w.background = null
}

/** A switch with no words, for a row that already has them. */
fun Ui.bareSwitch(on: Boolean, what: String, onChange: (Boolean) -> Unit): Switch {
    val w = Switch(act)
    // The switches in the alarm list, about three times the usual size.
    styleSwitch(w, big = true)
    w.isChecked = on
    w.contentDescription = what
    w.setOnCheckedChangeListener { _, v -> onChange(v) }
    return w
}

/**
 * Rows that can be put in another order by dragging the handle on their left.
 * [fill] fills the space to the right of the handle.
 */
fun <T> Ui.dragList(items: List<T>, onMove: (List<T>) -> Unit, height: Int = 52, edge: ((T) -> Drawable)? = null, fill: Ui.(T, LinearLayout) -> Unit) {
    val list = LinearLayout(act)
    list.orientation = LinearLayout.VERTICAL
    box.addView(list, LinearLayout.LayoutParams(-1, -2))
    items.forEachIndexed { from, item ->
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val handle = ImageView(act)
        handle.setImageResource(R.drawable.ic_drag)
        handle.setColorFilter(Theme.ink(Theme.buttonFill(back)))
        handle.setPadding(dp(8), dp(8), dp(8), dp(8))
        handle.contentDescription = "Drag to move"
        handle.background = frame(10, Hex.REGULAR)
        r.addView(handle, LinearLayout.LayoutParams(dp(36), dp(height)))
        val content = LinearLayout(act)
        content.orientation = LinearLayout.HORIZONTAL
        content.gravity = Gravity.CENTER_VERTICAL
        r.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
        Ui(act, content, back).fill(item, content)
        if (edge != null) r.background = edge(item)
        list.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })

        var startY = 0f
        var target = from
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    list.parent?.requestDisallowInterceptTouchEvent(true)
                    startY = e.rawY
                    target = from
                    r.elevation = dp(6).toFloat()
                    r.background = rounded(Theme.raised, 14)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - startY
                    r.translationY = dy
                    val middle = r.top + r.height / 2f + dy
                    target = from
                    for (i in 0 until list.childCount) {
                        val other = list.getChildAt(i)
                        if (i == from) continue
                        val centre = other.top + other.height / 2f
                        val shift = when {
                            i > from && middle > centre -> { target = maxOf(target, i); -r.height }
                            i < from && middle < centre -> { target = minOf(target, i); r.height }
                            else -> 0
                        }
                        other.translationY = shift.toFloat()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    for (i in 0 until list.childCount) list.getChildAt(i).translationY = 0f
                    r.elevation = 0f
                    r.background = edge?.invoke(item)
                    if (e.actionMasked == MotionEvent.ACTION_UP && target != from) {
                        val new = items.toMutableList()
                        new.add(target, new.removeAt(from))
                        onMove(new)
                    }
                }
            }
            true
        }
    }
}

/** A panel that stands out, for the one thing on a screen that matters most. */
fun Ui.heroCard(onClick: (() -> Unit)? = null, build: Ui.() -> Unit) {
    val inner = LinearLayout(act)
    inner.orientation = LinearLayout.VERTICAL
    val glow = Hex(Theme.surface, dp(34).toFloat(), Hex.CUT)
        .gradient(Theme.blend(Theme.accent, Theme.surface, 0.55f), Theme.surface)
    glow.setStroke(dp(2), Theme.blend(Theme.accent, Theme.surface, 0.8f))
    inner.background = if (onClick == null) glow else pressable(glow, Color.WHITE)
    inner.setPadding(dp(20), dp(18), dp(20), dp(20))
    if (onClick != null) inner.setOnClickListener { onClick() }
    box.addView(inner, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
    // Words on it are chosen against its middle color.
    Ui(act, inner, Theme.blend(Theme.accent, Theme.surface, 0.3f)).build()
}

/** A panel inside a panel. */
fun Ui.innerCard(build: Ui.() -> Unit) {
    val inner = LinearLayout(act)
    inner.orientation = LinearLayout.VERTICAL
    inner.background = rounded(Theme.bg, 18).apply { setStroke(dp(1), edge()) }
    inner.setPadding(dp(14), dp(10), dp(14), dp(10))
    box.addView(inner, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
    Ui(act, inner, Theme.bg).build()
}

fun View.dimIf(off: Boolean) {
    alpha = if (off) 0.45f else 1f
}
