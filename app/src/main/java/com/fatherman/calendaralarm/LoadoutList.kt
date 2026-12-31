package com.fatherman.calendaralarm

import android.text.SpannableString
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout

/** One saved setup in a list of loadouts. [used] is the one things are set as now; [edited], it was changed since. A [fixed] one is always first and can only be loaded. */
class Slot(
    val id: String, val name: String, val info: String = "", val pinned: Boolean = false,
    val used: Boolean = false, val edited: Boolean = false, val fixed: Boolean = false
)

/** What a list of loadouts can do. */
abstract class LoadoutActions {
    /** Keeps the setup of now under a name; false if that can't be, so the name stays in its box. */
    abstract fun save(name: String): Boolean
    abstract fun load(s: Slot)
    /** The setup of now takes the place of what is saved. */
    abstract fun update(s: Slot)
    abstract fun rename(s: Slot, name: String)
    abstract fun delete(s: Slot)
    abstract fun arrange(ids: List<String>)
    abstract fun pin(s: Slot, on: Boolean)
    /** Whether a name may be empty or there twice, where something else tells them apart. */
    open val anyName: Boolean get() = false
}

object LoadoutList {
    /** What is typed in the name boxes, kept while the page is drawn again. */
    internal val typed = HashMap<String, String>()

    /** "Loadouts: Work day (edited)". */
    fun title(slots: List<Slot>): String {
        val s = slots.firstOrNull { it.used } ?: return "Loadouts"
        return "Loadouts" + (if (s.name.isEmpty()) "" else ": " + s.name) + if (s.edited) " (edited)" else ""
    }
}

/**
 * Every list of loadouts in the app: save the setup of now under a name, then load, update, rename, delete, pin and drag the saved ones.
 * The Sleep tab's page has the same (loRow in index.html). [saved] is null while there is nothing to save. With [risky], loading would lose
 * something that is not saved, so it takes two taps. [words] draws what stands over the buttons, [instead] a whole row in place of the usual one.
 */
