package com.fatherman.calendaralarm

import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Colors and building blocks shared by every screen, in the style of his "Dream alarm" page. */
object Theme {
    val bg = Color.parseColor("#0B1020")
    val surface = Color.parseColor("#141B33")
    val raised = Color.parseColor("#222C50")
    val accent = Color.parseColor("#7F8CFF")
    val text = Color.parseColor("#E8ECFF")
    val dim = Color.parseColor("#98A2CC")
    val good = Color.parseColor("#8FE3B0")
    val warn = Color.parseColor("#FFC98A")
    val bad = Color.parseColor("#FF9E94")
    val alert = Color.parseColor("#8E1524")
    val alertText = Color.parseColor("#FFD6DA")
}

class Ui(val act: Activity, val box: LinearLayout) {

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
        inner.background = rounded(Theme.surface, 18)
        inner.setPadding(dp(14), dp(12), dp(14), dp(14))
        box.addView(inner, full(12))
        Ui(act, inner).build()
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
        t.setTextColor(color)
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
        b.setTextColor(if (main) Theme.bg else Theme.text)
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
                b.setTextColor(Theme.bg)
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
        w.setTextColor(Theme.text)
        w.textSize = 15f
        w.isChecked = checked
        w.setPadding(0, dp(8), 0, dp(8))
        w.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.addView(w, full())
    }

    fun check(s: String, checked: Boolean, onChange: (Boolean) -> Unit): CheckBox {
        val w = CheckBox(act)
        w.text = s
        w.setTextColor(Theme.text)
        w.isChecked = checked
        w.setOnCheckedChangeListener { _, v -> onChange(v) }
        box.addView(w, full())
        return w
    }

    fun space(h: Int) = box.addView(View(act), LinearLayout.LayoutParams(1, dp(h)))

    fun askText(title: String, current: String, lines: Boolean = false, number: Boolean = false, onOk: (String) -> Unit) {
        val input = EditText(act)
        input.inputType = when {
            number -> InputType.TYPE_CLASS_NUMBER
            lines -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        if (lines) input.gravity = Gravity.TOP
        input.setText(current)
        input.setSelection(input.text.length)
        AlertDialog.Builder(act)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Save") { _, _ -> onOk(input.text.toString().trim()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun askNumber(title: String, current: Int, min: Int, max: Int, onOk: (Int) -> Unit) =
        askText(title, current.toString(), number = true) { s -> s.toIntOrNull()?.let { onOk(it.coerceIn(min, max)) } }

    fun askTime(minutes: Int, onOk: (Int) -> Unit) =
        TimePickerDialog(act, { _, h, m -> onOk(h * 60 + m) }, minutes / 60, minutes % 60, false).show()

    fun pick(title: String, labels: List<String>, checked: Int, onPick: (Int) -> Unit) {
        AlertDialog.Builder(act)
            .setTitle(title)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { d, which ->
                d.dismiss()
                onPick(which)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun confirm(message: String, yes: String, onYes: () -> Unit) {
        AlertDialog.Builder(act)
            .setMessage(message)
            .setPositiveButton(yes) { _, _ -> onYes() }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

fun clockText(minutes: Int): String {
    val h24 = minutes / 60
    val m = minutes % 60
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return h12.toString() + ":" + (if (m < 10) "0" else "") + m + " " + (if (h24 >= 12) "PM" else "AM")
}
