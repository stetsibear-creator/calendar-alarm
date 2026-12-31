package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The alarms that come from Google Calendar, one folding group per event. */
class CalendarScreen(private val app: MainActivity) {
    fun render(ui: Ui) {
        val prefs = app.prefs
        val fmt = ClockFormat("EEE MMM d, h:mm a")
        ui.pictureRow(
            Choice(R.drawable.ic_refresh, "Check now") {
                app.refreshAsync()
                app.toast("Checking...")
            },
            Choice(R.drawable.ic_gear, "Settings", "Calendar settings") { app.settings(SettingsScreen.CALENDAR) }
        )
        if (prefs.lastError.isNotEmpty()) ui.text("Problem: " + prefs.lastError, Theme.bad)

        val waiting = AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_CALENDAR && !it.ringing && (it.enabled || it.fireAt > System.currentTimeMillis()) }.sortedBy { it.fireAt }
        if (waiting.isEmpty()) ui.empty(R.drawable.ic_tab_calendar, "No calendar alarms")
        // An id is event, start and ring time; the first two name the event.
        val events = waiting.groupBy { it.id.substringBeforeLast('_') }.entries.toList()
        for ((key, list) in events.take(60)) {
            val first = list[0]
            ui.fold("cal:$key", first.title + " (" + list.size + ")", fmt.format(Date(first.eventStart)), app.open, app::render, tag = list.firstOrNull { it.enabled }?.let { ui.badge(it.fireAt, true) }) {
                for (a in list) line(ClockFormat("h:mm a").format(Date(a.fireAt)), AlarmLogic.whenItRings(a.label),
                    SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(a.fireAt)) +
                        (if (a.quiet) " · Notification" else "") + if (CalendarExtras.has(prefs, a)) " · own settings" else "",
                    end = bareSwitch(a.enabled, a.title + " on or off") { switch(ui, a, it) }, ahead = if (a.quiet) null else a.ring, on = a.enabled) {
                    edit(this, "This reminder", a, true)
                }
                button(if (list.size == 1) "Alarm settings for this event" else "Alarm settings for all ${list.size}") {
                    edit(this, "All alarms of this event", first, false)
                }
            }
        }
        if (events.size > 60) ui.note("${events.size - 60} more later events not shown.")
    }

    /** The switch of one alarm. For an event that repeats it asks which dates are meant. */
    private fun switch(ui: Ui, a: Alarm, on: Boolean) {
        fun save(all: Boolean) {
            CalendarExtras.switch(app.prefs, a, on, all)
            // Put off with "Not yet", it no longer follows the calendar.
            if (!on && a.snoozeCount > 0) AlarmEngine.remove(app, setOf(a.id))
            AlarmLog.add(app, (if (on) "SWITCHED ON: " else "SWITCHED OFF: ") + a.title, AlarmLog.group(a))
            app.refreshAsync()
        }
        if (!CalendarExtras.repeats(app.prefs, a)) save(true) else askWhich(ui, a, app::render, app::render) { save(it) }
    }

    /**
     * Optional alarm settings for the whole event of [a] or only this [reminder]. They are saved when it closes; for an
     * event that repeats it then asks whether they are for this date or for all. [going] is a change to go on with.
     */
    internal fun edit(ui: Ui, title: String, a: Alarm, reminder: Boolean, going: CalendarExtras.Extra? = null) {
        val prefs = app.prefs
        val openRows = HashSet<String>()
        val own = CalendarExtras.own(prefs, a, reminder)
        val parent = CalendarExtras.full(prefs, if (reminder) CalendarExtras.whole(prefs, a) else null)
        val first = if (own == null) parent else CalendarExtras.full(prefs, own)
        var now = going ?: first
        var gone = false
        fun change(new: CalendarExtras.Extra) {
            now = new
            gone = false
        }
        fun ring() = now.ring ?: prefs.calendarDefault.ring!!
        ui.sheet(title) { d, redraw ->
            special {
                chips(listOf("on" to "Alarm", "quiet" to "Notification", "off" to "Off"), if (now.off) "off" else if (now.quiet) "quiet" else "on") {
                    fun set() {
                        change(now.copy(ring = ring(), off = it == "off", quiet = if (it == "off") now.quiet else it == "quiet"))
                        redraw()
                    }
                    if (it == "quiet" && !now.quiet) warnQuiet(a.title) { set() } else set()
                }
            }
            if (now.off) {
                button("Done", true) { d.dismiss() }
                return@sheet
            }
            ringRows(ring(), openRows, redraw, chime = now.quiet, puzzle = {
                if (!now.quiet)
                puzzleRow(now.puzzle, now.read, openRows, redraw, now.ring?.quiet ?: true, { q ->
                    change(now.copy(ring = ring().copy(quiet = q)))
                }, ring(), { s, l -> change(now.copy(ring = ring().copy(spare = s, spareRead = l))) }, prefs.calendarDefault) { p, r -> change(now.copy(puzzle = p, read = r)) }
            }, preview = { AlarmActivity.preview(app, a.copy(id = "preview", puzzle = now.puzzle, read = now.read, ring = it, ringing = false)) }, defaults = prefs.calendarDefault.ring, calendar = true) { change(now.copy(ring = it)) }
            if (!now.quiet) testScreen({ a.copy(puzzle = now.puzzle, read = now.read) }, ::ring, prefs.calendarDefault)
            copyTo(CopyTargets.events(app, a), {
                val c = java.util.Calendar.getInstance().also { it.timeInMillis = a.fireAt }
                Twin(a.title, c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE), date = a.fireAt)
            }, { now.copy(ring = ring()) }, puzzle = !now.quiet, chime = now.quiet) {
                app.refreshAsync()
                ""
            }
            if (own != null && own != CalendarExtras.Extra() && !gone) wideButton(R.drawable.ic_trash, "These settings", "Remove these settings") {
                now = parent
                gone = true
                redraw()
            }
            button("Done", true) { d.dismiss() }
        }.setOnDismissListener {
            if (!gone && now == first) return@setOnDismissListener
            fun save(all: Boolean) {
                CalendarExtras.save(prefs, a, reminder, all, if (gone) null else now)
                app.refreshAsync()
            }
            if (!CalendarExtras.repeats(prefs, a)) save(true)
            else if (!app.isFinishing && !app.isDestroyed) askWhich(ui, a, { edit(ui, title, a, reminder, if (gone) null else now) }) { save(it) }
        }
    }

    /** Tapping beside it goes [back] to the settings. */
    private fun askWhich(ui: Ui, a: Alarm, back: () -> Unit, none: () -> Unit = {}, save: (Boolean) -> Unit) {
        var chosen = false
        ui.sheet("This event repeats. Change:") { d, _ ->
            fun pick(words: String, main: Boolean, act: () -> Unit) = button(words, main) {
                chosen = true
                d.dismiss()
                act()
            }
            pick("Only " + SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(a.eventStart)), false) { save(false) }
            pick("All upcoming ones", true) { save(true) }
            pick("Don't change", false) { none() }
        }.setOnDismissListener { if (!chosen) back() }
    }
}
