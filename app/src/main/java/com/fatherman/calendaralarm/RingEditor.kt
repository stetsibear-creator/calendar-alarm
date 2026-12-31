package com.fatherman.calendaralarm

import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * One Test button with the volume it plays at in small text under it. With a Bluetooth device connected a tap asks where to play.
 * [ring] is what is set now. What it gives back writes the volume again.
 */
internal fun Ui.testRow(name: String, ring: () -> Ring, mine: () -> Boolean, start: (Boolean) -> Unit): () -> Unit {
    val b = countingButton(name, { if (mine()) Counting.countdown(RingTest.left) else null }, {
        askWhere { start(it) }
    }, { RingTest.stop() })
    if (mine()) Testing.mark(b)
    val t = label2("", 12f, Theme.dim)
    t.gravity = Gravity.CENTER
    box.addView(t, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(2) })
    val show = { t.text = "Volume: " + if (ring().silent) "Off" else "${ring().loudness}%" }
    show()
    return show
}

/** Where a test is heard, on a small card from below. Without a Bluetooth device there is nothing to ask. */
fun Ui.askWhere(onPick: (Boolean) -> Unit) {
    if (!BluetoothRing.connected(act)) return onPick(false)
    sheet("Test", tests = false) { d, _ ->
        val row = hrow(8)
        row.gravity = Gravity.TOP
        for ((bt, words) in listOf(false to "Play on phone", true to "Play on Bluetooth")) {
            val half = vcolumn(row)
            if (bt) (half.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
            val b = plainButton(words, false)
            b.maxLines = 1
            b.setPadding(dp(10), 0, dp(10), 0)
            b.setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            b.setOnClickListener {
                d.dismiss()
                onPick(bt)
            }
            half.addView(b, LinearLayout.LayoutParams(-1, dp(52)))
        }
    }
}

/** The settings every alarm has of its own. Each is one line that opens in place. */

/** One setting: its name on the left, what it is set to on the right, and its details underneath once tapped. */
fun Ui.expander(
    key: String, title: String, value: String, open: MutableSet<String>, redraw: () -> Unit,
    warn: String = "", plain: Boolean = false, brief: Boolean = false, wide: Boolean = false, build: Ui.(TextView) -> Unit
) {
    val isOpen = key in open
    val mark = ((open as? Rows)?.mark ?: "") + key
    val inner = LinearLayout(act)
    inner.orientation = LinearLayout.VERTICAL
    // A border round the whole thing only while it is open: closed, the row's own is enough.
    if (isOpen) {
        inner.background = rounded(android.graphics.Color.TRANSPARENT, 20).apply { setStroke(dp(2), Theme.line) }
        inner.setPadding(dp(7), dp(7), dp(7), dp(4))
    }
    box.addView(inner, LinearLayout.LayoutParams(-1, -2).also {
        it.topMargin = dp(8)
        if (wide && isOpen) widen(it)
    })
    val r = Ui(act, inner, back).hrow()
    r.minimumHeight = dp(50)
    r.setPadding(dp(14), dp(6), dp(12), dp(6))
    r.background = pressable(frame(16, on = isOpen), Theme.ink(back))
    if (warn.isEmpty()) r.addView(label2(title, 16f))
    else {
        val names = LinearLayout(act)
        names.orientation = LinearLayout.VERTICAL
        names.addView(label2(title, 16f))
        names.addView(label2(warn, 13f, Theme.bad))
        r.addView(names)
    }
    // Anything picked or switched on reads green; paintOnOff turns "Off" red.
    val v = if (brief) settingsLine(value).also { it.setTextColor(Theme.fit(Theme.good, Theme.buttonFill(back))) } else label2(value, 14f, if (plain) Theme.ink(Theme.buttonFill(back)) else Theme.fit(Theme.good, Theme.buttonFill(back)))
    // A setting that says On or Off says it in green or red, also when it changes while open.
    v.addTextChangedListener(object : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun afterTextChanged(s: android.text.Editable?) {
            if (s != null) paintOnOff(s, back)
        }
    })
    v.text = android.text.SpannableStringBuilder(v.text)
    v.gravity = Gravity.END
    r.addView(v, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(12) })
    r.addView(arrow(isOpen))
    r.contentDescription = "$title, $value" + if (warn.isEmpty()) "" else ", $warn"
    r.setOnClickListener {
        Folding.turn(r, isOpen) {
            if (!open.remove(key)) open.add(key)
            redraw()
        }
    }
    inner.tag = "fold:$mark"
    if (!isOpen) return
    val body = LinearLayout(act)
    body.orientation = LinearLayout.VERTICAL
    body.setPadding(dp(if (wide) 1 else 8), 0, dp(if (wide) 1 else 8), dp(if (wide) 6 else 12))
    inner.addView(body, LinearLayout.LayoutParams(-1, -2))
    with(Ui(act, body, back)) {
        build(v)
        closeTab(inner, mark, title, true) {
            open.remove(key)
            redraw()
        }
    }
}

private val onOffWord = Regex("^(On|Off)\\b")

