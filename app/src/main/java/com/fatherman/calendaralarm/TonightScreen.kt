package com.fatherman.calendaralarm

import android.view.Gravity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The nightly job: load a loadout, say when to be ready, look over the list, set it. */
class TonightScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE", Locale.getDefault())
    private val time = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dayTime = SimpleDateFormat("EEE h:mm a", Locale.getDefault())

    private fun save(new: Loadout) {
        Loadouts.save(app, new)
        app.render()
    }

    fun render(ui: Ui) {
        val all = Loadouts.all(app)
        val l = Loadouts.current(app)
        val now = System.currentTimeMillis()
        val somewhere = prefs.somewhere
        val ready = Planner.nextReady(now, l, l.readyAt, somewhere)
        val plan = Planner.build(l, ready, somewhere)
        val saved = AlarmEngine.all(app)
        val editing = app.editingLoadout == l.id

        ui.label("LOADOUTS")
        ui.chips(all.map { it.id to it.name } + ("" to "+ New"), l.id) { id ->
            if (id.isEmpty()) saveAsNew(ui, l) else {
                prefs.lastLoadout = id
                app.editingLoadout = null
                app.render()
            }
        }

        val wake = Planner.wakeAt(l, ready, somewhere)
        val group = Planner.group(wake)
        val waiting = saved.filter { it.group == group && !it.ringing }
        val already = waiting.size
        val future = plan.filter { it.at > now }
        val past = plan.filter { it.at <= now }

        ui.heroCard {
            text(l.name, Theme.text, 18f, true)
            val big = label2(clockText(l.readyAt), 52f, light = true)
            big.gravity = Gravity.CENTER
            big.contentDescription = "Up and ready by " + clockText(l.readyAt)
            big.setOnClickListener { askTime(l.readyAt, "Up and ready by") { save(l.copy(readyAt = it)) } }
            box.addView(big)
            note("Up and ready by, " + day.format(Date(ready)) + ". Tap the time to change it.").gravity = Gravity.CENTER
            switch("I have to be somewhere", somewhere) {
                prefs.somewhere = it
                app.render()
            }
            innerCard {
                text(
                    (if (already > 0) "What replacing would set" else "What will be set") + " (" + future.size + " alarms)",
                    Theme.text, 16f, true
                )
                for (p in future) {
                    val extras = ArrayList<String>()
                    if (p.quiet) extras.add("notification only")
                    if (!p.quiet && l.puzzleAt(p.key).isNotEmpty()) extras.add("puzzle: " + Puzzles.name(l.puzzleAt(p.key)))
                    if (!p.quiet && l.readsAt(p.key).isNotEmpty()) extras.add("read first")
                    line(time.format(Date(p.at)), p.title, extras.joinToString(", "))
                }
                if (past.isNotEmpty()) {
                    text("Already past, will not be set: " + past.joinToString(", ") { it.title + " " + dayTime.format(Date(it.at)) }, Theme.warn)
                }
            }
            button(if (already > 0) "Replace the alarms for ${day.format(Date(wake))}" else "Set these ${future.size} alarms", true) {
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
                if (same) text("Set: $already alarms are waiting.", Theme.good)
                else text("NOT saved yet: the alarms now set are different from this list. Tap Replace to use these times.", Theme.warn, 16f, true)
            }
        }

        ui.card {
            setting(if (editing) "Close this loadout's settings" else "Edit this loadout", "") {
                app.editingLoadout = if (editing) null else l.id
                app.render()
            }
            if (editing) settings(this, l, ready, somewhere, all.size)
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

    private fun saveAsNew(ui: Ui, from: Loadout) = ui.askText("Name for the new loadout", "") { name ->
        if (name.isEmpty()) return@askText
        val new = from.copy(id = UUID.randomUUID().toString(), name = name)
        Loadouts.save(app, new)
        prefs.lastLoadout = new.id
        app.editingLoadout = new.id
        app.render()
    }

    /** Everything a loadout holds: its name, its numbers, and the chain from getting ready for bed to leaving. */
    private fun settings(ui: Ui, l: Loadout, ready: Long, somewhere: Boolean, count: Int) = with(ui) {
        note("Changes save as you make them. Alarms already set keep the old choices until you set them again.")
        setting("Name", l.name) {
            askText("Loadout name", l.name) { if (it.isNotEmpty()) save(l.copy(name = it)) }
        }
        fun Ui.minutes(name: String, value: Int, min: Int, max: Int, presets: List<Int>, set: (Int) -> Loadout) =
            setting(name, if (value == 0) "Off" else hoursText(value)) {
                askNumber("$name (minutes)", value, min, max, presets) { save(set(it)) }
            }
        minutes("Getting ready", l.getReady, 0, 240, listOf(10, 20, 30, 45)) { l.copy(getReady = it) }
        minutes("Extra when you have to be somewhere", l.extra, 0, 600, listOf(10, 15, 30, 45)) { l.copy(extra = it) }
        minutes("Be early", l.early, 0, 120, listOf(0, 5, 10, 15)) { l.copy(early = it) }
        minutes("Heads-up before leaving", l.leaveWarn, 0, 60, listOf(0, 5, 10, 15)) { l.copy(leaveWarn = it) }
        stepper("Wake-up warnings", l.warnGaps.size, 0, 20) { n ->
            save(if (n > l.warnGaps.size) l.copy(warnGaps = l.warnGaps + 5) else l.withoutWarning(l.warnGaps.size - 1))
        }

        label("THE ALARMS AND THE TIME BETWEEN THEM")
        note("Tap an alarm for its sound, snooze, puzzle and reading. Tap a gap to change it.")
        val wake = Planner.wakeAt(l, ready, somewhere)
        val offsets = Planner.offsets(l.warnGaps)
        val bedtime = wake - (offsets.first() + l.sleep) * AlarmLogic.MINUTE
        fun Ui.step(at: Long, name: String, key: String) {
            val extras = ArrayList<String>()
            l.puzzleAt(key).takeIf { it.isNotEmpty() }?.let { extras.add("puzzle: " + Puzzles.name(it)) }
            if (l.readsAt(key).isNotEmpty()) extras.add("read first")
            line(time.format(Date(at)), "$name  \u203A", extras.joinToString(", ")) { stepSheet(this, key) }
        }
        fun Ui.gap(minutes: Int, what: String, min: Int, max: Int, presets: List<Int>, set: (Int) -> Loadout) {
            val t = text("\u2193  " + (if (minutes == 0) "off" else hoursText(minutes)) + " " + what, Theme.accent, 14f)
            t.setPadding(dp(92), dp(6), 0, dp(6))
            t.setOnClickListener { askNumber("$what (minutes)", minutes, min, max, presets) { save(set(it)) } }
        }
        innerCard {
            step(bedtime - (l.wind + l.windWarn) * AlarmLogic.MINUTE, "Get ready for bed", Planner.BED_WARN)
            gap(l.windWarn, "until get in bed", 0, 180, listOf(0, 10, 15, 30)) { l.copy(windWarn = it) }
            step(bedtime - l.wind * AlarmLogic.MINUTE, "Get in bed", Planner.BED_WIND)
            gap(l.wind, "until sleep time", 0, 240, listOf(0, 30, 45, 60)) { l.copy(wind = it) }
            step(bedtime, "Sleep time", Planner.BEDTIME)
            gap(l.sleep, "of sleep", 30, 960, listOf(450, 480, 510, 540)) { l.copy(sleep = it) }
            l.warnGaps.forEachIndexed { i, g ->
                step(wake - offsets[i] * AlarmLogic.MINUTE, "Wake-up warning ${i + 1}", Planner.warning(i))
                gap(g, "after warning ${i + 1}", 1, 240, listOf(5, 10, 15, 30)) { n ->
                    l.copy(warnGaps = l.warnGaps.mapIndexed { j, x -> if (i == j) n else x })
                }
            }
            step(wake, "WAKE UP NOW", Planner.WAKE_FINAL)
            step(ready - l.early * AlarmLogic.MINUTE, "LEAVE NOW", Planner.LEAVE)
        }
        button("Save as a new loadout") { saveAsNew(this, l) }
        button("Delete this loadout") {
            if (count == 1) app.toast("Keep at least one loadout")
            else confirm("Delete the loadout \"${l.name}\"? Alarms already set stay.", "Delete") {
                Loadouts.delete(app, l.id)
                app.editingLoadout = null
                app.render()
            }
        }
        button("Done", true) {
            app.editingLoadout = null
            app.render()
        }
    }

    private fun stepSheet(ui: Ui, role: String) {
        val warning = if (role.startsWith(Planner.WAKE + "#")) role.substringAfter('#').toInt() else -1
        val name = if (warning >= 0) "Wake-up warning " + (warning + 1)
            else Planner.ringingRoles.first { it.first == role }.second
        ui.sheet(name) { d, redraw ->
            val l = Loadouts.current(app)
            val usual = prefs.usualRing()
            fun ringFor(key: String) = l.ringAt(key) ?: if (key == Planner.WAKE_FINAL) usual.copy(snoozes = 0) else usual
            ringButton("Sound, vibration, light, snooze", ringFor(role)) { r ->
                Loadouts.save(app, l.copy(rings = l.rings + (role to r)))
                redraw()
                app.render()
            }
            puzzleButton("Puzzle", l.puzzleAt(role)) { t ->
                Loadouts.save(app, l.copy(puzzles = l.puzzles + (role to t)))
                redraw()
                app.render()
            }
            readButton(l.readsAt(role)) { ids ->
                Loadouts.save(app, l.copy(reads = l.reads + (role to ids)))
                redraw()
                app.render()
            }
            button("Copy sound settings to all alarms here") {
                val from = ringFor(role)
                val keys = l.warnGaps.indices.map { Planner.warning(it) } +
                    Planner.ringingRoles.map { it.first }.filter { it != Planner.WAKE }
                Loadouts.save(app, l.copy(rings = l.rings + keys.associateWith { ringFor(it).withOutputOf(from) }))
                app.toast("Copied to all ${keys.size} alarms. Snooze was not copied.")
                app.render()
            }
            if (warning >= 0) button("Remove this warning") {
                d.dismiss()
                save(l.withoutWarning(warning))
            }
            button("Done", true) { d.dismiss() }
        }
    }
}
