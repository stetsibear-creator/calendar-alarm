package com.fatherman.calendaralarm

import android.widget.LinearLayout
import android.widget.SeekBar

/** The settings every alarm has of its own: sound, loudness, fade, vibration, flashlight, snooze. */

fun ringSummary(ui: Ui, r: Ring): String {
    val out = ArrayList<String>()
    out.add(soundName(ui, r.sound))
    out.add("${r.loudness}%")
    if (r.strobe.isNotEmpty()) out.add("flashlight")
    if (r.scene.isNotEmpty()) Govee.sceneName(ui.act, r.scene).takeIf { it.isNotEmpty() }?.let { out.add("lights: $it") }
    out.add(if (r.snoozes > 0) "snooze ${r.snoozeMinutes} min" else "no snooze")
    if (r.again > 0) out.add("again every ${hoursText(r.again)}")
    return out.joinToString(" · ")
}

private fun soundName(ui: Ui, key: String): String {
    val prefs = Prefs(ui.act)
    return if (key.isEmpty()) Sounds.label(ui.act, prefs, prefs.soundKey) else Sounds.label(ui.act, prefs, key)
}

/** [canAgain] adds "keep ringing until done"; alarms with their own "later" buttons leave it out. */
fun Ui.ringButton(label: String, current: Ring, canAgain: Boolean = false, onDone: (Ring) -> Unit) {
    setting(label, "", ringSummary(this, current)) { ringSheet(label, current, canAgain, onDone) }
}

fun Ui.ringSheet(title: String, current: Ring, canAgain: Boolean, onDone: (Ring) -> Unit) {
    var r = current
    val d = sheet(title) { d, redraw ->
        fun set(new: Ring) {
            // The next Test should play the new choice, not the old one.
            r = new
            RingTest.stop()
            redraw()
        }
        button(if (RingTest.playing) "■  Stop test" else "▶  Test", true) {
            if (RingTest.playing) RingTest.stop() else {
                val blinks = r.strobe.isNotEmpty()
                // The phone's own flashlight sign would jump in and out at the top with every flash.
                fun topRow(show: Boolean) {
                    if (!blinks || android.os.Build.VERSION.SDK_INT < 30) return
                    for (w in listOf(act.window, d.window)) w?.insetsController?.let {
                        val bars = android.view.WindowInsets.Type.statusBars()
                        if (show) it.show(bars) else it.hide(bars)
                    }
                }
                RingTest.start(act, r) {
                    topRow(true)
                    redraw()
                }
                topRow(false)
                redraw()
            }
        }
        note("Plays right away at this alarm's loudness, without the fade. Stops by itself after 20 s.")

        label("SOUND")
        setting("Sound", soundName(this, r.sound), if (r.sound.isEmpty()) "The usual sound" else "") {
            val prefs = Prefs(act)
            val keys = listOf("") + Sounds.ordered(act)
            pick("Sound", keys.map {
                if (it.isEmpty()) "Usual sound: " + Sounds.label(act, prefs, prefs.soundKey)
                else (if (it in prefs.favoriteSounds) "★ " else "") + Sounds.label(act, prefs, it)
            }, keys.indexOf(r.sound)) { set(r.copy(sound = keys[it])) }
        }
        slider("Loudness", r.loudness, 10, 100, { RingTest.stop() }) { r = r.copy(loudness = it) }
        switch("Louder than max", r.boost) { set(r.copy(boost = it)) }
        switch("Start quiet and get louder", r.fade > 0) { set(r.copy(fade = if (it) 20 else 0)) }
        if (r.fade > 0) setting("Full loudness after", "${r.fade} s") {
            askNumber("Seconds to reach full loudness", r.fade, 5, 600, listOf(10, 20, 60, 120)) { set(r.copy(fade = it)) }
        }

        label("VIBRATION")
        chips(Ring.vibrations, r.vibrate) { set(r.copy(vibrate = it)) }
        label("FLASHLIGHT")
        chips(Ring.strobes, r.strobe) { set(r.copy(strobe = it)) }

        label("GOVEE LIGHTS")
        val scenes = Govee.scenes(act)
        if (scenes.isEmpty()) note("Make a scene first: gear, then Govee lights.")
        else setting("Light scene", Govee.sceneName(act, r.scene).ifEmpty { "None" }) {
            val ids = listOf("") + scenes.map { it.id }
            pick("Light scene", listOf("None") + scenes.map { it.name }, ids.indexOf(r.scene).coerceAtLeast(0)) { set(r.copy(scene = ids[it])) }
        }

        label("SNOOZE")
        switch("Allow snooze", r.snoozes > 0) { set(r.copy(snoozes = if (it) 3 else 0)) }
        if (r.snoozes > 0) {
            setting("Snooze length", "${r.snoozeMinutes} min") {
                askNumber("Snooze length (minutes)", r.snoozeMinutes, 1, 120, listOf(5, 9, 10, 15)) { set(r.copy(snoozeMinutes = it)) }
            }
            stepper("Snoozes allowed", r.snoozes, 1, 20) { set(r.copy(snoozes = it)) }
        }
        if (canAgain) {
            label("UNTIL IT IS DONE")
            switch("Keep ringing again until I mark it done", r.again > 0) { set(r.copy(again = if (it) 10 else 0)) }
            if (r.again > 0) setting("Rings again every", hoursText(r.again)) {
                askNumber("Ring again every (minutes)", r.again, 1, 600, listOf(5, 10, 15, 30, 60)) { set(r.copy(again = it)) }
            }
        }
        button("Done", true) { d.dismiss() }
    }
    // Closing it any way keeps the choices.
    d.setOnDismissListener {
        RingTest.stop()
        if (r != current) onDone(r)
    }
}

/** A slider with its value written above it. */
fun Ui.slider(name: String, value: Int, min: Int, max: Int, onRelease: () -> Unit, onChange: (Int) -> Unit) {
    val t = text("$name: $value%")
    val s = SeekBar(act)
    s.max = max - min
    s.progress = value - min
    s.contentDescription = name
    val color = android.content.res.ColorStateList.valueOf(Theme.fit(Theme.accent, back))
    s.progressTintList = color
    s.thumbTintList = color
    s.setPadding(dp(16), dp(10), dp(16), dp(10))
    s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, p: Int, byUser: Boolean) {
            t.text = "$name: ${p + min}%"
            if (byUser) onChange(p + min)
        }
        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) = onRelease()
    })
    box.addView(s, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
}
