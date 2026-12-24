package com.fatherman.calendaralarm

import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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

/** Phone setup, sound, saved reminders, calendar, log and colors. */
class SettingsScreen(private val app: MainActivity) {
    companion object {
        const val SETUP = "Phone setup"
        const val CALENDAR = "Google Calendar alarms"
        const val LOG = "Alarm log"
        const val COLORS = "Color schematics"
    }

    private val prefs = app.prefs

    fun render(ui: Ui) {
        val problems = Health.problems(app)
        if (problems.isNotEmpty()) app.open.add(SETUP)
        ui.fold(SETUP, (if (problems.isEmpty()) "" else "\u26A0  ") + SETUP,
            if (problems.isEmpty()) "Everything is allowed" else "${problems.size} to fix", app.open, app::render) {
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
        ui.section("Quiet while I touch the screen", app.open, app::render) {
            setting("One touch keeps it quiet for", "${prefs.quietSeconds} s") {
                askNumber("Quiet for (seconds)", prefs.quietSeconds, 5, 120, listOf(10, 15, 30, 60)) {
                    prefs.quietSeconds = it
                    app.render()
                }
            }
            note("Touching a ringing alarm's screen, or typing, keeps it quiet this long. Then it sounds again until you touch it again.")
        }
        reminders(ui)
        ui.section("Govee lights", app.open, app::render) { lightSettings(app) }
        calendar(ui)
        log(ui)
        colors(ui)
    }

    /** By day, and inside a day by the set of alarms. */
    private fun log(ui: Ui) = ui.section(LOG, app.open, app::render) {
        val lines = AlarmLog.read(app, 300).map { AlarmLog.parse(it) }
        if (lines.isEmpty()) note("Nothing yet.")
        for ((day, ofDay) in lines.groupBy { it.day }) {
            subfold("log:$day", "$day (${ofDay.size})", app.open, app::render) {
                for ((group, list) in ofDay.groupBy { it.group.ifEmpty { "Other" } }) {
                    subfold("log:$day:$group", "$group (${list.size})", app.open, app::render) {
                        for (l in list) line(l.time.substringBeforeLast(':') + " " + l.time.substringAfter(' ', ""), l.text)
                    }
                }
            }
        }
    }

    private fun colors(ui: Ui) = ui.section(COLORS, app.open, app::render) {
        button("Open color wheel (colors the whole app)", true) { colorSheet(app) }
        label("HOME SCREEN ICON ONLY")
        ui.note("Pick a picture, then its colors. These do not change the app's colors. A new icon shows after you leave the app.")
        val count = IconList.colors.size
        val picture = prefs.iconIndex / count
        val color = prefs.iconIndex % count
        fun choose(p: Int, c: Int) {
            prefs.iconIndex = p * count + c
            app.toast("Icon will change after you leave the app.")
            app.render()
        }
        ui.iconGrid(listOf(prefs.iconIndex), 1, 96, { IconList.pictures[picture] + ", " + IconList.colors[color] }, { false }) {}
        label("PICTURE")
        ui.iconGrid(IconList.pictures.indices.map { it * count + color }, 3, 72,
            { IconList.pictures[it / count] }, { it == prefs.iconIndex }) { choose(it / count, color) }
        label("ICON COLORS")
        ui.iconGrid((0 until count).map { picture * count + it }, 5, 52,
            { IconList.colors[it % count] }, { it == prefs.iconIndex }) { choose(picture, it % count) }
    }

    /** Home screen icons shown as pictures, [across] to a row; the chosen one has a ring. */
    private fun Ui.iconGrid(
        icons: List<Int>, across: Int, size: Int, name: (Int) -> String, chosen: (Int) -> Boolean, onTap: (Int) -> Unit
    ) {
        for (some in icons.chunked(across)) {
            val row = LinearLayout(act)
            for (i in some) {
                val image = ImageView(act)
                image.setImageResource(IconList.images[i])
                image.contentDescription = name(i)
                image.setPadding(dp(4), dp(4), dp(4), dp(4))
                if (chosen(i)) image.background = rounded(Theme.raised, 16).also { it.setStroke(dp(2), Theme.accent) }
                image.setOnClickListener { onTap(i) }
                val cell = FrameLayout(act)
                cell.addView(image, FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER))
                row.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
            }
            // A short last row keeps the same column width.
            if (across > 1) repeat(across - some.size) { row.addView(FrameLayout(act), LinearLayout.LayoutParams(0, 1, 1f)) }
            box.addView(row, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        }
    }

    /** The lines he can drop into an alarm's "Type reminders" puzzle. */
    private fun reminders(ui: Ui) = ui.section("Saved reminders", app.open, app::render) {
        note("Add them to an alarm under Puzzle, then Type reminders. Tap one here to change or delete it.")
        savedReminders(app::render) { item ->
            sheet("Reminder") { d, _ ->
                var text = item.text
                field(text).addTextChangedListener(afterText { text = it })
                button("Save", true) {
                    d.dismiss()
                    if (text.isNotBlank()) Reminders.save(app, Reminders.all(app).map { if (it.id == item.id) it.copy(text = text.trim()) else it })
                    app.render()
                }
                button("Delete") {
                    d.dismiss()
                    Reminders.save(app, Reminders.all(app).filter { it.id != item.id })
                    app.render()
                }
                button("Cancel") { d.dismiss() }
            }
        }
        button("Add a reminder") {
            askText("New reminder", "") { text ->
                if (text.isNotEmpty()) Reminders.save(app, Reminders.all(app) + Reminder(Reminders.newId(), text))
                app.render()
            }
        }
    }

    private fun sound(ui: Ui) = ui.section("Sounds", app.open, app::render) {
        note("Tap a name to make it the usual sound. Tap the star to put it on top. Drag \u2261 to change the order. Every sound list in the app uses this order.")
        val favorites = prefs.favoriteSounds
        val keys = Sounds.ordered(app)
        val current = if (prefs.soundKey in keys) prefs.soundKey else Sounds.builtins[0].key
        val (starred, others) = keys.partition { it in favorites }
        fun Ui.sounds(part: List<String>, all: (List<String>) -> List<String>) = dragList(part, { new ->
            prefs.soundOrder = all(new)
            app.render()
        }) { key, r ->
            val name = Sounds.label(app, prefs, key)
            val on = key in favorites
            val star = label2(if (on) "\u2605" else "\u2606", 30f, if (on) Theme.accent else Theme.dim)
            star.gravity = android.view.Gravity.CENTER
            star.contentDescription = (if (on) "Unstar " else "Star ") + name
            star.setOnClickListener {
                prefs.favoriteSounds = if (on) favorites - key else favorites + key
                app.render()
            }
            r.addView(star, android.widget.LinearLayout.LayoutParams(dp(48), dp(52)))
            val words = label2((if (key == current) "\u25CF " else "") + name, 15f, if (key == current) Theme.accent else Theme.text)
            words.setOnClickListener {
                prefs.soundKey = key
                app.stopPreview()
                app.render()
            }
            r.addView(words, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            val playing = app.previewKey == key
            r.addView(iconButton(if (playing) R.drawable.ic_stop else R.drawable.ic_play, (if (playing) "Stop " else "Play ") + name) {
                app.togglePreview(key)
            }, android.widget.LinearLayout.LayoutParams(dp(44), dp(44)))
            val file = Sounds.fileFor(app, key)
            if (file != null) r.addView(iconButton(R.drawable.ic_close, "Delete $name", Theme.dim) {
                confirm("Delete the imported sound \"$name\"?", "Delete") {
                    app.stopPreview()
                    file.delete()
                    if (prefs.soundKey == key) prefs.soundKey = Sounds.builtins[0].key
                    app.render()
                }
            }, android.widget.LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        if (starred.isNotEmpty()) {
            label("STARRED")
            sounds(starred) { it + others }
            label("OTHERS")
        }
        sounds(others) { starred + it }
        button("Import my own sound (mp4 or audio file)") { app.pickSound() }
        note("While an alarm rings, the phone's alarm volume is held at that alarm's loudness, then put back. It plays from the phone's own speaker, even with earbuds connected.")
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
        setting("All-day alarm time", clockText(prefs.allDayMinutes)) {
            askTime(prefs.allDayMinutes) {
                prefs.allDayMinutes = it
                app.refreshAsync()
            }
        }
        switch("Also use the reminders on all-day events", prefs.allDayUseReminders) {
            prefs.allDayUseReminders = it
            app.refreshAsync()
        }
        label("REMIND ME LATER BUTTONS (TAP TO CHANGE)")
        val later = prefs.laterMinutes
        later.withIndex().chunked(3).forEach { three ->
            row(*three.map { (i, m) ->
                hoursText(m) to {
                    askNumber("Remind me later in (minutes)", m, 1, 10_080, listOf(5, 15, 30, 60, 300, 1440)) { n ->
                        prefs.laterMinutes = later.mapIndexed { j, x -> if (i == j) n else x }
                        app.render()
                    }
                }
            }.toTypedArray())
        }
        note("Calendar alarms ring until you tap \"I read it\" or one of these. For a sound, snooze or puzzle of its own, tap the alarm in the Calendar tab.")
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
            Health.Item.OVERLAY ->
                // Android greys the switch out for apps not from a store until restricted settings are allowed.
                if (!prefs.askedOverlay) {
                    prefs.askedOverlay = true
                    open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
                    app.toast("Turn on Clock. If it is grey, come back and tap Fix again.")
                } else {
                    prefs.askedOverlay = false
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
                    app.toast("Tap the 3 dots at the top right, then \"Allow restricted settings\". Then come back and tap Fix again.")
                }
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
        val cals = CalendarList.load(app)
        if (cals.isEmpty()) {
            ui.text("No calendars found. Allow calendar access, then add your Google account to the phone.", Theme.warn)
            ui.button("Add a Google account") { addGoogleAccount() }
            return
        }
        val selected = CalendarList.selectedIds(app, prefs).toMutableSet()
        val count = cals.count { it.id in selected }
        ui.subfold("calendars", "Which calendars ring ($count selected)", app.open, app::render) {
            for (cal in cals.sortedBy { !it.defaultOn }) {
                val name = if (cal.defaultOn) cal.displayName + "  (" + cal.account + ")" else cal.rawName + "  (" + cal.account + ")"
                check(name, cal.id in selected) { on ->
                    if (on) selected.add(cal.id) else selected.remove(cal.id)
                    prefs.calendarIds = HashSet(selected)
                    app.refreshAsync()
                }
            }
            button("Add a Google account") { addGoogleAccount() }
        }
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
