package com.fatherman.calendaralarm

import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ReplacementSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** The controls that look and behave like the ones in other apps. */

/** A picture set into the words of a button, so the two sit centered together. */
private class Picture(private val picture: Drawable, private val gap: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        if (fm != null) {
            val m = paint.fontMetricsInt
            val middle = (m.ascent + m.descent) / 2
            val half = picture.bounds.height() / 2
            fm.ascent = minOf(m.ascent, middle - half)
            fm.descent = maxOf(m.descent, middle + half)
            fm.top = fm.ascent
            fm.bottom = fm.descent
        }
        return picture.bounds.width() + gap
    }

    override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
        val m = paint.fontMetricsInt
        canvas.save()
        canvas.translate(x, y + (m.ascent + m.descent) / 2f - picture.bounds.height() / 2f)
        picture.draw(canvas)
        canvas.restore()
    }
}

/** Lets words that are a little too wide get smaller instead of wrapping. Far too wide ones wrap at full size. */
fun TextView.shrinkToLine(base: Float, widthSpec: Int, least: Float = 0.75f) {
    if (View.MeasureSpec.getMode(widthSpec) == View.MeasureSpec.UNSPECIFIED) return
    val room = View.MeasureSpec.getSize(widthSpec) - compoundPaddingLeft - compoundPaddingRight
    val p = android.text.TextPaint(paint)
    p.textSize = base
    // Lines of their own are measured each by itself.
    val need = text.toString().split('\n').maxOf { p.measureText(it) }
    val size = if (need <= room || need * least > room) base else base * room / need * 0.98f
    if (textSize != size) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
}

private class FitText(context: android.content.Context) : TextView(context) {
    private var base = 0f
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (base == 0f) base = textSize
        shrinkToLine(base, widthSpec)
        super.onMeasure(widthSpec, heightSpec)
    }
}

/** A clock time as large as fits on one line, up to the size it was given; AM and PM are small beside it. */
class ClockText(context: android.content.Context) : TextView(context) {
    private var base = 0f

