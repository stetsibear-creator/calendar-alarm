package com.fatherman.calendaralarm

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Building blocks shared by every screen, in the style of his "Dream alarm" page. */
class Ui(val act: Activity, val box: LinearLayout, val back: Int = Theme.bg) {

    /** Rows and choices drawn now have a light gradient (see [special]). */
    private var tinted = false

    /** For settings that only this kind of alarm has: like the others, with a light gradient over them. */
    fun special(build: Ui.() -> Unit) = Ui(act, box, back).also { it.tinted = true }.build()

    private fun Hex.tint(color: Int) = if (tinted) gradient(Theme.blend(Theme.accent, color, 0.34f), color) else this

    fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Int = 14, style: Int = Hex.CUT) = Hex(color, dp(radius).toFloat(), style)

    /** A filled shape with a visible edge, for everything that can be tapped or typed in. Inside a card it has the finest border. */
    fun outlined(color: Int, radius: Int = 14, on: Boolean = false, style: Int = Hex.CUT, fine: Boolean = back != Theme.page) = rounded(color, radius, style).apply {
        val edge = if (on) Theme.fit(Theme.accent, back) else if (fine) Theme.fineLine else Theme.line
        if (fine) setStroke(dp(if (on) 3 else 2), edge, Hex.FINE) else setStroke(dp(if (on) 3 else 2), edge)
    }

    /** The color of the finest borders. */
    fun edge() = Theme.fineLine

    /** For rows, switches and the like inside a card: the finest border. */
    fun frame(radius: Int = 12, style: Int = Hex.CUT, on: Boolean = false) =
        rounded(Theme.buttonFill(back), radius, style).tint(Theme.buttonFill(back)).apply { setStroke(dp(if (on) 3 else 2), if (on) Theme.fit(Theme.accent, back) else edge(), Hex.FINE) }

    private fun full(top: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).also { it.topMargin = dp(top) }

    /** A rounded panel. */
    fun card(top: Int = 12, slim: Boolean = false, build: Ui.() -> Unit) {
        val inner = LinearLayout(act)
        inner.orientation = LinearLayout.VERTICAL
        inner.background = rounded(Theme.surface, 24).apply { setStroke(dp(2), Theme.line) }
        if (slim) inner.setPadding(dp(14), dp(3), dp(14), dp(3)) else inner.setPadding(dp(14), dp(12), dp(14), dp(14))
        box.addView(inner, full(top))
        Ui(act, inner, Theme.surface).build()
    }

    /** A panel that opens and closes when its title is tapped. */
    fun section(title: String, open: MutableSet<String>, redraw: () -> Unit, key: String = title, build: Ui.() -> Unit) =
        fold(key, title, "", open, redraw, build = build)

    fun text(s: String, color: Int = Theme.text, size: Float = 15f, bold: Boolean = false): TextView {
        val t = TextView(act)
        t.text = Theme.ampm(s, back)
        t.setTextColor(Theme.fit(color, back))
        t.textSize = size
        t.typeface = if (bold) Fonts.bold else Fonts.regular
        t.setPadding(0, dp(3), 0, dp(3))
        lift(t)
        box.addView(t, full())
        return t
    }

    /** Words lying straight on the moving background get a shadow so they stay readable. */
    fun lift(t: TextView) {
        if (back != Theme.page) return
        t.setShadowLayer(dp(5).toFloat(), 0f, dp(1).toFloat(), Theme.ink(Theme.ink(back)))
        // Dimmed words would get lost between the hexagons.
        if (t.currentTextColor == Theme.fit(Theme.dim, back)) t.setTextColor(Theme.ink(back))
    }

    fun note(s: String) = text(s, Theme.dim, 13f)

    fun label(s: String) = text(s, Theme.dim, 13f, true).also { it.setPadding(0, dp(10), 0, dp(2)) }

    fun button(s: CharSequence, main: Boolean = false, onClick: () -> Unit): Button {
        val b = plainButton(s, main)
        tapped(b, s.toString(), onClick)
        box.addView(b, full(8))
        return b
    }

    fun plainButton(s: CharSequence, main: Boolean): Button {
        val b = Button(act)
        b.text = s
        b.isAllCaps = false
        // Phones cut a button's words off after two lines; all of them must show.
        b.maxLines = Int.MAX_VALUE
        b.ellipsize = null
        b.typeface = Fonts.medium
        b.textSize = if (main) 18f else 15f
        b.setTextColor(if (main) Theme.onGo else Theme.ink(Theme.raised))
        b.background = pressable(outlined(if (main) Theme.go else Theme.buttonFill(back), 16, style = Hex.POINTED), if (main) Theme.onGo else Theme.ink(Theme.raised))
        b.stateListAnimator = null
        b.minHeight = dp(if (main) 56 else 46)
        b.minimumHeight = b.minHeight
        // Clear of slanted ends and wide borders.
        val side = dp(12) + (dp(2) * (if (back != Theme.page) Theme.fineBorder else Theme.border)).toInt()
        b.setPadding(side, dp(6), side, dp(6))
        return b
    }

    /** Buttons side by side, sharing the width. */
    fun row(vararg items: Pair<String, () -> Unit>) {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        items.forEachIndexed { i, (s, click) ->
            val b = plainButton(s, false)
            tapped(b, s, click)
            r.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
                if (i > 0) it.marginStart = dp(8)
            })
        }
        box.addView(r, full(8))
    }

    /** A problem on the left, its Fix button on the right. */
    fun fixRow(s: String, onClick: () -> Unit) {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(act)
        t.text = s
        t.setTextColor(Theme.alertText)
        t.textSize = 15f
        r.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val b = plainButton("Fix", false)
        b.background = rounded(Color.WHITE, 14, Hex.POINTED).apply { setStroke(dp(3), Theme.alertText) }
        b.setTextColor(Theme.alert)
        b.typeface = Fonts.bold
        b.contentDescription = "Fix: $s"
        b.setOnClickListener { onClick() }
        r.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginStart = dp(12) })
        box.addView(r, full(6))
    }

    /** One choice out of a few; they go onto a second line rather than being cut off. */
    fun <T> chips(items: List<Pair<T, CharSequence>>, selected: T, describe: (T) -> String? = { null }, onPick: (T) -> Unit) {
        val r = Wrap(act, dp(8))
        for ((value, s) in items) {
            val b = plainButton(s, false)
            b.minWidth = dp(56)
            b.minimumWidth = b.minWidth
            describe(value)?.let { b.contentDescription = it }
            if (value == selected) {
                b.background = outlined(Theme.accent, 16, style = Hex.POINTED)
                b.setTextColor(Theme.onAccent)
            } else if (tinted) Theme.buttonFill(back).let { b.background = pressable(outlined(it, 16, style = Hex.POINTED).tint(it), Theme.ink(it)) }
            b.setOnClickListener { onPick(value) }
            r.addView(b)
        }
        box.addView(r, full(6))
    }

    /** The repeat buttons on one line, and the days under them unless it rings once. */
    fun repeatButtons(pick: RepeatPick, once: Boolean, redraw: () -> Unit) {
        val items = listOfNotNull(
            (RepeatPick.ONCE to "Once").takeIf { once }, RepeatPick.WEEKDAYS to "Weekdays", RepeatPick.WEEKENDS to "Weekends",
            RepeatPick.DAILY to "Every day", RepeatPick.CHOSEN to "Chosen"
        )
        val r = hrow(6)
        for ((value, words) in items) {
            val b = plainButton(words, false)
            b.minWidth = 0
            b.minimumWidth = 0
            b.maxLines = 1
            b.textSize = 12f
        // Wide letters or large phone text get smaller, never cut off.
        b.setAutoSizeTextTypeUniformWithConfiguration(7, 12, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            b.setPadding(dp(2), 0, dp(2), 0)
            if (value == pick.selected) {
                b.background = outlined(Theme.accent, 16, style = Hex.POINTED)
                b.setTextColor(Theme.onAccent)
            } else if (tinted) Theme.buttonFill(back).let { b.background = pressable(outlined(it, 16, style = Hex.POINTED).tint(it), Theme.ink(it)) }
            b.setOnClickListener {
                pick.pick(value)
                redraw()
            }
            // Longer words get more of the line.
            r.addView(b, LinearLayout.LayoutParams(0, dp(48), words.length + 5f).also { it.marginStart = dp(1); it.marginEnd = dp(1) })
        }
        if (!pick.once) weekdays(pick.days) {
            pick.toggle(it)
            redraw()
        }
    }

    /** [calm]: off is the normal state, so it is grey instead of red. */
    fun switch(s: String, checked: Boolean, calm: Boolean = false, onChange: (Boolean) -> Unit) {
        val w = HexSwitch(act, this, false)
        w.calm = calm
        w.text = s
        w.setTextColor(Theme.fit(Theme.text, back))
        w.textSize = 15f
        w.background = frame()
        w.maxLines = Int.MAX_VALUE
        w.ellipsize = null
        w.isChecked = checked
        w.setPadding(dp(14), dp(10), dp(14), dp(10))
        w.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.addView(w, full(8))
    }

    /** [slim]: for long lists, a low row whose words get nearly all of its width. */
    fun check(s: String, checked: Boolean, slim: Boolean = false, onChange: (Boolean) -> Unit): CheckBox {
        val w = CheckBox(act)
        w.text = s
        w.maxLines = Int.MAX_VALUE
        w.ellipsize = null
        w.setTextColor(Theme.fit(Theme.text, back))
        val size = dp(if (slim) 20 else 28)
        val states = android.graphics.drawable.StateListDrawable()
        // The box keeps its distance from the border round the line.
        fun away(t: Tick) = android.graphics.drawable.InsetDrawable(t, dp(if (slim) 2 else 12), 0, 0, 0)
        states.addState(intArrayOf(android.R.attr.state_checked), away(Tick(true, Theme.accent, Theme.onAccent, Theme.onAccent, size)))
        states.addState(intArrayOf(), away(Tick(false, Theme.bg, Theme.fineLine, Theme.onAccent, size)))
        w.buttonTintList = null
        // Clear of the border.
        w.buttonDrawable = android.graphics.drawable.InsetDrawable(states, dp(if (slim) 8 else 10), 0, 0, 0)
        w.isChecked = checked
        w.background = frame(8)
        if (slim) {
            w.textSize = 15f
            w.minHeight = dp(36)
            w.minimumHeight = dp(36)
            w.setPadding(dp(8), dp(4), dp(8), dp(4))
        } else w.setPadding(dp(10), dp(8), dp(14), dp(8))
        w.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.addView(w, full(if (slim) 0 else 6))
        return w
    }

    fun space(h: Int) = box.addView(View(act), LinearLayout.LayoutParams(1, dp(h)))

    /** A pop-up in the app's own colors. [build] can redraw it by calling the function it is given. */
    fun sheet(title: String, centered: Boolean = false, tests: Boolean = true, build: Ui.(Dialog, () -> Unit) -> Unit): Dialog {
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val inner = LinearLayout(act)
        inner.orientation = LinearLayout.VERTICAL
        inner.setPadding(dp(20), dp(16), dp(20), dp(20))
        val scroll = ScrollView(act)
        scroll.softEdges()
        scroll.addView(inner)
        // Closing a pop-up ends whatever it was testing. Without [tests] it holds none.
        if (tests) scroll.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) {
                act.window.decorView.post { Testing.stop(act, "its pop-up was closed") }
            }
        })
        fun redraw() {
            inner.removeAllViews()
            scroll.background = rounded(Theme.surface, 30, if (centered) Hex.CUT else Hex.SHEET).apply {
                setStroke(dp(3), Theme.thickLine)
            }
            val ui = Ui(act, inner, Theme.surface)
            ui.text(title, Theme.text, 19f, true).gravity = Gravity.CENTER
            ui.build(d) { redraw() }
            Fonts.dress(inner)
        }
        redraw()
        Fonts.keep(scroll)
        d.setContentView(scroll)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.window?.setGravity(if (centered) Gravity.CENTER else Gravity.BOTTOM)
        @Suppress("DEPRECATION")
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        d.show()
        d.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        return d
    }

    /** [rich]: bold, italics and underlining stay, see [Rich]. */
    fun field(current: String, hint: String = "", lines: Boolean = false, rich: Boolean = false): EditText {
        val input = if (rich) RichText(act) else EditText(act)
        input.inputType = if (lines) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        if (lines) input.gravity = Gravity.TOP
        input.setText(if (rich) Rich.show(current) else current)
        input.setSelection(input.text.length)
        input.hint = hint
        input.setTextColor(Theme.ink(Theme.field))
        input.setHintTextColor(Theme.fit(Theme.dim, Theme.field))
        input.highlightColor = Theme.accent and 0x66FFFFFF
        if (Build.VERSION.SDK_INT >= 29) input.textCursorDrawable?.setTint(Theme.ink(Theme.field))
        input.background = outlined(Theme.field, 12, fine = true)
        input.setPadding(dp(14), dp(12), dp(14), dp(12))
        box.addView(input, full(10))
        return input
    }

    /** One of a few words on a wheel. */
    fun askWords(title: String, words: List<String>, current: Int, onOk: (Int) -> Unit) {
        var at = current.coerceIn(0, words.size - 1)
        sheet(title, tests = false) { d, _ ->
            wheel(columns(), words.size, at, false, title, { words[it] }) { at = it }
            pictureRow(Choice(0, "Confirm", main = true) {
                d.dismiss()
                onOk(at)
            }, high = 56)
        }
    }

    /** The X that shuts a pop-up without doing anything. */
    fun closeButton(d: Dialog, what: String = "Cancel") = wideButton(R.drawable.ic_close, "", what) { d.dismiss() }

    internal fun buttonsUnder(d: Dialog, ok: String, onOk: () -> Unit) {
        pictureRow(
            Choice(0, "Cancel") { d.dismiss() },
            Choice(0, ok, main = true) {
                d.dismiss()
                onOk()
            }, high = 56
        )
    }

    fun askText(title: String, current: String, lines: Boolean = false, rich: Boolean = false, onOk: (String) -> Unit) {
        sheet(title) { d, _ ->
            val input = field(current, lines = lines, rich = rich)
            buttonsUnder(d, "Save") { onOk((if (rich) Rich.of(input.text) else input.text.toString()).trim()) }
        }
    }

    /** A wheel in [row], as wide as its share. */
    fun wheel(
        row: LinearLayout, count: Int, initial: Int, wraps: Boolean, name: String,
        label: (Int) -> String, onType: (() -> Unit)? = null, onChange: (Int) -> Unit
    ): WheelView {
        val w = WheelView(act, count, initial, wraps, Theme.fit(Theme.text, back), Theme.raised and 0x66FFFFFF, label, onType, onChange)
        w.contentDescription = name
        row.addView(w, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
            it.marginStart = dp(4)
            it.marginEnd = dp(4)
        })
        return w
    }

    fun columns(): LinearLayout {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        box.addView(r, full(12))
        return r
    }

    private fun typeNumber(title: String, current: Int, onOk: (Int) -> Unit) {
        sheet(title) { d, _ ->
            val input = field(current.toString())
            input.inputType = InputType.TYPE_CLASS_NUMBER
            input.gravity = Gravity.CENTER
            buttonsUnder(d, "OK") { input.text.toString().toIntOrNull()?.let(onOk) }
        }
    }

    fun askNumber(
        title: String, current: Int, min: Int, max: Int, presets: List<Int> = emptyList(), show: (Int) -> String = { it.toString() }, ok: String = "Save",
        best: Int? = null, bestWord: String = "Best", onOk: (Int) -> Unit
    ) {
        var v = current.coerceIn(min, max)
        sheet(title) { d, redraw ->
            fun set(n: Int) {
                v = n.coerceIn(min, max)
                redraw()
            }
            val w = wheel(columns(), max - min + 1, v - min, false, title, { show(it + min) }, {
                typeNumber(title, v) { set(it) }
            }) { v = it + min }
            if (best != null) {
                w.mark = best - min
                w.markWord = bestWord
                w.markColor = Theme.fit(Theme.good, back)
            }
            if (presets.isNotEmpty()) chips(presets.map { it to show(it) }, v) { set(it) }
            buttonsUnder(d, ok) { onOk(v) }
        }
    }

    /**
     * Up to 30 days, hours and minutes on three wheels; two taps confirm. [custom] adds a button "Custom" over them; with
     * [taken] that is another button already, so it can't be tapped.
     */
    fun askDays(title: String, now: Int, taken: Boolean = false, isCustom: Boolean = false, custom: (() -> Unit)? = null, onOk: (Int) -> Unit): Dialog {
        var days = (now / 1440).coerceAtMost(30)
        var hours = now / 60 % 24
        var minutes = now % 60
        return sheet(title) { d, _ ->
            if (custom != null) {
                val b = plainButton(if (taken) "Custom: only one button can be" else CUSTOM, false)
                if (isCustom) {
                    b.background = pressable(outlined(Theme.accent, 16, style = Hex.POINTED), Theme.onAccent)
                    b.setTextColor(Theme.onAccent)
                }
                b.isSelected = isCustom
                b.isEnabled = !taken
                b.alpha = if (taken) 0.4f else 1f
                if (!taken) b.setOnClickListener {
                    d.dismiss()
                    custom()
                }
                box.addView(b, full(8))
            }
            val r = columns()
            fun total() = days * 1440 + hours * 60 + minutes
            var ok: Button? = null
            // No time at all can't be confirmed.
            fun check() {
                val b = ok ?: return
                if (b.isEnabled == total() > 0) return
                usable(b, total() > 0)
                b.twice(b.isEnabled)
            }
            wheel(r, 31, days, false, "Days", { "$it d" }) { days = it; check() }
            wheel(r, 24, hours, true, "Hours", { "$it h" }) { hours = it; check() }
            wheel(r, 60, minutes, true, "Minutes", { "$it m" }) { minutes = it; check() }
            val b = button("Confirm", true) {}
            ok = b
            twice(b, "Tap again") {
                if (total() > 0) {
                    d.dismiss()
                    onOk(total())
                }
            }
            wideButton(R.drawable.ic_close, "Cancel") { d.dismiss() }
        }
    }

    /** Up to 12 hours and some minutes, on two wheels. */
    fun askSpan(title: String, hours: Int, minutes: Int, onOk: (Int, Int) -> Unit) {
        var h = hours
        var m = minutes
        sheet(title) { d, _ ->
            val r = columns()
            wheel(r, 13, h, false, "Hours", { "$it h" }) { h = it }
            wheel(r, 60, m, true, "Minutes", { "$it m" }) { m = it }
            buttonsUnder(d, "Confirm") { onOk(h, m) }
        }
    }

    /**
     * The length of a gap: two rows of quick buttons over a wheel. One tap on a button turns the wheel there,
     * two taps change the button itself, for every gap of every loadout.
     */
    fun askGap(title: String, current: Int, min: Int, max: Int, onOk: (Int) -> Unit) {
        val prefs = Prefs(act)
        var v = current.coerceIn(min, max)
        sheet(title, centered = true) { d, redraw ->
            val times = prefs.quickTimes
            var r = LinearLayout(act)
            val buttons = times.mapIndexed { i, n ->
                if (i % 5 == 0) {
                    r = LinearLayout(act)
                    r.gravity = Gravity.CENTER
                    box.addView(r, full(if (i == 0) 10 else 6))
                }
                val b = plainButton(if (n < 60) "$n\nmin" else "${n / 60} h" + if (n % 60 > 0) "\n${n % 60} min" else "", false)
                b.setPadding(0, 0, 0, 0)
                b.minWidth = 0
                b.minimumWidth = 0
                b.contentDescription = hoursText(n)
                r.addView(b, LinearLayout.LayoutParams(0, dp(58), 1f).also {
                    it.marginStart = dp(3)
                    it.marginEnd = dp(3)
                })
                b
            }
            val taps = ArrayList<TwoTaps>()
            fun paint() {
                buttons.forEachIndexed { i, b ->
                    val on = times[i] == v
                    val fill = if (on) Theme.accent else Theme.buttonFill(back)
                    b.background = outlined(fill, 16, style = Hex.POINTED)
                    b.setTextColor(if (on) Theme.onAccent else Theme.ink(fill))
                }
                for (t in taps) t.show()
            }
            val wheel = wheel(columns(), max - min + 1, v - min, false, title, { hoursText(it + min) }, {
                typeNumber("$title (minutes)", v) {
                    v = it.coerceIn(min, max)
                    redraw()
                }
            }) {
                v = it + min
                paint()
            }
            paint()
            buttons.forEachIndexed { i, b ->
                taps.add(TwoTaps(b, {
                    v = times[i].coerceIn(min, max)
                    wheel.value = v - min
                    paint()
                }) {
                    askNumber("Change this button (minutes)", times[i], min, max, show = { hoursText(it) }) { n ->
                        prefs.quickTimes = times.mapIndexed { j, x -> if (i == j) n else x }
                        v = n
                        redraw()
                    }
                })
            }
            buttonsUnder(d, "Save") { onOk(v) }
        }
    }

    /** Hour, minute and AM/PM wheels, as in other clock apps. */
    fun timeWheels(minutes: Int, onChange: (Int) -> Unit) {
        var h = minutes / 60
        var m = minutes % 60
        val r = columns()
        lateinit var hour: WheelView
        lateinit var minute: WheelView
        fun told() = onChange(h * 60 + m)
        hour = wheel(r, 12, h % 12, true, "Hour", { Hours.word(it) }, {
            typeNumber(if (Hours.zero) "Hour (0 to 11)" else "Hour (1 to 12)", Hours.word(h).toInt()) {
                h = (it % 12) + (if (h >= 12) 12 else 0)
                hour.value = h % 12
                told()
            }
        }) { h = it + (if (h >= 12) 12 else 0); told() }
        minute = wheel(r, 60, m, true, "Minute", { (if (it < 10) "0" else "") + it }, {
            typeNumber("Minute (0 to 59)", m) {
                m = it.coerceIn(0, 59)
                minute.value = m
                told()
            }
        }) { m = it; told() }
        val half = wheel(r, 2, h / 12, false, "AM or PM", { if (it == 0) "AM" else "PM" }) { h = h % 12 + it * 12; told() }
        // Sliding the hour past 12 changes AM and PM, as a clock does, and shows that it did.
        hour.onAround = { passed ->
            if (passed % 2 != 0) {
                h = (h + 12) % 24
                half.turnTo(h / 12)
                half.flash()
                told()
            }
        }
    }

    fun askTime(minutes: Int, title: String = "Pick a time", onOk: (Int) -> Unit) {
        var picked = minutes
        sheet(title) { d, _ ->
            timeWheels(picked) { picked = it }
            buttonsUnder(d, "Set time") { onOk(picked) }
        }
    }

    /** A month at a time, in the app's colors. */
    fun askDate(current: Long, onOk: (Long) -> Unit) {
        val chosen = Calendar.getInstance().also { it.timeInMillis = current }
        val month = (chosen.clone() as Calendar).also { it.set(Calendar.DAY_OF_MONTH, 1) }
        sheet("Pick a date") { d, redraw ->
            row(
                "\u2039" to { month.add(Calendar.MONTH, -1); redraw() },
                "\u203A" to { month.add(Calendar.MONTH, 1); redraw() }
            )
            (box.getChildAt(box.childCount - 1) as LinearLayout).let {
                it.getChildAt(0).contentDescription = "Month before"
                it.getChildAt(1).contentDescription = "Month after"
            }
            text(SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(month.time), Theme.text, 17f, true)
                .gravity = Gravity.CENTER
            val blank = month.get(Calendar.DAY_OF_WEEK) - 1
            val days = month.getActualMaximum(Calendar.DAY_OF_MONTH)
            val cells = listOf("S", "M", "T", "W", "T", "F", "S") + List(blank) { "" } + (1..days).map { it.toString() }
            for (week in cells.chunked(7)) {
                val r = LinearLayout(act)
                for (i in 0 until 7) {
                    val s = week.getOrElse(i) { "" }
                    val t = TextView(act)
                    t.text = s
                    t.textSize = 16f
                    t.gravity = Gravity.CENTER
                    val day = s.toIntOrNull()
                    val picked = day != null && day == chosen.get(Calendar.DAY_OF_MONTH) &&
                        month.get(Calendar.MONTH) == chosen.get(Calendar.MONTH) &&
                        month.get(Calendar.YEAR) == chosen.get(Calendar.YEAR)
                    t.setTextColor(if (picked) Theme.onAccent else Theme.fit(if (day == null) Theme.dim else Theme.text, back))
                    if (picked) t.background = rounded(Theme.accent, 12, Hex.REGULAR).apply { setStroke(dp(3), Theme.onAccent) }
                    else if (day != null) t.background = frame(12, Hex.REGULAR)
                    if (day != null) t.setOnClickListener {
                        val c = month.clone() as Calendar
                        c.set(Calendar.DAY_OF_MONTH, day)
                        d.dismiss()
                        onOk(c.timeInMillis)
                    }
                    r.addView(t, LinearLayout.LayoutParams(0, dp(44), 1f))
                }
                box.addView(r, full())
            }
            closeButton(d)
        }
    }

    fun pick(title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
        sheet(title) { d, _ ->
            labels.forEachIndexed { i, s ->
                button(s, i == checked) {
                    d.dismiss()
                    onPick(i)
                }
            }
            closeButton(d)
        }
    }

    fun confirm(message: String, yes: String, onYes: () -> Unit): Dialog = sheet(message) { d, _ -> buttonsUnder(d, yes, onYes) }
}

fun clockText(minutes: Int): String {
    val h24 = minutes / 60
    val m = minutes % 60
    return Hours.word(h24) + ":" + (if (m < 10) "0" else "") + m + " " + (if (h24 >= 12) "PM" else "AM")
}
