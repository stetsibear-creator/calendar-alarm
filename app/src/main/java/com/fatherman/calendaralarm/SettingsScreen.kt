package com.fatherman.calendaralarm

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Phone setup, sound, snooze, puzzles, calendar. */
class SettingsScreen(private val app: MainActivity) {
    companion object {
        const val SETUP = "Phone setup"
        const val CALENDAR = "Google Calendar alarms"
        const val PLAN = "Wake-up plan"
        const val LOG = "Alarm log"
        const val COLORS = "Color schematics"
    }

    private val prefs = app.prefs

    fun render(ui: Ui) {
        val problems = Health.problems(app)
        if (problems.isNotEmpty()) app.open.add(SETUP)
        ui.section(SETUP, app.open, app::render) {
            for (item in Health.Item.entries) {
                if (Health.isOk(app, item)) {
                    text("OK   " + item.label, Theme.good)
                } else {
                    button("Fix: " + item.label, true) { fix(item) }
                }
            }
            note("Samsung tip: also add this app to Never sleeping apps in the phone's Settings > Battery.")
        }
        plan(ui)
        sound(ui)
        ui.section("Snooze", app.open, app::render) {
            button("Snooze length: ${prefs.snoozeMinutes} min") {
                askNumber("Snooze length (minutes)", prefs.snoozeMinutes, 1, 120, listOf(5, 9, 10, 15)) {
                    prefs.snoozeMinutes = it
                    app.render()
                }
            }
            val max = prefs.maxSnoozes
            button("Snoozes allowed per alarm: " + (if (max == 0) "0 (snooze off)" else max.toString())) {
                askNumber("Snoozes allowed (0 is off)", prefs.maxSnoozes, 0, 20) {
                    prefs.maxSnoozes = it
                    app.render()
                }
            }
            note("WAKE UP NOW never has snooze.")
        }
        ui.section("Quiet button", app.open, app::render) {
            button("One press keeps it quiet for ${prefs.quietSeconds} s") {
                askNumber("Quiet for (seconds)", prefs.quietSeconds, 5, 120, listOf(10, 15, 30, 60)) {
                    prefs.quietSeconds = it
                    app.render()
                }
            }
            note("Shown on alarms that have something to read. When the time runs out the alarm sounds again.")
        }
        ui.section("Reminders to read", app.open, app::render) {
            note("Attach them to any alarm with \"Must read before it stops\".")
            button("Add, edit or delete (${Reminders.all(app).size})") {
                reminderList(emptyList(), null)
            }
        }
        ui.section("Puzzles", app.open, app::render) {
            button("Edit typing sentences (${prefs.sentences.size})") {
                askText("One sentence per line", prefs.sentences.joinToString("\n"), lines = true) { text ->
                    prefs.sentences = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
                    app.render()
                }
            }
            for (s in prefs.sentences) note(s)
            label("TRY ONE (rings a real alarm in 5 seconds)")
            for ((type, name) in Puzzles.names.drop(1)) {
                button(name) { test(5, type) }
            }
        }
        calendar(ui)
        ui.section("Tests", app.open, app::render) {
            button("Ring a test alarm in 10 seconds") { test(10, "") }
            note("Time zone in use: " + TimeZone.getDefault().id + " (follows your phone)")
        }
        ui.section(LOG, app.open, app::render) {
            val lines = AlarmLog.read(app, 60)
            if (lines.isEmpty()) note("Nothing yet.")
            for (line in lines) note(line)
        }
        colors(ui)
    }

