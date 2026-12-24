package com.fatherman.calendaralarm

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

        val mine = waiting.filter { it.source != Alarm.SOURCE_CALENDAR && it.source != Alarm.SOURCE_PLAN &&
            it.source != Alarm.SOURCE_TIMER && it.role != Planner.TOMORROW }
        ui.card {
            text("My alarms", Theme.accent, 17f, true)
            if (mine.isEmpty()) note("None yet.")
            for (a in mine) {
                val extras = ArrayList<String>()
                extras.add(if (a.repeatDays > 0) a.label else day.format(Date(a.fireAt)))
                if (a.puzzle.isNotEmpty()) extras.add("puzzle")
                if (a.read.isNotEmpty()) extras.add("read first")
                if ((a.ring?.again ?: 0) > 0) extras.add("until done")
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

    /** One line when closed; opened, the same settings as any other alarm. */
    private fun tomorrow(ui: Ui, waiting: List<Alarm>) {
        val at = prefs.tomorrowAt
        val days = prefs.tomorrowDays
        val again = waiting.firstOrNull { it.role == Planner.TOMORROW && it.repeatDays == 0 }
        val under = when {
            again != null -> "Asking again at " + time.format(Date(again.fireAt))
            at < 0 -> "Off"
            else -> clockText(at) + " · " + if (days == 0) "Every day" else AlarmLogic.daysLabel(days)
        }
        ui.fold("tomorrow", "Set tomorrow's alarms", under, app.open, app::render) {
            fun changed() {
                AlarmEngine.ensureTomorrow(app)
                app.render()
            }
            switch("On", at >= 0) {
                prefs.tomorrowAt = if (it) 20 * 60 else -1
                changed()
            }
            if (at < 0) return@fold
            button(clockText(at), true) {
                askTime(at, "Ask me at") {
                    prefs.tomorrowAt = it
                    changed()
                }
            }
            AlarmLogic.dayNames.chunked(4).forEachIndexed { r, names ->
                row(*names.mapIndexed { i, n ->
                    val bit = 1 shl (r * 4 + i)
                    val all = if (days == 0) 127 else days
                    ((if (all and bit != 0) "✓ " else "") + n) to {
                        val new = all xor bit
                        if (new == 0) app.toast("Pick at least one day") else {
                            prefs.tomorrowDays = if (new == 127) 0 else new
                            changed()
                        }
                    }
                }.toTypedArray())
            }
            val wait = prefs.nagMinutes
            switch("Keep asking until tomorrow is set", wait > 0) {
                prefs.nagMinutes = if (it) 30 else 0
                app.render()
            }
            if (wait > 0) button("Asks again every " + hoursText(wait)) {
                askNumber("Ask again every (minutes)", wait, 1, 600, listOf(5, 10, 15, 30, 60)) { n ->
                    prefs.nagMinutes = n
                    app.render()
                }
            }
            ringButton("Sound, vibration, light, snooze", prefs.tomorrowRing ?: prefs.usualRing().copy(snoozes = 0)) {
                prefs.tomorrowRing = it
                changed()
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
        var ring = old?.ring ?: prefs.usualRing()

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
                    askDate(date) {
                        date = it
                        redraw()
                    }
                }
            }
            ringButton("Sound, vibration, light, snooze", ring, canAgain = true) {
                ring = it
                redraw()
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
                val alarm = make(name.ifBlank { "Alarm" }, minutes, date, repeat, days and 127, puzzle, read)?.copy(ring = ring)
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
