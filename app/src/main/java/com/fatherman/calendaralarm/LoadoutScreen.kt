package com.fatherman.calendaralarm

import java.util.UUID

/** Edit the saved nightly settings. Every change is saved at once. */
class LoadoutScreen(private val app: MainActivity) {
    private val prefs = app.prefs

    fun render(ui: Ui) {
        val all = Loadouts.all(app)
        val l = Loadouts.current(app)

        fun save(new: Loadout) {
            Loadouts.save(app, new)
            prefs.lastLoadout = new.id
            app.render()
        }

        ui.card {
            chips(all.map { it.id to it.name }, l.id) {
                prefs.lastLoadout = it
                app.render()
            }
            row(
                "New copy" to {
                    askText("Name for the new loadout", "") { name ->
                        if (name.isNotEmpty()) save(l.copy(id = UUID.randomUUID().toString(), name = name))
                    }
                },
                "Rename" to {
                    askText("Loadout name", l.name) { name -> if (name.isNotEmpty()) save(l.copy(name = name)) }
                },
                "Delete" to {
                    if (all.size == 1) app.toast("Keep at least one loadout")
                    else confirm("Delete the loadout \"${l.name}\"? Alarms already set stay.", "Delete") {
                        Loadouts.delete(app, l.id)
                        app.render()
                    }
                }
            )
            note("Changes here take effect the next time you set alarms on Tonight.")
        }

        fun Ui.number(name: String, value: Int, min: Int, max: Int, unit: String = "min", set: (Int) -> Loadout) {
            button("$name: $value $unit") { askNumber(name, value, min, max) { save(set(it)) } }
        }

        fun Ui.list(name: String, value: String, empty: String, set: (String) -> Loadout) {
            button("$name: " + value.ifEmpty { empty }) {
                askText("$name (numbers with commas)", value) { save(set(Planner.minutesList(it).joinToString(", "))) }
            }
        }

        fun Ui.timeOrOff(name: String, value: Int, default: Int, set: (Int) -> Loadout) {
            switch(name, value >= 0) { save(set(if (it) default else -1)) }
            if (value >= 0) button("$name at " + clockText(value)) { askTime(value) { save(set(it)) } }
        }

        ui.card {
            text("Bedtime", Theme.accent, 17f, true)
            val h = l.sleep / 60
            val m = l.sleep % 60
            button("Bedtime is $h h $m min before the first wake alarm") {
                askNumber("Minutes from bedtime to first wake alarm (510 = 8 h 30)", l.sleep, 60, 960) { save(l.copy(sleep = it)) }
            }
            number("In bed doing nothing before bedtime (0 = off)", l.wind, 0, 240) { l.copy(wind = it) }
            number("Warning before getting in bed (0 = off)", l.windWarn, 0, 120) { l.copy(windWarn = it) }
            list("Extra warnings, minutes before bedtime", l.extraBed, "none") { l.copy(extraBed = it) }
        }

        ui.card {
            text("Waking up", Theme.accent, 17f, true)
            number("Wake-up alarms", l.wakeCount, 1, 15, "alarms") { l.copy(wakeCount = it) }
            list("Own times, minutes before awake time", l.customWake, "automatic") { l.copy(customWake = it) }
            note(
                "With ${l.outOfBed} min these ring this long before the awake time: " +
                    Planner.wakeOffsets(l.outOfBed, l.wakeCount, l.customWake).joinToString(", ") +
                    ". The last one has no snooze."
            )
        }

        ui.card {
            text("Leaving", Theme.accent, 17f, true)
            number("Time to get ready (0 = off)", l.getReady, 0, 240) { l.copy(getReady = it) }
            number("Travel time", l.travel, 0, 600) { l.copy(travel = it) }
            number("Arrive early by", l.early, 0, 120) { l.copy(early = it) }
            number("Quiet heads-up before leaving (0 = off)", l.leaveWarn, 0, 60) { l.copy(leaveWarn = it) }
        }

        ui.card {
            text("Rest of the day", Theme.accent, 17f, true)
            timeOrOff("Done working", l.doneAt, 17 * 60) { l.copy(doneAt = it) }
            timeOrOff("Set tomorrow's alarms", l.tomorrowAt, 20 * 60) { l.copy(tomorrowAt = it) }
        }

        ui.card {
            text("Which alarms need a puzzle", Theme.accent, 17f, true)
            for ((role, name) in Planner.ringingRoles) {
                val type = l.puzzles[role] ?: ""
                button("$name: " + Puzzles.name(type)) {
                    pick(name, Puzzles.names.map { it.second }, Puzzles.names.indexOfFirst { it.first == type }) { i ->
                        val t = Puzzles.names[i].first
                        save(l.copy(puzzles = if (t.isEmpty()) l.puzzles - role else l.puzzles + (role to t)))
                    }
                }
            }
        }
    }
}