    /** The chain of one loadout: each step with its clock time, and the gap to the next one. */
    private fun plan(ui: Ui) = ui.section(PLAN, app.open, app::render) {
        val l = Loadouts.current(app)
        fun save(new: Loadout) {
            Loadouts.save(app, new)
            app.render()
        }
        chips(Loadouts.all(app).map { it.id to it.name }, l.id) {
            prefs.lastLoadout = it
            app.render()
        }
        note("Ready by " + clockText(l.readyAt) + ". Tap a gap to change it. Tap a step for its puzzle and reading.")
        val somewhere = prefs.somewhere
        val ready = Planner.nextReady(System.currentTimeMillis(), l, l.readyAt, somewhere)
        val wake = Planner.wakeAt(l, ready, somewhere)
        val offsets = Planner.offsets(l.warnGaps)
        val m = AlarmLogic.MINUTE
        val bedtime = wake - (offsets.first() + l.sleep) * m
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        fun Ui.step(at: Long, name: String, role: String) {
            val extras = ArrayList<String>()
            l.puzzles[role]?.takeIf { it.isNotEmpty() }?.let { extras.add("puzzle: " + Puzzles.name(it)) }
            if (!l.reads[role].isNullOrEmpty()) extras.add("read first")
            line(fmt.format(Date(at)), name, extras.joinToString(", ")) { stepSheet(this, role) }
        }
        fun Ui.gap(minutes: Int, what: String, min: Int, max: Int, presets: List<Int>, set: (Int) -> Loadout) {
            button("↓  " + (if (minutes == 0) "off" else hoursText(minutes)) + "   " + what) {
                askNumber("$what (minutes)", minutes, min, max, presets) { save(set(it)) }
            }
        }
        step(bedtime - (l.wind + l.windWarn) * m, "Get ready for bed", Planner.BED_WARN)
        gap(l.windWarn, "until get in bed", 0, 180, listOf(0, 10, 15, 30)) { l.copy(windWarn = it) }
        step(bedtime - l.wind * m, "Get in bed", Planner.BED_WIND)
        gap(l.wind, "until sleep time", 0, 240, listOf(0, 30, 45, 60)) { l.copy(wind = it) }
        step(bedtime, "Sleep time", Planner.BEDTIME)
        gap(l.sleep, "of sleep", 30, 960, listOf(450, 480, 510, 540)) { l.copy(sleep = it) }
        l.warnGaps.forEachIndexed { i, g ->
            step(wake - offsets[i] * m, "Wake-up warning ${i + 1}", Planner.WAKE)
            row(
                "↓  ${hoursText(g)}" to {
                    askNumber("Gap after warning ${i + 1} (minutes)", g, 1, 240, listOf(5, 10, 15, 30)) { n ->
                        save(l.copy(warnGaps = l.warnGaps.mapIndexed { j, x -> if (i == j) n else x }))
                    }
                },
                "Remove warning ${i + 1}" to { save(l.copy(warnGaps = l.warnGaps.filterIndexed { j, _ -> j != i })) }
            )
        }
        button("+  Add a wake-up warning") { save(l.copy(warnGaps = l.warnGaps + 5)) }
        step(wake, "WAKE UP NOW", Planner.WAKE_FINAL)
        gap(l.getReady, "to get ready", 0, 240, listOf(10, 20, 30, 45)) { l.copy(getReady = it) }
        gap(l.extra, "more when you have to be somewhere", 0, 600, listOf(10, 15, 30, 45)) { l.copy(extra = it) }
        step(ready - l.early * m, "LEAVE NOW", Planner.LEAVE)
        button(if (l.leaveWarn == 0) "Heads-up before leaving: off" else "Heads-up ${l.leaveWarn} min before leaving") {
            askNumber("Heads-up before leaving (0 is off)", l.leaveWarn, 0, 60, listOf(0, 5, 10, 15)) { save(l.copy(leaveWarn = it)) }
        }
        button(if (l.early == 0) "Be early: off" else "Be early by ${l.early} min") {
            askNumber("Be early by (0 is off)", l.early, 0, 120, listOf(0, 5, 10, 15)) { save(l.copy(early = it)) }
        }
    }

    private fun stepSheet(ui: Ui, role: String) {
        val name = Planner.ringingRoles.first { it.first == role }.second
        ui.sheet(name) { d, redraw ->
            val l = Loadouts.current(app)
            puzzleButton("Puzzle", l.puzzles[role] ?: "") { t ->
                Loadouts.save(app, l.copy(puzzles = if (t.isEmpty()) l.puzzles - role else l.puzzles + (role to t)))
                redraw()
                app.render()
            }
            readButton(l.reads[role] ?: emptyList()) { ids ->
                Loadouts.save(app, l.copy(reads = if (ids.isEmpty()) l.reads - role else l.reads + (role to ids)))
                redraw()
                app.render()
            }
            if (role == Planner.WAKE) note("All wake-up warnings share these.")
            note("Alarms already set keep the old choice until you set them again.")
            button("Done", true) { d.dismiss() }
        }
    }

