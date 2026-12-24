package com.fatherman.calendaralarm

import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import java.util.UUID

/** Pieces several screens share. */

/** One row of a timeline: the clock time on the left, what happens on the right. */
fun Ui.line(left: String, right: String, under: String = "", onClick: (() -> Unit)? = null) {
    val r = LinearLayout(act)
    r.orientation = LinearLayout.HORIZONTAL
    r.gravity = Gravity.CENTER_VERTICAL
    r.setPadding(0, dp(7), 0, dp(7))
    val t = TextView(act)
    t.text = left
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
    if (onClick != null) r.setOnClickListener { onClick() }
    box.addView(r, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
}

/** A panel with a title that opens and closes; [key] keeps two panels with one title apart. */
fun Ui.fold(key: String, title: String, under: String, open: MutableSet<String>, redraw: () -> Unit, build: Ui.() -> Unit) = card {
    foldHead(key, title, under, open, redraw)
    if (key in open) build()
}

/** The same, inside another panel. */
fun Ui.subfold(key: String, title: String, open: MutableSet<String>, redraw: () -> Unit, build: Ui.() -> Unit) = innerCard {
    foldHead(key, title, "", open, redraw)
    if (key in open) build()
}

private fun Ui.foldHead(key: String, title: String, under: String, open: MutableSet<String>, redraw: () -> Unit) {
    val r = hrow()
    r.minimumHeight = dp(40)
    val col = vcolumn(r)
    col.addView(label2(title, 17f))
    if (under.isNotEmpty()) col.addView(label2(under, 13f, Theme.dim))
    r.addView(label2(if (key in open) "\u25BE" else "\u25B8", 20f, Theme.dim))
    r.setOnClickListener {
        if (!open.remove(key)) open.add(key)
        redraw()
    }
}

fun Ui.puzzleButton(label: String, current: String, onPick: (String) -> Unit) =
    setting(label, Puzzles.name(current)) {
        pick("Puzzle", Puzzles.names.map { it.second }, Puzzles.names.indexOfFirst { it.first == current }) {
            onPick(Puzzles.names[it].first)
        }
    }

fun Ui.readButton(current: List<String>, onDone: (List<String>) -> Unit) {
    val n = Reminders.pick(Reminders.all(act), current).size
    setting("Must read before it stops", if (n == 0) "Nothing" else "$n reminder" + (if (n == 1) "" else "s")) {
        reminderList(current, onDone)
    }
}

/** The saved reminders. With [onDone] they can be ticked for an alarm; without, only edited. */
fun Ui.reminderList(current: List<String>, onDone: ((List<String>) -> Unit)?) {
    val chosen = LinkedHashSet(current)
    var category = Reminder.TODO
    var typed = ""
    sheet(if (onDone == null) "Reminders to read" else "What must be read") { d, redraw ->
        val all = Reminders.all(act)
        for ((key, name) in Reminder.categories) {
            val items = all.filter { it.category == key }
            if (items.isEmpty()) continue
            label(name.uppercase())
            for (r in items) {
                if (onDone == null) line("•", r.text) else check(r.text, r.id in chosen) {
                    if (it) chosen.add(r.id) else chosen.remove(r.id)
                }.textSize = 16f
                row(
                    "Edit" to {
                        askText("Edit reminder", r.text) { text ->
                            if (text.isNotEmpty()) Reminders.save(act, Reminders.all(act).map { if (it.id == r.id) it.copy(text = text) else it })
                            redraw()
                        }
                    },
                    "Delete" to {
                        confirm("Delete \"${r.text}\"?", "Delete") {
                            Reminders.save(act, Reminders.all(act).filter { it.id != r.id })
                            chosen.remove(r.id)
                            redraw()
                        }
                    }
                )
            }
        }
        label("NEW REMINDER")
        chips(Reminder.categories, category) {
            category = it
            redraw()
        }
        val input = field(typed, "Type it here")
        input.addTextChangedListener(afterText { typed = it })
        button("Add to the list") {
            val text = typed.trim()
            if (text.isNotEmpty()) {
                val id = UUID.randomUUID().toString().take(8)
                Reminders.save(act, Reminders.all(act) + Reminder(id, text, category))
                chosen.add(id)
                typed = ""
                redraw()
            }
        }
        button("Done", true) {
            d.dismiss()
            onDone?.invoke(Reminders.pick(Reminders.all(act), chosen).map { it.id })
        }
    }
}

fun afterText(change: (String) -> Unit) = object : android.text.TextWatcher {
    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
    override fun afterTextChanged(s: android.text.Editable?) = change(s?.toString() ?: "")
}

fun hoursText(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}