/** Colors a leading "On" green and "Off" red. */
private fun paintOnOff(s: android.text.Spannable, back: Int) {
    val found = onOffWord.find(s) ?: return
    val color = Theme.fit(if (found.value == "On") Theme.good else Theme.bad, Theme.buttonFill(back))
    s.setSpan(android.text.style.ForegroundColorSpan(color), 0, found.value.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

fun soundName(ui: Ui, key: String): String {
    if (RandomSound.on(key)) return "Random (${RandomSound.left(ui.act, key).size})"
    val prefs = Prefs(ui.act)
    return Sounds.label(ui.act, prefs, Sounds.played(ui.act, prefs, key))
}

/** Fade, volume, and as much of the song's name as fits. */
fun Ui.soundWords(r: Ring, chime: Boolean = false, fade: Boolean = true) = if (r.silent && !chime) "Off" else
    (if (fade && r.soundIn > 0) "fade ${fadeText(r.soundIn)} \u00B7 " else "") + "${r.loudness}% \u00B7 " +
    if (!chime) soundName(this, r.sound)
    else if (RandomSound.on(r.sound)) "Random (${RandomSound.ticked(r.sound).size})"
    else Sounds.label(act, Prefs(act), Sounds.notice(act, r.sound))

private fun flashWords(r: Ring, dims: Boolean) = Ring.name(Ring.strobes, r.strobe) + (if (dims) " \u00B7 ${r.flash}%" else "") +
    (if (r.strobe.isNotEmpty() && r.strobe != "on" && minOf(r.blink, Ring.fastest(r.strobe)) != 100) " \u00B7 speed ${minOf(r.blink, Ring.fastest(r.strobe))}%" else "")

private fun fadeText(seconds: Int) = Counting.countdown(seconds * 1000L)

private fun fadeWord(seconds: Int) = if (seconds <= 0) "Off" else fadeText(seconds)

/**
 * Sound, vibration, flashlight, Govee lights and snooze. [onChange] only has to save; [redraw] draws again.
 * [chime] is for a notification: no snooze, no lights.
 * [upNow] adds "Are you up?" and is what counts while the alarm itself says nothing about it. [usual] is for the default
 * settings, where the sound that is picked becomes the usual one. A [template] is any set of default settings: there, what
 * is switched off can be set all the same, for when it is switched on. [calendar] is for calendar alarms. [defaults] is what "Notify before" starts from, if not the default alarm settings. A [timer] has no snooze, but the choice of its countdown notification.
 */
fun Ui.ringRows(
    current: Ring, open: MutableSet<String>, redraw: () -> Unit, chime: Boolean = false,
    upNow: Int? = null, usual: Boolean = false, timer: Boolean = false, notes: Boolean = true,
    puzzle: (Ui.() -> Unit)? = null, preview: ((Ring) -> Unit)? = null, defaults: Ring? = null,
    template: Boolean = usual, calendar: Boolean = false, onChange: (Ring) -> Unit
) {
    var r = if (chime) current.copy(fade = minOf(current.soundIn, ChimeService.MOST_FADE), soundFade = 0) else current
    fun save(new: Ring) {
        r = new
        onChange(new)
    }
    /** What a setting starts from when it is switched on. */
    val base = if (template) null else defaults ?: Prefs(act).alarmDefault.ring
    /** Turns one test on or off; a changed setting restarts a test that is running. */
    fun test(part: String, bluetooth: Boolean = false) {
        val blinks = r.strobe.isNotEmpty() && (part == RingTest.FLASH || part == RingTest.ALL)
        RingTest.start(act, r, part, chime, bluetooth) {
            if (blinks) phoneTopRow(true)
            redraw()
        }
        if (blinks && RingTest.what != null) phoneTopRow(false)
        redraw()
    }
    fun set(new: Ring, part: String = "") {
        val again = part.isNotEmpty() && RingTest.what == part
        save(new)
        val off = (part == RingTest.SOUND && new.silent) || (part == RingTest.VIBRATION && new.vibrate.isEmpty()) || (part == RingTest.FLASH && new.strobe.isEmpty())
        // Nothing is left to test once it is switched off.
        if (again && off) RingTest.stop()
        if (again && !off) test(part, RingTest.bluetooth) else redraw()
    }
    if (RingTest.what == null) testingTwo = null
    /** The volumes under the Test buttons follow the bar. */
    val volumes = ArrayList<() -> Unit>()
    fun Ui.testButtons(part: String, name: String) {
        volumes.add(testRow(name, { r }, { testingTwo == null && RingTest.what == part }) { bt ->
            testingTwo = null
            test(part, bt)
        })
    }
    // Vibration and flashlight are the phone's own, so one button.
    fun Ui.testButton(part: String, name: String) = countingButton(
        name, { if (testingTwo == null && RingTest.what == part) Counting.countdown(RingTest.left) else null },
        { testingTwo = null; test(part) }, { RingTest.stop() }
    ).also { if (testingTwo == null && RingTest.what == part) Testing.mark(it) }
    fun soundText() = soundWords(r, chime, fade = false)

    expander("sound", if (usual) "Usual sound" else "Sound", soundText(), open, redraw,
        warn = if (!chime && r.silent && r.vibrate.isEmpty() && r.strobe.isEmpty() && r.scene.isEmpty()) "No sound, vibration or light" else "") { shown ->
        if (chime || !r.silent || template) {
            slider("Volume", r.loudness, 1, 100, { save(r) }) {
                r = r.copy(loudness = it)
                shown.text = soundText()
                if (testingTwo == null) RingTest.volume(it)
                for (v in volumes) v()
            }
            if (!chime) ownFade("Sound", r, r.soundFade, { r.copy(soundFade = it) }) { set(it) }
            if (chime || !r.silent) testButtons(RingTest.SOUND, "Test")
        }
        if (usual) {
            label("PLAYS IN EVERY ALARM SET TO \"USUAL SOUND\"")
            val prefs = Prefs(act)
            // Until it is saved as default, the new one only stands in [r].
            soundList(r.sound.ifEmpty { prefs.soundKey }, false, open, { r.copy(sound = it) }, redraw) {
                set(r.copy(sound = if (it == prefs.soundKey) "" else it), RingTest.SOUND)
            }
            return@expander
        }
        if (RingTest.what == RingTest.SOUND) seekBar()
        soundList(r.sound, !chime, open, { r.copy(sound = it) }, redraw, chime) { set(r.copy(sound = it), RingTest.SOUND) }
        // Some of the bowls ask to be named.
        if (chime) expander("credits", "Sound credits", "", open, redraw) {
            note("Singing bowls from Freesound, trimmed and leveled. Big low: Garuda1982 (CC0). Nepalese: Benboncan; small high and crystal: juskiddink (CC BY 4.0). Stick tap: BigSoundBank. Deep and deepest: dersinnsspace (CC0). Clear ring and side strike: RutgerMuller (CC0).")
        }
    }

    // A notification vibrates like any app's and has no flashlight.
    // One fade in for the sound, the vibration and the flashlight; what is off stays off.
    // A notification is only its sound, and over soon, so it has a few seconds at most to get loud.
    if (chime) {
        setting("Fade in", fadeWord(r.fade)) {
            askSeconds("Fade in", r.fade, ChimeService.MOST_FADE) { set(r.copy(fade = minOf(it, ChimeService.MOST_FADE))) }
        }
        testButtons(RingTest.ALL, "Test")
        return
    }

    fun buzzText() = Ring.name(Ring.vibrations, r.vibrate) + if (r.vibrate.isNotEmpty()) " \u00B7 ${r.power}%" + (if (r.pace != 100 && r.vibrate != "nonstop") " \u00B7 speed ${r.pace}%" else "") else ""
    expander("vibration", "Vibration", buzzText(), open, redraw) { shown ->
        chips(Ring.vibrations, r.vibrate) { set(r.copy(vibrate = it), RingTest.VIBRATION) }
        if (r.vibrate.isEmpty() && template) whenOn()
        if (r.vibrate.isNotEmpty() || template) {
            slider("Strength", r.power, 10, 100, { set(r, RingTest.VIBRATION) }) {
                r = r.copy(power = it)
                shown.text = buzzText()
            }
            // One without pauses has no speed.
            if (r.vibrate != "nonstop") slider("Speed", r.pace, Buzz.SLOWEST, Buzz.FASTEST, { set(r, RingTest.VIBRATION) }) {
                r = r.copy(pace = it)
                shown.text = buzzText()
            }
            ownFade("Vibration", r, r.buzzFade, { r.copy(buzzFade = it) }) { set(it) }
            if (r.vibrate.isNotEmpty()) testButton(RingTest.VIBRATION, "Test vibration")
        }
    }

    val dims = (r.strobe.isNotEmpty() || template) && Strobe.canDim(act)
    fun flashText() = flashWords(r, dims && r.strobe.isNotEmpty())
    expander("flash", "Flashlight", flashText(), open, redraw) { shown ->
        chips(Ring.strobes, r.strobe) { set(r.copy(strobe = it), RingTest.FLASH) }
        if (r.strobe.isEmpty() && template) whenOn()
        if (dims) slider("Strength", r.flash, 1, 100, { set(r, RingTest.FLASH) }) {
            r = r.copy(flash = it)
            shown.text = flashText()
        }
        // A light that stays on has no speed.
        val most = if (r.strobe.isEmpty()) Ring.fastest("slow") else Ring.fastest(r.strobe)
        if ((r.strobe.isNotEmpty() || template) && r.strobe != "on") slider("Speed", minOf(r.blink, most), Ring.SLOWEST_BLINK, most, { set(r, RingTest.FLASH) }) {
            r = r.copy(blink = it)
            shown.text = flashText()
        }
        if (dims) ownFade("Flashlight", r, r.flashFade, { r.copy(flashFade = it) }) { set(it) }
        if (r.strobe.isNotEmpty()) testButton(RingTest.FLASH, "Test flashlight")
    }

    fadeRow("fade", "Sync sound, vibration and flashlight", r, open, redraw, template) { set(it) }

    val scenes = Govee.scenes(act)
    val scene = scenes.firstOrNull { it.id == r.scene }
    // Until he sets it here, an alarm keeps the fade that was saved with its scene.
    val lightFade = if (r.lightFade >= 0) r.lightFade else (scene?.fadeMinutes ?: 0) * 60
    val lights = if (scene == null) "Off" else scene.name + (if (lightFade > 0) " \u00B7 over ${fadeText(lightFade)}" else " \u00B7 at once") + when (r.lightWhen) {
        "" -> ""
        Ring.LIGHTS_LATER -> " \u00B7 ends ${r.lightEnd} min after alarm"
        else -> " \u00B7 " + Ring.name(Ring.lightTimes, r.lightWhen).replaceFirstChar { it.lowercase() }
    }
    expander("lights", "Govee lights", lights, open, redraw) {
        val app = act as? MainActivity
        if (scenes.isEmpty()) app?.let { lightSettings(it, redraw) }
        else {
            chips(listOf("" to "Off") + scenes.map { it.id to it.name }, scene?.id ?: "") { set(r.copy(scene = it, lightFade = lightFade)) }
            if (scene == null && template) whenOn()
            if (scene != null || template) {
                setting("Light change time", fadeText(lightFade)) {
                    askLength("Light change time", lightFade, 60) { set(r.copy(lightFade = it)) }
                }
                label("When the lights change")
                chips(Ring.lightTimes, r.lightWhen) { set(r.copy(lightWhen = it, lightFade = lightFade)) }
                if (r.lightWhen == Ring.LIGHTS_LATER) setting("Ends after the alarm by", "${r.lightEnd} min") {
                    askNumber("Lights done this long after the alarm (minutes)", r.lightEnd, 1, 120, listOf(2, 5, 10, 15, 30)) { set(r.copy(lightEnd = it)) }
                }
                if (scene != null) countingButton("Test lights", {
                    if (!LightService.testing || lightsTwo) null
                    else if (LightService.testEnds == 0L) "calling lights"
                    else Counting.countdown(LightService.testEnds - SystemClock.elapsedRealtime())
                }, {
                    lightsTwo = false
                    Prefs(act).lightsLast = ""
                    LightService.start(act, scene.id, lightFade, restart = true, why = "Test lights")
                }, { LightService.stopTest(act) }).let { Testing.mark(it) }
            }
            if (app != null) expander("bulbs", "Scenes and lights", "", open, redraw) { lightSettings(app, redraw) }
        }
    }

    if (!timer) stepTwoRow(r, open, redraw, base, template) { set(it) }

    // How it is stopped comes after what it does.
    testButtons(RingTest.ALL, "Test all")

    val length = if (r.snoozeMinutes > 0) spanText(r.snoozeMinutes) else ""
    val snooze = if (r.snoozes == 0) "Off" else (if (!r.choose) length else if (length.isEmpty()) "Pick when it rings" else "$length or pick") +
        (if (r.snoozes >= Ring.NO_LIMIT) "" else " \u00B7 up to ${r.snoozes} time" + if (r.snoozes == 1) "" else "s")
    if (timer) check("Countdown notification", r.countdown) { set(r.copy(countdown = it)) }
    else expander("snooze", "Snooze", snooze, open, redraw) {
        stepper("Times allowed (0 is off)", minOf(r.snoozes, Ring.NO_LIMIT), 0, 20, endless = Ring.NO_LIMIT) { set(r.copy(snoozes = it)) }
        if (r.snoozes == 0 && template) whenOn()
        if (r.snoozes > 0 || template) {
            switch("Pick the time when it rings", r.choose) { set(r.copy(choose = it).let { n -> if (it || n.snoozeMinutes > 0) n else n.withDefault(true, base) }) }
            if (!r.choose) setting("Length", spanText(r.defaultLength(base))) {
                askDays("Snooze length", r.defaultLength(base)) { set(r.copy(snoozeMinutes = it)) }
            }
            if (r.choose || template) snoozeButtons(r, calendar) { set(it) }
            if (r.choose) defaultButton(r, base, template) { set(it) }
        }
    }
    puzzle?.invoke(this)
    aheadRow(r, open, redraw, if (timer) "goes off" else "rings", listOfNotNull(defaults, Prefs(act).alarmDefault.ring), template, { save(it) }) { set(it) }

    if (upNow != null) {
        val up = if (r.up >= 0) r.up else upNow
        expander("up", "Are you up?", if (up > 0) "Asks after " + hoursText(up) else "Off", open, redraw) {
            val length = if (up > 0) up else r.upLength(base, Prefs(act).upMinutes)
            switch("Ask after it is turned off", up > 0) { set(if (it) r.copy(up = length) else r.copy(up = 0, upSet = length)) }
            if (up == 0 && template) whenOn()
            if (up > 0 || template) setting("Time until it asks", hoursText(length)) {
                askNumber("Time until it asks (minutes)", length, 1, 60, listOf(3, 5, 10, 15, 30)) { set(if (up > 0) r.copy(up = it) else r.copy(upSet = it)) }
            }
            if (up > 0 || template) noticeSound(r.upRing ?: Prefs(act).noticeDefault, "upSound", open, redraw, { save(r.copy(upRing = it)) }) { set(r.copy(upRing = it)) }
            if (up > 0 || template) wideButton(R.drawable.ic_play, "Test screen", "Test the screen of Are you up?") { UpActivity.test(act) }
        }
    }

    // The extras.
    if (notes && !timer) notesRow(r, open, redraw, usual, preview, { save(it) }) { set(it) }
    echoRow(r, open, redraw) { set(r.copy(echo = it)) }
}

/** Which part of step two is being tested, so that step one's button of the same kind does not count too. */
private var testingTwo: Ring? = null
    set(v) {
        field = v
        testingAhead = false
    }
/** The test that runs is the one of "Notify before". It is not step one's either, so [testingTwo] is set then too. */
private var testingAhead = false
/** Which of the two it is. */
private var testingKey = ""
/** The light test that runs is the one of step two. */
private var lightsTwo = false

/** Over what is only used once the setting is switched on. */
internal fun Ui.whenOn() {
    label("USED WHEN SWITCHED ON")
}

/** The buttons "Snooze" opens when it rings, from the shortest to the longest; a tap changes one. */
private fun Ui.snoozeButtons(r: Ring, calendar: Boolean, set: (Ring) -> Unit) {
    val times = Prefs(act).snoozeTimes(r, calendar)
    label("SNOOZE BUTTONS")
    for (three in times.withIndex().chunked(3)) row(*three.map { (i, m) ->
        fun put(new: Int) {
            if (new in times && new != m) (act as? MainActivity)?.toast("There is a button for that already")
            else set(r.copy(times = Ring.ordered(times.mapIndexed { j, x -> if (i == j) new else x })))
        }
        (if (m == Ring.ASK) CUSTOM else hoursText(m)) to fun() {
            askDays("Snooze button", if (m == Ring.ASK) 60 else m, taken = m != Ring.ASK && Ring.ASK in times, isCustom = m == Ring.ASK, custom = { put(Ring.ASK) }) { put(it) }
            Unit
        }
    }.toTypedArray())
}

/** The button that takes the place of "Snooze" once the others are open: its switch is on it, and a tap changes its time. */
private fun Ui.defaultButton(r: Ring, base: Ring?, template: Boolean, set: (Ring) -> Unit) {
    val on = r.snoozeMinutes > 0
    val length = r.defaultLength(base)
    val line = hrow(8)
    val fill = Theme.buttonFill(back)
    line.background = pressable(outlined(fill, 20, style = Hex.POINTED), Theme.ink(fill))
    line.minimumHeight = dp(68)
    line.setPadding(dp(24), dp(6), dp(18), dp(6))
    val ink = Theme.ink(fill)
    val words = vcolumn(line)
    words.gravity = Gravity.CENTER
    fun put(s: String, size: Float, color: Int) {
        val t = label2(s, size, color)
        t.gravity = Gravity.CENTER
        words.addView(t, LinearLayout.LayoutParams(-1, -2))
    }
    if (on || template) put(if (on) "Default" else "Default when on: " + spanText(length), 12f, Theme.fit(Theme.dim, fill))
    put(if (on) "Snooze " + spanText(length) else "Snooze", 18f, ink)
    line.addView(bareSwitch(on, "Default snooze time on or off") { set(r.withDefault(it, base)) })
    if (on || template) line.setOnClickListener {
        askDays("Default snooze time", length) { set(if (on) r.copy(snoozeMinutes = it) else r.copy(snoozeSet = it)) }
    }
}

/** The "Fade in" inside "Sound", "Vibration" or "Flashlight": its [own], or the one all share, which is then set from here too. */
private fun Ui.ownFade(name: String, r: Ring, own: Int, put: (Int) -> Ring, set: (Ring) -> Unit) {
    if (r.shared) setting("Fade in", "Synced " + fadeText(r.fade)) { askLength("Fade in, synced", r.fade, 30) { set(r.copy(synced = true, fade = it)) } }
    else setting("Fade in", fadeWord(own)) { askLength("$name fade in", own, 30) { set(put(it)) } }
}

/** "Fade in" for all at once: green with its time while it syncs them, red "Off" while each has its own. */
private fun Ui.fadeRow(key: String, words: String, r: Ring, open: MutableSet<String>, redraw: () -> Unit, template: Boolean, set: (Ring) -> Unit) =
    expander(key, "Fade in", if (r.shared) "Synced " + fadeText(r.fade) else "Off", open, redraw) {
        switch(words, r.shared) { set(r.share(it)) }
        if (r.shared) setting("Time", fadeText(r.fade)) { askLength("Fade in, synced", r.fade, 30) { set(r.copy(synced = true, fade = it)) } }
        else if (template) {
            whenOn()
            val next = r.share(true).fade
            setting("Time", fadeText(next)) { askLength("Fade in, synced", next, 30) { set(r.copy(synced = true, fade = it)) } }
        }
    }

/** A second set of sound, flashlight and lights, for when nothing is done about the alarm. */
private fun Ui.stepTwoRow(r: Ring, open: MutableSet<String>, redraw: () -> Unit, base: Ring?, template: Boolean, set: (Ring) -> Unit) {
    val on = r.twoAfter > 0 && r.stepTwo != null
    val words = if (!on) "Off" else (if (r.twoStop) "Turns off after " else "After ") + fadeText(r.twoAfter)
    expander("two", "If I don't get up", words, open, redraw) {
        // It starts as a copy of step one, so only what should differ has to be changed.
        switch("Switch if I don't dismiss or snooze", on) {
            set(r.withTwo(it, base))
        }
        if (!on && !template) return@expander
        if (!on) whenOn()
        val t = r.stepTwo ?: r.copy(twoAfter = 0, stepTwo = null)
        val after = if (r.twoStop) "Turns off after" else "Switches after"
        val length = r.twoLength(base)
        setting(after, fadeText(length)) {
            askLength(after, length, 60) { n -> maxOf(n, 5).let { set(if (on) r.copy(twoAfter = it) else r.copy(twoSet = it)) } }
        }
        switch("Turn the alarm off instead", r.twoStop) { set(r.copy(twoStop = it)) }
        if (r.twoStop) return@expander
        var two: Ring = t
        fun change(new: Ring) {
            two = new
            if (testingTwo != null) RingTest.stop()
            testingTwo = null
            set(r.copy(stepTwo = new))
        }
        fun Ui.test(part: String, name: String) {
            fun mine() = testingTwo != null && !testingAhead && RingTest.what == part
            countingButton(name, { if (mine()) Counting.countdown(RingTest.left) else null }, {
                testingTwo = two
                RingTest.start(act, two, part) { redraw() }
                redraw()
            }, { RingTest.stop() }).also { if (mine()) Testing.mark(it) }
        }
        fun words() = soundWords(two, fade = false)
        expander("twoSound", "Sound", words(), open, redraw) { shown ->
            var volume = {}
            if (!two.silent) slider("Volume", two.loudness, 1, 100, { set(r.copy(stepTwo = two)) }) {
                two = two.copy(loudness = it)
                shown.text = words()
                if (testingTwo != null && !testingAhead) RingTest.volume(it)
                volume()
            }
            if (!two.silent) ownFade("Sound", two, two.soundFade, { two.copy(soundFade = it) }) { change(it) }
            if (!two.silent) volume = testRow("Test", { two }, { testingTwo != null && !testingAhead && RingTest.what == RingTest.SOUND }) { bt ->
                testingTwo = two
                RingTest.start(act, two, RingTest.SOUND, onBluetooth = bt) { redraw() }
                redraw()
            }
            soundList(two.sound, true, open, { two.copy(sound = it) }, redraw, second = true) { change(two.copy(sound = it)) }
        }
        val dims = (two.strobe.isNotEmpty() || template) && Strobe.canDim(act)
        fun flash() = flashWords(two, dims && two.strobe.isNotEmpty())
        expander("twoFlash", "Flashlight", flash(), open, redraw) { shown ->
            chips(Ring.strobes, two.strobe) { change(two.copy(strobe = it)) }
            if (two.strobe.isEmpty() && template) whenOn()
            if (dims) slider("Strength", two.flash, 1, 100, { change(two) }) {
                two = two.copy(flash = it)
                shown.text = flash()
            }
            val most = if (two.strobe.isEmpty()) Ring.fastest("slow") else Ring.fastest(two.strobe)
            if ((two.strobe.isNotEmpty() || template) && two.strobe != "on") slider("Speed", minOf(two.blink, most), Ring.SLOWEST_BLINK, most, { change(two) }) {
                two = two.copy(blink = it)
                shown.text = flash()
            }
            if (dims) ownFade("Flashlight", two, two.flashFade, { two.copy(flashFade = it) }) { change(it) }
            if (two.strobe.isNotEmpty()) test(RingTest.FLASH, "Test flashlight")
        }
        fadeRow("twoFade", "Sync sound and flashlight", two, open, redraw, template) { change(it) }
        val scenes = Govee.scenes(act)
        val scene = scenes.firstOrNull { it.id == two.scene }
        val fade = if (two.lightFade >= 0) two.lightFade else (scene?.fadeMinutes ?: 0) * 60
        val lights = if (scene == null) "Off" else scene.name + (if (fade > 0) " \u00B7 over ${fadeText(fade)}" else " \u00B7 at once")
        expander("twoLights", "Govee lights", lights, open, redraw) {
            if (scenes.isEmpty()) note("No scenes yet. Make one in the \"Govee lights\" row above.")
            else {
                chips(listOf("" to "Off") + scenes.map { it.id to it.name }, scene?.id ?: "") { change(two.copy(scene = it, lightFade = fade)) }
                if (scene == null && template) whenOn()
                if (scene != null || template) {
                    setting("Light change time", fadeText(fade)) { askLength("Light change time", fade, 60) { change(two.copy(lightFade = it)) } }
                    if (scene != null) countingButton("Test lights", {
                        if (!LightService.testing || !lightsTwo) null
                        else if (LightService.testEnds == 0L) "calling lights"
                        else Counting.countdown(LightService.testEnds - SystemClock.elapsedRealtime())
                    }, {
                        lightsTwo = true
                        Prefs(act).lightsLast = ""
                        LightService.start(act, scene.id, fade, restart = true, why = "Test lights, step two")
                    }, { LightService.stopTest(act) }).let { Testing.mark(it) }
                }
            }
        }
    }
}

/** A notification some time before: whether, how long before, and all a notification can be set to. [defaults] are what it starts from. */
private fun Ui.aheadRow(
    r: Ring, open: MutableSet<String>, redraw: () -> Unit, rings: String, defaults: List<Ring>, template: Boolean, keep: (Ring) -> Unit, set: (Ring) -> Unit
) = expander("ahead", "Notify before", if (r.ahead) spanText(r.aheadMin) + " before" else "Off", open, redraw) {
    switch("Notify me before it $rings", r.ahead) { set(r.withAhead(it, *defaults.toTypedArray())) }
    if (!r.ahead && !template) return@expander
    if (!r.ahead) whenOn()
    val a = r.aheadRing ?: r.withAhead(true, *defaults.toTypedArray()).aheadRing ?: return@expander
    setting("Time before", spanText(r.aheadMin)) { askDays("Notify before", r.aheadMin) { set(r.copy(aheadMin = it, aheadRing = a)) } }
    noticeSound(a, "aheadSound", open, redraw, { keep(r.copy(aheadRing = it)) }) { set(r.copy(aheadRing = it)) }
}

/** All a notification can be set to: its sound, volume and fade in. [keep] saves without drawing again, [set] draws again. */
private fun Ui.noticeSound(start: Ring, key: String, open: MutableSet<String>, redraw: () -> Unit, keep: (Ring) -> Unit, set: (Ring) -> Unit) {
    var n: Ring = start
    val volumes = ArrayList<() -> Unit>()
    fun test(part: String, bluetooth: Boolean) {
        testingTwo = n
        testingAhead = true
        testingKey = key
        RingTest.start(act, n, part, true, bluetooth) { redraw() }
        redraw()
    }
    fun Ui.tests(part: String) {
        volumes.add(testRow("Test", { n }, { testingAhead && testingKey == key && RingTest.what == part }) { test(part, it) })
    }
    fun change(new: Ring) {
        if (testingAhead) RingTest.stop()
        set(new)
    }
    fun words() = soundWords(n, true, fade = false)
    expander(key, "Sound", words(), open, redraw) { shown ->
        slider("Volume", n.loudness, 1, 100, { keep(n) }) {
            n = n.copy(loudness = it)
            shown.text = words()
            if (testingAhead) RingTest.volume(it)
            for (v in volumes) v()
        }
        tests(RingTest.SOUND)
        soundList(n.sound, false, open, { n.copy(sound = it) }, redraw, chime = true, second = true) { change(n.copy(sound = it)) }
    }
    setting("Fade in", fadeWord(n.fade)) {
        askSeconds("Fade in", n.fade, ChimeService.MOST_FADE) { change(n.copy(fade = it)) }
    }
    tests(RingTest.ALL)
}

/** The phone shows a flashlight sign in its top row, which would jump in and out with every flash. */
private fun Ui.phoneTopRow(show: Boolean) {
    if (android.os.Build.VERSION.SDK_INT < 30) return
    for (v in listOf(act.window.decorView, box)) v.windowInsetsController?.let {
        if (show) it.show(WindowInsets.Type.statusBars()) else it.hide(WindowInsets.Type.statusBars())
    }
}

/** Seconds alone on a wheel, for what can't be longer than [most]. */
private fun Ui.askSeconds(title: String, seconds: Int, most: Int, onOk: (Int) -> Unit) {
    var s = seconds.coerceIn(0, most)
    sheet(title) { d, _ ->
        label2("Seconds", 13f, Theme.dim).also { it.gravity = Gravity.CENTER; box.addView(it) }
        wheel(columns(), most + 1, s, true, "Seconds", { it.toString() }) { s = it }
        pictureRow(Choice(0, "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) {
            d.dismiss()
            onOk(s)
        }, high = 56)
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
        pictureRow(Choice(0, "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) {
            d.dismiss()
            onOk(m * 60 + s)
        }, high = 56)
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

/** How far the lists of sounds reach into the margins of their panel, so that names get more room. */
const val SOUND_ROOM = 8

/**
 * The parts of one sound in a list: star, name, gear, play. The buttons are small and close together,
 * so the name gets the room; a long one goes onto a second line. Play is last, so it makes one straight edge.
 */
fun Ui.soundCells(
    r: LinearLayout, name: String, on: Boolean, starred: Boolean?, onStar: () -> Unit, onPick: () -> Unit,
    onGear: (() -> Unit)?, playing: Boolean, onPlay: (() -> Unit)?
) {
    val small = SmallCell()
    r.clipChildren = false
    fun put(v: android.view.View, width: Int, weight: Float = 0f) {
        // The first one follows the drag handle, if there is one.
        val gap = if (r.childCount > 0 || starred != null) small.gap else 0
        r.addView(v, LinearLayout.LayoutParams(width, dp(small.high), weight).also { it.marginStart = dp(gap) })
    }
    fun button(res: Int, what: String, color: Int = Theme.text, run: () -> Unit) {
        val b = iconButton(res, what, color, onClick = run)
        small.shape(this, b)
        put(b, dp(small.wide))
    }
    if (starred != null) button(if (starred) R.drawable.ic_star else R.drawable.ic_star_off,
        (if (starred) "Unstar " else "Star ") + name, if (starred) Theme.accent else Theme.text, onStar)
    val words = label2("", 14f)
    // Plain words: "AM" in a song's name is not a time.
    words.text = name
    words.gravity = Gravity.CENTER
    words.includeFontPadding = false
    words.setPadding(dp(10), 0, dp(10), 0)
    val color = if (on) Theme.accent else Theme.buttonFill(back)
    words.setTextColor(if (on) Theme.onAccent else Theme.ink(color))
    words.background = pressable(outlined(color, 14, on, Hex.POINTED, fine = true), Theme.ink(color))
    words.setOnClickListener { onPick() }
    put(words, 0, 1f)
    if (onGear != null) button(R.drawable.ic_gear, "Settings of $name", run = onGear)
    if (onPlay != null) button(if (playing) R.drawable.ic_stop else R.drawable.ic_play, (if (playing) "Stop " else "Play ") + name, run = onPlay)
    if (playing) Testing.mark(r.getChildAt(r.childCount - 1))
}

/** The small play button of a sound: as the Test button above it, at the volume that stands there. [second] is step two. */
internal fun Ui.playRow(r: Ring, chime: Boolean, second: Boolean, redraw: () -> Unit) =
    askWhere { bt ->
        testingTwo = if (second) r else null
        RingTest.start(act, r, RingTest.SOUND, chime, bt, redraw)
        redraw()
    }

/**
 * Every sound, starred first: tap to pick, star, drag into order, play, gear to rename or delete, import.
 * [usual] adds "Usual sound", which follows the one picked in settings, and "Random".
 */
fun Ui.soundList(
    selected: String, usual: Boolean, open: MutableSet<String>, ringOf: (String) -> Ring, redraw: () -> Unit, chime: Boolean = false, second: Boolean = false,
    onPick: (String) -> Unit
) {
    if (chime) return noticeList(selected, open, ringOf, redraw, onPick)
    val app = act as MainActivity
    val prefs = app.prefs
    val stars = prefs.favoriteSounds
    // A file that was deleted no longer counts, so what is ticked is what plays.
    val random = RandomSound.on(selected)
    val chosen = if (chime) Sounds.notice(app, selected) else if (random || selected.isEmpty() || Sounds.played(app, prefs, selected) == selected) selected else if (usual) "" else Sounds.played(app, prefs, "")
    val (starred, others) = Sounds.ordered(app, chime).partition { it in stars }

    /** Name and trash of an imported sound. */
    fun gear(key: String, name: String) = sheet("Sound settings") { d, _ ->
        var typed = name
        field(name, "Name").addTextChangedListener(afterText { typed = it })
        pictureRow(
            Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
            Choice(R.drawable.ic_trash, "", "Delete $name") {
                d.dismiss()
                RingTest.stop()
                Sounds.fileFor(app, key)?.delete()
                prefs.nameSound(key, "")
                if (prefs.soundKey == key) prefs.soundKey = Sounds.builtins[0].key
                if (key == chosen) onPick(if (usual || chime) "" else Sounds.builtins[0].key) else redraw()
            },
            Choice(0, "Save", main = true) {
                prefs.nameSound(key, typed.trim())
                d.dismiss()
                redraw()
            }, high = 56
        )
    }

    fun Ui.fill(key: String, r: LinearLayout) {
        val name = if (key.isEmpty()) "Usual: " + soundName(this, "") else Sounds.label(app, prefs, key)
        val playing = RingTest.what == RingTest.SOUND && RingTest.key == key
        soundCells(r, name, key == chosen, if (key.isEmpty()) null else key in stars, {
            prefs.favoriteSounds = if (key in stars) stars - key else stars + key
            redraw()
        }, { onPick(key) }, if (Sounds.fileFor(app, key) != null) ({ gear(key, name) }) else null, playing) {
            if (playing) RingTest.stop() else {
                playRow(ringOf(key), chime, second, redraw)
            }
        }
    }

    fun Ui.part(list: List<String>, all: (List<String>) -> List<String>) = dragList(list, {
        // Dragging in one list keeps the order of the other.
        val moved = all(it)
        prefs.soundOrder = moved + prefs.soundOrder.filter { key -> key !in moved }
        redraw()
    }, SmallCell().high, small = SmallCell()) { key, r -> fill(key, r) }

    // In settings there is no test button above the list, so the slider comes with it.
    if (!usual && RingTest.what == RingTest.SOUND) seekBar()
    if (usual) wider(SOUND_ROOM) { soundCells(hrow(6), "Off", selected == Sounds.OFF, null, {}, { onPick(Sounds.OFF) }, null, false, null) }
    if (usual) randomRow(selected, chosen, open, redraw, onPick)
    wider(SOUND_ROOM) {
        if (usual) fill("", hrow(6))
        if (starred.isNotEmpty()) part(starred) { it + others }
        if (others.isNotEmpty()) part(others) { starred + it }
    }
    button("Import sounds") {
        app.pickSound({ key -> onPick(key) }, redraw, chime)
    }
}

private const val RANDOM = "soundRandom"

/** "Random" and, while it is open, every sound to tick. [chosen] is the one that is picked now; it starts out ticked. */
private fun Ui.randomRow(selected: String, chosen: String, open: MutableSet<String>, redraw: () -> Unit, onPick: (String) -> Unit) {
    val random = RandomSound.on(selected)
    val ticked = RandomSound.left(act, selected)
    val shown = random && RANDOM in open
    wider(SOUND_ROOM) { soundCells(hrow(6), (if (ticked.isEmpty()) "Random" else "Random (${ticked.size})") + if (shown) "  \u25BE" else "  \u25B8", random, null, {}, {
        // The first tap picks it and opens it; after that a tap opens and closes it.
        if (random && shown) open.remove(RANDOM) else open.add(RANDOM)
        if (random) redraw() else onPick(RandomSound.of(listOf(chosen).filter { it.isNotEmpty() && it != Sounds.OFF }))
    }, null, false, null) }
    if (!shown) return
    val prefs = Prefs(act)
    val all = Sounds.ordered(act)
    val entries = RandomSound.entries(selected).filter { it.key in ticked }
    fun put(list: List<RandomSound.Entry>) = onPick(RandomSound.shared(list))
    // Until he sets a share, all come equally often.
    val even = if (entries.any { it.share > 0 }) entries else SoundShare.shares(entries.map { it.copy(share = maxOf(1, 100 / entries.size)) }, -1)
    if (even.size > 1) mixCard("Ticked (${even.size})", even) { put(it) }
    for (key in all) check(Sounds.label(act, prefs, key), key in ticked) { on ->
        // Deleted ones go by themselves.
        // Once he has set shares, the ticks keep them.
        if (entries.none { it.share > 0 }) onPick(RandomSound.of(all.filter { if (it == key) on else it in ticked }))
        else put(if (on) SoundShare.with(entries, key, Int.MAX_VALUE) ?: entries else SoundShare.without(entries, key))
    }
}

/** A slider in the app's own shape: a bar with ends like a button's and a small true shape to hold. */
fun Ui.seekLook(s: SeekBar, color: Int, empty: Int, line: Int) {
    s.progressTintList = null
    s.thumbTintList = null
    s.progressBackgroundTintList = null
    val bar = android.graphics.drawable.LayerDrawable(arrayOf(
        rounded(empty, 10, Hex.POINTED).apply { setStroke(dp(2), line, Hex.FINE) },
        android.graphics.drawable.ClipDrawable(rounded(color, 10, Hex.POINTED).apply { setStroke(dp(2), line, Hex.FINE) }, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL)
    ))
    bar.setId(0, android.R.id.background)
    bar.setId(1, android.R.id.progress)
    for (i in 0..1) {
        bar.setLayerHeight(i, dp(14))
        bar.setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
    }
    s.progressDrawable = bar
    val knob = rounded(color, 10, Hex.REGULAR).apply {
        setStroke(dp(3), Theme.ink(color), Hex.FINE)
        setSize(dp(30), dp(32))
    }
    s.thumb = knob
    s.thumbOffset = dp(15)
    s.splitTrack = false
    s.minimumHeight = dp(44)
    s.setPadding(dp(18), dp(6), dp(18), dp(6))
}

internal fun Ui.tint(s: SeekBar) {
    seekLook(s, Theme.fit(Theme.accent, back), Theme.buttonFill(back), edge())
}

/** A slider with its value written above it. */
fun Ui.slider(name: String, value: Int, min: Int, max: Int, onRelease: () -> Unit, unit: String = "%", onChange: (Int) -> Unit) {
    val t = text("$name: $value$unit")
    val s = SeekBar(act)
    s.max = max - min
    s.progress = value - min
    s.contentDescription = name
    tint(s)
    s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar?, p: Int, byUser: Boolean) {
            t.text = "$name: ${p + min}$unit"
            if (byUser) onChange(p + min)
        }
        override fun onStartTrackingTouch(bar: SeekBar?) {}
        override fun onStopTrackingTouch(bar: SeekBar?) = onRelease()
    })
    box.addView(s, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
}
