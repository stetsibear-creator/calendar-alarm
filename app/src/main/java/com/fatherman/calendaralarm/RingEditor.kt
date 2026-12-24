package com.fatherman.calendaralarm

import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** The settings every alarm has of its own. Each is one line that opens in place. */

/** One setting: its name on the left, what it is set to on the right, and its details underneath once tapped. */
fun Ui.expander(
    key: String, title: String, value: String, open: MutableSet<String>, redraw: () -> Unit, build: Ui.(TextView) -> Unit
) {
    val isOpen = key in open
    val inner = LinearLayout(act)
    inner.orientation = LinearLayout.VERTICAL
    inner.background = outlined(back, 16, isOpen)
    box.addView(inner, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
    val r = Ui(act, inner, back).hrow()
    r.minimumHeight = dp(50)
    r.setPadding(dp(14), dp(6), dp(12), dp(6))
    r.background = pressable(null, Theme.ink(back))
    r.addView(label2(title, 16f))
    val v = label2(value, 14f, Theme.accent)
    v.gravity = Gravity.END
    v.maxLines = 2
    v.ellipsize = android.text.TextUtils.TruncateAt.END
    r.addView(v, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(12) })
    r.addView(label2(if (isOpen) "  \u25BE" else "  \u25B8", 18f, Theme.dim))
    r.contentDescription = "$title, $value"
    r.setOnClickListener {
        if (!open.remove(key)) open.add(key)
        redraw()
    }
    if (!isOpen) return
    val body = LinearLayout(act)
    body.orientation = LinearLayout.VERTICAL
    body.setPadding(dp(14), 0, dp(14), dp(14))
    inner.addView(body, LinearLayout.LayoutParams(-1, -2))
    Ui(act, body, back).build(v)
}

fun soundName(ui: Ui, key: String): String {
    val prefs = Prefs(ui.act)
    return Sounds.label(ui.act, prefs, key.ifEmpty { prefs.soundKey })
}

private fun fadeText(seconds: Int) = Counting.countdown(seconds * 1000L)

/**
 * Sound, vibration, flashlight, Govee lights and snooze. [onChange] only has to save; [redraw] draws again.
 * [chime] is for a notification: no snooze, no lights. [canAgain] adds "Ring until done"; alarms with their own "later" buttons leave it out.
 */