    fun show(time: String, ink: Int, back: Int) {
        val s = android.text.SpannableString(Theme.ampm(time, back))
        val cut = time.indexOf(' ')
        if (cut > 0) s.setSpan(android.text.style.RelativeSizeSpan(0.36f), cut, time.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text = s
        setTextColor(ink)
        maxLines = 1
        includeFontPadding = false
        typeface = Fonts.clock
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (base == 0f) base = textSize
        if (View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.UNSPECIFIED) {
            val room = View.MeasureSpec.getSize(widthSpec) - compoundPaddingLeft - compoundPaddingRight
            val p = android.text.TextPaint(paint)
            p.textSize = base
            val need = android.text.Layout.getDesiredWidth(text, p)
            val size = if (need <= room) base else base * room / need * 0.98f
            if (textSize != size) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size)
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}

/** A [label2] that stays on one line if a little smaller size does it. */
fun Ui.fitted(s: String, size: Float, color: Int = Theme.text, light: Boolean = false): TextView {
    val t = FitText(act)
    t.text = Theme.ampm(s, back)
    t.textSize = size
    t.setTextColor(Theme.fit(color, back))
    lift(t)
    t.typeface = if (light) Fonts.light else Fonts.regular
    return t
}

/** [words] with a picture before them; with no words, the picture alone. */
fun Ui.pictured(res: Int, words: String, color: Int, size: Int = 22): CharSequence {
    val d = act.getDrawable(res)!!.mutate()
    d.setTint(color)
    d.setBounds(0, 0, dp(size), dp(size))
    val s = SpannableString(if (words.isEmpty()) " " else "  $words")
    s.setSpan(Picture(d, if (words.isEmpty()) 0 else dp(8)), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    // The space after the picture is the gap already.
    if (words.isNotEmpty()) s.setSpan(android.text.style.ScaleXSpan(0.01f), 1, 2, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    return s
}

/** A button showing a picture, with [words] only where the picture alone would not be clear. */
fun Ui.pictureButton(res: Int, words: String, what: String = words, main: Boolean = false, onClick: () -> Unit): Button {
    val ink = if (main) Theme.onGo else Theme.ink(Theme.raised)
    val b = plainButton(pictured(res, words, ink, if (words.isEmpty()) 26 else 20), main)
    b.contentDescription = what
    b.setOnClickListener { onClick() }
    return b
}

/** How long any button that asks for a second tap waits for it before it is itself again. */
const val ASKS = 2_500L

/** The words of a button that saves or deletes. Those always take two taps, wherever they are. */
internal val DELETES = Regex("^(Delete|Remove)\\b.*")
private val SAVES = Regex("^Save( loadout| for later| key.*)?$")

/** Taps on [b] do [run]: at once, or, if [words] say it saves or deletes, only at the second tap. */
fun Ui.tapped(b: Button, words: String, run: () -> Unit) {
    if (SAVES.matches(words)) twice(b, "Confirm", run)
    else if (DELETES.matches(words)) twice(b, "Confirm", Theme.bad, run)
    else b.setOnClickListener { run() }
}

/**
 * A trash can: the first tap only makes it red and [told] says what else goes, a second one within [ASKS] deletes.
 * Give [v] its background before this.
 */
fun Ui.twiceTrash(v: View, told: String = "", res: Int = R.drawable.ic_trash, run: () -> Unit) {
    val icon = v as? ImageView ?: (v as? android.view.ViewGroup)?.getChildAt(0) as? ImageView
    var asked = false
    var look: Drawable? = null
    var tint: android.graphics.ColorFilter? = null
    var words: CharSequence = ""
    val undo = Runnable {
        asked = false
        v.background = look
        icon?.colorFilter = tint
        (v as? Button)?.text = words
    }
    v.setOnClickListener {
        if (asked) {
            v.removeCallbacks(undo)
            undo.run()
            run()
        } else {
            asked = true
            look = v.background
            tint = icon?.colorFilter
            val ink = Theme.ink(Theme.bad)
            v.background = pressable(
                if (v is ImageView) outlined(Theme.bad, 10, style = Hex.REGULAR) else outlined(Theme.bad, 16, style = if (v is Button) Hex.POINTED else Hex.CUT), ink
            )
            icon?.setColorFilter(ink)
            if (v is Button) {
                words = v.text
                v.text = pictured(res, "", ink, 26)
            }
            if (told.isNotEmpty()) (act as? MainActivity)?.toast(told)
            v.postDelayed(undo, ASKS)
        }
    }
    v.twice(true)
}

/** The first tap only turns [b] into a question; a second one within [ASKS] does it. Give [b] its background before this. */
fun Ui.twice(b: Button, ask: String, run: () -> Unit) = twice(b, ask, Theme.go, run)

/** The same with a question in the color [fill], red for what deletes. */
fun Ui.twice(b: Button, ask: String, fill: Int, run: () -> Unit) {
    var asked = false
    var words: CharSequence = ""
    var look: Drawable? = null
    var ink = 0
    val undo = Runnable {
        asked = false
        b.text = words
        b.background = look
        b.setTextColor(ink)
    }
    b.setOnClickListener {
        if (asked) {
            b.removeCallbacks(undo)
            undo.run()
            run()
        } else {
            asked = true
            words = b.text
            look = b.background
            ink = b.currentTextColor
            b.text = ask
            val new = if (fill == Theme.go) Theme.onGo else Theme.ink(fill)
            b.background = pressable(outlined(fill, 16, style = Hex.POINTED), new)
            b.setTextColor(new)
            b.postDelayed(undo, ASKS)
        }
    }
    // The question has none: there one tap is enough.
    b.twice(true)
}

/** A [pictureButton] across the whole width. */
fun Ui.wideButton(res: Int, words: String, what: String = words, main: Boolean = false, onClick: () -> Unit): Button {
    val b = pictureButton(res, words, what, main, onClick)
    if (res == R.drawable.ic_trash) tapped(b, what, onClick)
    box.addView(b, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
    return b
}

/**
 * A Test button. While its test runs it says Stop with the time left, and a tap ends it; however it ends (by itself, a tap,
 * leaving the app) it is soon itself again. [left] is null while nothing of its own runs, and empty while the time is not known yet.
 */
fun Ui.countingButton(name: String, left: () -> String?, start: () -> Unit, stop: () -> Unit): Button {
    var shown = ""
    lateinit var b: Button
    fun show() {
        val time = left()
        val words = if (time == null) name else if (time.isEmpty()) "Stop" else "Stop \u00B7 $time"
        if (words == shown) return
        shown = words
        b.text = pictured(if (time == null) R.drawable.ic_play else R.drawable.ic_stop, words, Theme.ink(Theme.raised), 20)
        b.contentDescription = if (time == null) name else "Stop"
    }
    b = wideButton(R.drawable.ic_play, name) {
        if (left() == null) start() else stop()
        show()
    }
    val tick = object : Runnable {
        override fun run() {
            show()
            b.postDelayed(this, 200L)
        }
    }
    b.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: android.view.View) {
            tick.run()
        }

        override fun onViewDetachedFromWindow(v: android.view.View) {
            b.removeCallbacks(tick)
        }
    })
    // A button drawn anew on a screen that is already up gets no "attached" call, so the counting starts here.
    if (b.isAttachedToWindow) tick.run() else show()
    return b
}

/** One of the buttons of [pictureRow]. With no [icon] it is just its words. */
class Choice(val icon: Int, val words: String, val what: String = words, val main: Boolean = false, val told: String = "", val run: () -> Unit)

/** Buttons side by side. A lone picture stays narrow beside buttons that have words. */
fun Ui.pictureRow(vararg items: Choice, high: Int = 0): LinearLayout {
    val r = hrow(8)
    val worded = items.any { it.words.isNotEmpty() }
    items.forEachIndexed { i, c ->
        val b = if (c.icon != 0) pictureButton(c.icon, c.words, c.what, c.main, c.run)
        else plainButton(c.words, c.main).also { tapped(it, c.words, c.run) }
        if (c.icon == R.drawable.ic_trash || c.icon == R.drawable.ic_reset) twiceTrash(b, c.told, c.icon, c.run)
        if (high > 0) {
            b.minHeight = dp(high)
            b.minimumHeight = dp(high)
        }
        val narrow = worded && c.words.isEmpty()
        val h = if (high > 0) dp(high) else -1
        r.addView(b, LinearLayout.LayoutParams(if (narrow) dp(64) else 0, h, if (narrow) 0f else 1f).also {
            if (i > 0) it.marginStart = dp(8)
        })
    }
    return r
}

/** What a screen shows when there is nothing on it: a big picture over a few words, on a panel. */
fun Ui.empty(res: Int, words: String) = card {
    val i = ImageView(act)
    i.setImageResource(res)
    i.setColorFilter(Theme.fit(Theme.dim, back))
    box.addView(i, LinearLayout.LayoutParams(-1, dp(48)).also { it.topMargin = dp(14) })
    text(words, Theme.dim, 17f).also {
        it.gravity = Gravity.CENTER
        it.setPadding(0, dp(10), 0, dp(10))
    }
}

/** A main button that cannot be used yet: paler, but still solid, so nothing shows through it. */
fun Ui.usable(b: Button, on: Boolean) {
    b.isEnabled = on
    val fill = if (on) Theme.go else Theme.blend(Theme.go, Theme.surface, 0.3f)
    b.background = pressable(rounded(fill, 28, Hex.POINTED).also { it.setStroke(dp(3), Theme.fineLine, Hex.FINE) }, Theme.ink(fill))
    b.setTextColor(if (on) Theme.onGo else Theme.fit(Theme.dim, fill))
}

/** Gives a tap the usual ripple. */
fun pressable(content: Drawable?, ink: Int, shape: Drawable? = null): Drawable {
    val mask = shape ?: (content as? Hex)?.mask() ?: Hex(Color.WHITE, 24f, Hex.CUT)
    return RippleDrawable(ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x33000000), content, mask)
}

fun Ui.label2(s: String, size: Float, color: Int = Theme.text, light: Boolean = false): TextView {
    val t = TextView(act)
    t.text = Theme.ampm(s, back)
    t.textSize = size
    t.setTextColor(Theme.fit(color, back))
    lift(t)
    t.typeface = if (light) Fonts.light else Fonts.regular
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

/** A tinted picture that can be tapped; a trash can always takes two taps, and [told] says what else goes. */
fun Ui.iconButton(res: Int, what: String, color: Int = Theme.text, size: Int = 44, told: String = "", onClick: () -> Unit): ImageView {
    val i = ImageView(act)
    i.setImageResource(res)
    i.setColorFilter(Theme.fit(color, back))
    i.contentDescription = what
    val pad = dp((size - 24) / 2)
    i.setPadding(pad, pad, pad, pad)
    i.background = pressable(frame(10, Hex.REGULAR), Theme.ink(back))
    if (res == R.drawable.ic_trash) twiceTrash(i, told, run = onClick) else i.setOnClickListener { onClick() }
    return i
}

/**
 * The small picture buttons beside a sound's name. Shapes with straight or slanted sides fill the whole height
 * of the row and lie side by side with one even gap; the others keep their true form.
 */
class SmallCell(kind: String = Theme.shape) {
    private val tall = kind in listOf(Shapes.HEX, Shapes.SQUARE, Shapes.WAVY, Shapes.DIAMOND)
    val high = 48
    val wide = when {
        kind == Shapes.DIAMOND -> 42
        tall -> 35
        else -> 38
    }
    /** Between two cells; slanted sides run alongside each other, so their boxes overlap. */
    val gap = when {
        kind == Shapes.DIAMOND -> -11
        kind == Shapes.HEX -> 1
        tall -> 3
        else -> 1
    }

    fun shape(ui: Ui, v: ImageView) {
        if (tall) {
            val look = ui.rounded(Theme.buttonFill(ui.back), 10, Hex.KNOB).apply { setStroke(ui.dp(2), ui.edge(), Hex.FINE) }
            v.background = if (v.hasOnClickListeners()) pressable(look, Theme.ink(ui.back)) else look
        }
        val side = ui.dp((wide - 21) / 2)
        val up = ui.dp((high - 21) / 2)
        v.setPadding(side, up, side, up)
    }
}

/** Lets [build] use [by] dp more on both sides than its panel normally gives. */
fun Ui.wider(by: Int, build: Ui.() -> Unit) {
    val l = LinearLayout(act)
    l.orientation = LinearLayout.VERTICAL
    box.addView(l, LinearLayout.LayoutParams(-1, -2).also {
        it.marginStart = -dp(by)
        it.marginEnd = -dp(by)
    })
    for (g in listOfNotNull(box, box.parent as? android.view.ViewGroup)) {
        g.clipToPadding = false
        g.clipChildren = false
    }
    l.clipChildren = false
    Ui(act, l, back).build()
}

/** Lets a card reach [WIDER] further to both sides than the rest of what is on [Ui.box]. */
internal fun Ui.widen(p: LinearLayout.LayoutParams) {
    p.marginStart = -dp(WIDER)
    p.marginEnd = -dp(WIDER)
    box.clipToPadding = false
}

private const val WIDER = 6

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
        // As in the drop-downs: what is set reads green, "Off" red, and a name is just words.
        val ink = when {
            value == "Off" -> Theme.fit(Theme.bad, Theme.buttonFill(back))
            name == "Name" -> Theme.ink(Theme.buttonFill(back))
            else -> Theme.fit(Theme.good, Theme.buttonFill(back))
        }
        val v = label2(value, 16f, ink)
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
/** [endless] is the value that means "no limit"; it has a button of its own and shows as an infinity sign. Counting goes on from [finite]. */
fun Ui.stepper(name: String, value: Int, min: Int, max: Int, endless: Int? = null, finite: Int = 3, onChange: (Int) -> Unit) {
    val free = value == endless
    val r = hrow()
    r.minimumHeight = dp(52)
    r.setPadding(dp(2), dp(4), 0, dp(4))
    r.addView(label2(name, 16f), LinearLayout.LayoutParams(0, -2, 1f))
    fun round(s: String, what: String, on: Boolean, to: Int, picked: Boolean = false) {
        val t = label2(s, 22f, Theme.text)
        val fill = if (picked) Theme.accent else Theme.buttonFill(back)
        t.gravity = Gravity.CENTER
        t.includeFontPadding = false
        t.background = pressable(outlined(fill, 20, style = Hex.REGULAR), Theme.ink(fill))
        t.setTextColor(Theme.ink(fill))
        t.alpha = if (on) 1f else 0.35f
        t.contentDescription = "$what $name"
        if (on) t.setOnClickListener { onChange(to) }
        r.addView(t, LinearLayout.LayoutParams(dp(40), dp(40)))
    }
    round("\u2212", "Less", free || value > min, if (free) finite else value - 1)
    val n = label2(if (free) "\u221E" else value.toString(), 20f, Theme.accent)
    n.gravity = Gravity.CENTER
    n.background = pressable(frame(8), Theme.ink(back))
    n.setOnClickListener { askNumber(name, if (free) finite else value, min, max) { onChange(it) } }
    r.addView(n, LinearLayout.LayoutParams(dp(48), dp(40)).also { it.marginStart = dp(4); it.marginEnd = dp(4) })
    round("+", "More", !free && value < max, value + 1)
    if (endless != null) {
        round("\u221E", "No limit,", true, endless, free)
        (r.getChildAt(r.childCount - 1).layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
    }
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
        val fill = if (on) Theme.accent else Theme.buttonFill(back)
        t.background = pressable(outlined(fill, 20, on, Hex.REGULAR), Theme.ink(fill))
        t.setTextColor(if (on) Theme.onAccent else Theme.ink(fill))
        t.setOnClickListener { onToggle(bit) }
        val cell = LinearLayout(act)
        cell.gravity = Gravity.CENTER
        cell.addView(t, LinearLayout.LayoutParams(dp(44), dp(46)))
        r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
    }
}

/** The big switch of the alarm list, with no words, for a row that already has them. */
fun Ui.bareSwitch(on: Boolean, what: String, onChange: (Boolean) -> Unit): HexSwitch {
    val w = HexSwitch(act, this, true)
    w.isChecked = on
    w.contentDescription = what
    w.setOnCheckedChangeListener { _, v -> onChange(v) }
    return w
}

/**
 * Rows that can be put in another order by dragging the handle on their left.
 * [fill] fills the space to the right of the handle. A row can show what [instead] gives and nothing else.
 */
fun <T> Ui.dragList(items: List<T>, onMove: (List<T>) -> Unit, height: Int = 52, edge: ((T) -> Drawable)? = null, small: SmallCell? = null, slim: Boolean = false,
    instead: (Ui.(T) -> View?)? = null, fill: Ui.(T, LinearLayout) -> Unit) {
    val list = LinearLayout(act)
    list.orientation = LinearLayout.VERTICAL
    box.addView(list, LinearLayout.LayoutParams(-1, -2))
    items.forEachIndexed { from, item ->
        val other = instead?.invoke(this, item)
        if (other != null) {
            list.addView(other, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
            return@forEachIndexed
        }
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val handle = ImageView(act)
        handle.setImageResource(R.drawable.ic_drag)
        handle.setColorFilter(Theme.ink(Theme.buttonFill(back)))
        if (slim) handle.setPadding(dp(4), dp(8), dp(4), dp(8)) else handle.setPadding(dp(8), dp(8), dp(8), dp(8))
        handle.contentDescription = "Drag to move"
        handle.background = if (slim) frame(8) else frame(10, Hex.REGULAR)
        r.addView(handle, LinearLayout.LayoutParams(dp(if (slim) 24 else small?.wide ?: 36), dp(if (slim) 36 else height)))
        val content = LinearLayout(act)
        content.orientation = LinearLayout.HORIZONTAL
        content.gravity = Gravity.CENTER_VERTICAL
        // No border touches the next one.
        r.addView(content, LinearLayout.LayoutParams(0, -2, 1f).also { if (small == null && edge == null) it.marginStart = dp(4) })
        Ui(act, content, back).fill(item, content)
        if (small != null) {
            small.shape(this, handle)
            // The cells reach a little into each other's boxes, never into each other.
            for (g in listOf(content, r, list)) g.clipChildren = false
        }
        if (edge != null) {
            r.background = edge(item)
            r.setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        list.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(if (slim) 4 else 6) })

        var startY = 0f
        var target = from
        var whole = {}
        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    list.parent?.requestDisallowInterceptTouchEvent(true)
                    startY = e.rawY
                    target = from
                    r.elevation = dp(6).toFloat()
                    r.background = rounded(Theme.raised, 14)
                    whole()
                    whole = uncut(list)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - startY
                    r.translationY = dy
                    r.alpha = fadeOutside(r.top + dy, r.bottom + dy, list.height)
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
                    r.alpha = 1f
                    whole()
                    whole = {}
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
/** [fixed] is for what the app itself keeps on top of the alarm list: all corners cut and a thick black border. [calm] glows less. */
fun Ui.heroCard(onClick: (() -> Unit)? = null, fixed: Boolean = false, alarm: Boolean = false, lower: Boolean = false, build: Ui.() -> Unit) {
    val inner = LinearLayout(act)
    inner.orientation = LinearLayout.VERTICAL
    val glow = Hex(Theme.surface, dp(if (lower) 32 else if (fixed) 26 else 34).toFloat(), if (fixed) Hex.PLATE else Hex.CUT)
        .gradient(Theme.blend(Theme.accent, Theme.surface, if (!Theme.custom) 0.14f else if (alarm) 0.3f else 0.55f), Theme.surface)
    if (lower) glow.deep = 0.35f
    if (fixed) glow.setStroke(dp(4), Theme.thickLine) else glow.setStroke(dp(3), Theme.blend(Theme.accent, Theme.surface, 0.8f))
    inner.background = if (onClick == null) glow else pressable(glow, Color.WHITE)
    // As much room as in the card of an alarm; its title is a little larger.
    if (alarm) inner.setPadding(dp(2), dp(11), dp(14), dp(12)) else if (fixed) (if (lower) dp(3) / 2 else 0).let { inner.setPadding(dp(20), dp(14) - it, dp(20), dp(15) - it) } else inner.setPadding(dp(20), dp(18), dp(20), dp(20))
    if (onClick != null) inner.setOnClickListener { onClick() }
    box.addView(inner, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
    // Words on it are chosen against its middle color.
    Ui(act, inner, Theme.blend(Theme.accent, Theme.surface, if (!Theme.custom) 0.07f else if (alarm) 0.17f else 0.3f)).build()
}

/** A panel inside a panel. */
/** [wide]: for lists, it reaches almost to the border of the card it is on. */
fun Ui.innerCard(wide: Boolean = false, build: Ui.() -> Unit) {
    val inner = LinearLayout(act)
    inner.orientation = LinearLayout.VERTICAL
    // One inside another takes turns between two shades, so each level can be told apart.
    val fill = if (back == Theme.bg) Theme.surface else Theme.bg
    inner.background = rounded(fill, 18).apply { setStroke(dp(2), Theme.line) }
    inner.setPadding(dp(if (wide) 8 else 12), dp(if (wide) 6 else 10), dp(if (wide) 8 else 12), dp(if (wide) 8 else 10))
    box.addView(inner, LinearLayout.LayoutParams(-1, -2).also {
        it.topMargin = dp(if (wide) 8 else 12)
        if (wide) widen(it)
    })
    Ui(act, inner, fill).build()
}

fun View.dimIf(off: Boolean) {
    alpha = if (off) 0.45f else 1f
}
