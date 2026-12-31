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

/** Permissions, sound, saved reminders, calendar, log and colors. */
class SettingsScreen(private val app: MainActivity) {
    companion object {
        const val SETUP = "Permissions"
        const val ECHO = "Play after dismiss"
        const val QUIET = "Quiet while I touch the screen"
        const val LOG = "Alarm log"
        const val BACKUP = "Backup"
        const val DEFAULTS = "Default alarm settings"
        const val CALENDAR_DEFAULTS = "Default calendar alarm settings"
        /** Which calendars ring is kept with the calendar defaults: one place for calendar alarms. */
        const val CALENDAR = CALENDAR_DEFAULTS
        const val TIMERS = "Timer"
        const val RINGING = "When an alarm rings"
        const val ALL_DEFAULTS = "Default settings"
        const val ALARM_DEFAULTS_TITLE = "Alarms"
        const val NOTICE_DEFAULTS = "Default notification settings"
        const val LOADOUT = "Default loadout"
        const val COLORS = "Appearance"
        const val ADVANCED = "Advanced"

        /** The words under every drop-down that holds defaults, the same but for [what] they are for. */
        fun forNew(what: String) = "Default settings for new $what"

        /** Opens [panel] and the one it lies in. */
        fun uncover(open: MutableSet<String>, panel: String) {
            open.add(panel)
            if (panel == ECHO) open.add(RINGING)
            if (panel in listOf(DEFAULTS, NOTICE_DEFAULTS, CALENDAR_DEFAULTS, LOADOUT, TIMERS)) open.add(ALL_DEFAULTS)
        }
    }

    private val prefs = app.prefs

    fun render(ui: Ui) {
        val problems = app.problems
        ui.fold(SETUP, SETUP, "", app.open, app::render,
            good = if (problems.isEmpty()) "All Good" else "", bad = if (problems.isEmpty()) "" else "${problems.size} to fix") {
            for (item in Health.Item.entries) {
                // Not a permission: only there while it is off.
                if (item in Health.rare && item !in problems) continue
                if (item !in problems) {
                    text("", Theme.good).text = pictured(R.drawable.ic_check, item.label, Theme.fit(Theme.good, back), 18)
                } else {
                    button("Fix: " + item.label, true) { fix(item) }
                }
            }
        }
        ui.fold(ALL_DEFAULTS, ALL_DEFAULTS, "What new alarms start with, and which calendars ring", app.open, app::render) {
            defaults(this)
            noticeDefaults(this)
            calendarDefaults(this)
            subfold(LOADOUT, "Loadouts", app.open, app::render, forNew("loadouts")) { TonightScreen(app).defaultLoadout(this) }
            subfold(TIMERS, "Timers", app.open, app::render, forNew("timers")) { TimerScreen(app).defaults(this) }
        }
        ui.fold(RINGING, RINGING, "Play after dismiss, lights, puzzles", app.open, app::render) {
            subfold(ECHO, ECHO, app.open, app::render) { echoSettings(app) }
            subfold("Govee lights", "Govee lights", app.open, app::render) { lightSettings(app) }
            subfold("Puzzles", "Puzzles", app.open, app::render, "Quiet time, saved reminders") {
                subfold(QUIET, QUIET, app.open, app::render) { quietTimes(this) }
                reminders(this)
            }
            ringChecks(app)
        }
        topEntries(ui)
        val under = if (prefs.customLook) "Colors, background, shapes, borders, font, app icon" else "Custom look, app icon"
        ui.fold(COLORS, COLORS, under, app.open, app::render) {
            appearance(app) { icons(this) }
        }
        ui.fold(ADVANCED, ADVANCED, "Alarm screen, late alarms, calendar", app.open, app::render) { advanced(this) }
        // A little group of their own.
        log(ui)
        backup(ui)
    }

