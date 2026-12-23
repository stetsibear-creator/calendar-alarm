package com.fatherman.calendaralarm

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Building blocks shared by every screen, in the style of his "Dream alarm" page. */
class Ui(val act: Activity, val box: LinearLayout, val back: Int = Theme.bg) {

    fun dp(v: Int): Int = (v * act.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Int = 14) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun full(top: Int = 0) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
    ).also { it.topMargin = dp(top) }

    /** A rounded panel. */
    fun card(build: Ui.() -> Unit) {
        val inner = LinearLayout(act)
        inner.orientation = LinearLayout.VERTICAL
        inner.background = rounded(Theme.surface, 18).also { it.setStroke(dp(1), Theme.raised) }
        inner.setPadding(dp(14), dp(12), dp(14), dp(14))
        box.addView(inner, full(12))
        Ui(act, inner, Theme.surface).build()
    }

    /** A panel that opens and closes when its title is tapped. */
    fun section(title: String, open: MutableSet<String>, redraw: () -> Unit, build: Ui.() -> Unit) = card {
        val isOpen = title in open
        val head = text((if (isOpen) "▾  " else "▸  ") + title, Theme.text, 17f, true)
        head.setPadding(0, dp(6), 0, dp(6))
        head.setOnClickListener {
            if (!open.remove(title)) open.add(title)
            redraw()
        }
        if (isOpen) build()
    }

    fun text(s: String, color: Int = Theme.text, size: Float = 15f, bold: Boolean = false): TextView {
        val t = TextView(act)
        t.text = s
        t.setTextColor(Theme.fit(color, back))
        t.textSize = size
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        t.setPadding(0, dp(3), 0, dp(3))
        box.addView(t, full())
        return t
    }

    fun note(s: String) = text(s, Theme.dim, 13f)

    fun label(s: String) = text(s, Theme.dim, 13f, true).also { it.setPadding(0, dp(10), 0, dp(2)) }

    fun button(s: String, main: Boolean = false, onClick: () -> Unit): Button {
        val b = plainButton(s, main)
        b.setOnClickListener { onClick() }
        box.addView(b, full(8))
        return b
    }

    fun plainButton(s: String, main: Boolean): Button {
        val b = Button(act)
        b.text = s
        b.isAllCaps = false
        b.textSize = if (main) 18f else 15f
        b.setTextColor(if (main) Theme.onAccent else Theme.ink(Theme.raised))
        b.background = rounded(if (main) Theme.accent else Theme.raised)
        b.stateListAnimator = null
        b.minHeight = dp(if (main) 56 else 46)
        b.minimumHeight = b.minHeight
        b.setPadding(dp(12), dp(6), dp(12), dp(6))
        return b
    }

    /** Buttons side by side, sharing the width. */
    fun row(vararg items: Pair<String, () -> Unit>) {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        items.forEachIndexed { i, (s, click) ->
            val b = plainButton(s, false)
            b.setOnClickListener { click() }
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
        b.background = rounded(Color.WHITE)
        b.setTextColor(Theme.alert)
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        b.contentDescription = "Fix: $s"
        b.setOnClickListener { onClick() }
        r.addView(b, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(r, full(6))
    }

    /** One choice out of a few; the list scrolls sideways if it does not fit. */
    fun <T> chips(items: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        for ((value, s) in items) {
            val b = plainButton(s, false)
            b.minWidth = dp(56)
            b.minimumWidth = b.minWidth
            if (value == selected) {
                b.background = rounded(Theme.accent)
                b.setTextColor(Theme.onAccent)
            }
            b.setOnClickListener { onPick(value) }
            r.addView(b, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).also { it.marginEnd = dp(8) })
        }
        val sc = HorizontalScrollView(act)
        sc.isHorizontalScrollBarEnabled = false
        sc.addView(r)
        box.addView(sc, full(6))
    }

    fun switch(s: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val w = Switch(act)
        w.text = s
        w.setTextColor(Theme.fit(Theme.text, back))
        w.textSize = 15f
        w.isChecked = checked
        w.thumbTintList = states(Theme.accent, Theme.fit(Theme.dim, back))
        w.trackTintList = states(Theme.accent, Theme.raised)
        w.setPadding(0, dp(8), 0, dp(8))
        w.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.addView(w, full())
    }

    fun check(s: String, checked: Boolean, onChange: (Boolean) -> Unit): CheckBox {
        val w = CheckBox(act)
        w.text = s
        w.setTextColor(Theme.fit(Theme.text, back))
        w.buttonTintList = states(Theme.fit(Theme.accent, back), Theme.fit(Theme.dim, back))
        w.isChecked = checked
        w.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.addView(w, full())
        return w
    }

    private fun states(on: Int, off: Int) = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(on, off)
    )

    fun space(h: Int) = box.addView(View(act), LinearLayout.LayoutParams(1, dp(h)))

    /** A pop-up in the app's own colors. [build] can redraw it by calling the function it is given. */
    fun sheet(title: String, build: Ui.(Dialog, () -> Unit) -> Unit): Dialog {
        val d = Dialog(act)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val inner = LinearLayout(act)
        inner.orientation = LinearLayout.VERTICAL
        inner.setPadding(dp(20), dp(16), dp(20), dp(20))
        val scroll = ScrollView(act)
        scroll.addView(inner)
        fun redraw() {
            inner.removeAllViews()
            scroll.background = rounded(Theme.surface, 24).also { it.setStroke(dp(1), Theme.raised) }
            val ui = Ui(act, inner, Theme.surface)
            ui.text(title, Theme.text, 19f, true).gravity = Gravity.CENTER
            ui.build(d) { redraw() }
        }
        redraw()
        d.setContentView(scroll)
        d.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        d.show()
        d.window?.setLayout((act.resources.displayMetrics.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        return d
    }

    fun field(current: String, hint: String = "", lines: Boolean = false): EditText {
        val input = EditText(act)
        input.inputType = if (lines) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        if (lines) input.gravity = Gravity.TOP
        input.setText(current)
        input.setSelection(input.text.length)
        input.hint = hint
        input.setTextColor(Theme.ink(Theme.raised))
        input.setHintTextColor(Theme.fit(Theme.dim, Theme.raised))
        input.highlightColor = Theme.accent and 0x66FFFFFF
        if (Build.VERSION.SDK_INT >= 29) input.textCursorDrawable?.setTint(Theme.ink(Theme.raised))
        input.background = rounded(Theme.raised, 12)
        input.setPadding(dp(14), dp(12), dp(14), dp(12))
        box.addView(input, full(10))
        return input
    }

    private fun buttonsUnder(d: Dialog, ok: String, onOk: () -> Unit) = row(
        "Cancel" to { d.dismiss() },
        ok to {
            d.dismiss()
            onOk()
        }
    )

    fun askText(title: String, current: String, lines: Boolean = false, onOk: (String) -> Unit) {
        sheet(title) { d, _ ->
            val input = field(current, lines = lines)
            buttonsUnder(d, "Save") { onOk(input.text.toString().trim()) }
        }
    }

    /** One column of a picker: a bigger button, the value, a smaller button. */
    private fun wheel(row: LinearLayout, value: String, up: () -> Unit, down: () -> Unit, name: String, onType: (() -> Unit)? = null) {
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        fun step(label: String, what: String, click: () -> Unit) {
            val b = plainButton(label, false)
            b.textSize = 22f
            b.contentDescription = "$what $name"
            b.setOnClickListener { click() }
            col.addView(b, full(0))
        }
        step("+", "More", up)
        val t = TextView(act)
        t.text = value
        t.setTextColor(Theme.fit(Theme.text, back))
        t.textSize = 40f
        t.gravity = Gravity.CENTER
        t.setPadding(0, dp(8), 0, dp(8))
        if (onType != null) t.setOnClickListener { onType() }
        col.addView(t, full(0))
        step("\u2212", "Less", down)
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
            it.marginStart = dp(5)
            it.marginEnd = dp(5)
        })
    }

    private fun columns(): LinearLayout {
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

    fun askNumber(title: String, current: Int, min: Int, max: Int, presets: List<Int> = emptyList(), onOk: (Int) -> Unit) {
        var v = current.coerceIn(min, max)
        sheet(title) { d, redraw ->
            val r = columns()
            fun set(n: Int) {
                v = n.coerceIn(min, max)
                redraw()
            }
            wheel(r, v.toString(), { set(v + 1) }, { set(v - 1) }, "by one") {
                typeNumber(title, v) { set(it) }
            }
            wheel(r, "5", { set(v + 5) }, { set(v - 5) }, "by five")
            if (presets.isNotEmpty()) chips(presets.map { it to it.toString() }, v) { set(it) }
            note("Tap the big number to type it.").gravity = Gravity.CENTER
            buttonsUnder(d, "Save") { onOk(v) }
        }
    }

    fun askTime(minutes: Int, title: String = "Pick a time", onOk: (Int) -> Unit) {
        var h = minutes / 60
        var m = minutes % 60
        sheet(title) { d, redraw ->
            val r = columns()
            val h12 = if (h % 12 == 0) 12 else h % 12
            wheel(r, h12.toString(), { h = (h + 1) % 24; redraw() }, { h = (h + 23) % 24; redraw() }, "hour") {
                typeNumber("Hour (1 to 12)", h12) { h = (it % 12) + (if (h >= 12) 12 else 0); redraw() }
            }
            wheel(r, (if (m < 10) "0" else "") + m, { m = (m / 5 * 5 + 5) % 60; redraw() }, { m = ((m + 59) / 5 * 5 + 55) % 60; redraw() }, "minute") {
                typeNumber("Minute (0 to 59)", m) { m = it.coerceIn(0, 59); redraw() }
            }
            wheel(r, if (h >= 12) "PM" else "AM", { h = (h + 12) % 24; redraw() }, { h = (h + 12) % 24; redraw() }, "half of day")
            note("Tap a big number to type it.").gravity = Gravity.CENTER
            buttonsUnder(d, "Set time") { onOk(h * 60 + m) }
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
                    if (picked) t.background = rounded(Theme.accent, 12)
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
            button("Cancel") { d.dismiss() }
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
            button("Cancel") { d.dismiss() }
        }
    }

    fun confirm(message: String, yes: String, onYes: () -> Unit) {
        sheet(message) { d, _ -> buttonsUnder(d, yes, onYes) }
    }
}

fun clockText(minutes: Int): String {
    val h24 = minutes / 60
    val m = minutes % 60
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return h12.toString() + ":" + (if (m < 10) "0" else "") + m + " " + (if (h24 >= 12) "PM" else "AM")
}
