package com.fatherman.calendaralarm

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Gravity
import android.widget.LinearLayout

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
        val dial = StopwatchDial(app, ui.back)
        fun paint() {
            val now = elapsed()
            dial.show(now, laps().lastOrNull()?.let { now - it } ?: -1L)
        }
        paint()
        ui.box.addView(dial, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(12); it.bottomMargin = ui.dp(8) })
        if (running) {
            dial.keepScreenOn = true
            val tick = object : Runnable {
                override fun run() {
                    if (!dial.isAttachedToWindow) return
                    paint()
                    dial.postDelayed(this, 31)
                }
            }
            dial.post(tick)
            big(ui,
                "Lap" to {
                    sp.edit().putString("laps", (laps() + elapsed()).takeLast(200).joinToString(",")).apply()
                    app.render()
                },
                "Stop" to { stop(); app.render() }
            )
        } else if (elapsed() > 0) {
            big(ui,
                "Reset" to { sp.edit().clear().apply(); app.render() },
                "Resume" to { start(); app.render() }
            )
        } else {
            big(ui, "Start" to { start(); app.render() })
        }
        val totals = laps()
        if (totals.isEmpty()) return
        val times = totals.mapIndexed { i, t -> t - if (i == 0) 0L else totals[i - 1] }
        val fastest = if (times.size > 1) times.indexOf(times.minOrNull()) else -1
        val slowest = if (times.size > 1) times.indexOf(times.maxOrNull()) else -1
        for (i in totals.indices.reversed()) {
            val color = when (i) { fastest -> Theme.good; slowest -> Theme.bad; else -> Theme.text }
            val r = ui.hrow(8)
            r.background = ui.rounded(Theme.surface, 18, Hex.POINTED).apply {
                setStroke(ui.dp(2), Theme.fit(if (color == Theme.text) Theme.dim else color, Theme.surface))
            }
            r.setPadding(ui.dp(24), ui.dp(10), ui.dp(24), ui.dp(10))
            val row = Ui(app, r, Theme.surface)
            val name = "Lap ${i + 1}" + when (i) { fastest -> "  fastest"; slowest -> "  slowest"; else -> "" }
            r.addView(row.label2(name, 14f, color), LinearLayout.LayoutParams(0, -2, 1f))
            val time = row.label2(Counting.stopwatch(times[i]), 18f, color)
            time.typeface = Typeface.MONOSPACE
            r.addView(time)
            val total = row.label2(Counting.stopwatch(totals[i]), 13f, Theme.dim)
            total.typeface = Typeface.MONOSPACE
            total.gravity = Gravity.END
            r.addView(total, LinearLayout.LayoutParams(ui.dp(84), -2))
        }
        ui.button("Copy laps") {
            app.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("Laps", lapLines().reversed().joinToString("\n")))
            app.toast("Laps copied")
        }
    }

    /** Tall buttons side by side; the right one is the main one. */
    private fun big(ui: Ui, vararg items: Pair<String, () -> Unit>) {
        val r = ui.hrow(4)
        items.forEachIndexed { i, (name, click) ->
            val main = i == items.size - 1
            val b = ui.plainButton(name, main)
            b.textSize = 22f
            b.setOnClickListener { click() }
            r.addView(b, LinearLayout.LayoutParams(0, ui.dp(76), 1f).also { if (i > 0) it.marginStart = ui.dp(10) })
        }
    }
}
