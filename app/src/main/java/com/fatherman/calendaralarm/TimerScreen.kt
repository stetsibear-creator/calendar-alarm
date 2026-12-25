package com.fatherman.calendaralarm

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Timers like other clock apps: wheels, saved presets and several at once. A running timer is a real
 * alarm, so it rings with the app closed, through the same path as every other alarm.
 */
class TimerScreen(private val app: MainActivity) {
    private val sp = Storage.ctx(app).getSharedPreferences("timers", Context.MODE_PRIVATE)

    companion object {
        /** The keys of the sound row and the loadouts card, open or closed. */
        const val SOUND = "timerSound"
        const val LOADOUTS = "timerLoadouts"
        private const val MOST_RECENTS = 5
    }

    /** A timer that can be started again as it was: one of his loadouts, or a recent one. */
    private data class Saved(val id: String, val name: String, val seconds: Int, val ring: Ring, val pinned: Boolean)

    private fun savedOnes(key: String) = read(key, "[]").mapNotNull {
        val ring = RingJson.parse(it.optString("ring")) ?: return@mapNotNull null
        Saved(it.optString("id"), it.optString("name"), it.optInt("s"), ring, it.optBoolean("pin"))
    }

    private fun keep(key: String, list: List<Saved>) = write(key, list.map {
        JSONObject().put("id", it.id).put("name", it.name).put("s", it.seconds).put("ring", RingJson.write(it.ring).toString()).put("pin", it.pinned)
    })

    private fun newId() = UUID.randomUUID().toString().take(8)

    /** [left] is the time left while paused, or -1 while running. */
    private data class Running(val id: String, val name: String, val total: Int, val left: Long, val ring: Ring?)

    private class Preset(val name: String, val seconds: Int)

    private fun read(key: String, fallback: String): List<JSONObject> = try {
        val a = JSONArray(sp.getString(key, fallback))
        (0 until a.length()).map { a.getJSONObject(it) }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun write(key: String, list: List<JSONObject>) {
        val a = JSONArray()
        for (o in list) a.put(o)
        sp.edit().putString(key, a.toString()).apply()
    }

    private fun timers() = read("running", "[]").map {
        Running(it.optString("id"), it.optString("name"), it.optInt("total"), it.optLong("left", -1), RingJson.parse(it.optString("ring")))
    }

    private fun saveTimers(list: List<Running>) = write(
        "running", list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("total", it.total).put("left", it.left)
                .put("ring", it.ring?.let { r -> RingJson.write(r).toString() } ?: "")
        }
    )

    private fun presets() = read(
        "presets",
        """[{"s":60},{"s":180},{"s":300},{"s":600},{"s":900},{"s":1800}]"""
    ).map { Preset(it.optString("name"), it.optInt("s")) }

    private fun savePresets(list: List<Preset>) =
        write("presets", list.map { JSONObject().put("name", it.name).put("s", it.seconds) })

    /** The sound every new timer starts with. A timer has no snooze. */
    internal var usual: Ring
        get() = RingJson.parse(sp.getString("ring", "") ?: "") ?: app.prefs.usualRing().copy(snoozes = 0, again = 0)
        set(v) = sp.edit().putString("ring", RingJson.write(v).toString()).apply()

    private fun lengthName(seconds: Int) = Counting.countdown(seconds * 1000L)

    /** Hands the timer to the alarm engine, to ring [ms] from now. */
    private fun arm(t: Running, ms: Long) {
        val at = System.currentTimeMillis() + ms
        val name = t.name.ifEmpty { "Timer " + lengthName(t.total) }
        AlarmEngine.put(app, Alarm(t.id, Alarm.SOURCE_TIMER, name, "Timer", at, at, snoozeMax = 0, ring = t.ring))
        Notices.timer(app, t.id, name, at)
    }

    private fun disarm(id: String) {
        AlarmEngine.remove(app, setOf(id))
        Notices.clearTimer(app, id)
    }

    private fun begin(name: String, seconds: Int, ring: Ring = app.timerRing ?: usual) {
        if (seconds <= 0) return
        RingTest.stop()
        val t = Running("timer:" + UUID.randomUUID(), name, seconds, -1, ring)
        // The next one starts from the default again.
        app.timerRing = null
        app.timerName = ""
        app.open.remove(SOUND)
        saveTimers(timers() + t)
        arm(t, seconds * 1000L)
        // The same timer again moves up instead of filling the list.
        val again = savedOnes("recents").filter { it.name != name || it.seconds != seconds || it.ring != ring }
        keep("recents", (listOf(Saved(newId(), name, seconds, ring, false)) + again).take(MOST_RECENTS))
        app.render()
    }