    private fun advanced(ui: Ui) {
        fun one(title: String, unit: String, now: Int, min: Int, max: Int, usual: Int, save: (Int) -> Unit) {
            fun say(n: Int) = "$n $unit" + if (n == 1) "" else "s"
            ui.setting(title, say(now)) {
                ui.askNumber(title, now, min, max, show = ::say, ok = "Confirm", best = usual, bestWord = "Default") {
                    save(it)
                    app.render()
                }
            }
        }
        one("Ringing alarm screen comes back after", "second", prefs.backSeconds, 3, 60, 10) { prefs.backSeconds = it }
        one("Time to answer \"Are you up?\"", "minute", prefs.answerMinutes, 1, 30, 3) { prefs.answerMinutes = it }
        one("If the phone was off, alarms ring late by up to", "hour", prefs.lateHours, 1, 12, 2) { prefs.lateHours = it }
        one("Scan puzzle goes away after", "minute", prefs.placeMinutes, 1, 60, AlarmLogic.PLACE_MINUTES) { prefs.placeMinutes = it }
        ui.setting("Generators set the next day from", clockText(prefs.dayTurn)) {
            ui.askTime(prefs.dayTurn, "Generators set the next day from") {
                prefs.dayTurn = it
                app.render()
            }
        }
        one("Calendar looks ahead", "day", prefs.lookaheadDays, 2, 90, 30) {
            prefs.lookaheadDays = it
            app.refreshAsync()
        }
    }

    private fun backup(ui: Ui) = ui.lowFold(BACKUP, app.open, app::render) {
        button("Save to a file") { app.pickBackup(true) }
        button("Restore from a file") { app.pickBackup(false) }
        if (Backup.canUndo(app)) twice(button("Undo restore") {}, "Undo it?") { Backup.undoRestore(app) }
    }

    /** Show, hide and rename the fixed entries. One that is on cannot be hidden. */
    private fun topEntries(ui: Ui) = ui.fold(
        "Top of the alarm list", "Top of the alarm list", prefs.tonightName + ", " + prefs.checkName + ", " + prefs.reminderName, app.open, app::render
    ) {
        fun entry(key: String, name: String, shown: Boolean, on: Boolean, why: String, show: (Boolean) -> Unit, rename: (String) -> Unit) =
            subfold("top:$key", name, app.open, app::render) {
                switch("Show in the alarm list", shown) {
                    if (!it && on) confirm("You can't hide \"$name\" while it is on. $why", "OK") {}
                    else {
                        show(it)
                        AlarmEngine.entriesChanged(app)
                    }
                    app.render()
                }
                setting("Name", name) {
                    askText("New name (empty = normal name)", name) { new ->
                        rename(new)
                        app.render()
                    }
                }
            }
        entry(
            "tonight", prefs.tonightName, prefs.showTonight,
            AlarmEngine.all(app).any { it.source == Alarm.SOURCE_PLAN && it.enabled },
            "Turn off the switch on its wake-up group on the Alarms tab first.", { prefs.showTonight = it }
        ) { prefs.tonightName = it }
        entry(
            "checks", prefs.checkName, prefs.showChecks, com.fatherman.lucidalarms.DayCue.days(app).any { !it.over(System.currentTimeMillis()) },
            "Delete its folder on the Alarms tab first.", { prefs.showChecks = it }
        ) {
            prefs.checkName = it
            app.checkRenamed()
        }
        entry(
            // Hiding this one switches it off.
            "reminder", prefs.reminderName, prefs.showReminder, false, "", { prefs.showReminder = it }
        ) {
            prefs.reminderName = it
            AlarmEngine.ensureTomorrow(app)
        }
    }

