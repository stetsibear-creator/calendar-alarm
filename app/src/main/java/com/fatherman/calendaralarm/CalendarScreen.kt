package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The alarms that come from Google Calendar, one folding group per event. */
class CalendarScreen(private val app: MainActivity) {
    fun render(ui: Ui) {
        val prefs = app.prefs
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        ui.pictureRow(
            Choice(R.drawable.ic_refresh, "Check now") {
                app.refreshAsync()
                app.toast("Checking...")
            },
            Choice(R.drawable.ic_gear, "Settings", "Calendar settings") { app.settings(SettingsScreen.CALENDAR) }
        )
        if (prefs.lastError.isNotEmpty()) ui.text("Problem: " + prefs.lastError, Theme.bad)

        val waiting = AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_CALENDAR && !it.ringing }.sortedBy { it.fireAt }
        if (waiting.isEmpty()) ui.empty(R.drawable.ic_tab_calendar, "No calendar alarms")
        // An id is event, start and ring time; the first two name the event.
        val events = waiting.groupBy { it.id.substringBeforeLast('_') }.entries.toList()
        for ((key, list) in events.take(60)) {
            val first = list[0]
            ui.fold("cal:$key", first.title + " (" + list.size + ")", fmt.format(Date(first.eventStart)), app.open, app::render, tag = ui.badge(first.fireAt, true)) {
                for (a in list) line(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(a.fireAt)), a.label,
                    SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(a.fireAt)) +
                        if (a.ring != null || a.puzzle.isNotEmpty() || a.read.isNotEmpty()) " · own settings" else "") {
                    edit(this, "This reminder", CalendarExtras.reminderKey(a), CalendarExtras.eventKey(a))
                }
                button(if (list.size == 1) "Alarm settings for this event" else "Alarm settings for all ${list.size}") {
                    edit(this, "All alarms of this event", CalendarExtras.eventKey(first), "")
                }
            }
        }
        if (events.size > 60) ui.note("${events.size - 60} more later events not shown.")
    }

    /** Optional alarm settings for a whole event or one reminder; [parent] is what counts until it has its own. */
    private fun edit(ui: Ui, title: String, key: String, parent: String) {
        val prefs = app.prefs
        val openRows = HashSet<String>()
        ui.sheet(title) { d, redraw ->
            val own = CalendarExtras.get(prefs, key)
            val e = own ?: CalendarExtras.get(prefs, parent) ?: CalendarExtras.Extra()
            fun save(new: CalendarExtras.Extra?) {
                CalendarExtras.put(prefs, key, new)
                app.refreshAsync()
            }
            // Read again each time: a volume change saves without drawing this anew.
            fun latest() = CalendarExtras.get(prefs, key) ?: e
            ringRows(e.ring ?: prefs.usualRing().copy(snoozes = 0), openRows, redraw) { save(latest().copy(ring = it)) }
            puzzleRow(e.puzzle, e.read, openRows, redraw, e.ring?.quiet ?: true, { q ->
                save(latest().copy(ring = (latest().ring ?: prefs.usualRing().copy(snoozes = 0)).copy(quiet = q)))
            }) { p, r -> save(latest().copy(puzzle = p, read = r)) }
            if (own != null) wideButton(R.drawable.ic_trash, "These settings", "Remove these settings") {
                save(null)
                redraw()
            }
            button("Done", true) { d.dismiss() }
        }
    }
}
