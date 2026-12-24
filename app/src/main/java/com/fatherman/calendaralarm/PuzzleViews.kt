package com.fatherman.calendaralarm

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Builds one puzzle into [box] and calls [solved] once it is done. */
class PuzzleViews(
    private val act: Activity, private val box: LinearLayout,
    private val back: Int = Theme.bg, private val solved: () -> Unit
) {
    private val ui = Ui(act, box, back)
    private val handler = Handler(Looper.getMainLooper())

    fun stop() = handler.removeCallbacksAndMessages(null)

    /** [spec] is the puzzle with its settings; [lines] are the reminders for the typing one. */
    fun show(spec: String, lines: List<String> = emptyList()) {
        box.removeAllViews()
        when (Puzzles.type(spec)) {
            Puzzles.MEMORY -> memory()
            Puzzles.TILES -> tiles()
            Puzzles.TYPE -> typing(spec, lines)
            else -> math(spec)
        }
    }

    private fun title(s: String): TextView = ui.text(s, Theme.text, 18f, true).also { it.gravity = Gravity.CENTER }

    private fun grid(columns: Int): GridLayout {
        val g = GridLayout(act)
        g.columnCount = columns
        val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.CENTER_HORIZONTAL
        lp.topMargin = ui.dp(4)
        box.addView(g, lp)
        return g
    }

    private fun square(g: GridLayout, w: Int, h: Int, text: String): Button {
        val b = ui.plainButton(text, false)
        b.textSize = 22f
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        b.setPadding(0, 0, 0, 0)
        val lp = GridLayout.LayoutParams()
        lp.width = ui.dp(w)
        lp.height = ui.dp(h)
        lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
        g.addView(b, lp)
        return b
    }

    private fun math(spec: String) {
        var done = 0
        var q = Puzzles.math(spec)
        var typed = ""
        val head = title("")
        val question = ui.text("", Theme.text, 30f, true)
        question.gravity = Gravity.CENTER
        val answer = ui.text("", Theme.accent, 24f, true)
        answer.gravity = Gravity.CENTER
        fun draw() {
            head.text = "Math ${done + 1} of 3"
            question.text = q.text + " = ?"
            answer.text = typed.ifEmpty { "_" }
        }
        val g = grid(3)
        for (key in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL", "0", "OK")) {
            square(g, 88, 50, key).setOnClickListener {
                when (key) {
                    "DEL" -> typed = typed.dropLast(1)
                    "OK" -> {
                        if (typed.toIntOrNull() == q.answer) done++ else head.text = "Wrong, new one"
                        typed = ""
                        q = Puzzles.math(spec)
                        if (done == 3) {
                            solved()
                            return@setOnClickListener
                        }
                    }
                    else -> if (typed.length < 5) typed += key
                }
                draw()
            }
        }
        draw()
    }

    private fun memory() {
        var round = 1
        var target = Puzzles.pattern()
        val picked = HashSet<Int>()
        var showing = true
        val head = title("")
        val g = grid(4)
        val cells = (0 until 16).map { square(g, 66, 66, "") }
        fun paint() {
            cells.forEachIndexed { i, b ->
                val lit = if (showing) i in target else i in picked
                b.background = ui.rounded(if (lit) Theme.accent else Theme.raised)
                b.contentDescription = if (lit) "lit $i" else "square $i"
            }
        }
        fun startRound(note: String) {
            target = Puzzles.pattern()
            picked.clear()
            showing = true
            head.text = note + "Round $round of 3: remember the squares"
            paint()
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                showing = false
                head.text = "Round $round of 3: tap those ${target.size} squares"
                paint()
            }, 2_500L)
        }
        cells.forEachIndexed { i, b ->
            b.setOnClickListener {
                if (showing) return@setOnClickListener
                if (i !in target) {
                    startRound("Wrong. ")
                    return@setOnClickListener
                }
                picked.add(i)
                paint()
                if (picked.size == target.size) {
                    if (round == 3) solved() else {
                        round++
                        startRound("")
                    }
                }
            }
        }
        startRound("")
    }

    private fun tiles() {
        var board = Puzzles.shuffled()
        var done = false
        title("Put 1 to 8 in order, gap last")
        val g = grid(3)
        val cells = (0 until 9).map { square(g, 82, 82, "") }
        fun paint() {
            cells.forEachIndexed { i, b ->
                b.text = if (board[i] == 0) "" else board[i].toString()
                b.background = ui.rounded(if (board[i] == 0) Theme.bg else Theme.raised)
            }
        }
        cells.forEachIndexed { i, b ->
            b.setOnClickListener {
                if (done) return@setOnClickListener
                board = Puzzles.slide(board, i)
                paint()
                if (board == Puzzles.SOLVED) {
                    done = true
                    solved()
                }
            }
        }
        paint()
        ui.button("Mix again") {
            board = Puzzles.shuffled()
            paint()
        }
    }

    private fun typing(spec: String, lines: List<String>) {
        // The keyboard may not be available before the first unlock after a restart.
        if (!Storage.isUnlocked(act)) {
            if (lines.isEmpty()) return math(Puzzles.MATH)
            list(lines, emptyList())
            ui.button("I read it", true) { solved() }
            return
        }
        // With nothing added to the alarm, one saved reminder is asked for.
        val from = lines.ifEmpty {
            listOf(Reminders.all(act).map { it.text }.ifEmpty { Puzzles.DEFAULT_SENTENCES }.random())
        }
        val mode = Puzzles.mode(spec)
        val percent = Puzzles.mistakes(spec)
        val targets = Puzzles.targets(mode, from)
        if (targets.isEmpty()) return math(Puzzles.MATH)
        var index = 0
        var done = false
        val head = title("")
        // For single words the reminders stay on screen, with the words to type marked.
        if (mode == Puzzles.ENDS || mode == Puzzles.WORDS) list(from, targets)
        val line = ui.text("", Theme.text, 24f, true)
        line.gravity = Gravity.CENTER
        val input = EditText(act)
        input.setTextColor(Theme.ink(back))
        input.setHintTextColor(Theme.fit(Theme.dim, back))
        input.backgroundTintList = android.content.res.ColorStateList.valueOf(Theme.fit(Theme.accent, back))
        input.hint = "Type here"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        // No pasting the line in.
        input.isLongClickable = false
        input.setTextIsSelectable(false)
        input.customSelectionActionModeCallback = NoMenu
        input.customInsertionActionModeCallback = NoMenu
        box.addView(input)
        val status = ui.note("")

        fun paint(typed: String) {
            val target = targets[index]
            val p = Puzzles.progress(typed, target, percent)
            val places = Puzzles.plain(target).second
            val shown = SpannableString(target)
            var from0 = 0
            for (k in 0 until p.reached) {
                val end = places[k] + 1
                val wrong = k in p.wrong
                val color = if (wrong) Theme.alert else Theme.accent
                shown.setSpan(BackgroundColorSpan(color), from0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                shown.setSpan(ForegroundColorSpan(if (wrong) Theme.alertText else Theme.onAccent), from0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                from0 = end
            }
            // The next letter to type is underlined.
            places.getOrNull(p.reached)?.let { shown.setSpan(UnderlineSpan(), it, it + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            line.text = shown
            head.text = if (targets.size > 1) "Type it: ${index + 1} of ${targets.size}" else "Type this"
            val over = p.mistakes > p.allowed
            status.text = if (p.mistakes == 0) "Capitals and punctuation do not matter."
                else "Mistakes: ${p.mistakes}. Allowed in this line: ${p.allowed}."
            status.setTextColor(Theme.fit(if (over) Theme.warn else Theme.dim, back))
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                (act as? AlarmActivity)?.touched()
                val typed = s?.toString() ?: ""
                if (done) return
                if (Puzzles.progress(typed, targets[index], percent).done) {
                    if (index == targets.size - 1) {
                        done = true
                        solved()
                        return
                    }
                    index++
                    s?.clear()
                    return
                }
                paint(typed)
            }
        })
        paint("")
        input.requestFocus()
    }

    /** The reminders as bullets, with [marked] words highlighted. */
    private fun list(lines: List<String>, marked: List<String>) = ui.card {
        val left = marked.toMutableList()
        for (r in lines) {
            val s = SpannableString("\u2022  " + r)
            var from = 3
            while (left.isNotEmpty()) {
                val at = s.indexOf(left.first(), from)
                if (at < 0) break
                val end = at + left.removeAt(0).length
                s.setSpan(BackgroundColorSpan(Theme.accent), at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                s.setSpan(ForegroundColorSpan(Theme.onAccent), at, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                from = end
            }
            text("", Theme.text, 17f).text = s
        }
    }

    private object NoMenu : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
        override fun onDestroyActionMode(mode: ActionMode?) {}
    }
}
