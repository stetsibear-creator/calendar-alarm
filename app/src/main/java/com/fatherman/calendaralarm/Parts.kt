package com.fatherman.calendaralarm

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/** Pieces several screens share. */

/** One row of a timeline: the clock time on the left, what happens on the right. [ahead] are settings whose "Notify before" stands above the time. */
fun Ui.line(left: String, right: String, under: String = "", end: android.view.View? = null, ahead: Ring? = null, on: Boolean = true, onClick: (() -> Unit)? = null) {
    val r = LinearLayout(act)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(0, dp(7), 0, dp(7))
    val t = TextView(act)
    t.text = Theme.ampm(left, back)
    t.textSize = 16f
    t.setTextColor(Theme.fit(Theme.accent, back))
    t.typeface = Fonts.bold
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
    if (end != null) r.addView(end, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(8) })
    var whole = r
    if (ahead?.ahead == true) {
        whole = LinearLayout(act)
        whole.orientation = LinearLayout.VERTICAL
        aheadLine(whole, ahead, on)
        whole.addView(r, LinearLayout.LayoutParams(-1, -2))
        r.setPadding(0, 0, 0, 0)
    }
    if (onClick != null) {
        whole.background = pressable(frame(), Theme.ink(back))
        whole.setPadding(dp(12), dp(8), dp(8), dp(8))
        whole.setOnClickListener { onClick() }
    }
    box.addView(whole, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).also {
        if (onClick != null) it.topMargin = dp(6)
    })
}

/** A panel with a title that opens and closes; [key] keeps two panels with one title apart. */
fun Ui.fold(
    key: String, title: String, under: String, open: MutableSet<String>, redraw: () -> Unit,
    tag: TextView? = null, good: String = "", bad: String = "", build: Ui.() -> Unit
) = card {
    foldHead(title, under, key in open, tag, good, bad = bad) {
        if (!open.remove(key)) open.add(key)
        redraw()
    }
    if (key in open) build()
    closeTab(box, key, title, key in open) {
        open.remove(key)
        redraw()
    }
}

/** A [fold] with only a title, less high while closed; [top] is the gap above it. */
fun Ui.lowFold(title: String, open: MutableSet<String>, redraw: () -> Unit, top: Int = 12, build: Ui.() -> Unit) = card(top, slim = title !in open) {
    foldHead(title, "", title in open) {
        if (!open.remove(title)) open.add(title)
        redraw()
    }
    if (title in open) build()
    closeTab(box, title, title, title in open) {
        open.remove(title)
        redraw()
    }
}

/** The same, inside another panel. */
fun Ui.subfold(key: String, title: String, open: MutableSet<String>, redraw: () -> Unit, under: String = "", build: Ui.() -> Unit) = innerCard {
    foldHead(title, under, key in open) {
        if (!open.remove(key)) open.add(key)
        redraw()
    }
    if (key in open) build()
    closeTab(box, key, title, key in open) {
        open.remove(key)
        redraw()
    }
}

/** Settings that belong together, in a panel of their own with a title. It does not open or close. */
fun Ui.panel(title: String, build: Ui.() -> Unit) = innerCard {
    text(title, Theme.text, 15f, true)
    build()
}

/**
 * A dropdown that fills more than three quarters of the screen gets a little tab at its bottom that closes it too.
 * Closed that way, its title goes to the top of the screen and lights up once. [whole] is all of the dropdown.
 */
