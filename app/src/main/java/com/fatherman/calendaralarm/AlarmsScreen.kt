package com.fatherman.calendaralarm

import android.app.DatePickerDialog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Everything waiting to ring, and one-off or repeating reminders. */
class AlarmsScreen(private val app: MainActivity) {

    fun render(ui: Ui) {
        ui.button("Add a reminder", true) { askName(ui) }

        val waiting = AlarmEngine.all(app).filter { !it.ringing }.sortedBy { it.fireAt }
        val day = SimpleDateFormat("EEEE MMM d", Locale.getDefault())
        val time = SimpleDateFormat("h:mm a", Locale.getDefault())
        if (waiting.isEmpty()) ui.text("No alarms set.", Theme.dim)
        else ui.note("Tap an alarm to delete it.")

        val shown = waiting.take(60)
        for ((date, list) in shown.groupBy { day.format(Date(it.fireAt)) }) {
            ui.card {
                text(date, Theme.accent, 16f, true)
                for (a in list) {
                    val line = text(time.format(Date(a.fireAt)) + "   " + a.title, Theme.text, 17f)
                    val detail = note(
                        a.label + (if (a.puzzle.isNotEmpty()) "  -  puzzle: " + Puzzles.name(a.puzzle) else "") +
                            (if (a.source == Alarm.SOURCE_CALENDAR) "  -  calendar" else "")
                    )
                    val delete = android.view.View.OnClickListener { askDelete(this, a, time.format(Date(a.fireAt))) }
                    line.setOnClickListener(delete)
                    detail.setOnClickListener(delete)
                }
            }
        }
        if (waiting.size > shown.size) ui.note("${waiting.size - shown.size} more later ones not shown.")

        ui.section("Alarm log (newest first)", app.open, app::render) {
            val lines = AlarmLog.read(app, 60)
            if (lines.isEmpty()) note("Nothing yet.")
            for (line in lines) note(line)
        }
    }

    private fun askDelete(ui: Ui, a: Alarm, at: String) {
        if (a.source == Alarm.SOURCE_CALENDAR) {
            app.toast("This one comes from your calendar. Change the event to change it.")
            return
        }
        val series = if (a.repeatDays > 0) " This also stops the repeats." else ""
        ui.confirm("Delete \"${a.title}\" at $at?$series", "Delete") {
            AlarmEngine.remove(app, setOf(a.id))
            app.render()
        }
    }

    private fun askName(ui: Ui) = ui.askText("What is it for?", "") { name ->
        if (name.isNotEmpty()) askDate(ui, name)
    }

    private fun askDate(ui: Ui, name: String) {
        val c = Calendar.getInstance()
        val d = DatePickerDialog(app, { _, y, m, dayOfMonth ->
            ui.askTime(c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)) { minutes ->
                val at = Calendar.getInstance().apply {
                    clear()
                    set(y, m, dayOfMonth, minutes / 60, minutes % 60, 0)
                }.timeInMillis
                askRepeat(ui, name, at)
            }
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
        d.show()
    }

    private fun askRepeat(ui: Ui, name: String, at: Long) {
        val repeats = listOf(0 to "Just once", 1 to "Every day", 7 to "Every week")
        ui.pick("Repeat?", repeats.map { it.second }, -1) { r ->
            ui.pick("Puzzle to turn it off?", Puzzles.names.map { it.second }, -1) { p ->
                add(name, at, repeats[r].first, Puzzles.names[p].first)
            }
        }
    }

    private fun add(name: String, at: Long, repeatDays: Int, puzzle: String) {
        val now = System.currentTimeMillis()
        var alarm = Alarm(
            "rem:" + UUID.randomUUID() + "@" + at, Alarm.SOURCE_REMINDER, name,
            AlarmLogic.repeatLabel(repeatDays), at, at, puzzle = puzzle, repeatDays = repeatDays
        )
        if (at <= now) {
            val next = AlarmLogic.nextRepeat(alarm, now)
            if (next == null) {
                app.toast("That time is already past")
                return
            }
            alarm = next
        }
        AlarmEngine.put(app, alarm)
        app.toast("Reminder set")
        app.render()
    }
}
