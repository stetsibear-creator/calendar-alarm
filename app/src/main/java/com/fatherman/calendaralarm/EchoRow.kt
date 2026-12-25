package com.fatherman.calendaralarm

import android.text.InputType
import android.widget.LinearLayout
import java.util.UUID

/** The Echo music setting of one alarm, and the list of music in the settings. */

fun Ui.echoRow(r: Ring, open: MutableSet<String>, redraw: () -> Unit, set: (Echo) -> Unit) {
    val e = r.echo
    val all = Alexa.all(act)
    val chosen = all.filter { it.id in e.lists }
    val short = when {
        !e.on -> "Off"
        chosen.isEmpty() -> "Nothing picked"
        chosen.size == 1 -> chosen[0].name
        else -> "Random of ${chosen.size}"
    }
    expander("echo", "Echo music", short, open, redraw) {
        if (all.isEmpty()) {
            wideButton(R.drawable.ic_add, "Add music", main = true) { editMusic(null) { set(e.copy(on = true, lists = listOf(it.id))) } }
            return@expander
        }
        switch("Play music on the Echo", e.on) {
            // With only one there is nothing to choose.
            set(e.copy(on = it, lists = if (it && chosen.isEmpty() && all.size == 1) listOf(all[0].id) else e.lists))
        }
        if (!e.on) return@expander
        label(if (chosen.size > 1) "PICKS ONE AT RANDOM" else "MUSIC")
        for (m in all) check(m.name, m in chosen) { on ->
            // Deleted ones go by themselves.
            set(e.copy(lists = all.filter { if (it.id == m.id) on else it in chosen }.map { it.id }))
        }
        label("WHEN")
        check("Start only after the alarm is dismissed", e.after) { set(e.copy(after = it)) }
        pictureRow(
            Choice(R.drawable.ic_add, "", "Add music") { editMusic(null) { set(e.copy(lists = chosen.map { c -> c.id } + it.id)) } },
            Choice(R.drawable.ic_play, "Test on Echo") { chosen.randomOrNull()?.let { tryMusic(it) } ?: say("Tick some music first") }
        )
    }
}

private fun Ui.say(words: String) {
    (act as? MainActivity)?.toast(words)
}

/** Starts it right now and says whether the trigger service took it. */
private fun Ui.tryMusic(m: Music) {
    say("Asking Alexa to play \"${m.name}\"...")
    Thread {
        val said = try {
            Alexa.start(m)
            "Sent to Alexa: ${m.name}"
        } catch (t: Throwable) {
            Alexa.why(t)
        }
        act.runOnUiThread { if (!act.isDestroyed) say(said) }
    }.start()
}

private fun Ui.editMusic(old: Music?, done: (Music) -> Unit) = sheet(if (old == null) "Add music" else "Change music") { d, _ ->
    var name = old?.name ?: ""
    var url = old?.url ?: ""
    field(name, "Name, like Morning playlist").addTextChangedListener(afterText { name = it })
    val box = field(url, "Trigger web address (https://...)")
    // No corrections or capitals in an address.
    box.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
    box.addTextChangedListener(afterText { url = it })
    pictureRow(
        Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
        Choice(0, "Save", main = true) {
            val clean = Alexa.address(url)
            when {
                name.isBlank() -> say("Give it a name")
                clean == null -> say("Paste the whole web address, starting with https://")
                else -> {
                    val m = Music(old?.id ?: UUID.randomUUID().toString().take(8), name.trim(), clean)
                    Alexa.save(act, m)
                    d.dismiss()
                    done(m)
                }
            }
        }, high = 56
    )
}

/** Every piece of music: tap to change, try it, delete it. */
fun Ui.echoSettings(app: MainActivity) {
    val all = Alexa.all(app)
    for (m in all) {
        val r = hrow(8)
        val words = label2(m.name, 16f)
        words.setPadding(dp(16), dp(10), dp(12), dp(10))
        words.maxLines = 2
        words.ellipsize = android.text.TextUtils.TruncateAt.END
        words.background = pressable(frame(14, Hex.POINTED), Theme.ink(back))
        words.contentDescription = "Change " + m.name
        words.setOnClickListener { editMusic(m) { app.render() } }
        r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        fun cell() = LinearLayout.LayoutParams(dp(44), dp(48)).also { it.marginStart = dp(4) }
        r.addView(iconButton(R.drawable.ic_play, "Test " + m.name) { tryMusic(m) }, cell())
        r.addView(iconButton(R.drawable.ic_trash, "Delete " + m.name, Theme.dim) {
            confirm("Delete \"${m.name}\"? Alarms that use it will not play it any more.", "Delete") {
                Alexa.delete(app, m.id)
                app.render()
            }
        }, cell())
    }
    wideButton(R.drawable.ic_add, "Add music", main = all.isEmpty()) { editMusic(null) { app.render() } }
}