    private fun colors(ui: Ui) = ui.section(COLORS, app.open, app::render) {
        fun apply() = app.recreate()
        label("THEME")
        for (pair in Theme.schemes.chunked(3)) {
            row(*pair.map { s ->
                ((if ((prefs.scheme.ifEmpty { "Midnight" }) == s.name) "✓ " else "") + s.name) to {
                    prefs.scheme = s.name
                    for ((part, _) in Theme.parts) prefs.setColorOverride(part, "")
                    apply()
                }
            }.toTypedArray())
        }
        label("OR CHANGE ONE COLOR")
        for ((part, name) in Theme.parts) {
            button(name) {
                sheet("$name color") { d, _ ->
                    for (four in Theme.swatches.chunked(4)) swatchRow(four) { hex ->
                        d.dismiss()
                        prefs.setColorOverride(part, hex)
                        apply()
                    }
                    button("Back to the theme's color") {
                        d.dismiss()
                        prefs.setColorOverride(part, "")
                        apply()
                    }
                }
            }
        }
        label("APP ICON")
        for (three in AppIcon.names.indices.chunked(3)) {
            row(*three.map { i ->
                ((if (prefs.iconIndex == i) "✓ " else "") + AppIcon.names[i]) to {
                    prefs.iconIndex = i
                    AppIcon.set(app, i)
                    app.toast("Icon changed. Your home screen may take a moment to show it.")
                    app.render()
                }
            }.toTypedArray())
        }
    }

    private fun test(seconds: Int, puzzle: String) {
        val at = System.currentTimeMillis() + seconds * 1000L
        AlarmEngine.put(
            app, Alarm(
                "test_$at", Alarm.SOURCE_TEST, "Test alarm",
                "If you can see and hear this, it works", at, at, puzzle = puzzle
            )
        )
        app.toast("Test alarm in $seconds seconds. You can lock the phone.")
    }

    private fun sound(ui: Ui) = ui.section("Sound", app.open, app::render) {
        val favorites = prefs.favoriteSounds
        val keys = (Sounds.builtins.map { it.key } + Sounds.imported(app)).sortedBy { it !in favorites }
        val current = if (prefs.soundKey in keys) prefs.soundKey else Sounds.builtins[0].key
        for (key in keys) {
            val name = Sounds.label(app, prefs, key)
            button((if (key == current) "● " else "○ ") + (if (key in favorites) "★ " else "") + name) {
                prefs.soundKey = key
                app.stopPreview()
                app.render()
            }
            if (key == current) {
                val items = mutableListOf(
                    (if (app.previewKey == key) "Stop" else "Play") to { app.togglePreview(key) },
                    (if (key in favorites) "Unstar" else "Star") to {
                        prefs.favoriteSounds = if (key in favorites) favorites - key else favorites + key
                        app.render()
                    }
                )
                val file = Sounds.fileFor(app, key)
                if (file != null) {
                    items.add("Delete" to {
                        confirm("Delete the imported sound \"$name\"?", "Delete") {
                            app.stopPreview()
                            file.delete()
                            prefs.soundKey = Sounds.builtins[0].key
                            app.render()
                        }
                    })
                }
                row(*items.toTypedArray())
            }
        }
        button("Import my own sound (mp4 or audio file)") { app.pickSound() }
        button("Alarm loudness: ${prefs.loudness}%") {
            askNumber("Alarm loudness (percent, 10 to 100)", prefs.loudness, 10, 100) {
                prefs.loudness = it
                app.render()
            }
        }
        switch("Start quiet and get gradually louder", prefs.rampUp) {
            prefs.rampUp = it
            app.render()
        }
        if (prefs.rampUp) button("Fade-in length: ${prefs.rampSeconds} s") {
            askNumber("Seconds to reach full loudness", prefs.rampSeconds, 5, 600, listOf(10, 20, 60, 120)) {
                prefs.rampSeconds = it
                app.render()
            }
        }
        switch("Extra loud boost", prefs.extraLoud) { prefs.extraLoud = it }
        switch("Vibrate", prefs.vibrate) { prefs.vibrate = it }
        note("While an alarm rings, the phone's alarm volume is held at this loudness, then put back. It plays from the phone's own speaker, even with earbuds connected.")
    }

    private fun calendar(ui: Ui) = ui.section(CALENDAR, app.open, app::render) {
        switch("Ring when the event starts", prefs.alarmAtStart) {
            prefs.alarmAtStart = it
            app.refreshAsync()
        }
        switch("Also ring at each reminder set on the event", prefs.useReminders) {
            prefs.useReminders = it
            app.refreshAsync()
        }
        switch("Alarm for all-day events", prefs.allDayEnabled) {
            prefs.allDayEnabled = it
            app.refreshAsync()
        }
        button("All-day alarm time: " + clockText(prefs.allDayMinutes)) {
            askTime(prefs.allDayMinutes) {
                prefs.allDayMinutes = it
                app.refreshAsync()
            }
        }
        switch("Also use the reminders on all-day events", prefs.allDayUseReminders) {
            prefs.allDayUseReminders = it
            app.refreshAsync()
        }
        puzzleButton("Puzzle for calendar alarms", prefs.calendarPuzzle) {
            prefs.calendarPuzzle = it
            app.refreshAsync()
            app.render()
        }
        readButton(prefs.calendarRead) {
            prefs.calendarRead = it
            app.refreshAsync()
            app.render()
        }
        calendars(this)
    }

