package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The nightly job: pick a loadout and a wake time, look over the list, set it. */
class TonightScreen(private val app: MainActivity) {
    private val prefs = app.prefs

    fun render(ui: Ui) {
        val l = Loadouts.current(app)
        val now = System.currentTimeMillis()
        val awake = Planner.nextClock(now, prefs.awakeMinutes)
        val arrive = if (prefs.arriveMinutes < 0) null else Planner.nextClock(awake, prefs.arriveMinutes)
        val plan = Planner.build(l, awake, arrive)
        val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
        val time = SimpleDateFormat("EEE h:mm a", Locale.getDefault())

        val saved = AlarmEngine.all(app)
        val nextWake = saved.filter { it.role == Planner.WAKE_FINAL }.minOfOrNull { it.fireAt }
        if (nextWake == null) ui.text("No wake-up alarm is set.", Theme.warn, 17f, true)
        else ui.text("Last wake-up alarm: " + time.format(Date(nextWake)), Theme.good, 17f, true)

        ui.card {
            label("LOADOUT")
            chips(Loadouts.all(app).map { it.id to it.name }, l.id) {
                prefs.lastLoadout = it
                app.render()
            }
            label("AWAKE BY")
            button(clockText(prefs.awakeMinutes) + "  -  " + day.format(Date(awake)), true) {
                askTime(prefs.awakeMinutes) {
                    prefs.awakeMinutes = it
                    app.render()
                }
            }
            label("MINUTES FROM FIRST ALARM TO OUT OF BED")
            if (Planner.minutesList(l.customWake).isEmpty()) {
                val options = (prefs.outOfBedOptions + l.outOfBed).distinct().sorted()
                chips(options.map { it to it.toString() } + (-1 to "Other"), l.outOfBed) { v ->
                    if (v >= 0) {
                        Loadouts.save(app, l.copy(outOfBed = v))
                        app.render()
                    } else {
                        askNumber("Minutes from first alarm to out of bed (saved as a choice)", l.outOfBed, 0, 240) { n ->
                            prefs.outOfBedOptions = prefs.outOfBedOptions + n
                            Loadouts.save(app, l.copy(outOfBed = n))
                            app.render()
                        }
                    }
                }
            } else {
                note("This loadout uses its own wake-up times: " + l.customWake)
            }
            switch("I have to be somewhere", arrive != null) {
                prefs.arriveMinutes = if (it) (prefs.awakeMinutes + 90) % 1440 else -1
                app.render()
            }
            if (arrive != null) {
                label("BE THERE AT")
                button(clockText(prefs.arriveMinutes) + "  -  " + day.format(Date(arrive))) {
                    askTime(prefs.arriveMinutes) {
                        prefs.arriveMinutes = it
                        app.render()
                    }
                }
                row(
                    "Travel: ${l.travel} min" to {
                        askNumber("Travel time (minutes)", l.travel, 0, 600) {
                            Loadouts.save(app, l.copy(travel = it))
                            app.render()
                        }
                    },
                    "Early: ${l.early} min" to {
                        askNumber("Arrive how many minutes early", l.early, 0, 120) {
                            Loadouts.save(app, l.copy(early = it))
                            app.render()
                        }
                    }
                )
            }
        }

        val group = Planner.group(awake)
        val waiting = saved.filter { it.group == group && !it.ringing }
        val already = waiting.size
        val future = plan.filter { it.at > now }
        val past = plan.filter { it.at <= now }

        ui.button(if (already > 0) "Replace the alarms for ${day.format(Date(awake))}" else "Set these ${future.size} alarms", true) {
            val t = System.currentTimeMillis()
            val alarms = Planner.toAlarms(l, plan, awake, t)
            AlarmEngine.replaceGroup(app, group, alarms)
            // Tomorrow is now set, so tonight's reminder to set it is not needed.
            val nags = AlarmEngine.all(app).filter { it.role == Planner.TOMORROW && it.group != group && it.fireAt < awake }
            if (nags.isNotEmpty()) AlarmEngine.remove(app, nags.map { it.id }.toSet())
            prefs.lastLoadout = l.id
            app.toast("${alarms.size} alarms set")
            app.render()
        }
        if (already > 0) {
            val same = waiting.filter { it.snoozeCount == 0 }.map { it.fireAt }.toSet() == future.map { it.at }.toSet()
            if (same) ui.text("Set: $already alarms are waiting for ${day.format(Date(awake))}.", Theme.good)
            else ui.text("NOT saved yet: the alarms now set are different from this list. Tap Replace to use these times.", Theme.warn, 16f, true)
        }

        ui.card {
            text(if (already > 0) "What replacing would set" else "What will be set", Theme.text, 17f, true)
            for (p in future) {
                val extra = buildString {
                    if (p.quiet) append("  (notification only)")
                    val puzzle = l.puzzles[p.role]
                    if (!p.quiet && !puzzle.isNullOrEmpty()) append("  (puzzle: ${Puzzles.name(puzzle)})")
                }
                text(time.format(Date(p.at)) + "   " + p.title + extra)
            }
            if (past.isNotEmpty()) {
                text("Already past, will not be set: " + past.joinToString(", ") { it.title + " " + time.format(Date(it.at)) }, Theme.warn)
            }
            if (plan.any { it.role == Planner.GET_READY && it.at < awake }) {
                text("Get ready would ring before you are awake. Check the times.", Theme.warn)
            }
        }
        if (already > 0) {
            ui.button("Cancel the alarms for ${day.format(Date(awake))}") {
                ui.confirm("Delete the $already alarms for ${day.format(Date(awake))}?", "Delete") {
                    AlarmEngine.remove(app, AlarmEngine.all(app).filter { it.group == group }.map { it.id }.toSet())
                    app.render()
                }
            }
        }
    }
}
