package com.fatherman.calendaralarm

import android.view.Gravity
import android.widget.LinearLayout

/** Picking a puzzle for an alarm, with its settings, its reminders and a button to try it. */

private fun summary(ui: Ui, spec: String, lines: List<String>): String = when (Puzzles.type(spec)) {
    Puzzles.MATH -> Puzzles.levels.first { it.first == Puzzles.level(spec) }.second + " \u00B7 " +
        Puzzles.kinds.first { it.first == Puzzles.kind(spec) }.second
    Puzzles.TYPE -> {
        val n = Reminders.resolve(Reminders.all(ui.act), lines).size
        (if (n == 0) "A random saved reminder" else "$n reminder" + (if (n == 1) "" else "s")) +
            " \u00B7 " + Puzzles.modes.first { it.first == Puzzles.mode(spec) }.second
    }
    else -> ""
}

fun Ui.puzzleButton(label: String, spec: String, lines: List<String>, onDone: (String, List<String>) -> Unit) {
    // Reminders attached before they became a puzzle are still typed first.
    val extra = if (lines.isNotEmpty() && Puzzles.type(spec) != Puzzles.TYPE) "Also types its reminders first" else summary(this, spec, lines)
    setting(label, Puzzles.name(spec), extra) { puzzleSheet(label, spec, lines, onDone) }
}

private fun Ui.puzzleSheet(title: String, current: String, currentLines: List<String>, onDone: (String, List<String>) -> Unit) {
    var spec = current
    var lines = Reminders.resolve(Reminders.all(act), currentLines)
    var typed = ""
    var changed = false
    val d = sheet(title) { d, redraw ->
        fun set(new: String) {
            spec = new
            changed = true
            redraw()
        }
        chips(Puzzles.names, Puzzles.type(spec)) { if (it != Puzzles.type(spec)) set(it) }
        if (spec.isNotEmpty()) button("\u25B6  Try this puzzle", true) { tryPuzzle(spec, lines) }

        when (Puzzles.type(spec)) {
            Puzzles.MATH -> {
                val level = Puzzles.level(spec)
                val kind = Puzzles.kind(spec)
                label("LEVEL")
                chips(Puzzles.levels, level) { set(Puzzles.mathSpec(it, kind)) }
                label("TYPE OF MATH")
                chips(Puzzles.kinds, kind) { set(Puzzles.mathSpec(level, it)) }
                note("For example: " + Puzzles.math(spec).text + ". Three in a row turn it off.")
            }
            Puzzles.TYPE -> {
                val mode = Puzzles.mode(spec)
                val percent = Puzzles.mistakes(spec)
                label("ON THIS ALARM")
                if (lines.isEmpty()) note("Nothing added. It will ask for a random saved reminder.")
                for (l in lines) {
                    val r = hrow()
                    r.addView(label2("\u2022  " + l, 16f), LinearLayout.LayoutParams(0, -2, 1f))
                    r.addView(iconButton(R.drawable.ic_close, "Remove " + l, Theme.dim) {
                        lines = lines - l
                        changed = true
                        redraw()
                    }, LinearLayout.LayoutParams(dp(44), dp(44)))
                }
                val input = field(typed, "Type a reminder")
                input.addTextChangedListener(afterText { typed = it })
                row(
                    "Add to alarm" to {
                        val l = typed.trim()
                        if (Puzzles.normalize(l).isNotEmpty()) {
                            if (l !in lines) lines = lines + l
                            typed = ""
                            changed = true
                            redraw()
                        }
                    },
                    "Save for later" to {
                        val l = typed.trim()
                        if (Puzzles.normalize(l).isNotEmpty()) {
                            val all = Reminders.all(act)
                            if (all.none { it.text == l }) Reminders.save(act, all + Reminder(Reminders.newId(), l))
                            (act as? MainActivity)?.toast("Saved to the list")
                            redraw()
                        }
                    }
                )
                label("SAVED (TAP ONE TO PUT IT IN THE BOX)")
                savedReminders(redraw) {
                    typed = it.text
                    redraw()
                }
                setting("You type", Puzzles.modes.first { it.first == mode }.second) {
                    pick("You type", Puzzles.modes.map { it.second }, Puzzles.modes.indexOfFirst { it.first == mode }) {
                        set(Puzzles.typeSpec(Puzzles.modes[it].first, percent))
                    }
                }
                label("SPELLING MISTAKES ALLOWED")
                chips(Puzzles.mistakeChoices.map { it to "$it%" }, percent) { set(Puzzles.typeSpec(mode, it)) }
            }
        }
        button("Done", true) { d.dismiss() }
    }
    // Closing it any way keeps the choices.
    d.setOnDismissListener {
        if (changed) onDone(spec, if (Puzzles.type(spec) == Puzzles.TYPE) lines else emptyList())
    }
}

/** The puzzle as the alarm will show it, without anything ringing. */
private fun Ui.tryPuzzle(spec: String, lines: List<String>) {
    var views: PuzzleViews? = null
    sheet("Try it") { d, _ ->
        views?.stop()
        val holder = LinearLayout(act)
        holder.orientation = LinearLayout.VERTICAL
        box.addView(holder, LinearLayout.LayoutParams(-1, -2))
        views = PuzzleViews(act, holder, Theme.surface) {
            d.dismiss()
            (act as? MainActivity)?.toast("Solved. This would turn the alarm off.")
        }.also { it.show(spec, lines) }
        button("Close") { d.dismiss() }
    }.setOnDismissListener { views?.stop() }
}

/** The saved reminders, starred first; each part can be dragged into order. */
fun Ui.savedReminders(redraw: () -> Unit, onTap: (Reminder) -> Unit) {
    val all = Reminders.all(act)
    if (all.isEmpty()) {
        note("None saved yet.")
        return
    }
    val (starred, others) = all.partition { it.star }
    fun Ui.part(list: List<Reminder>, whole: (List<Reminder>) -> List<Reminder>) =
        dragList(list, { Reminders.save(act, whole(it)); redraw() }) { item, r ->
            val star = label2(if (item.star) "\u2605" else "\u2606", 28f, if (item.star) Theme.accent else Theme.dim)
            star.gravity = Gravity.CENTER
            star.contentDescription = (if (item.star) "Unstar " else "Star ") + item.text
            star.setOnClickListener {
                Reminders.save(act, Reminders.all(act).map { if (it.id == item.id) it.copy(star = !item.star) else it })
                redraw()
            }
            r.addView(star, LinearLayout.LayoutParams(dp(44), dp(48)))
            val words = label2(item.text, 15f)
            words.setPadding(dp(4), dp(10), 0, dp(10))
            words.setOnClickListener { onTap(item) }
            r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        }
    if (starred.isNotEmpty()) part(starred) { it + others }
    if (others.isNotEmpty()) part(others) { starred + it }
}
