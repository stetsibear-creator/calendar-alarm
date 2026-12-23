package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The saved wake-up plans and the alarms each one makes. Their gaps are edited in settings. */
class LoadoutScreen(private val app: MainActivity) {
    private val prefs = app.prefs

    fun render(ui: Ui) {
        val all = Loadouts.all(app)
        val current = Loadouts.current(app)
        val time = SimpleDateFormat("h:mm a", Locale.getDefault())

        ui.button("New loadout", true) {
            ui.askText("Name for the new loadout", "") { name ->
                if (name.isEmpty()) return@askText
                val new = current.copy(id = UUID.randomUUID().toString(), name = name)
                Loadouts.save(app, new)
                prefs.lastLoadout = new.id
                app.render()
            }
        }
        for (l in all) {
            val now = System.currentTimeMillis()
            val plan = Planner.build(l, Planner.nextReady(now, l, l.readyAt, prefs.somewhere), prefs.somewhere)
            val wake = plan.first { it.role == Planner.WAKE_FINAL }
            val sleep = plan.first { it.role == Planner.BEDTIME }
            ui.card {
                text(l.name + if (l.id == current.id) "  ✓" else "", Theme.accent, 19f, true)
                text("Ready by " + clockText(l.readyAt), Theme.text, 16f, true)
                note("Sleep " + time.format(Date(sleep.at)) + " · up " + time.format(Date(wake.at)) +
                    " · ${l.warnGaps.size} warnings")
                val key = "lo:" + l.id
                button(if (key in app.open) "Hide alarms" else "Show alarms (${plan.size})") {
                    if (!app.open.remove(key)) app.open.add(key)
                    app.render()
                }
                if (key in app.open) for (p in plan) line(time.format(Date(p.at)), p.title)
                row(
                    "Use tonight" to {
                        prefs.lastLoadout = l.id
                        app.show(MainActivity.TONIGHT)
                    },
                    "Edit gaps" to {
                        prefs.lastLoadout = l.id
                        app.settings(SettingsScreen.PLAN)
                    }
                )
                row(
                    "Rename" to {
                        askText("Loadout name", l.name) { name ->
                            if (name.isNotEmpty()) Loadouts.save(app, l.copy(name = name))
                            app.render()
                        }
                    },
                    "Delete" to {
                        if (all.size == 1) app.toast("Keep at least one loadout")
                        else confirm("Delete the loadout \"${l.name}\"? Alarms already set stay.", "Delete") {
                            Loadouts.delete(app, l.id)
                            app.render()
                        }
                    }
                )
            }
        }
    }
}