fun Ui.ringRows(current: Ring, open: MutableSet<String>, redraw: () -> Unit, canAgain: Boolean = false, chime: Boolean = false, onChange: (Ring) -> Unit) {
    var r = current
    fun save(new: Ring) {
        r = new
        onChange(new)
    }
    /** Turns one test on or off; a changed setting restarts a test that is running. */
    fun test(part: String) {
        val blinks = r.strobe.isNotEmpty() && (part == RingTest.FLASH || part == RingTest.ALL)
        RingTest.start(act, r, part) {
            if (blinks) phoneTopRow(true)
            redraw()
        }
        if (blinks && RingTest.what != null) phoneTopRow(false)
        redraw()
    }
    fun set(new: Ring, part: String = "") {
        val again = part.isNotEmpty() && RingTest.what == part
        save(new)
        val off = (part == RingTest.VIBRATION && new.vibrate.isEmpty()) || (part == RingTest.FLASH && new.strobe.isEmpty())
        // Nothing is left to test once it is switched off.
        if (again && off) RingTest.stop()
        if (again && !off) test(part) else redraw()
    }
    fun Ui.testButton(part: String, name: String) = button(if (RingTest.what == part) "\u25A0  Stop" else "\u25B6  $name") {
        if (RingTest.what == part) RingTest.stop() else test(part)
    }
    fun soundText() = soundName(this, r.sound) + " \u00B7 ${r.loudness}%" + if (r.fade > 0) " \u00B7 fade ${fadeText(r.fade)}" else ""

    expander("sound", "Sound", soundText(), open, redraw) { shown ->
        slider("Volume", r.loudness, 10, 100, { save(r) }) {
            r = r.copy(loudness = it)
            shown.text = soundText()
            RingTest.volume(it)
        }
        setting("Fade in time", fadeText(r.fade)) {
            askLength("Fade in time", r.fade, 30) { set(r.copy(fade = it)) }
        }
        testButton(RingTest.SOUND, "Test sound")
        if (RingTest.what == RingTest.SOUND) seekBar()
        soundList(r.sound, true, { r.copy(sound = it) }, redraw) { set(r.copy(sound = it), RingTest.SOUND) }
    }

    fun buzzText() = Ring.name(Ring.vibrations, r.vibrate) + if (r.vibrate.isNotEmpty()) " \u00B7 ${r.power}%" else ""
    expander("vibration", "Vibration", buzzText(), open, redraw) { shown ->
        chips(Ring.vibrations, r.vibrate) { set(r.copy(vibrate = it), RingTest.VIBRATION) }
        if (r.vibrate.isNotEmpty()) {
            slider("Strength", r.power, 10, 100, { set(r, RingTest.VIBRATION) }) {
                r = r.copy(power = it)
                shown.text = buzzText()
            }
            testButton(RingTest.VIBRATION, "Test vibration")
        }
    }

    expander("flash", "Flashlight", Ring.name(Ring.strobes, r.strobe), open, redraw) {
        chips(Ring.strobes, r.strobe) { set(r.copy(strobe = it), RingTest.FLASH) }
        if (r.strobe.isNotEmpty()) testButton(RingTest.FLASH, "Test flashlight")
    }

    if (chime) {
        testButton(RingTest.ALL, "Test sound, vibration, flashlight together")
        return
    }

    val scenes = Govee.scenes(act)
    val scene = scenes.firstOrNull { it.id == r.scene }
    // Until he sets it here, an alarm keeps the fade that was saved with its scene.
    val lightFade = if (r.lightFade >= 0) r.lightFade else (scene?.fadeMinutes ?: 0) * 60
    val lights = if (scene == null) "Off" else scene.name + if (lightFade > 0) " \u00B7 fade ${fadeText(lightFade)}" else ""
    expander("lights", "Govee lights", lights, open, redraw) {
        if (scenes.isEmpty()) note("Make a scene first: gear, then Govee lights.")
        else {
            chips(listOf("" to "Off") + scenes.map { it.id to it.name }, scene?.id ?: "") { set(r.copy(scene = it, lightFade = lightFade)) }
            if (scene != null) {
                setting("Fade in time", fadeText(lightFade)) {
                    askLength("Lights fade in time", lightFade, 60) { set(r.copy(lightFade = it)) }
                }
                button("\u25B6  Test lights") {
                    Prefs(act).lightsLast = ""
                    LightService.start(act, scene.id, lightFade, restart = true)
                }
            }
        }
    }

    val snooze = if (r.snoozes > 0) "${r.snoozeMinutes} min \u00B7 up to ${r.snoozes} time" + (if (r.snoozes == 1) "" else "s") else "Off"
    expander("snooze", "Snooze", snooze, open, redraw) {
        stepper("Times allowed (0 is off)", r.snoozes, 0, 20) { set(r.copy(snoozes = it)) }
        if (r.snoozes > 0) setting("Length", "${r.snoozeMinutes} min") {
            askNumber("Snooze length (minutes)", r.snoozeMinutes, 1, 120, listOf(5, 9, 10, 15)) { set(r.copy(snoozeMinutes = it)) }
        }
    }

    if (canAgain) expander("again", "Ring until done", if (r.again > 0) "every " + hoursText(r.again) else "Off", open, redraw) {
        switch("Ring again until I mark it done", r.again > 0) { set(r.copy(again = if (it) 10 else 0)) }
        if (r.again > 0) setting("Rings again every", hoursText(r.again)) {
            askNumber("Ring again every (minutes)", r.again, 1, 600, listOf(5, 10, 15, 30, 60)) { set(r.copy(again = it)) }
        }
    }

    testButton(RingTest.ALL, "Test sound, vibration, flashlight together")
}

/** The phone shows a flashlight sign in its top row, which would jump in and out with every flash. */
private fun Ui.phoneTopRow(show: Boolean) {
    if (android.os.Build.VERSION.SDK_INT < 30) return
    for (v in listOf(act.window.decorView, box)) v.windowInsetsController?.let {
        if (show) it.show(WindowInsets.Type.statusBars()) else it.hide(WindowInsets.Type.statusBars())
    }
}

/** Minutes and seconds on wheels. */
fun Ui.askLength(title: String, seconds: Int, maxMinutes: Int, onOk: (Int) -> Unit) {
    var m = (seconds / 60).coerceAtMost(maxMinutes)
    var s = seconds % 60
    sheet(title) { d, _ ->
        val names = hrow()
        for (n in listOf("Minutes", "Seconds")) names.addView(
            label2(n, 13f, Theme.dim).also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, -2, 1f)
        )
        val r = columns()
        wheel(r, maxMinutes + 1, m, true, "Minutes", { it.toString() }) { m = it }
        wheel(r, 60, s, true, "Seconds", { (if (it < 10) "0" else "") + it }) { s = it }
        row("Cancel" to { d.dismiss() }, "Save" to {
            d.dismiss()
            onOk(m * 60 + s)
        })
    }
}