    /** Opens the exact phone setting, or permission question, for one problem. */
    fun fix(item: Health.Item) {
        val pkg = Uri.parse("package:" + app.packageName)
        val appNotifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
        when (item) {
            Health.Item.CALENDAR ->
                // After two refusals Android ignores the question, so only the settings page helps.
                if (prefs.askedCalendar && !app.shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)) {
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
                    app.toast("Tap Permissions, then Calendar, then Allow")
                } else {
                    prefs.askedCalendar = true
                    app.requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), MainActivity.REQ_CAL)
                }
            Health.Item.CALENDAR_FOUND ->
                if (CalendarList.load(app).none { it.defaultOn }) addGoogleAccount()
                else {
                    app.settings(CALENDAR)
                    app.toast("Tick your calendar again under $CALENDAR")
                }
            Health.Item.SYNC -> open(Intent(Settings.ACTION_SYNC_SETTINGS))
            Health.Item.NOTIFICATIONS ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                    !prefs.askedNotifications
                ) {
                    prefs.askedNotifications = true
                    app.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), MainActivity.REQ_NOTIF)
                } else {
                    open(appNotifications)
                }
            Health.Item.ALARM_CHANNEL -> open(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, Notices.CHANNEL_ALARM)
            )
            Health.Item.FULL_SCREEN -> open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            Health.Item.EXACT -> open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
            Health.Item.BATTERY -> {
                val pm = app.getSystemService(Context.POWER_SERVICE) as PowerManager
                if (pm.isIgnoringBatteryOptimizations(app.packageName)) {
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
                } else {
                    open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
                }
            }
            Health.Item.DND -> open(Intent("android.settings.ZEN_MODE_SETTINGS"))
        }
    }

    private fun open(intent: Intent) {
        try {
            app.startActivity(intent)
        } catch (_: Throwable) {
            try {
                app.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName)))
            } catch (_: Throwable) {
                app.toast("Open this app's page in your phone's Settings")
            }
        }
    }

    private fun calendars(ui: Ui) {
        ui.label("WHICH CALENDARS RING")
        val cals = CalendarList.load(app)
        if (cals.isEmpty()) {
            ui.text("No calendars found. Allow calendar access, then add your Google account to the phone.", Theme.warn)
            ui.button("Add a Google account") { addGoogleAccount() }
            return
        }
        val selected = CalendarList.selectedIds(app, prefs).toMutableSet()
        for (cal in cals.sortedBy { !it.defaultOn }) {
            val name = if (cal.defaultOn) cal.displayName + "  (" + cal.account + ")" else cal.rawName + "  (" + cal.account + ")"
            ui.check(name, cal.id in selected) { on ->
                if (on) selected.add(cal.id) else selected.remove(cal.id)
                prefs.calendarIds = HashSet(selected)
                app.refreshAsync()
            }
        }
        ui.button("Add a Google account") { addGoogleAccount() }
    }

    private fun addGoogleAccount() {
        try {
            val i = Intent(Settings.ACTION_ADD_ACCOUNT)
            i.putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))
            app.startActivity(i)
        } catch (_: Throwable) {
            app.toast("Open Settings > Accounts and backup > Manage accounts > Add account > Google")
        }
    }
}

/** A line of color squares to tap. */
private fun Ui.swatchRow(colors: List<String>, onPick: (String) -> Unit) {
    val r = android.widget.LinearLayout(act)
    for (hex in colors) {
        val v = android.view.View(act)
        v.background = rounded(android.graphics.Color.parseColor(hex), 10).also { it.setStroke(dp(1), Theme.dim) }
        v.contentDescription = "Color $hex"
        v.setOnClickListener { onPick(hex) }
        r.addView(v, android.widget.LinearLayout.LayoutParams(0, dp(52), 1f).also { it.setMargins(dp(4), dp(4), dp(4), dp(4)) })
    }
    box.addView(r)
}