fun Ui.closeTab(whole: LinearLayout, key: String, title: String, isOpen: Boolean, close: () -> Unit) {
    val mark = "fold:$key"
    whole.tag = mark
    if (!isOpen) return
    val t = android.view.View(act)
    t.contentDescription = "Close $title"
    t.background = pressable(outlined(Theme.buttonFill(back), 12, style = Hex.POINTED, fine = true), Theme.ink(back))
    // The arrow pointing up: back to the title.
    t.foreground = Triangle(Theme.ink(Theme.buttonFill(back)), dp(10).toFloat(), dp(12).toFloat(), -90f)
    t.visibility = android.view.View.GONE
    box.addView(t, LinearLayout.LayoutParams(dp(200), dp(48)).also {
        it.gravity = Gravity.CENTER_HORIZONTAL
        it.topMargin = dp(6)
    })
    val much = act.resources.displayMetrics.heightPixels * 3 / 4
    whole.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
        if (bottom - top > much && t.visibility != android.view.View.VISIBLE) t.post { t.visibility = android.view.View.VISIBLE }
    }
    t.setOnClickListener { Folding.turn(t, true, { lightUp(it) }) { close() } }
}

/** Runs [act] once, after the next layout and before it is seen. */
fun android.view.View.beforeDraw(act: () -> Unit) {
    var done = false
    val once = object : android.view.ViewTreeObserver.OnPreDrawListener {
        override fun onPreDraw(): Boolean {
            viewTreeObserver.removeOnPreDrawListener(this)
            if (!done) {
                done = true
                act()
            }
            return true
        }
    }
    viewTreeObserver.addOnPreDrawListener(once)
    // Nothing may be drawn at all, for example with the screen off.
    postDelayed({ once.onPreDraw() }, 120)
}

/** The color of selected things softly comes and goes once over [v]. */
private fun Ui.lightUp(v: android.view.View) {
    val glow = rounded(Theme.accent, 20)
    glow.alpha = 0
    v.foreground = glow
    val a = android.animation.ValueAnimator.ofFloat(0f, 1f)
    a.duration = 2_500
    a.interpolator = android.view.animation.LinearInterpolator()
    a.addUpdateListener {
        val wave = Math.sin(Math.PI * (it.animatedValue as Float))
        glow.alpha = (130 * wave * wave).toInt()
    }
    a.addListener(object : android.animation.AnimatorListenerAdapter() {
        override fun onAnimationEnd(animation: android.animation.Animator) {
            v.foreground = null
        }
    })
    a.start()
}

/** The title of a dropdown, always with its arrow. Open, it has the border of something selected. Gives back the view of [picture]. */
fun Ui.foldHead(
    title: String, under: String, isOpen: Boolean, tag: TextView? = null, good: String = "",
    picture: android.graphics.drawable.Drawable? = null, bad: String = "", side: TextView? = null, toggle: () -> Unit
): android.view.View? {
    val r = hrow()
    r.minimumHeight = dp(46)
    // Closed, the panel's own border is enough.
    r.background = pressable(if (isOpen) frame(on = true) else null, Theme.ink(back))
    r.setPadding(dp(12), dp(6), dp(12), dp(6))
    val shown = picture?.let { p -> android.view.View(act).also { it.background = p } }
    if (shown != null) r.addView(shown, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.marginEnd = dp(12) })
    val col = vcolumn(r)
    val top = LinearLayout(act)
    top.gravity = Gravity.CENTER_VERTICAL
    top.addView(label2(title, 17f))
    if (good.isNotEmpty()) top.addView(label2(good, 13f, Theme.good).also { it.setPadding(dp(10), 0, 0, 0) })
    if (bad.isNotEmpty()) top.addView(label2(bad, 17f, Theme.bad).also { it.setPadding(dp(10), 0, 0, 0) })
    col.addView(top)
    if (under.isNotEmpty()) col.addView(label2(under, 13f, Theme.dim))
    if (side != null) {
        // The title takes what it needs, the words beside it the rest.
        col.layoutParams = LinearLayout.LayoutParams(-2, -2)
        r.addView(side, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(10); it.marginEnd = dp(8) })
    }
    if (tag != null) r.addView(tag, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(10) })
    r.addView(arrow(isOpen))
    r.contentDescription = title + (if (bad.isEmpty()) "" else ", $bad") + (if (under.isEmpty()) "" else ", $under") + (if (side == null) "" else ", ${side.text}") + if (isOpen) ", open" else ", closed"
    if (isOpen) r.tag = Folding.HEAD
    r.setOnClickListener { Folding.turn(r, isOpen) { toggle() } }
    return shown
}

