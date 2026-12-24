package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The alarms that come from Google Calendar, one folding group per event. */
class CalendarScreen(private val app: MainActivity) {
    fun render(ui: Ui) {
        val prefs = app.prefs
        val fmt = SimpleDateFormat("EEE MMM d, h:mm a", Locale.getDefault())
        val last = prefs.lastRefresh
        ui.row(
            "Check now" to {
                app.refreshAsync()
                app.toast("Checking...")
            },
            "Calendar settings" to { app.settings(SettingsScreen.CALENDAR) }
        )
        ui.note("Last checked: " + if (last == 0L) "never" else fmt.format(Date(last)))
        if (prefs.lastError.isNotEmpty()) ui.text("Problem: " + prefs.lastError, Theme.bad)

        val waiting = AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_CALENDAR && !it.ringing }.sortedBy { it.fireAt }
        if (waiting.isEmpty()) ui.text("No calendar alarms coming up.", Theme.dim)
        // An id is event, start and ring time; the first two name the event.
        val events = waiting.groupBy { it.id.substringBeforeLast('_') }.entries.toList()
        for ((key, list) in events.take(60)) {
            val first = list[0]
            ui.fold("cal:$key", first.title + " (" + list.size + ")", fmt.format(Date(first.eventStart)), app.open, app::render) {
                hoursBadge(first.fireAt)
                for (a in list) line(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(a.fireAt)), a.label,
                    SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(a.fireAt)) +
                        if (a.ring != null || a.puzzle.isNotEmpty() || a.read.isNotEmpty()) " · own settings" else "") {
                    edit(this, "This reminder", CalendarExtras.reminderKey(a), CalendarExtras.eventKey(a))
                }
                button(if (list.size == 1) "Alarm settings for this event" else "Alarm settings for all ${list.size}") {
                    edit(this, "All alarms of this event", CalendarExtras.eventKey(first), "")
                }
                note("Tap one alarm to set only that one. Times are changed in Google Calendar.")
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
            puzzleRow(e.puzzle, e.read, openRows, redraw) { p, r -> save(latest().copy(puzzle = p, read = r)) }
            if (own != null) button("Remove these settings") {
                save(null)
                redraw()
            }
            note("If the event repeats, every repeat uses these.")
            button("Done", true) { d.dismiss() }
        }
    }
}
