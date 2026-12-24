package com.fatherman.calendaralarm

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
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
class PuzzleViews(private val act: Activity, private val box: LinearLayout, private val solved: () -> Unit) {
    private val ui = Ui(act, box)
    private val handler = Handler(Looper.getMainLooper())

    fun stop() = handler.removeCallbacksAndMessages(null)

    fun show(type: String) {
        box.removeAllViews()
        when (type) {
            Puzzles.MEMORY -> memory()
            Puzzles.TILES -> tiles()
            // The keyboard may not be available before the first unlock after a restart.
            Puzzles.TYPE -> if (Storage.isUnlocked(act)) typing() else math()
            else -> math()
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

    private fun math() {
        var done = 0
        var q = Puzzles.math()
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
                        q = Puzzles.math()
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

    private fun typing() {
        val sentence = Prefs(act).sentences.random()
        var done = false
        title("Type this to turn it off")
        val target = ui.text(sentence, Theme.accent, 22f, true)
        target.gravity = Gravity.CENTER
        val input = EditText(act)
        input.setTextColor(Theme.ink(Theme.bg))
        input.setHintTextColor(Theme.fit(Theme.dim, Theme.bg))
        input.backgroundTintList = android.content.res.ColorStateList.valueOf(Theme.fit(Theme.accent, Theme.bg))
        input.hint = "Type here"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        // No pasting the sentence in.
        input.isLongClickable = false
        input.setTextIsSelectable(false)
        input.customSelectionActionModeCallback = NoMenu
        input.customInsertionActionModeCallback = NoMenu
        box.addView(input)
        val status = ui.note("Capitals and punctuation do not matter.")
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                (act as? AlarmActivity)?.touched()
                val typed = s?.toString() ?: ""
                if (!done && Puzzles.matches(typed, sentence)) {
                    done = true
                    solved()
                    return
                }
                val ok = Puzzles.normalize(sentence).startsWith(Puzzles.normalize(typed))
                status.text = if (ok) "Capitals and punctuation do not matter." else "Something is wrong, check your typing."
                status.setTextColor(Theme.fit(if (ok) Theme.dim else Theme.warn, Theme.bg))
            }
        })
        input.requestFocus()
    }

    private object NoMenu : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
        override fun onDestroyActionMode(mode: ActionMode?) {}
    }
}
