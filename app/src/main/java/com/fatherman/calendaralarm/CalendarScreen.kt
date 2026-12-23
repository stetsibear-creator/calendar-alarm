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
                for (a in list) line(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(a.fireAt)), a.label,
                    SimpleDateFormat("EEE MMM d", Locale.getDefault()).format(Date(a.fireAt)))
                note("To change these, change the event in Google Calendar.")
            }
        }
        if (events.size > 60) ui.note("${events.size - 60} more later events not shown.")
    }
}