/** The sign of everything that opens in place: to the side while closed, down while open. */
fun Ui.arrow(isOpen: Boolean) = android.view.View(act).also {
    it.tag = Folding.ARROW
    // A square with the triangle in its middle, so it turns around its own middle.
    it.background = Triangle(Theme.fit(Theme.text, back), dp(10).toFloat(), dp(12).toFloat())
    it.layoutParams = LinearLayout.LayoutParams(dp(22), dp(22))
    it.rotation = if (isOpen) 90f else 0f
}

/** Points to the right, in the middle of its bounds; drawn so its size does not depend on the font. */
private class Triangle(color: Int, private val long: Float, private val high: Float, private val turn: Float = 0f) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).also { it.color = color }

    override fun draw(canvas: android.graphics.Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        val p = android.graphics.Path()
        p.moveTo(x - long / 2, y - high / 2)
        p.lineTo(x + long / 2, y)
        p.lineTo(x - long / 2, y + high / 2)
        p.close()
        canvas.save()
        canvas.rotate(turn, x, y)
        canvas.drawPath(p, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** The same, with bold, italics and underlining. */
fun afterRich(change: (String) -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: android.text.Editable?) = change(s?.let { Rich.of(it) } ?: "")
}

fun afterText(change: (String) -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: android.text.Editable?) = change(s?.toString() ?: "")
}

/**
 * The small "rings in" number of an alarm: orange or blue by when it rings (see Theme.clockColor), red more than a day ahead.
 * A calendar alarm's is black on a light tag until that last day. With [passes] it is gone once its time has come.
 * It goes inside a line that is there anyway, so no card grows for it.
 */
fun Ui.badge(at: Long, calendar: Boolean = false, passes: Boolean = false): TextView {
    val t = label2("", 13f, Theme.text)
    t.maxLines = 1
    fun tag(on: Boolean) {
        t.background = if (on) rounded(android.graphics.Color.parseColor("#E9E9EE"), 10, Hex.POINTED) else null
        if (on) t.setTextColor(android.graphics.Color.BLACK)
        if (on) t.setShadowLayer(0f, 0f, 0f, 0)
        t.setPadding(dp(if (on) 10 else 0), dp(2), dp(if (on) 10 else 0), dp(2))
    }
    var wasSoon: Boolean? = null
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
                else -> Triple(AlarmLogic.sixths(minutes), "h", "hours")
            }
            val words = "\u23F1 $count $unit"
            // The same words again would still make Android measure the whole list anew.
            if (t.text.toString() != words) {
                val s = android.text.SpannableString(words)
                fun span(what: Any, from: Int, to: Int) = s.setSpan(what, from, to, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val slash = words.indexOf('/')
                if (slash > 0) span(Fraction(), slash - 1, slash + 2)
                // Number, fraction and unit stand close together; only the clock keeps its distance.
                for (i in 2 until words.length) if (words[i] == ' ') span(android.text.style.RelativeSizeSpan(0.65f), i, i + 1)
                t.text = s
                t.contentDescription = "Rings in $count $word"
            }
            val soon = at - now <= 24 * AlarmLogic.HOUR
            if (!calendar || soon) t.setTextColor(if (soon) Theme.clockColor(at, back) else Theme.bad)
            if (calendar && soon != wasSoon) tag(!soon)
            wasSoon = soon
            if (passes && at <= now) t.visibility = android.view.View.GONE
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
    t.typeface = Fonts.bold
    t.includeFontPadding = false
    return t
}

/** Draws "5/6" as a fraction: one number over the other with a line between them. As high as the line it stands in. */
private class Fraction : android.text.style.ReplacementSpan() {
    private val box = android.graphics.Rect()

    private fun small(paint: android.graphics.Paint) = android.graphics.Paint(paint).also { it.textSize = paint.textSize * 0.68f }

    private fun wide(p: android.graphics.Paint, text: CharSequence, start: Int) =
        maxOf(p.measureText(text, start, start + 1), p.measureText(text, start + 2, start + 3))

