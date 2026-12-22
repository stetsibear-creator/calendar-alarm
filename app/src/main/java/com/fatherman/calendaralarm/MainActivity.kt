package com.fatherman.calendaralarm

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.CalendarContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : Activity() {

    companion object {
        private const val REQ_CAL = 1
        private const val REQ_NOTIF = 2
        private const val REQ_PICK = 3
    }

    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var prefs: Prefs
    private var previewPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#101727"))
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(18), dp(40), dp(18), dp(40))
        scroll.addView(
            content,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(scroll)
        CalendarJobService.arm(this)
    }

    override fun onResume() {
        super.onResume()
        render()
        refreshAsync()
    }

    override fun onPause() {
        stopPreview()
        super.onPause()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---------- small UI helpers ----------

    private fun title(text: String) {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.WHITE)
        t.textSize = 28f
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        content.addView(t)
    }

    private fun section(text: String) {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.parseColor("#9FB3E6"))
        t.textSize = 18f
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        t.setPadding(0, dp(28), 0, dp(6))
        content.addView(t)
    }

    private fun body(text: String, color: String = "#D7E0F7"): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.parseColor(color))
        t.textSize = 15f
        t.setPadding(0, dp(3), 0, dp(3))
        content.addView(t)
        return t
    }

    private fun button(text: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        content.addView(b)
        return b
    }

    private fun switchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        val s = Switch(this)
        s.text = text
        s.setTextColor(Color.WHITE)
        s.textSize = 16f
        s.isChecked = checked
        s.setPadding(0, dp(8), 0, dp(8))
        s.setOnCheckedChangeListener { _, isChecked -> onChange(isChecked) }
        content.addView(s)
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    private fun statusRow(label: String, ok: Boolean, fixText: String, fix: () -> Unit) {
        if (ok) {
            body("[OK]  $label", "#9FE6B0")
        } else {
            body("[Needed]  $label", "#FFB4A8")
            button(fixText, fix)
        }
    }

    // ---------- screen ----------

    private fun render() {
        val y = scroll.scrollY
        content.removeAllViews()

        title("Calendar Alarm")
        val tz = TimeZone.getDefault()
        body("Time zone in use: " + tz.id + " (follows your phone)")

        renderSetup()
        renderStatus()
        renderCalendars()
        renderRules()
        renderSnooze()
        renderSound()
        renderUpcoming()
        renderLog()

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun renderSetup() {
        section("1. Setup (all must say OK)")
        for (item in Health.Item.entries) {
            statusRow(item.label, Health.isOk(this, item), "Fix: " + item.label) { fix(item) }
        }
        body(
            "Samsung tip: also add this app to Never sleeping apps in Settings > Battery.",
            "#8FA0C8"
        )
    }

    private fun fix(item: Health.Item) {
        val pkg = Uri.parse("package:$packageName")
        val appNotifications = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        when (item) {
            Health.Item.CALENDAR -> requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), REQ_CAL)
            Health.Item.NOTIFICATIONS ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
                    !prefs.askedNotifications
                ) {
                    prefs.askedNotifications = true
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
                } else {
                    open(appNotifications)
                }
            Health.Item.ALARM_CHANNEL -> open(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, Notices.CHANNEL_ALARM)
            )
            Health.Item.FULL_SCREEN -> open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            Health.Item.EXACT -> open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg))
            Health.Item.BATTERY -> {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (pm.isIgnoringBatteryOptimizations(packageName)) {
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
            startActivity(intent)
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            } catch (_: Throwable) {
                toast("Open this app's page in your phone's Settings")
            }
        }
    }

    private fun renderStatus() {
        section("2. Status")
        val last = prefs.lastRefresh
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        val waiting = AlarmEngine.all(this).count { !it.ringing }
        body(
            "Last checked: " + (if (last == 0L) "never" else fmt.format(Date(last))) +
                "\nAlarms set: " + waiting
        )
        if (prefs.lastError.isNotEmpty()) body("Problem: " + prefs.lastError, "#FFB4A8")
        if (waiting == 0 && prefs.lastError.isEmpty()) {
            body("No upcoming alarms. Check that your Google calendar is selected below.", "#FFD9A0")
        }
        button("Check calendar now") {
            refreshAsync()
            toast("Checking...")
        }
        button("Ring a test alarm in 10 seconds") {
            AlarmEngine.scheduleTest(this, 10)
            toast("Test alarm in 10 seconds. You can lock the phone.")
        }
    }

    private fun renderCalendars() {
        section("3. Which calendars ring")
        val cals = CalendarList.load(this)
        if (cals.isEmpty()) {
            body("No calendars found yet. Allow calendar access above, then add your Google account to the phone.", "#FFD9A0")
            button("Add a Google account") { addGoogleAccount() }
            return
        }
        val selected = CalendarList.selectedIds(this, prefs)
        val boxes = ArrayList<Pair<CalInfo, CheckBox>>()

        fun addBox(cal: CalInfo, label: String) {
            val cb = CheckBox(this)
            cb.text = label
            cb.setTextColor(Color.WHITE)
            cb.isChecked = selected.contains(cal.id)
            boxes.add(Pair(cal, cb))
            content.addView(cb)
        }

        val main = cals.filter { it.defaultOn }
        val other = cals.filter { !it.defaultOn }

        body("Google accounts on this phone:", "#8FA0C8")
        if (main.isEmpty()) {
            body("No Google calendar found. Tap the button below to add your Google account.", "#FFD9A0")
        }
        var lastAccount = ""
        for (cal in main) {
            if (cal.account != lastAccount) {
                body(cal.account, "#9FB3E6")
                lastAccount = cal.account
            }
            addBox(cal, cal.displayName)
        }
        button("Add a Google account") { addGoogleAccount() }

        if (other.isNotEmpty()) {
            body("Other calendars (off by default: holidays, birthdays, Samsung, phone-only):", "#8FA0C8")
            for (cal in other) {
                addBox(cal, cal.rawName + "  (" + cal.account + ")")
            }
        }

        for (pair in boxes) {
            pair.second.setOnCheckedChangeListener { _, _ ->
                val chosen = HashSet<String>()
                for (p in boxes) if (p.second.isChecked) chosen.add(p.first.id)
                prefs.calendarIds = chosen
                refreshAsync()
            }
        }
    }

    private fun addGoogleAccount() {
        try {
            val i = Intent(Settings.ACTION_ADD_ACCOUNT)
            i.putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf("com.google"))
            startActivity(i)
        } catch (_: Throwable) {
            toast("Open Settings > Accounts and backup > Manage accounts > Add account > Google")
        }
    }

    private fun clockText(minutes: Int): String {
        val h24 = minutes / 60
        val m = minutes % 60
        val ampm = if (h24 >= 12) "PM" else "AM"
        val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        return h12.toString() + ":" + (if (m < 10) "0" else "") + m + " " + ampm
    }

    private fun renderRules() {
        section("4. When alarms ring")
        switchRow("Ring when the event starts", prefs.alarmAtStart) {
            prefs.alarmAtStart = it
            refreshAsync()
        }
        switchRow("Also ring at each reminder set on the event (10 min, 1 hour, 72 hours, ...)", prefs.useReminders) {
            prefs.useReminders = it
            refreshAsync()
        }
        switchRow("Alarm for all-day events", prefs.allDayEnabled) {
            prefs.allDayEnabled = it
            refreshAsync()
        }
        button("All-day alarm time: " + clockText(prefs.allDayMinutes)) {
            val cur = prefs.allDayMinutes
            TimePickerDialog(this, { _, h, m ->
                prefs.allDayMinutes = h * 60 + m
                refreshAsync()
            }, cur / 60, cur % 60, false).show()
        }
        switchRow("Also use the reminders on all-day events", prefs.allDayUseReminders) {
            prefs.allDayUseReminders = it
            refreshAsync()
        }
    }

    private fun askNumber(title: String, current: Int, min: Int, max: Int, onOk: (Int) -> Unit) {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_NUMBER
        input.setText(current.toString())
        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v != null) onOk(v.coerceIn(min, max))
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun renderSnooze() {
        section("5. Snooze")
        button("Snooze length: " + prefs.snoozeMinutes + " min") {
            askNumber("Snooze length (minutes, 1 to 120)", prefs.snoozeMinutes, 1, 120) { prefs.snoozeMinutes = it }
        }
        val max = prefs.maxSnoozes
        button("Snoozes allowed per alarm: " + (if (max == 0) "0 (snooze off)" else max.toString())) {
            askNumber("Snoozes allowed (0 turns snooze off, up to 20)", prefs.maxSnoozes, 0, 20) { prefs.maxSnoozes = it }
        }
    }

    private fun renderSound() {
        section("6. Sound")
        body("Current: " + Sounds.labelFor(this, prefs))
        button("Choose a sound") { chooseSound() }
        button(if (previewPlayer != null) "Stop preview" else "Preview this sound") { togglePreview() }
        button("Import my own sound (mp4 or audio file)") { pickSound() }
        switchRow("Start quiet and get gradually louder", prefs.rampUp) { prefs.rampUp = it }
        button("Alarm loudness: " + prefs.loudness + "%") {
            askNumber("Alarm loudness (percent, 10 to 100)", prefs.loudness, 10, 100) { prefs.loudness = it }
        }
        switchRow("Extra loud boost", prefs.extraLoud) { prefs.extraLoud = it }
        switchRow("Vibrate", prefs.vibrate) { prefs.vibrate = it }
        body(
            "While an alarm rings, the phone's alarm volume is held at this loudness, then put back. " +
                "It plays from the phone's own speaker, even with earbuds connected.",
            "#8FA0C8"
        )
    }

    private fun renderUpcoming() {
        section("7. Next alarms")
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        val waiting = AlarmEngine.all(this).filter { !it.ringing }.sortedBy { it.fireAt }
        if (waiting.isEmpty()) {
            body("None yet.")
            return
        }
        val shown = waiting.take(25)
        for (a in shown) body(fmt.format(Date(a.fireAt)) + "\n" + a.title + "  (" + a.label + ")")
        body("Showing the next ${shown.size} of ${waiting.size}.", "#8FA0C8")
    }

    private fun renderLog() {
        section("8. Alarm log (newest first)")
        val lines = AlarmLog.read(this, 40)
        if (lines.isEmpty()) body("Nothing yet.")
        for (line in lines) body(line, "#8FA0C8")
    }

    // ---------- actions ----------

    private fun refreshAsync() {
        Thread {
            if (Scheduler.hasCalendarPermission(this)) {
                Scheduler.refresh(this)
                CalendarJobService.arm(this)
            } else {
                AlarmEngine.sync(this)
            }
            Notices.health(this)
            runOnUiThread { if (!isDestroyed) render() }
        }.start()
    }

    private fun chooseSound() {
        val labels = ArrayList<String>()
        for (b in Sounds.builtins) labels.add(b.label)
        val hasCustom = Sounds.hasCustom(this)
        if (hasCustom) labels.add("Imported: " + (prefs.customSoundName ?: "my sound"))
        var checked = Sounds.builtins.indexOfFirst { it.key == prefs.soundKey }
        if (prefs.soundKey == "custom" && hasCustom) checked = labels.size - 1
        if (checked < 0) checked = 0
        AlertDialog.Builder(this)
            .setTitle("Choose a sound")
            .setSingleChoiceItems(labels.toTypedArray(), checked) { dialog, which ->
                prefs.soundKey = if (which < Sounds.builtins.size) Sounds.builtins[which].key else "custom"
                stopPreview()
                dialog.dismiss()
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun stopPreview() {
        val p = previewPlayer
        previewPlayer = null
        if (p != null) {
            try {
                p.stop()
            } catch (_: Throwable) {
            }
            p.release()
        }
    }

    private fun togglePreview() {
        if (previewPlayer != null) {
            stopPreview()
            render()
            return
        }
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            if (prefs.soundKey == "custom" && Sounds.hasCustom(this)) {
                mp.setDataSource(Sounds.customFile(this).absolutePath)
            } else {
                val afd = resources.openRawResourceFd(Sounds.builtinFor(prefs.soundKey).resId)
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
            }
            mp.setOnCompletionListener {
                stopPreview()
                render()
            }
            mp.prepare()
            mp.start()
            previewPlayer = mp
        } catch (t: Throwable) {
            mp.release()
            toast("Could not play that sound")
        }
        render()
    }

    private fun pickSound() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/mp4", "video/*"))
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            importSound(uri)
        }
    }

    private fun importSound(uri: Uri) {
        toast("Importing...")
        val appContext = applicationContext
        Thread {
            var ok = false
            var name = "my sound"
            try {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) name = it.getString(0) ?: name
                }
                val tmp = File(Storage.ctx(appContext).filesDir, "custom_sound.tmp")
                contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                }
                val info = MediaMetadataRetriever()
                val hasSound = try {
                    info.setDataSource(tmp.absolutePath)
                    info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                } finally {
                    info.release()
                }
                val mp = MediaPlayer()
                try {
                    mp.setDataSource(tmp.absolutePath)
                    mp.prepare()
                    ok = hasSound && mp.duration > 0
                } finally {
                    mp.release()
                }
                if (ok) {
                    val dest = Sounds.customFile(appContext)
                    ok = tmp.renameTo(dest)
                } else {
                    tmp.delete()
                }
            } catch (_: Throwable) {
                ok = false
            }
            runOnUiThread {
                if (ok) {
                    prefs.customSoundName = name
                    prefs.soundKey = "custom"
                    toast("Imported: $name")
                } else {
                    toast("That file has no sound that can be played")
                }
                render()
            }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshAsync()
        render()
    }

    override fun onDestroy() {
        stopPreview()
        super.onDestroy()
    }
}
