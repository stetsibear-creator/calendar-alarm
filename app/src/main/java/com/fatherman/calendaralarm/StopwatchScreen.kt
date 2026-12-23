package com.fatherman.calendaralarm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity

/** Start, lap, stop, resume, reset and copy, like Samsung's. It keeps counting while the app is closed. */
class StopwatchScreen(private val app: MainActivity) {
    private val sp = Storage.ctx(app).getSharedPreferences("stopwatch", Context.MODE_PRIVATE)

    private val running get() = sp.getBoolean("running", false)

    private fun elapsed(): Long {
        val before = sp.getLong("before", 0L)
        if (!running) return before
        val up = SystemClock.elapsedRealtime() - sp.getLong("startUp", 0L)
        val wall = System.currentTimeMillis() - sp.getLong("startWall", 0L)
        // The uptime clock ignores clock changes, but starts over when the phone restarts.
        val since = if (up >= 0 && kotlin.math.abs(up - wall) < 60_000) up else wall
        return before + maxOf(since, 0L)
    }

    /** Totals at each lap, oldest first. */
    private fun laps(): List<Long> = (sp.getString("laps", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }

    private fun lapLines(): List<String> {
        val all = laps()
        return all.mapIndexed { i, total ->
            "Lap ${i + 1}    +" + Counting.stopwatch(total - if (i == 0) 0L else all[i - 1]) +
                "    " + Counting.stopwatch(total)
        }.reversed()
    }

    private fun start() {
        sp.edit().putBoolean("running", true)
            .putLong("startUp", SystemClock.elapsedRealtime())
            .putLong("startWall", System.currentTimeMillis()).apply()
    }

    private fun stop() {
        sp.edit().putLong("before", elapsed()).putBoolean("running", false).apply()
    }

    fun render(ui: Ui) {
        val time = ui.text(Counting.stopwatch(elapsed()), Theme.text, 54f, true)
        time.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        time.gravity = Gravity.CENTER
        time.setPadding(0, ui.dp(36), 0, ui.dp(28))
        if (running) {
            time.keepScreenOn = true
            val tick = object : Runnable {
                override fun run() {
                    if (!time.isAttachedToWindow) return
                    time.text = Counting.stopwatch(elapsed())
                    time.postDelayed(this, 31)
                }
            }
            time.post(tick)
            ui.row(
                "Lap" to {
                    sp.edit().putString("laps", (laps() + elapsed()).takeLast(200).joinToString(",")).apply()
                    app.render()
                },
                "Stop" to { stop(); app.render() }
            )
        } else if (elapsed() > 0) {
            ui.row(
                "Reset" to { sp.edit().clear().apply(); app.render() },
                "Resume" to { start(); app.render() }
            )
        } else {
            ui.button("Start", true) { start(); app.render() }
        }
        val lines = lapLines()
        if (lines.isEmpty()) return
        ui.card {
            for (line in lines) text(line).typeface = Typeface.MONOSPACE
            button("Copy laps") {
                app.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Laps", lines.reversed().joinToString("\n")))
                app.toast("Laps copied")
            }
        }
    }
}
