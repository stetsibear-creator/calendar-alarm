package com.fatherman.calendaralarm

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
    foldHead(title, under, key in open, tag, good) {
        if (!open.remove(key)) open.add(key)
        redraw()
    }
    if (key in open) build()
    closeTab(box, key, title, key in open) {
        open.remove(key)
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
    val t = label2("\u25B4", 15f)
    t.gravity = Gravity.CENTER
    t.includeFontPadding = false
    t.contentDescription = "Close $title"
    t.background = pressable(outlined(Theme.buttonFill(back), 12, style = Hex.POINTED, fine = true), Theme.ink(back))
    t.setTextColor(Theme.ink(Theme.buttonFill(back)))
    t.visibility = android.view.View.GONE
    box.addView(t, LinearLayout.LayoutParams(dp(96), dp(22)).also {
        it.gravity = Gravity.CENTER_HORIZONTAL
        it.topMargin = dp(6)
    })
    val much = act.resources.displayMetrics.heightPixels * 3 / 4
    whole.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
        if (bottom - top > much && t.visibility != android.view.View.VISIBLE) t.post { t.visibility = android.view.View.VISIBLE }
    }
    t.setOnClickListener {
        t.isClickable = false
        // The page itself stays when everything on it is drawn again.
        var page: android.view.ViewParent? = t.parent
        while (page != null && page !is android.widget.ScrollView) page = page.parent
        val scroll = page as? android.widget.ScrollView
        if (scroll == null) {
            close()
            return@setOnClickListener
        }
        fun top(v: android.view.View): Int {
            val at = android.graphics.Rect(0, 0, v.width, v.height)
            scroll.offsetDescendantRectToMyCoords(v, at)
            return at.top
        }
        // Never further than the page goes, so nothing empty shows below its end.
        fun reach(y: Int) = y.coerceIn(0, maxOf(0, scroll.getChildAt(0).height - scroll.height))
        fun shut() {
            // Drawn again during the glide, for example by a new calendar reading.
            if (!whole.isAttachedToWindow) return close()
            val was = top(whole) - scroll.scrollY
            close()
            scroll.beforeDraw {
                val v = scroll.findViewWithTag<android.view.View>(mark) ?: return@beforeDraw
                val y = top(v)
                scroll.scrollTo(0, reach(y - dp(8)))
                // The end of the page holds the title lower than it was, so it slides there.
                val list = scroll.getChildAt(0)
                list.translationY = (was - (y - scroll.scrollY)).toFloat()
                list.animate().translationY(0f).setDuration(250).start()
                lightUp(v)
            }
        }
        // Where the page will stand once this is closed: with less on it, its end can keep the title from going all the way up.
        val head = whole.getChildAt(0)
        val less = (whole.height - (head?.bottom ?: 0) - whole.paddingBottom).coerceAtLeast(0)
        val end = minOf(top(whole) - dp(8), scroll.getChildAt(0).height - less - scroll.height).coerceAtLeast(0)
        // First a glide up to there, then what is under the title goes, and nothing has to move again.
        val a = android.animation.ValueAnimator.ofInt(scroll.scrollY, reach(end))
        a.duration = 350
        a.addUpdateListener { scroll.scrollTo(0, it.animatedValue as Int) }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = shut()
        })
        a.start()
    }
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

/** The color of selected things comes and goes once over [v]. */
private fun Ui.lightUp(v: android.view.View) {
    val glow = rounded(Theme.accent, 20)
    glow.alpha = 0
    v.foreground = glow
    val a = android.animation.ValueAnimator.ofInt(0, 130, 0)
    a.duration = 2_500
    a.addUpdateListener { glow.alpha = it.animatedValue as Int }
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
    picture: android.graphics.drawable.Drawable? = null, toggle: () -> Unit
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
    col.addView(top)
    if (under.isNotEmpty()) col.addView(label2(under, 13f, Theme.dim))
    if (tag != null) r.addView(tag, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(10) })
    r.addView(arrow(isOpen))
    r.contentDescription = title + (if (under.isEmpty()) "" else ", $under") + if (isOpen) ", open" else ", closed"
    r.setOnClickListener { toggle() }
    return shown
}

/** The sign of everything that opens in place: to the side while closed, down while open. */
fun Ui.arrow(isOpen: Boolean) = label2(if (isOpen) " \u25BE" else " \u25B8", 24f, Theme.text)

fun afterText(change: (String) -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: android.text.Editable?) = change(s?.toString() ?: "")
}

/**
 * The small "rings in" number of an alarm: green within a day, red beyond it. A calendar alarm's is
 * black on a light tag. One with its own [color] is gone once its time has passed. It goes inside a line that is there anyway, so no card grows for it.
 */
fun Ui.badge(at: Long, calendar: Boolean = false, color: Int? = null): TextView {
    val t = label2("", 13f, Theme.text)
    t.maxLines = 1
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
            val words = "\u23F1 $count $unit"
            // The same words again would still make Android measure the whole list anew.
            if (t.text.toString() != words) {
                t.text = words
                t.contentDescription = "Rings in $count $word"
            }
            if (color != null) {
                t.setTextColor(if (at - now < 24 * AlarmLogic.HOUR) color else Theme.bad)
                if (at <= now) t.visibility = android.view.View.GONE
            } else if (!calendar) t.setTextColor(if (at - now < 24 * AlarmLogic.HOUR) Theme.good else Theme.bad)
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