/** Where the tested sound is, and a way to jump to any part of it. */
fun Ui.seekBar() {
    val time = text("", Theme.dim, 13f)
    time.gravity = Gravity.CENTER
    val bar = SeekBar(act)
    tint(bar)
    bar.contentDescription = "Part of the sound"
    var held = false
    fun told(at: Int) {
        time.text = Counting.countdown(at.toLong()) + " / " + Counting.countdown(RingTest.length.toLong())
    }
    bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(b: SeekBar?, p: Int, byUser: Boolean) {
            if (byUser) told(p)
        }
        override fun onStartTrackingTouch(b: SeekBar?) {
            held = true
        }
        override fun onStopTrackingTouch(b: SeekBar?) {
            held = false
            RingTest.seek(bar.progress)
        }
    })
    box.addView(bar, LinearLayout.LayoutParams(-1, -2))
    val tick = object : Runnable {
        override fun run() {
            if (!bar.isAttachedToWindow || RingTest.what != RingTest.SOUND) return
            if (!held) {
                bar.max = maxOf(RingTest.length, 1)
                val at = maxOf(RingTest.position, 0)
                bar.progress = at
                told(at)
            }
            bar.postDelayed(this, 250L)
        }
    }
    bar.post(tick)
}

/**
 * Every sound, starred first: tap to pick, star, drag into order, play, delete, import.
 * [usual] adds "Usual sound", which follows the one picked in settings.
 */
fun Ui.soundList(selected: String, usual: Boolean, ringOf: (String) -> Ring, redraw: () -> Unit, onPick: (String) -> Unit) {
    val app = act as MainActivity
    val prefs = app.prefs
    val stars = prefs.favoriteSounds
    val (starred, others) = Sounds.ordered(app).partition { it in stars }

    fun edge(key: String) = outlined(back, 10, key == selected)

    fun Ui.fill(key: String, r: LinearLayout) {
        val name = if (key.isEmpty()) "Usual sound (" + Sounds.label(app, prefs, prefs.soundKey) + ")" else Sounds.label(app, prefs, key)
        val words = label2(name, 15f, if (key == selected) Theme.accent else Theme.text)
        words.maxLines = 1
        words.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        words.gravity = Gravity.CENTER_VERTICAL
        words.setPadding(dp(4), 0, dp(4), 0)
        words.setOnClickListener { onPick(key) }
        if (key.isNotEmpty()) {
            val on = key in stars
            val star = label2(if (on) "\u2605" else "\u2606", 24f, if (on) Theme.accent else Theme.dim)
            star.gravity = Gravity.CENTER
            star.contentDescription = (if (on) "Unstar " else "Star ") + name
            star.background = pressable(frame(10, Hex.REGULAR), Theme.ink(back))
            star.setOnClickListener {
                prefs.favoriteSounds = if (on) stars - key else stars + key
                redraw()
            }
            r.addView(star, LinearLayout.LayoutParams(dp(38), dp(38)))
        }
        r.addView(words, LinearLayout.LayoutParams(0, dp(38), 1f))
        val playing = RingTest.what == RingTest.SOUND && RingTest.key == key
        r.addView(iconButton(if (playing) R.drawable.ic_stop else R.drawable.ic_play, (if (playing) "Stop " else "Play ") + name, size = 38) {
            if (playing) RingTest.stop() else {
                RingTest.start(act, ringOf(key), RingTest.SOUND, redraw)
                redraw()
            }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        val file = Sounds.fileFor(app, key)
        if (file != null) r.addView(iconButton(R.drawable.ic_close, "Delete $name", Theme.dim, 38) {
            confirm("Delete the imported sound \"$name\"?", "Delete") {
                RingTest.stop()
                file.delete()
                if (prefs.soundKey == key) prefs.soundKey = Sounds.builtins[0].key
                if (key == selected) onPick(if (usual) "" else Sounds.builtins[0].key) else redraw()
            }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
    }

    fun part(list: List<String>, all: (List<String>) -> List<String>) = dragList(list, {
        prefs.soundOrder = all(it)
        redraw()
    }, 38, { edge(it) }) { key, r -> fill(key, r) }

    // In settings there is no test button above the list, so the slider comes with it.
    if (!usual && RingTest.what == RingTest.SOUND) seekBar()
    if (usual) {
        val r = hrow(8)
        r.background = edge("")
        r.setPadding(dp(10), 0, 0, 0)
        fill("", r)
    }
    if (starred.isNotEmpty()) part(starred) { it + others }
    if (others.isNotEmpty()) part(others) { starred + it }
    button("Import a sound") {
        app.pickSound { key -> onPick(key) }
    }
}

private fun Ui.tint(s: SeekBar) {
    val color = android.content.res.ColorStateList.valueOf(Theme.fit(Theme.accent, back))
    s.progressTintList = color
    s.thumbTintList = color
    s.setPadding(dp(16), dp(10), dp(16), dp(10))
}

/** A slider with its value written above it. */
fun Ui.slider(name: String, value: Int, min: Int, max: Int, onRelease: () -> Unit, onChange: (Int) -> Unit) {
    val t = text("$name: $value%")
    val s = SeekBar(act)
    s.max = max - min
    s.progress = value - min
    s.contentDescription = name
    tint(s)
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
