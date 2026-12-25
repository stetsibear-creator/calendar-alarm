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
    // A recording can only be heard once the alarm is quiet.
    fun put(new: Echo) = set(new.copy(after = new.after || Alexa.all(act).any { it.clip != null && it.id in new.lists }))
    expander("echo", "Echo music", short, open, redraw) {
        if (all.isEmpty()) {
            addButtons(true) { put(e.copy(on = true, lists = listOf(it.id))) }
            return@expander
        }
        switch("Play music on the Echo", e.on) {
            // With only one there is nothing to choose.
            put(e.copy(on = it, lists = if (it && chosen.isEmpty() && all.size == 1) listOf(all[0].id) else e.lists))
        }
        if (!e.on) return@expander
        label(if (chosen.size > 1) "PICKS ONE AT RANDOM" else "MUSIC")
        for (m in all) check(m.name, m in chosen) { on ->
            // Deleted ones go by themselves.
            put(e.copy(lists = all.filter { if (it.id == m.id) on else it in chosen }.map { it.id }))
        }
        if (chosen.isNotEmpty() && chosen.none { it.clip != null }) {
            label("WHEN")
            check("Start only after the alarm is dismissed", e.after) { put(e.copy(after = it)) }
        }
        val busy = ClipPlayer.testing.isNotEmpty()
        wideButton(if (busy) R.drawable.ic_stop else R.drawable.ic_play, if (busy) "Stop" else "Test on Echo") {
            if (busy) ClipPlayer.stopTest() else chosen.randomOrNull()?.let { tryMusic(it, redraw) } ?: say("Tick some music first")
        }
        addButtons(false) { put(e.copy(lists = chosen.map { c -> c.id } + it.id)) }
    }
}

/** Two ways to make a recording. */
private fun Ui.addButtons(main: Boolean, done: (Music) -> Unit) {
    val app = act as? MainActivity ?: return
    pictureRow(
        Choice(R.drawable.ic_video, "Record", "Record a video", main) { app.recordClip(done) },
        Choice(R.drawable.ic_folder, "Choose file") { app.pickClip(done) }, high = 56
    )
}

private fun Ui.say(words: String) {
    (act as? MainActivity)?.toast(words)
}

/** Starts it right now. A recording is just played; for a routine it says whether the trigger service took it. */
private fun Ui.tryMusic(m: Music, redraw: () -> Unit) {
    if (m.clip != null) {
        ClipPlayer.play(act, Clips.file(act, m.id), m.id) { if (!act.isDestroyed) redraw() }
        if (ClipPlayer.testing.isNotEmpty()) redraw()
        return
    }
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

private fun Ui.editMusic(old: Music?, done: (Music) -> Unit) = sheet(if (old == null) "Alexa routine" else "Change music") { d, _ ->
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
        words.setOnClickListener { if (m.clip != null) editClip(app, m, false) { app.render() } else editMusic(m) { app.render() } }
        r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
        fun cell() = LinearLayout.LayoutParams(dp(44), dp(48)).also { it.marginStart = dp(4) }
        val busy = ClipPlayer.testing == m.id
        r.addView(iconButton(if (busy) R.drawable.ic_stop else R.drawable.ic_play, (if (busy) "Stop " else "Test ") + m.name) {
            if (busy) ClipPlayer.stopTest() else tryMusic(m, app::render)
        }, cell())
        r.addView(iconButton(R.drawable.ic_trash, "Delete " + m.name, Theme.dim) {
            confirm("Delete \"${m.name}\"? Alarms that use it will not play it any more.", "Delete") {
                Alexa.delete(app, m.id)
                app.render()
            }
        }, cell())
    }
    addButtons(all.isEmpty()) { app.render() }
    wideButton(R.drawable.ic_add, "Alexa routine address") { editMusic(null) { app.render() } }
}
