package com.fatherman.calendaralarm

import android.app.DatePickerDialog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** His own alarms, the nightly "Set tomorrow's alarms", and the wake-up alarms waiting to ring. */
class AlarmsScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
    private val time = SimpleDateFormat("h:mm a", Locale.getDefault())

    fun render(ui: Ui) {
        ui.button("Add alarm", true) { edit(ui, null) }
        val waiting = AlarmEngine.all(app).filter { !it.ringing }.sortedBy { it.fireAt }
        tomorrow(ui, waiting)

        val mine = waiting.filter { it.source != Alarm.SOURCE_CALENDAR && it.source != Alarm.SOURCE_PLAN && it.role != Planner.TOMORROW }
        ui.card {
            text("My alarms", Theme.accent, 17f, true)
            if (mine.isEmpty()) note("None yet.")
            for (a in mine) {
                val extras = ArrayList<String>()
                extras.add(if (a.repeatDays > 0) a.label else day.format(Date(a.fireAt)))
                if (a.puzzle.isNotEmpty()) extras.add("puzzle")
                if (a.read.isNotEmpty()) extras.add("read first")
                line(time.format(Date(a.fireAt)), a.title, extras.joinToString(" · ")) { edit(ui, a) }
            }
        }

        for ((group, list) in waiting.filter { it.source == Alarm.SOURCE_PLAN }.groupBy { it.group }) {
            val wake = list.firstOrNull { it.role == Planner.WAKE_FINAL }
            val title = "Wake-up " + day.format(Date((wake ?: list.last()).fireAt)) + " (" + list.size + ")"
            ui.fold(group, title, if (wake == null) "" else "Up at " + time.format(Date(wake.fireAt)), app.open, app::render) {
                for (a in list) line(time.format(Date(a.fireAt)), a.title, a.label) { askDelete(this, a) }
                button("Delete all ${list.size}") {
                    confirm("Delete the ${list.size} alarms of this wake-up?", "Delete") {
                        AlarmEngine.remove(app, list.map { it.id }.toSet())
                        app.render()
                    }
                }
            }
        }
    }

    private fun tomorrow(ui: Ui, waiting: List<Alarm>) = ui.card {
        text("Set tomorrow's alarms", Theme.accent, 17f, true)
        val at = prefs.tomorrowAt
        fun changed() {
            AlarmEngine.ensureTomorrow(app)
            app.render()
        }
        switch("Ask me every evening", at >= 0) {
            prefs.tomorrowAt = if (it) 20 * 60 else -1
            changed()
        }
        if (at >= 0) {
            button("Asks at " + clockText(at)) {
                askTime(at, "Ask me at") {
                    prefs.tomorrowAt = it
                    changed()
                }
            }
            label("IF I DON'T ANSWER, ASK AGAIN EVERY")
            val wait = prefs.nagMinutes
            val presets = listOf(10, 15, 30, 60, 0)
            chips(presets.map { it to if (it == 0) "Never" else "$it min" } + (-1 to if (wait in presets) "Other" else "$wait min"),
                if (wait in presets) wait else -1) {
                if (it >= 0) {
                    prefs.nagMinutes = it
                    app.render()
                } else askNumber("Ask again every (minutes)", wait, 1, 600) { n ->
                    prefs.nagMinutes = n
                    app.render()
                }
            }
            puzzleButton("Puzzle", prefs.tomorrowPuzzle) {
                prefs.tomorrowPuzzle = it
                changed()
            }
            readButton(prefs.tomorrowRead) {
                prefs.tomorrowRead = it
                changed()
            }
        }
        for (a in waiting.filter { it.role == Planner.TOMORROW && it.repeatDays == 0 }) {
            text("Asking again at " + time.format(Date(a.fireAt)), Theme.warn)
        }
    }

    private fun askDelete(ui: Ui, a: Alarm) =
        ui.confirm("Delete \"${a.title}\" at ${time.format(Date(a.fireAt))}?", "Delete") {
            AlarmEngine.remove(app, setOf(a.id))
            app.render()
        }

    /** The one pop-up for a new or changed alarm. */
    private fun edit(ui: Ui, old: Alarm?) {
        val c = Calendar.getInstance()
        c.timeInMillis = old?.fireAt ?: (System.currentTimeMillis() + AlarmLogic.HOUR)
        var minutes = if (old != null && old.repeatAt >= 0) old.repeatAt else c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        var date = c.timeInMillis
        var name = old?.title ?: ""
        var repeat = when {
            old == null -> "once"
            old.days != 0 -> "days"
            old.repeatDays == 1 -> "daily"
            old.repeatDays == 7 -> "weekly"
            else -> "once"
        }
        var days = old?.days?.takeIf { it != 0 } ?: 0b0111110
        var puzzle = old?.puzzle ?: ""
        var read = old?.read ?: emptyList()

        ui.sheet(if (old == null) "New alarm" else "Change alarm") { d, redraw ->
            button(clockText(minutes), true) {
                askTime(minutes) {
                    minutes = it
                    redraw()
                }
            }.textSize = 30f
            field(name, "What is it for?").addTextChangedListener(afterText { name = it })
            label("REPEAT")
            chips(listOf("once" to "Once", "daily" to "Every day", "days" to "Chosen days", "weekly" to "Weekly"), repeat) {
                repeat = it
                redraw()
            }
            if (repeat == "days") {
                AlarmLogic.dayNames.chunked(4).forEachIndexed { row, names ->
                    row(*names.mapIndexed { i, n ->
                        val bit = 1 shl (row * 4 + i)
                        ((if (days and bit != 0) "✓ " else "") + n) to {
                            days = days xor bit
                            redraw()
                        }
                    }.toTypedArray())
                }
            }
            if (repeat == "once" || repeat == "weekly") {
                button("Date: " + day.format(Date(date))) {
                    val pick = Calendar.getInstance()
                    pick.timeInMillis = date
                    DatePickerDialog(app, { _, y, m, dayOfMonth ->
                        pick.set(y, m, dayOfMonth)
                        date = pick.timeInMillis
                        redraw()
                    }, pick.get(Calendar.YEAR), pick.get(Calendar.MONTH), pick.get(Calendar.DAY_OF_MONTH)).show()
                }
            }
            puzzleButton("Puzzle to turn it off", puzzle) {
                puzzle = it
                redraw()
            }
            readButton(read) {
                read = it
                redraw()
            }
            button("Save", true) {
                val alarm = make(name.ifBlank { "Alarm" }, minutes, date, repeat, days and 127, puzzle, read)
                if (alarm == null) app.toast(if (repeat == "days") "Pick at least one day" else "That time is already past")
                else {
                    d.dismiss()
                    if (old != null) AlarmEngine.remove(app, setOf(old.id))
                    AlarmEngine.put(app, alarm)
                    app.toast("Alarm set for " + day.format(Date(alarm.fireAt)) + " " + time.format(Date(alarm.fireAt)))
                    app.render()
                }
            }
            if (old != null) button("Delete alarm") {
                confirm("Delete \"${old.title}\"?" + if (old.repeatDays > 0) " This also stops the repeats." else "", "Delete") {
                    d.dismiss()
                    AlarmEngine.remove(app, setOf(old.id))
                    app.render()
                }
            }
            button("Cancel") { d.dismiss() }
        }
    }

    private fun make(
        name: String, minutes: Int, date: Long, repeat: String, days: Int, puzzle: String, read: List<String>
    ): Alarm? {
        val now = System.currentTimeMillis()
        if (repeat == "days" && days == 0) return null
        val c = Calendar.getInstance()
        c.timeInMillis = date
        c.set(Calendar.HOUR_OF_DAY, minutes / 60)
        c.set(Calendar.MINUTE, minutes % 60)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        val every = when (repeat) { "daily", "days" -> 1; "weekly" -> 7; else -> 0 }
        val mask = if (repeat == "days") days else 0
        val at = when (repeat) {
            "daily" -> Planner.nextClock(now, minutes)
            "days" -> AlarmLogic.firstOnDay(now, minutes, days)
            "weekly" -> {
                while (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 7)
                c.timeInMillis
            }
            else -> c.timeInMillis
        }
        if (at <= now) return null
        return Alarm(
            "rem:" + UUID.randomUUID() + "@" + at, Alarm.SOURCE_REMINDER, name,
            if (mask != 0) AlarmLogic.daysLabel(mask) else AlarmLogic.repeatLabel(every),
            at, at, puzzle = puzzle, repeatDays = every, repeatAt = if (every > 0) minutes else -1,
            read = read, days = mask
        )
    }
}
