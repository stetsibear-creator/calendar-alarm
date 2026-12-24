package com.fatherman.calendaralarm

import android.widget.LinearLayout
import java.util.UUID

/** Tap and hold on the alarm list: several alarms picked and handled together. */
object Picking {
    /** His own alarms. "Set alarm reminder" and Tonight's wake-ups are not among them. */
    fun mine(all: List<Alarm>) = all.filter {
        !it.ringing && it.source != Alarm.SOURCE_CALENDAR && it.source != Alarm.SOURCE_PLAN &&
            it.source != Alarm.SOURCE_TIMER && it.role != Planner.TOMORROW
    }

    private fun series(a: Alarm) = a.id.substringBefore('@')

    /** The picked alarms with their snoozed and repeating copies. */
    private fun chosen(app: MainActivity): List<Alarm> {
        val mine = mine(AlarmEngine.all(app))
        val names = mine.filter { it.id in app.picked }.map { series(it) }.toSet()
        return mine.filter { series(it) in names }
    }

    private fun done(app: MainActivity) {
        app.picked.clear()
        app.render()
    }

    /** The strip above the tabs: the actions while picking, or Undo after deleting. */
    fun bar(app: MainActivity, strip: LinearLayout) {
        strip.removeAllViews()
        val ui = Ui(app, strip, Theme.surface)
        strip.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(8))
        strip.setBackgroundColor(Theme.surface)
        strip.visibility = if (app.picked.isEmpty() && app.removed.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        if (app.picked.isEmpty()) {
            if (app.removed.isEmpty()) return
            val count = app.removed.map { series(it) }.toSet().size
            ui.button("Deleted $count  \u00B7  Undo", true) {
                AlarmEngine.restore(app, app.removed)
                app.removed = emptyList()
                app.render()
            }
            return
        }
        fun row(vararg buttons: Pair<String, () -> Unit>) {
            val r = ui.hrow(6)
            for ((words, act) in buttons) {
                val b = ui.plainButton(words, false)
                b.minWidth = 0
                b.minimumWidth = 0
                b.setPadding(0, 0, 0, 0)
                b.setOnClickListener { act() }
                r.addView(b, LinearLayout.LayoutParams(0, ui.dp(48), 1f).also {
                    it.marginStart = ui.dp(3)
                    it.marginEnd = ui.dp(3)
                })
            }
        }
        ui.text("${app.picked.size} selected", Theme.text, 16f, true)
        val pinned = chosen(app).all { it.pinned }
        row(
            "Select all" to {
                app.picked.addAll(mine(AlarmEngine.all(app)).map { it.id })
                app.render()
            },
            "Turn on" to { switch(app, true) },
            "Turn off" to { switch(app, false) }
        )
        row(
            (if (pinned) "Unpin" else "Pin") to {
                for (a in chosen(app)) AlarmEngine.setPinned(app, a.id, !pinned)
                done(app)
            },
            "Duplicate" to {
                for (a in mine(AlarmEngine.all(app)).filter { it.id in app.picked }) {
                    val id = "copy" + UUID.randomUUID().toString().take(8) + "@" + a.fireAt
                    AlarmEngine.put(app, a.copy(id = id, snoozeCount = 0, ringingSince = 0L))
                }
                done(app)
            },
            "Delete" to { delete(app, strip) }
        )
        row("Cancel" to { done(app) })
    }

    private fun switch(app: MainActivity, on: Boolean) {
        for (id in app.picked.toList()) AlarmEngine.setEnabled(app, id, on)
        done(app)
    }

    private fun delete(app: MainActivity, strip: LinearLayout) {
        val gone = chosen(app)
        AlarmEngine.remove(app, gone.map { it.id }.toSet())
        app.removed = gone
        done(app)
        // Undo stays for ten seconds.
        strip.postDelayed({
            if (app.removed === gone) {
                app.removed = emptyList()
                bar(app, strip)
            }
        }, 10_000L)
    }
}
