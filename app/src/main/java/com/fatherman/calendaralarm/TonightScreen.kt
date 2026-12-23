package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The nightly job: pick a loadout and when to be ready, look over the list, set it. */
class TonightScreen(private val app: MainActivity) {
    private val prefs = app.prefs

    fun render(ui: Ui) {
        val l = Loadouts.current(app)
        val now = System.currentTimeMillis()
        val somewhere = prefs.somewhere
        val ready = Planner.nextReady(now, l, l.readyAt, somewhere)
        val plan = Planner.build(l, ready, somewhere)
        val day = SimpleDateFormat("EEE", Locale.getDefault())
        val time = SimpleDateFormat("h:mm a", Locale.getDefault())
        val dayTime = SimpleDateFormat("EEE h:mm a", Locale.getDefault())

        val saved = AlarmEngine.all(app)
        val nextWake = saved.filter { it.role == Planner.WAKE_FINAL }.minOfOrNull { it.fireAt }
        if (nextWake != null) ui.text("Next wake-up: " + dayTime.format(Date(nextWake)), Theme.good, 17f, true)
        else if (AlarmEngine.covered(app, saved, now)) ui.text("No alarm tomorrow, as you chose.", Theme.good, 17f, true)
        else ui.text("No wake-up alarm is set.", Theme.warn, 17f, true)

        fun save(new: Loadout) {
            Loadouts.save(app, new)
            app.render()
        }

        ui.card {
            label("LOADOUT")
            chips(Loadouts.all(app).map { it.id to it.name }, l.id) {
                prefs.lastLoadout = it
                app.render()
            }
            label("UP AND READY BY")
            button(clockText(l.readyAt) + "  ·  " + day.format(Date(ready)), true) {
                askTime(l.readyAt, "Up and ready by") { save(l.copy(readyAt = it)) }
            }.textSize = 28f
            switch("Be early", l.early > 0) { save(l.copy(early = if (it) 5 else 0)) }
            if (l.early > 0) button("Early by ${l.early} min") {
                askNumber("Be early by (minutes)", l.early, 1, 120, listOf(5, 10, 15, 30)) { save(l.copy(early = it)) }
            }
            switch("I have to be somewhere", somewhere) {
                prefs.somewhere = it
                app.render()
            }
            button(
                "Getting ready: ${l.getReady} min" + if (somewhere) " + ${l.extra} min" else ""
            ) {
                sheet("Getting ready") { d, redraw ->
                    val c = Loadouts.current(app)
                    button("Every morning: ${c.getReady} min") {
                        askNumber("Minutes to get ready", c.getReady, 0, 240, listOf(10, 20, 30, 45)) {
                            Loadouts.save(app, c.copy(getReady = it))
                            redraw()
                            app.render()
                        }
                    }
                    button("Added when you have to be somewhere: ${c.extra} min") {
                        askNumber("Extra minutes", c.extra, 0, 600, listOf(10, 15, 30, 45)) {
                            Loadouts.save(app, c.copy(extra = it))
                            redraw()
                            app.render()
                        }
                    }
                    button("Done", true) { d.dismiss() }
                }
            }
        }

        val wake = Planner.wakeAt(l, ready, somewhere)
        val group = Planner.group(wake)
        val waiting = saved.filter { it.group == group && !it.ringing }
        val already = waiting.size
        val future = plan.filter { it.at > now }
        val past = plan.filter { it.at <= now }

        ui.button(if (already > 0) "Replace the alarms for ${day.format(Date(wake))}" else "Set these ${future.size} alarms", true) {
            val alarms = Planner.toAlarms(l, plan, System.currentTimeMillis())
            AlarmEngine.replaceGroup(app, group, alarms)
            // Tomorrow is now set, so it stops asking.
            AlarmEngine.answeredTomorrow(app)
            if (prefs.skipMorning.isNotEmpty()) prefs.skipMorning = ""
            AlarmEngine.ensureTomorrow(app)
            prefs.lastLoadout = l.id
            app.toast("${alarms.size} alarms set")
            app.render()
        }
        if (already > 0) {
            val same = waiting.filter { it.snoozeCount == 0 }.map { it.fireAt }.toSet() == future.map { it.at }.toSet()
            if (same) ui.text("Set: $already alarms are waiting.", Theme.good)
            else ui.text("NOT saved yet: the alarms now set are different from this list. Tap Replace to use these times.", Theme.warn, 16f, true)
        }

        ui.card {
            text(if (already > 0) "What replacing would set" else "What will be set", Theme.text, 17f, true)
            for (p in future) {
                val extras = ArrayList<String>()
                if (p.quiet) extras.add("notification only")
                val puzzle = l.puzzles[p.role]
                if (!p.quiet && !puzzle.isNullOrEmpty()) extras.add("puzzle: " + Puzzles.name(puzzle))
                if (!p.quiet && !l.reads[p.role].isNullOrEmpty()) extras.add("read first")
                line(time.format(Date(p.at)), p.title, extras.joinToString(", "))
            }
            if (past.isNotEmpty()) {
                text("Already past, will not be set: " + past.joinToString(", ") { it.title + " " + dayTime.format(Date(it.at)) }, Theme.warn)
            }
        }
        ui.button("No alarm tomorrow") {
            val morning = Planner.comingMorning(System.currentTimeMillis())
            val set = AlarmEngine.all(app).filter { it.group == morning }.map { it.id }.toSet()
            ui.confirm(
                if (set.isEmpty()) "No alarms tomorrow? It will stop asking." else "Delete the ${set.size} alarms already set and have none tomorrow?",
                "No alarm"
            ) {
                if (set.isNotEmpty()) AlarmEngine.remove(app, set)
                AlarmEngine.noAlarmTomorrow(app)
                app.render()
            }
        }
    }
}