    fun render(ui: Ui) {
        val alarms = AlarmEngine.all(app).associateBy { it.id }
        // A running timer whose alarm is gone has rung and been turned off.
        val all = timers()
        val live = all.filter { it.left >= 0 || it.id in alarms }
        if (live.size != all.size) {
            for (t in all - live.toSet()) Notices.clearTimer(app, t.id)
            saveTimers(live)
        }
        picker(ui)
        for (t in live) card(ui, t, alarms[t.id])
        loadouts(ui)
        presetList(ui)
        recents(ui)
    }

    private fun title(t: Saved) = if (t.name.isEmpty()) lengthName(t.seconds) else t.name + "  \u00B7  " + lengthName(t.seconds)

    /** What a tapped timer turns into until it is tapped again. */
    private fun question(ui: Ui, t: Saved): android.view.View? {
        if (app.timerAsk != t.id) return null
        val b = ui.pictureButton(R.drawable.ic_play, "Play timer?", main = true) {
            app.timerAsk = ""
            begin(t.name, t.seconds, t.ring)
            // Up to where it now runs.
            app.show(MainActivity.TIMER)
        }
        b.minHeight = ui.dp(56)
        b.minimumHeight = b.minHeight
        return b
    }

    private fun ask(t: Saved) {
        app.timerAsk = t.id
        app.render()
        app.window.decorView.postDelayed({
            // Left alone, it turns back.
            if (app.timerAsk == t.id && !app.isDestroyed) {
                app.timerAsk = ""
                app.render()
            }
        }, 6_000L)
    }

    /** Two lines: name and length, then fade, volume and song. */
    private fun describe(ui: Ui, t: Saved, into: LinearLayout) {
        val col = ui.vcolumn(into)
        col.setPadding(ui.dp(8), 0, ui.dp(4), 0)
        for (line in listOf(ui.label2(title(t), 15f), ui.label2(ui.soundWords(t.ring), 12f, Theme.dim))) {
            line.maxLines = 1
            line.ellipsize = android.text.TextUtils.TruncateAt.END
            col.addView(line)
        }
        into.setOnClickListener { ask(t) }
    }

