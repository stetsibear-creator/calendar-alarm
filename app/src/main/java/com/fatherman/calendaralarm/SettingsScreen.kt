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
        sound(ui)
        ui.section("Snooze", app.open, app::render) {
            button("Snooze length: ${prefs.snoozeMinutes} min") {
                askNumber("Snooze length (minutes, 1 to 120)", prefs.snoozeMinutes, 1, 120) {
                    prefs.snoozeMinutes = it
                    app.render()
                }
            }
            val max = prefs.maxSnoozes
            button("Snoozes allowed per alarm: " + (if (max == 0) "0 (snooze off)" else max.toString())) {
                askNumber("Snoozes allowed (0 turns snooze off, up to 20)", prefs.maxSnoozes, 0, 20) {
                    prefs.maxSnoozes = it
                    app.render()
                }
            }
            note("The last wake-up alarm never has snooze.")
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
        switch("Start quiet and get gradually louder", prefs.rampUp) { prefs.rampUp = it }
        switch("Extra loud boost", prefs.extraLoud) { prefs.extraLoud = it }
        switch("Vibrate", prefs.vibrate) { prefs.vibrate = it }
        note("While an alarm rings, the phone's alarm volume is held at this loudness, then put back. It plays from the phone's own speaker, even with earbuds connected.")
    }

    private fun calendar(ui: Ui) = ui.section(CALENDAR, app.open, app::render) {
        val last = prefs.lastRefresh
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        note("Last checked: " + if (last == 0L) "never" else fmt.format(Date(last)))
        if (prefs.lastError.isNotEmpty()) text("Problem: " + prefs.lastError, Theme.bad)
        button("Check calendar now") {
            app.refreshAsync()
            app.toast("Checking...")
        }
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
        val puzzle = prefs.calendarPuzzle
        button("Puzzle for calendar alarms: " + Puzzles.name(puzzle)) {
            pick("Puzzle", Puzzles.names.map { it.second }, Puzzles.names.indexOfFirst { it.first == puzzle }) {
                prefs.calendarPuzzle = Puzzles.names[it].first
                app.refreshAsync()
                app.render()
            }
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
                    app.open.add(CALENDAR)
                    app.show(MainActivity.SETTINGS)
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