    /** The usual length, and five quick buttons: a tap loads one, a double tap changes it. */
    private fun quietTimes(ui: Ui) = with(ui) {
        val times = prefs.quietButtons
        val shown = text("", Theme.text, 16f)
        val r = hrow(6)
        val buttons = times.map { n ->
            val b = plainButton("$n s", false)
            b.setPadding(0, 0, 0, 0)
            b.minWidth = 0
            b.minimumWidth = 0
            r.addView(b, android.widget.LinearLayout.LayoutParams(0, dp(56), 1f).also {
                it.marginStart = dp(3)
                it.marginEnd = dp(3)
            })
            b
        }
        val taps = ArrayList<TwoTaps>()
        fun paint() {
            shown.text = "Keeps quiet for ${prefs.quietSeconds} seconds"
            buttons.forEachIndexed { i, b ->
                val on = times[i] == prefs.quietSeconds
                b.background = outlined(if (on) Theme.accent else Theme.raised, 16, style = Hex.POINTED)
                b.setTextColor(if (on) Theme.onAccent else Theme.ink(Theme.raised))
            }
            for (t in taps) t.show()
        }
        paint()
        buttons.forEachIndexed { i, b ->
            taps.add(TwoTaps(b, {
                prefs.quietSeconds = times[i]
                paint()
            }) {
                askNumber("Quiet for (seconds)", times[i], 5, 120) { n ->
                    prefs.quietButtons = times.mapIndexed { j, x -> if (i == j) n else x }
                    prefs.quietSeconds = n
                    app.render()
                }
            })
        }
    }

    /** By day, and inside a day by the set of alarms. */
    private fun log(ui: Ui) = ui.lowFold(LOG, app.open, app::render, top = 32) {
        val lines = AlarmLog.read(app, 300).map { AlarmLog.parse(it) }
        if (lines.isEmpty()) note("Nothing yet")
        for ((day, ofDay) in lines.groupBy { it.day }) {
            subfold("log:$day", "$day (${ofDay.size})", app.open, app::render) {
                for ((group, list) in ofDay.groupBy { it.group.ifEmpty { "Other" } }) {
                    subfold("log:$day:$group", "$group (${list.size})", app.open, app::render) {
                        for (l in list) line(Hours.shown(l.time).substringBeforeLast(':') + " " + l.time.substringAfter(' ', ""), l.text)
                    }
                }
            }
        }
    }