    /** A thin card of its own, without a handle. */
    private fun thin(ui: Ui, t: Saved, buttons: Ui.(LinearLayout) -> Unit) = with(ui) {
        val q = question(this, t)
        if (q != null) box.addView(q, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        else {
            val r = hrow(6)
            r.minimumHeight = dp(56)
            r.background = pressable(frame(14), Theme.ink(back))
            r.setPadding(dp(10), dp(6), dp(10), dp(6))
            describe(this, t, r)
            buttons(r)
        }
    }

    private fun loadouts(ui: Ui) = ui.section("Loadouts", app.open, app::render, LOADOUTS) {
        val all = savedOnes("loadouts")
        if (all.isEmpty()) note("None yet")
        fun change(new: List<Saved>) {
            keep("loadouts", new)
            app.render()
        }
        fun Ui.buttons(t: Saved, r: LinearLayout) {
            fun cell() = LinearLayout.LayoutParams(dp(38), dp(42)).also { it.marginStart = dp(4) }
            r.addView(iconButton(if (t.pinned) R.drawable.ic_pin_on else R.drawable.ic_pin, (if (t.pinned) "Unpin " else "Pin ") + title(t),
                if (t.pinned) Theme.accent else Theme.text, 38) {
                // A newly pinned one goes under the others that are pinned.
                val rest = all.filter { it.id != t.id }
                change(rest.filter { it.pinned } + t.copy(pinned = !t.pinned) + rest.filter { !it.pinned })
            }, cell())
            r.addView(iconButton(R.drawable.ic_trash, "Delete " + title(t), Theme.dim, 38) {
                confirm("Delete the loadout \"${title(t)}\"?", "Delete") { change(savedOnes("loadouts").filter { it.id != t.id }) }
            }, cell())
        }
        val (pinned, loose) = all.partition { it.pinned }
        if (pinned.isNotEmpty()) dragList(pinned, { change(it + loose) }, 42, { frame(14) }, null, { question(this, it) }) { t, r ->
            describe(this, t, r)
            buttons(t, r)
        }
        for (t in loose) thin(this, t) { buttons(t, it) }
    }

    private fun recents(ui: Ui) = ui.card {
        text("Recents", Theme.text, 17f)
        val list = savedOnes("recents")
        if (list.isEmpty()) note("None yet")
        for (t in list) thin(this, t) {}
    }

    /** Keeps the timer as it is set right now: length, name and sound. */
    private fun addLoadout(ring: Ring) {
        val name = app.timerName.trim()
        val seconds = app.timerSeconds
        val all = savedOnes("loadouts")
        when {
            seconds <= 0 -> app.toast("Set a time first")
            all.any { it.name == name && it.seconds == seconds && it.ring == ring } -> app.toast("Already in Loadouts")
            else -> {
                keep("loadouts", all + Saved(newId(), name, seconds, ring, false))
                app.toast("Added to Loadouts")
                app.render()
            }
        }
    }

    private fun card(ui: Ui, t: Running, alarm: Alarm?) = ui.card {
        val head = hrow()
        head.addView(label2(t.name.ifEmpty { "Timer " + lengthName(t.total) }, 17f), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(iconButton(R.drawable.ic_edit, "Rename timer", Theme.accent) {
            askText("Timer name", t.name) { new -> rename(t.id, new) }
        }, LinearLayout.LayoutParams(dp(56), dp(44)))
        fun now() = if (t.left >= 0) t.left else (alarm?.fireAt ?: 0L) - System.currentTimeMillis()
        val time: TextView = text(Counting.countdown(now()), Theme.text, 40f, true)
        time.gravity = Gravity.CENTER
        if (t.left < 0) {
            val tick = object : Runnable {
                override fun run() {
                    // Coming back to the app draws this anew, which starts it again.
                    if (!time.isAttachedToWindow || !MainActivity.showing) return
                    val ms = now()
                    time.text = Counting.countdown(ms)
                    if (ms > 0) time.postDelayed(this, 200) else Notices.clearTimer(app, t.id)
                }
            }
            time.post(tick)
        }
        pictureRow(
            Choice(R.drawable.ic_close, "", "Cancel timer") {
                saveTimers(timers().filter { it.id != t.id })
                disarm(t.id)
                app.render()
            },
            Choice(if (t.left < 0) R.drawable.ic_pause else R.drawable.ic_play, "", if (t.left < 0) "Pause" else "Resume", t.left >= 0) {
                if (t.left < 0) {
                    val left = maxOf(now(), 1000L)
                    saveTimers(timers().map { if (it.id == t.id) it.copy(left = left) else it })
                    disarm(t.id)
                } else {
                    saveTimers(timers().map { if (it.id == t.id) it.copy(left = -1) else it })
                    arm(t, t.left)
                }
                app.render()
            },
            high = 56
        )
    }

    private fun rename(id: String, name: String) {
        val list = timers().map { if (it.id == id) it.copy(name = name) else it }
        saveTimers(list)
        // One that is running rings at the same moment, only under its new name.
        val t = list.firstOrNull { it.id == id && it.left < 0 }
        val left = (AlarmEngine.all(app).firstOrNull { it.id == id }?.fireAt ?: 0L) - System.currentTimeMillis()
        if (t != null && left > 0) arm(t, left)
        app.render()
    }

    /** Song, volume and fade in of the timer being set, and the choice to keep them for every new one. */
    private fun soundRow(ui: Ui) {
        var r = app.timerRing ?: usual
        fun words() = ui.soundWords(r)
        fun set(new: Ring) {
            val again = RingTest.what == RingTest.SOUND
            app.timerRing = new
            if (again) RingTest.start(app, new, RingTest.SOUND) { app.render() }
            app.render()
        }
        ui.expander(SOUND, "Sound", words(), app.open, { RingTest.stop(); app.render() }) { shown ->
            slider("Volume", r.loudness, 10, 100, { set(r) }) {
                r = r.copy(loudness = it)
                shown.text = words()
                RingTest.volume(it)
            }
            setting("Sound fade in", Counting.countdown(r.fade * 1000L)) {
                askLength("Sound fade in", r.fade, 30) { set(r.copy(fade = it)) }
            }
            val playing = RingTest.what == RingTest.SOUND
            wideButton(if (playing) R.drawable.ic_stop else R.drawable.ic_play, if (playing) "Stop" else "Test sound") {
                if (playing) RingTest.stop() else RingTest.start(app, r, RingTest.SOUND) { app.render() }
                app.render()
            }
            if (playing) seekBar()
            soundList(r.sound, true, { r.copy(sound = it) }, app::render) { set(r.copy(sound = it)) }
            wideButton(R.drawable.ic_add, "Add to loadouts") { addLoadout(r) }
            if (r == usual) text("").text = pictured(R.drawable.ic_check, "Default for new timers", Theme.fit(Theme.good, back), 18)
            else wideButton(R.drawable.ic_check, "Make default for new timers") {
                confirm("Use this sound, volume and fade for every new timer?", "Make default") {
                    usual = r
                    app.timerRing = null
                    app.render()
                }
            }
        }
    }

    /** Hour, minute and second wheels. */
    private fun durationWheels(ui: Ui, seconds: Int, onChange: (Int) -> Unit): Unit = with(ui) {
        var h = seconds / 3600
        var m = seconds / 60 % 60
        var s = seconds % 60
        val names = hrow()
        for (name in listOf("Hours", "Minutes", "Seconds")) {
            val t = label2(name, 13f, Theme.dim)
            t.gravity = Gravity.CENTER
            names.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val r = columns()
        val two = { n: Int -> (if (n < 10) "0" else "") + n }
        fun told() = onChange(h * 3600 + m * 60 + s)
        wheel(r, 100, h, true, "Hours", two) { h = it; told() }
        wheel(r, 60, m, true, "Minutes", two) { m = it; told() }
        wheel(r, 60, s, true, "Seconds", two) { s = it; told() }
        Unit
    }

    private fun picker(ui: Ui) = ui.card {
        durationWheels(this, app.timerSeconds) { app.timerSeconds = it }
        field(app.timerName, "Timer name...").addTextChangedListener(afterText { app.timerName = it })
        soundRow(this)
        wideButton(R.drawable.ic_play, "", "Start", true) {
            if (app.timerSeconds <= 0) app.toast("Set a time first")
            else begin(app.timerName.trim(), app.timerSeconds)
        }
    }

    private fun presetList(ui: Ui) = ui.card {
        val head = hrow()
        head.addView(label2("Presets", 17f), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(iconButton(R.drawable.ic_edit, "Edit presets", Theme.accent) { editPresets(this) },
            LinearLayout.LayoutParams(dp(56), dp(44)))
        val list = presets()
        if (list.isEmpty()) note("None yet")
        list.chunked(3).forEach { three ->
            val r = hrow(10)
            for (i in 0 until 3) {
                val p = three.getOrNull(i)
                val cell = LinearLayout(act)
                cell.gravity = Gravity.CENTER
                if (p != null) {
                    val b = label2(if (p.name.isEmpty()) lengthName(p.seconds) else p.name + "\n" + lengthName(p.seconds), 15f)
                    b.gravity = Gravity.CENTER
                    b.setTextColor(Theme.ink(Theme.raised))
                    b.background = pressable(outlined(Theme.raised, 20, style = Hex.REGULAR), Theme.ink(Theme.raised))
                    b.setOnClickListener { begin(app.timerName.trim().ifEmpty { p.name }, p.seconds) }
                    cell.addView(b, LinearLayout.LayoutParams(dp(94), dp(102)))
                }
                r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }
    }

    /** Choose which presets there are and drag them into order. */
    private fun editPresets(ui: Ui) {
        ui.sheet("Presets") { d, redraw ->
            val list = presets()
            dragList(list, { savePresets(it); redraw() }) { p, r ->
                r.addView(label2(if (p.name.isEmpty()) lengthName(p.seconds) else p.name + "  " + lengthName(p.seconds), 16f),
                    LinearLayout.LayoutParams(0, -2, 1f))
                r.addView(iconButton(R.drawable.ic_trash, "Delete preset " + lengthName(p.seconds), Theme.dim) {
                    savePresets(presets().filterIndexed { j, _ -> j != list.indexOf(p) })
                    redraw()
                }, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            wideButton(R.drawable.ic_add, "Preset", "Add a preset") { addPreset(this) { redraw() } }
            button("Done", true) { d.dismiss() }
        }.setOnDismissListener { app.render() }
    }

    private fun addPreset(ui: Ui, done: () -> Unit) {
        var seconds = 300
        var name = ""
        ui.sheet("New preset") { d, _ ->
            durationWheels(this, seconds) { seconds = it }
            field(name, "Name (can be blank)").addTextChangedListener(afterText { name = it })
            fun save() {
                if (seconds <= 0) app.toast("Set a time first")
                else {
                    savePresets(presets() + Preset(name.trim(), seconds))
                    d.dismiss()
                    done()
                }
            }
            pictureRow(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) { save() }, high = 56)
        }
    }
}