    override fun getSize(paint: android.graphics.Paint, text: CharSequence, start: Int, end: Int, fm: android.graphics.Paint.FontMetricsInt?): Int {
        if (fm != null) paint.getFontMetricsInt(fm)
        return Math.ceil((wide(small(paint), text, start) + paint.textSize * 0.1f).toDouble()).toInt()
    }

    override fun draw(canvas: android.graphics.Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: android.graphics.Paint) {
        val p = small(paint)
        val em = paint.textSize
        val width = wide(p, text, start) + em * 0.1f
        // Around the middle of the large numbers beside it.
        paint.getTextBounds("0", 0, 1, box)
        val middle = y + box.exactCenterY()
        val thick = maxOf(em * 0.075f, 1.5f)
        val gap = em * 0.09f
        fun one(at: Int, base: (android.graphics.Rect) -> Float) {
            val s = text.subSequence(at, at + 1).toString()
            p.getTextBounds(s, 0, 1, box)
            canvas.drawText(s, x + (width - p.measureText(s)) / 2, base(box), p)
        }
        one(start) { middle - thick / 2 - gap - it.bottom }
        one(start + 2) { middle + thick / 2 + gap - it.top }
        canvas.drawRect(x, middle - thick / 2, x + width, middle + thick / 2, p)
    }
}

/** "2 d 3 h 15 min", without what is zero. */
fun spanText(minutes: Int): String =
    listOf(minutes / 1440 to "d", minutes / 60 % 24 to "h", minutes % 60 to "min").filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }

/**
 * "Notify 5 min before" with a small bell, to stand right above the time on a card. Nothing without that setting, or when
 * the whole time is not longer than that ([length] in seconds, for timers).
 */
fun Ui.aheadLine(into: LinearLayout, r: Ring?, on: Boolean = true, length: Int = Int.MAX_VALUE) {
    if (r == null || !r.ahead || length / 60.0 <= r.aheadMin) return
    val row = LinearLayout(act)
    row.gravity = android.view.Gravity.CENTER_VERTICAL
    val bell = android.widget.ImageView(act)
    bell.setImageResource(R.drawable.ic_bell_full)
    row.addView(bell, LinearLayout.LayoutParams(dp(12), dp(12)).also { it.marginEnd = dp(4) })
    val words = label2("Notify ${spanText(r.aheadMin)} before", 11f, Theme.fit(Theme.dim, back))
    words.includeFontPadding = false
    words.maxLines = 1
    row.addView(words)
    if (!on) row.alpha = 0.6f
    into.addView(row, LinearLayout.LayoutParams(-2, -2))
}

/** The last button under "Not yet". */
const val CUSTOM = "Custom"

fun hoursText(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

/**
 * "Status: default" or "not default", and under it the buttons that make what is set now the default, or bring the default back.
 * Everything that has a default has this. [saved] is false while there is none to load.
 */
fun Ui.defaultBar(same: Boolean, saved: Boolean = true, save: () -> Unit, load: () -> Unit) {
    val words = if (same) "default" else "not default"
    val t = android.text.SpannableString("Status: $words")
    t.setSpan(
        android.text.style.ForegroundColorSpan(Theme.fit(if (same) Theme.good else Theme.bad, back)), t.length - words.length, t.length,
        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
    )
    text("", Theme.text, 12.5f).also { it.text = t }.setPadding(0, dp(10), 0, 0)
    val r = hrow(6)
    fun half(name: String, on: Boolean, run: () -> Unit) {
        val b = plainButton(name, false)
        // Nothing to save or to bring back.
        if (on) twice(b, "$name?", run) else {
            b.isEnabled = false
            b.dimIf(true)
        }
        r.addView(b, LinearLayout.LayoutParams(0, -1, 1f).also { if (r.childCount > 0) it.marginStart = dp(8) })
    }
    half("Save as default", !same, save)
    half("Load default", !same && saved, load)
}