    private fun icons(ui: Ui) = with(ui) {
        val count = IconList.colors.size
        val picture = IconList.picture(prefs.iconIndex)
        val color = IconList.color(prefs.iconIndex)
        fun choose(p: Int, c: Int) {
            prefs.iconIndex = IconList.number(p, c)
            AppIcon.inRecents(app)
            app.toast("Icon will change after you leave the app.")
            Countdown.update(app)
            app.render()
        }
        iconGrid(listOf(prefs.iconIndex), 1, 96, { IconList.pictures[picture] + ", " + IconList.colors[color] }, { false }) {}
        label("PICTURE")
        iconGrid(IconList.pictures.indices.map { IconList.number(it, color) }, 4, 68,
            { IconList.pictures[IconList.picture(it)] }, { it == prefs.iconIndex }) { choose(IconList.picture(it), color) }
        label("ICON COLORS")
        iconGrid((0 until count).map { IconList.number(picture, it) }, 4, 56,
            { IconList.colors[IconList.color(it)] }, { it == prefs.iconIndex }) { choose(picture, IconList.color(it)) }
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
                image.background = if (chosen(i)) rounded(Theme.raised, 16, Hex.REGULAR).also { it.setStroke(dp(4), Theme.accent) }
                    else frame(16, Hex.REGULAR)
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

    /** The lines he can drop into an alarm's "Reminders" puzzle. */
    private fun reminders(ui: Ui) = ui.subfold("Saved reminders", "Saved reminders", app.open, app::render) {
        savedReminders(app::render) { item ->
            sheet("Reminder") { d, _ ->
                var text = item.text
                field(text).addTextChangedListener(afterText { text = it })
                pictureRow(
                    Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
                    Choice(R.drawable.ic_trash, "", "Delete reminder") {
                        d.dismiss()
                        Reminders.save(app, Reminders.all(app).filter { it.id != item.id })
                        app.render()
                    },
                    Choice(0, "Save", main = true) {
                        d.dismiss()
                        if (text.isNotBlank()) Reminders.save(app, Reminders.all(app).map { if (it.id == item.id) it.copy(text = text.trim()) else it })
                        app.render()
                    }, high = 56
                )
            }
        }
        button("Add a reminder") {
            askText("New reminder", "") { text ->
                if (text.isNotEmpty()) Reminders.save(app, Reminders.all(app) + Reminder(Reminders.newId(), text))
                app.render()
            }
        }
        pasteList("Save for later") { new ->
            val all = Reminders.all(app)
            Reminders.save(app, all + new.filter { l -> all.none { it.text == l } }.map { Reminder(Reminders.newId(), it) })
            app.render()
        }
    }

    /** Every setting an alarm has, as what a new one starts with. */
    private fun defaults(ui: Ui) = ui.subfold(DEFAULTS, ALARM_DEFAULTS_TITLE, app.open, app::render, forNew("alarms")) {
        // What he changes waits here until "Save as default".
        fun now() = app.alarmDraft ?: prefs.alarmDefault
        fun put(new: CalendarExtras.Extra) {
            val same = app.alarmDraft == null
            app.alarmDraft = new.takeIf { it != prefs.alarmDefault }
            if ((app.alarmDraft == null) != same) app.renderSoon()
        }
        val n = now()
        label("HOW NEW CALENDAR ALARMS RING")
        ringRows(n.ring!!, app.alarmRows, app::render, upNow = 0, usual = true, puzzle = {
            puzzleRow(n.puzzle, n.read, app.alarmRows, app::render, n.ring.quiet, { q -> put(now().copy(ring = now().ring!!.copy(quiet = q))) },
                n.ring, { s, l -> put(now().copy(ring = now().ring!!.copy(spare = s, spareRead = l))) }, template = true) { p, r ->
                put(now().copy(puzzle = p, read = r))
            }
        }) { put(now().copy(ring = it)) }
        defaultBar(app.alarmDraft == null, save = {
            val ring = now().ring!!
            // The sound picked here is the usual one, for every alarm set to it.
            if (ring.sound.isNotEmpty()) prefs.soundKey = ring.sound
            prefs.alarmDefault = now().copy(ring = ring.copy(sound = ""))
            app.alarmDraft = null
            app.toast("Saved as default")
            app.render()
        }) {
            app.alarmDraft = null
            app.render()
        }
    }

    /** What a new notification starts with. One tied to an alarm or timer is set under that one's "Notify before". */
    private fun noticeDefaults(ui: Ui) = ui.subfold(NOTICE_DEFAULTS, "Notifications", app.open, app::render, forNew("notifications")) {
        fun now() = app.noticeDraft ?: prefs.noticeDefault
        fun put(new: Ring) {
            val same = app.noticeDraft == null
            app.noticeDraft = new.takeIf { it != prefs.noticeDefault }
            if ((app.noticeDraft == null) != same) app.renderSoon()
        }
        ringRows(now(), app.noticeRows, app::render, chime = true, template = true) { put(it) }
        defaultBar(app.noticeDraft == null, save = {
            prefs.noticeDefault = now()
            app.noticeDraft = null
            app.toast("Saved as default")
            app.render()
        }) {
            app.noticeDraft = null
            app.render()
        }
    }

    /** The same for calendar alarms, which follow it until they get settings of their own. */
    private fun calendarDefaults(ui: Ui) = ui.subfold(
        CALENDAR_DEFAULTS, "Calendar alarms", app.open, app::render, "Which calendars ring, when, and default settings"
    ) {
        calendar(this)
        fun now() = app.calendarDraft ?: prefs.calendarDefault
        fun put(new: CalendarExtras.Extra) {
            val same = app.calendarDraft == null
            app.calendarDraft = new.takeIf { it != prefs.calendarDefault }
            if ((app.calendarDraft == null) != same) app.renderSoon()
        }
        val n = now()
        ringRows(n.ring!!, app.calendarRows, app::render, notes = false, template = true, calendar = true, puzzle = {
            puzzleRow(n.puzzle, n.read, app.calendarRows, app::render, n.ring.quiet, { q -> put(now().copy(ring = now().ring!!.copy(quiet = q))) },
                n.ring, { s, l -> put(now().copy(ring = now().ring!!.copy(spare = s, spareRead = l))) }, template = true) { p, r ->
                put(now().copy(puzzle = p, read = r))
            }
        }) { put(now().copy(ring = it)) }
        defaultBar(app.calendarDraft == null, save = {
            prefs.calendarDefault = now()
            app.calendarDraft = null
            app.toast("Saved as default")
            app.render()
            app.refreshAsync()
        }) {
            app.calendarDraft = null
            app.render()
        }
    }

    private fun calendar(ui: Ui) = with(ui) {
        calendars(this)
        panel("When they ring") {
            switch("Ring when the event starts", prefs.alarmAtStart) {
                prefs.alarmAtStart = it
                app.refreshAsync()
            }
            switch("Also ring at each reminder set on the event", prefs.useReminders) {
                prefs.useReminders = it
                app.refreshAsync()
            }
        }
        panel("All-day events") {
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
        }
    }

    /** Opens the exact phone setting, or permission question, for one problem. */
    /** The clock is his to judge: right, or off to the phone's own screen for it. */
    private fun askZone() {
        val now = java.util.Date()
        val zone = java.util.TimeZone.getDefault()
        Ui(app, android.widget.LinearLayout(app)).sheet("Is it " + ClockFormat("EEEE, h:mm a").format(now) + " where you are?") { d, _ ->
            text(zone.getDisplayName(zone.inDaylightTime(now), java.util.TimeZone.LONG), Theme.text, 16f)
            pictureRow(Choice(0, "No, change it") {
                d.dismiss()
                open(Intent(Settings.ACTION_DATE_SETTINGS))
            }, Choice(0, "Yes", main = true) {
                d.dismiss()
                ZoneCheck.confirm(app)
                app.problems = Health.problems(app)
                app.render()
            }, high = 56)
        }
    }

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
                    app.toast("Tick your calendar again under $ALL_DEFAULTS > Calendar alarms")
                }
            Health.Item.BLUETOOTH ->
                // Android asks once more; an app can't switch it on by itself.
                open(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
            Health.Item.NEARBY ->
                if (Build.VERSION.SDK_INT >= 31) {
                    if (prefs.askedNearby && !app.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
                        open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
                        app.toast("Tap Permissions, then Nearby devices, then Allow")
                    } else {
                        prefs.askedNearby = true
                        app.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN), MainActivity.REQ_NEARBY)
                    }
                }
            Health.Item.CAMERA -> app.withCamera { app.render() }
            Health.Item.ZONE -> askZone()
            Health.Item.MIC ->
                // After two refusals Android ignores the question, so only the settings page helps.
                if (prefs.askedMic && !app.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
                    app.toast("Tap Permissions, then Microphone, then Allow")
                } else {
                    prefs.askedMic = true
                    app.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), MainActivity.REQ_MIC)
                }
            Health.Item.LISTEN ->
                // Greyed out in the same way as for OVERLAY below.
                if (!prefs.askedListen) {
                    prefs.askedListen = true
                    open(if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, com.fatherman.lucidalarms.NotifListener.comp(app).flattenToString())
                    else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    app.toast("Allow Clock. If it is grey, come back and tap Fix again.")
                } else {
                    prefs.askedListen = false
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
                    app.toast("Tap the 3 dots at the top right, then \"Allow restricted settings\". Then come back and tap Fix again.")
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