fun Ui.loadoutList(
    key: String, slots: List<Slot>, saved: Boolean?, risky: Boolean, redraw: () -> Unit, does: LoadoutActions, suggest: String = "",
    hint: String = "Name this setup", words: (Ui.(Slot, LinearLayout) -> Unit)? = null, instead: (Ui.(Slot) -> View?)? = null
) {
    fun taken(name: String, but: String = "") = !does.anyName && slots.any { it.id != but && it.name.equals(name, true) }
    fun told(s: String) = (act as? MainActivity)?.toast(s)
    val line = hrow(8)
    val hold = LinearLayout(act)
    hold.orientation = LinearLayout.VERTICAL
    line.addView(hold, LinearLayout.LayoutParams(0, -2, 1f))
    val input = Ui(act, hold, back).field(LoadoutList.typed[key] ?: suggest, hint)
    (input.layoutParams as LinearLayout.LayoutParams).topMargin = 0
    input.addTextChangedListener(afterText { LoadoutList.typed[key] = it })
    val b = plainButton("Save", true)
    twice(b, "Confirm") {
        val name = input.text.toString().trim().ifEmpty {
            if (does.anyName) "" else generateSequence(slots.size + 1) { it + 1 }.map { "Loadout $it" }.first { !taken(it) }
        }
        if (taken(name)) told("That name is used. Pick another, or tap Update on it")
        else if (does.save(name)) {
            LoadoutList.typed.remove(key)
            act.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
            redraw()
        }
    }
    line.addView(b, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(8) })
    if (saved != null) text("", Theme.text, 12.5f).text = SpannableString("Status: " + if (saved) "Saved" else "Unsaved").also {
        it.setSpan(ForegroundColorSpan(Theme.fit(if (saved) Theme.good else Theme.bad, back)), 8, it.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
    if (slots.isEmpty()) note("None saved yet")

    fun Ui.row(s: Slot, into: LinearLayout) {
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        into.addView(col, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(if (s.fixed) 2 else 6) })
        val top = LinearLayout(act)
        top.gravity = android.view.Gravity.CENTER_VERTICAL
        col.addView(top, LinearLayout.LayoutParams(-1, -2))
        if (words != null) words(s, top)
        else {
            val told = vcolumn(top)
            told.setPadding(dp(4), 0, dp(4), 0)
            told.addView(label2(s.name, 16f).also { it.typeface = Fonts.bold; it.includeFontPadding = false })
            val state = if (!s.used) "" else if (s.edited) "edited since loaded" else "in use"
            val more = SpannableStringBuilder(s.info)
            if (state.isNotEmpty()) {
                if (more.isNotEmpty()) more.append(" \u00B7 ")
                val from = more.length
                more.append(state)
                more.setSpan(ForegroundColorSpan(Theme.fit(if (s.edited) Theme.bad else Theme.good, Theme.buttonFill(back))), from, more.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (more.isNotEmpty()) told.addView(label2("", 12f, Theme.dim).also { it.text = more; it.includeFontPadding = false })
        }
        val pin = iconButton(if (s.pinned || s.fixed) R.drawable.ic_pin_on else R.drawable.ic_pin,
            if (s.fixed) "Always on top" else (if (s.pinned) "Unpin " else "Pin ") + s.name, if (s.pinned || s.fixed) Theme.accent else Theme.text, 38) {
            if (!s.fixed) does.pin(s, !s.pinned)
        }
        if (s.fixed) {
            pin.isClickable = false
            pin.background = null
        }
        top.addView(pin, LinearLayout.LayoutParams(dp(38), dp(38)).also { it.marginStart = dp(4) })
        val below = LinearLayout(act)
        below.isBaselineAligned = false
        col.addView(below, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
        fun wide(words: String, what: String): android.widget.Button {
            val w = plainButton(words, false)
            w.contentDescription = what + " " + s.name
            w.maxLines = 1
            w.minWidth = 0
            w.minimumWidth = 0
            w.minHeight = dp(42)
            w.minimumHeight = dp(42)
            w.setPadding(dp(6), 0, dp(6), 0)
            w.setAutoSizeTextTypeUniformWithConfiguration(9, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            below.addView(w, LinearLayout.LayoutParams(0, dp(42), 1f).also { if (below.childCount > 0) it.marginStart = dp(6) })
            return w
        }
        val load = wide("Load", "Load")
        when {
            // Nothing would change.
            s.used && !s.edited -> {
                load.text = "In use"
                load.isEnabled = false
                load.alpha = 0.55f
            }
            risky -> twice(load, "Replace?") { does.load(s) }
            else -> load.setOnClickListener { does.load(s) }
        }
        if (s.fixed) return
        twice(wide("Update", "Update"), "Overwrite?") { does.update(s) }
        fun cell() = LinearLayout.LayoutParams(dp(42), dp(42)).also { it.marginStart = dp(6) }
        below.addView(iconButton(R.drawable.ic_edit, "Rename " + s.name, Theme.text, 42) {
            askText("New name", s.name) { n ->
                if (n.isEmpty() && !does.anyName) return@askText
                if (taken(n, s.id)) told("That name is used") else does.rename(s, n)
            }
        }, cell())
        below.addView(iconButton(R.drawable.ic_trash, "Delete " + s.name, Theme.dim, 42) { does.delete(s) }, cell())
    }
    for (s in slots.filter { it.fixed }) {
        val r = hrow(6)
        r.background = frame(14, on = s.used)
        r.setPadding(dp(10), dp(8), dp(10), dp(8))
        row(s, r)
    }
    // Pinned and other ones are moved among themselves.
    val (pinned, loose) = slots.filter { !it.fixed }.partition { it.pinned }
    fun part(list: List<Slot>, whole: (List<Slot>) -> List<Slot>) {
        if (list.isNotEmpty()) dragList(list, { does.arrange(whole(it).map { s -> s.id }) }, 42, { s -> frame(14, on = s.used) }, null, instead = instead) { s, r -> row(s, r) }
    }
    part(pinned) { it + loose }
    part(loose) { pinned + it }
}
