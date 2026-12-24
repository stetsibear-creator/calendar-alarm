package com.fatherman.calendaralarm

import android.app.Activity
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout

/** The reminders that must be read: typing the first and last word, both highlighted, ends it. */
class ReadView(
    private val act: Activity, private val box: LinearLayout,
    private val list: List<Reminder>, private val done: () -> Unit
) {
    private val ui = Ui(act, box)
    private var finished = false

    fun show() {
        val (first, last) = Reminders.keyWords(list)
        ui.text("Read these, then type the two highlighted words", Theme.dim, 14f).gravity = Gravity.CENTER
        ui.card {
            var i = 0
            for ((key, name) in Reminder.categories) {
                val items = list.filter { it.category == key }
                if (items.isEmpty()) continue
                label(name.uppercase())
                for (r in items) {
                    val line = SpannableString("•  " + r.text)
                    if (i == 0) mark(line, line.indexOf(first), first)
                    if (i == list.size - 1) mark(line, line.lastIndexOf(last), last)
                    text("", Theme.text, 18f).text = line
                    i++
                }
            }
        }
        if (first.isEmpty()) {
            ui.button("I read it", true) { done() }
            return
        }
        // Before the first unlock after a restart there may be no keyboard.
        if (!Storage.isUnlocked(act)) {
            ui.button("I read it", true) { done() }
            return
        }
        lateinit var a: EditText
        lateinit var b: EditText
        fun check() {
            if (finished || !Reminders.matches(a.text.toString(), first) || !Reminders.matches(b.text.toString(), last)) return
            finished = true
            done()
        }
        a = word("First word")
        b = word("Last word")
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                (act as? AlarmActivity)?.touched()
                check()
            }
        }
        a.addTextChangedListener(watcher)
        b.addTextChangedListener(watcher)
    }

    private fun word(hint: String): EditText {
        val e = ui.field("", hint)
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        e.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        e.contentDescription = hint
        return e
    }

    private fun mark(s: SpannableString, at: Int, word: String) {
        if (at < 0 || word.isEmpty()) return
        s.setSpan(BackgroundColorSpan(Theme.accent), at, at + word.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        s.setSpan(ForegroundColorSpan(Theme.onAccent), at, at + word.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}
