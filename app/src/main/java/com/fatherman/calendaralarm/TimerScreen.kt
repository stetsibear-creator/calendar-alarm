package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Timers like Samsung's: a keypad, saved presets and several at once. A running timer is a real
 * alarm, so it rings with the app closed, through the same path as every other alarm.
 */
class TimerScreen(private val app: MainActivity) {
    private val sp = Storage.ctx(app).getSharedPreferences("timers", Context.MODE_PRIVATE)

    /** [left] is the time left while paused, or -1 while running. */
    private data class Running(val id: String, val name: String, val total: Int, val left: Long)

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
        Running(it.optString("id"), it.optString("name"), it.optInt("total"), it.optLong("left", -1))
    }

    private fun saveTimers(list: List<Running>) = write(
        "running", list.map { JSONObject().put("id", it.id).put("name", it.name).put("total", it.total).put("left", it.left) }
    )

    private fun presets() = read(
        "presets",
        """[{"s":60},{"s":180},{"s":300},{"s":600},{"s":900},{"s":1800}]"""
    ).map { Preset(it.optString("name"), it.optInt("s")) }

    private fun savePresets(list: List<Preset>) =
        write("presets", list.sortedBy { it.seconds }.map { JSONObject().put("name", it.name).put("s", it.seconds) })

    private fun lengthName(seconds: Int) = Counting.countdown(seconds * 1000L)

    /** Hands the timer to the alarm engine, to ring [ms] from now. */
    private fun arm(t: Running, ms: Long) {
        val at = System.currentTimeMillis() + ms
        val name = t.name.ifEmpty { "Timer " + lengthName(t.total) }
        AlarmEngine.put(app, Alarm(t.id, Alarm.SOURCE_TIMER, name, "Timer", at, at, snoozeMax = 0))
        Notices.timer(app, t.id, name, at)
    }

    private fun disarm(id: String) {
        AlarmEngine.remove(app, setOf(id))
        Notices.clearTimer(app, id)
    }

    private fun begin(name: String, seconds: Int) {
        if (seconds <= 0) return
        val t = Running("timer:" + UUID.randomUUID(), name, seconds, -1)
        saveTimers(timers() + t)
        arm(t, seconds * 1000L)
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
        for (t in live) card(ui, t, alarms[t.id])
        keypad(ui)
        presetList(ui)
    }

    private fun card(ui: Ui, t: Running, alarm: Alarm?) = ui.card {
        note(t.name.ifEmpty { "Timer " + lengthName(t.total) })
        fun now() = if (t.left >= 0) t.left else (alarm?.fireAt ?: 0L) - System.currentTimeMillis()
        val time: TextView = text(Counting.countdown(now()), Theme.text, 40f, true)
        time.gravity = Gravity.CENTER
        if (t.left < 0) {
            val tick = object : Runnable {
                override fun run() {
                    if (!time.isAttachedToWindow) return
                    val ms = now()
                    time.text = Counting.countdown(ms)
                    if (ms > 0) time.postDelayed(this, 200) else Notices.clearTimer(app, t.id)
                }
            }
            time.post(tick)
        }
        row(
            "Cancel" to {
                saveTimers(timers().filter { it.id != t.id })
                disarm(t.id)
                app.render()
            },
            (if (t.left < 0) "Pause" else "Resume") to {
                if (t.left < 0) {
                    val left = maxOf(now(), 1000L)
                    saveTimers(timers().map { if (it.id == t.id) it.copy(left = left) else it })
                    disarm(t.id)
                } else {
                    saveTimers(timers().map { if (it.id == t.id) it.copy(left = -1) else it })
                    arm(t, t.left)
                }
                app.render()
            }
        )
    }

    private fun keypad(ui: Ui) = ui.card {
        val shown = text("", Theme.text, 40f, true)
        shown.gravity = Gravity.CENTER
        shown.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        fun paint() {
            val (h, m, s) = Counting.keypadParts(app.timerDigits)
            shown.text = String.format("%02dh %02dm %02ds", h, m, s)
            shown.textSize = 34f
        }
        fun type(d: String) {
            val next = (app.timerDigits + d).trimStart('0')
            if (next.length <= 6) app.timerDigits = next
            paint()
        }
        for (three in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9").chunked(3)) {
            row(*three.map { d -> d to { type(d) } }.toTypedArray())
        }
        row("00" to { type("00") }, "0" to { type("0") }, "\u232B" to {
            app.timerDigits = app.timerDigits.dropLast(1)
            paint()
        })
        button("Start", true) {
            val seconds = Counting.keypadSeconds(app.timerDigits)
            if (seconds <= 0) app.toast("Type a time first")
            else {
                app.timerDigits = ""
                begin("", seconds)
            }
        }
        button("Save as preset") {
            val seconds = Counting.keypadSeconds(app.timerDigits)
            if (seconds <= 0) app.toast("Type a time first")
            else askText("Name this preset (can be blank)", "") { name ->
                savePresets(presets() + Preset(name, seconds))
                app.render()
            }
        }
        paint()
    }

    private fun presetList(ui: Ui) = ui.card {
        label("PRESETS")
        val list = presets()
        if (list.isEmpty()) note("None saved.")
        list.forEachIndexed { i, p ->
            row(
                (if (p.name.isEmpty()) lengthName(p.seconds) else p.name + "  " + lengthName(p.seconds)) to { begin(p.name, p.seconds) },
                "Edit" to {
                    sheet("Preset " + lengthName(p.seconds)) { d, _ ->
                        button("Rename") {
                            d.dismiss()
                            askText("Preset name", p.name) { name ->
                                savePresets(list.mapIndexed { j, x -> if (j == i) Preset(name, x.seconds) else x })
                                app.render()
                            }
                        }
                        button("Delete") {
                            d.dismiss()
                            savePresets(list.filterIndexed { j, _ -> j != i })
                            app.render()
                        }
                        button("Cancel") { d.dismiss() }
                    }
                }
            )
        }
        note("Tap a preset to start it.")
    }
}
