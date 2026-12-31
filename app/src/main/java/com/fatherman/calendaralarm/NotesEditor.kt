package com.fatherman.calendaralarm

import android.text.Editable
import android.view.Gravity
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout

/** The quiet time the default alarm settings say, 0 while they say nothing. */
fun usualNoteSeconds(prefs: Prefs) = prefs.alarmDefault.ring?.notesSec ?: 0

/**
 * The "Notes" drop-down of an alarm. [save] keeps a change without drawing anything again, so the keyboard stays;
 * [set] keeps it and draws. [preview] shows the ringing screen with these settings; the default settings have none,
 * and only the length of the quiet button.
 */
fun Ui.notesRow(
    start: Ring, open: MutableSet<String>, redraw: () -> Unit, usual: Boolean,
    preview: ((Ring) -> Unit)?, save: (Ring) -> Unit, set: (Ring) -> Unit
) {
    var r = start
    val standard = if (usual) 0 else usualNoteSeconds(Prefs(act))
    fun seconds() = Notes.seconds(r.notesSec, standard)
    fun keep(new: Ring) {
        r = new
        save(new)
    }

    /** The bordered time; tapping it opens the sliders under it. */
    fun Ui.quietLength(into: LinearLayout) {
        val words = { Notes.length(seconds()) + if ("hush" in open) "  \u25B4" else "  \u25BE" }
        val b = plainButton(words(), false)
        b.minWidth = 0
        b.minimumWidth = 0
        b.textSize = 15f
        b.maxLines = 1
        b.setPadding(dp(12), 0, dp(12), 0)
        b.contentDescription = "Quiet time, " + Notes.length(seconds())
        b.setOnClickListener {
            if (!open.remove("hush")) open.add("hush")
            redraw()
        }
        into.addView(b, LinearLayout.LayoutParams(-2, dp(48)).also { it.marginStart = dp(8) })
        if ("hush" !in open) return
        fun length(total: Int) {
            keep(r.copy(notesSec = total.coerceAtLeast(5)))
            b.text = words()
        }
        slider("Minutes", seconds() / 60, 0, 10, { set(r) }, "") { length(it * 60 + seconds() % 60) }
        slider("Seconds", seconds() % 60, 0, 59, { set(r) }, "") { length(seconds() / 60 * 60 + it) }
    }

    expander("notes", "Notes", if (usual) "Quiet button: " + Notes.length(seconds()) else if (r.notesOn) "On" else "Off", open, redraw) {
        if (usual) {
            val row = hrow(6)
            row.addView(label2("Note quiet button", 16f), LinearLayout.LayoutParams(0, -2, 1f))
            quietLength(row)
            switch("Quiet button in new notes", r.notesHush) { set(r.copy(notesHush = it)) }
            slider("Text size", r.notesSize, Notes.SMALLEST, Notes.LARGEST, { set(r) }, "") { keep(r.copy(notesSize = it)) }
            return@expander
        }
        switch("Show a note when it rings", r.notesOn) { set(r.copy(notesOn = it)) }
        if (!r.notesOn) return@expander
        var typed: EditText? = null
        card(8) {
            typed = noteBox(r.notes, r.notesSize) { keep(r.copy(notes = it)) }
            switch("Note quiet button", r.notesHush) { set(r.copy(notesHush = it)) }
            if (r.notesHush) {
                val row = hrow(4)
                row.addView(label2("Quiet for", 15f), LinearLayout.LayoutParams(0, -2, 1f))
                quietLength(row)
            }
        }
        slider("Text size", r.notesSize, Notes.SMALLEST, Notes.LARGEST, { set(r) }, "") {
            keep(r.copy(notesSize = it))
            // The words in the box grow and shrink under his finger.
            typed?.textSize = it.toFloat()
        }
        if (preview != null) wideButton(R.drawable.ic_play, "Test preview", "Preview the alarm screen") { preview(r) }
    }
}

/** The text box of the notes, with a button at its top right that starts a bullet point. */
private fun Ui.noteBox(words: String, size: Int, change: (String) -> Unit): EditText {
    val frame = FrameLayout(act)
    box.addView(frame, LinearLayout.LayoutParams(-1, -2))
    val holder = LinearLayout(act)
    holder.orientation = LinearLayout.VERTICAL
    frame.addView(holder, FrameLayout.LayoutParams(-1, -2))
    val input: EditText = Ui(act, holder, back).field(words, "Notes...", lines = true, rich = true)
    input.minLines = 3
    input.textSize = size.toFloat()
    input.setPadding(input.paddingLeft, input.paddingTop, dp(58), input.paddingBottom)
    input.addTextChangedListener(object : android.text.TextWatcher {
        private var before = ""
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            before = s?.toString() ?: ""
        }
        override fun onTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun afterTextChanged(s: Editable?) {
            if (s == null) return
            // One backspace takes the whole bullet.
            val at = input.selectionStart
            if (Notes.erased(before, s.toString(), at) != null) {
                before = ""
                s.delete(at - 1, at)
                return
            }
            change(Rich.of(s))
        }
    })
    val b = plainButton("\u2022 +", false)
    b.minWidth = 0
    b.minimumWidth = 0
    b.textSize = 16f
    b.setPadding(0, 0, 0, 0)
    b.contentDescription = "Add a bullet point"
    b.setOnClickListener {
        val (new, at) = Notes.bullet(input.text.toString(), input.selectionStart.coerceAtLeast(0))
        Rich.swap(input.text, new)
        input.setSelection(at)
        input.requestFocus()
    }
    frame.addView(b, FrameLayout.LayoutParams(dp(46), dp(40), Gravity.TOP or Gravity.END).also {
        it.topMargin = dp(16)
        it.marginEnd = dp(6)
    })
    return input
}
