package com.fatherman.calendaralarm

import android.view.Gravity
import android.widget.LinearLayout

/** Picking a puzzle for an alarm, with its settings, its reminders and a button to try it. */

private fun summary(ui: Ui, spec: String, lines: List<String>): String {
    if (spec.isEmpty()) return if (lines.isEmpty()) "Off" else "Type reminders"
    val n = Puzzles.repeats(spec)
    val how = when (Puzzles.type(spec)) {
        Puzzles.TYPE -> Reminders.resolve(Reminders.all(ui.act), lines).size.let {
            if (it == 0) "random one" else "$it reminder" + if (it == 1) "" else "s"
        }
        else -> Puzzles.levels.first { it.first == Puzzles.level(spec) }.second.lowercase()
    }
    return Puzzles.name(spec) + " \u00B7 " + how + if (n > 1) " \u00B7 $n times" else ""
}

/** What is typed in the reminder box, kept while the settings around it are drawn again. */
private var draft = ""

/** The puzzle setting, opening in place like the others. [onChange] only has to save. */
fun Ui.puzzleRow(
    current: String, currentLines: List<String>, open: MutableSet<String>, redraw: () -> Unit,
    quiet: Boolean, onQuiet: (Boolean) -> Unit, onChange: (String, List<String>) -> Unit
) = expander(
    "puzzle", "Puzzle to turn it off", summary(this, current, currentLines), open, redraw,
    warn = if (!quiet && (current.isNotEmpty() || currentLines.isNotEmpty())) "Quiet button off" else ""
) {
    val spec = current
    val lines = Reminders.resolve(Reminders.all(act), currentLines)
    fun set(new: String, texts: List<String> = lines) {
        // Turning a puzzle on turns the quiet button on with it.
        if (spec.isEmpty() && new.isNotEmpty() && !quiet) onQuiet(true)
        onChange(new, if (Puzzles.type(new) == Puzzles.TYPE) texts else emptyList())
        redraw()
    }
    chips(Puzzles.names, Puzzles.type(spec)) { if (it != Puzzles.type(spec)) set(it) }
    if (spec.isEmpty()) {
        // Reminders attached before they became a puzzle are still typed first.
        if (lines.isNotEmpty()) wideButton(R.drawable.ic_trash, "${lines.size} reminders", "Remove the ${lines.size} reminders") { set("") }
        return@expander
    }
    val type = Puzzles.type(spec)
    val level = Puzzles.level(spec)
    val times = Puzzles.repeats(spec)
    if (type != Puzzles.TYPE) {
        label("DIFFICULTY")
        chips(Puzzles.levels, level) { set(Puzzles.with(spec, level = it)) }
    }
    if (type == Puzzles.MATH) {
        label("TYPE OF MATH")
        chips(Puzzles.kinds, Puzzles.kind(spec)) { set(Puzzles.mathSpec(level, it, times)) }
        note("For example: " + Puzzles.math(spec).text)
    }
    if (type == Puzzles.TYPE) {
        val mode = Puzzles.mode(spec)
        val percent = Puzzles.mistakes(spec)
        label("DIFFICULTY (SPELLING MISTAKES ALLOWED)")
        chips(Puzzles.mistakeChoices.map { it to "$it%" }, percent) { set(Puzzles.typeSpec(mode, it, times)) }
        label("YOU TYPE")
        chips(Puzzles.modes, mode) { set(Puzzles.typeSpec(it, percent, times)) }
        label("REMINDERS TO TYPE")
        for (l in lines) {
            val r = hrow()
            r.addView(label2("\u2022  " + l, 16f), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(iconButton(R.drawable.ic_trash, "Remove " + l, Theme.dim) { set(spec, lines - l) },
                LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        val input = field(draft, "Type a reminder")
        input.addTextChangedListener(afterText { draft = it })
        row(
            "Add to alarm" to {
                val l = draft.trim()
                if (Puzzles.normalize(l).isNotEmpty()) {
                    draft = ""
                    set(spec, if (l in lines) lines else lines + l)
                }
            },
            "Save for later" to {
                val l = draft.trim()
                if (Puzzles.normalize(l).isNotEmpty()) {
                    val all = Reminders.all(act)
                    if (all.none { it.text == l }) Reminders.save(act, all + Reminder(Reminders.newId(), l))
                    (act as? MainActivity)?.toast("Saved to the list")
                    redraw()
                }
            }
        )
        label("SAVED")
        savedReminders(redraw, onDoubleTap = { gone ->
            Reminders.save(act, Reminders.all(act).filter { it.id != gone.id })
            (act as? MainActivity)?.toast("Deleted")
            redraw()
        }) {
            draft = it.text
            redraw()
        }
    }
    stepper("Times to solve it", times, 1, Puzzles.MOST_REPEATS) { set(Puzzles.with(spec, repeats = it)) }
    switch("Quiet while I touch the screen", quiet) {
        onQuiet(it)
        redraw()
    }
    wideButton(R.drawable.ic_play, "Test", "Test this puzzle") { tryPuzzle(spec, lines) }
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
        closeButton(d, "Close")
    }.setOnDismissListener { views?.stop() }
}

/** The saved reminders, starred first; each part can be dragged into order. */
fun Ui.savedReminders(redraw: () -> Unit, onDoubleTap: ((Reminder) -> Unit)? = null, onTap: (Reminder) -> Unit) {
    val all = Reminders.all(act)
    if (all.isEmpty()) {
        note("None yet")
        return
    }
    val (starred, others) = all.partition { it.star }
    fun Ui.part(list: List<Reminder>, whole: (List<Reminder>) -> List<Reminder>) =
        dragList(list, { Reminders.save(act, whole(it)); redraw() }) { item, r ->
            val star = android.widget.ImageView(act)
            star.setImageResource(if (item.star) R.drawable.ic_star else R.drawable.ic_star_off)
            star.setColorFilter(Theme.fit(if (item.star) Theme.accent else Theme.text, back))
            star.setPadding(dp(10), dp(10), dp(10), dp(10))
            star.contentDescription = (if (item.star) "Unstar " else "Star ") + item.text
            star.background = pressable(frame(10, Hex.REGULAR), Theme.ink(back))
            star.setOnClickListener {
                Reminders.save(act, Reminders.all(act).map { if (it.id == item.id) it.copy(star = !item.star) else it })
                redraw()
            }
            r.addView(star, LinearLayout.LayoutParams(dp(44), dp(48)))
            val words = label2(item.text, 15f)
            words.setPadding(dp(16), dp(10), dp(12), dp(10))
            words.background = pressable(frame(14, Hex.POINTED), Theme.ink(back))
            if (onDoubleTap == null) words.setOnClickListener { onTap(item) }
            else {
                // A tap waits a moment, in case a second one follows.
                var waiting: Runnable? = null
                words.setOnClickListener {
                    val first = waiting
                    if (first == null) {
                        waiting = Runnable { waiting = null; onTap(item) }.also {
                            words.postDelayed(it, android.view.ViewConfiguration.getDoubleTapTimeout().toLong())
                        }
                    } else {
                        words.removeCallbacks(first)
                        waiting = null
                        onDoubleTap(item)
                    }
                }
            }
            r.addView(words, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(3) })
        }
    if (starred.isNotEmpty()) part(starred) { it + others }
    if (others.isNotEmpty()) part(others) { starred + it }
}
