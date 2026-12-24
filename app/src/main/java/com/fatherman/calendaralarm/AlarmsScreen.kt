package com.fatherman.calendaralarm

import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The start screen: Tonight pinned on top, "Set alarm reminder", his own alarms and the wake-ups waiting to ring. */
class AlarmsScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
    private val time = SimpleDateFormat("h:mm a", Locale.getDefault())

    fun render(ui: Ui) {
        val saved = AlarmEngine.all(app)
        val waiting = saved.filter { !it.ringing }.sortedBy { it.fireAt }
        tonight(ui, saved)
        tomorrow(ui, waiting)

        val mine = Picking.mine(waiting)
            .sortedWith(compareBy({ !it.pinned }, { AlarmLogic.clockMinutes(it) }, { it.fireAt }))
        app.picked.retainAll(mine.map { it.id }.toSet())
        if (mine.isEmpty()) ui.note("No alarms yet").setPadding(ui.dp(4), ui.dp(16), 0, 0)
        for (a in mine) row(ui, a)

        for ((group, list) in waiting.filter { it.source == Alarm.SOURCE_PLAN }.groupBy { it.group }) {
            val wake = list.firstOrNull { it.role == Planner.WAKE_FINAL }
            val title = "Wake-up " + day.format(Date((wake ?: list.last()).fireAt)) + " (" + list.size + ")"
            ui.fold(group, title, if (wake == null) "" else "Up at " + time.format(Date(wake.fireAt)), app.open, app::render, tag = ui.badge((wake ?: list.last()).fireAt)) {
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

    private fun tonight(ui: Ui, saved: List<Alarm>) {
        val next = saved.filter { it.role == Planner.WAKE_FINAL }.minOfOrNull { it.fireAt }
        ui.heroCard({ app.show(MainActivity.TONIGHT) }) {
            val r = hrow()
            val moon = ImageView(act)
            moon.setImageResource(R.drawable.ic_moon)
            moon.setColorFilter(Theme.ink(back))
            r.addView(moon, LinearLayout.LayoutParams(dp(30), dp(30)).also { it.marginEnd = dp(14) })
            val col = vcolumn(r)
            val name = LinearLayout(act)
            name.gravity = android.view.Gravity.CENTER_VERTICAL
            name.addView(label2("Tonight", 24f, light = true))
            if (next != null) name.addView(badge(next), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(12) })
            col.addView(name)
            val status = when {
                next != null -> "Next wake-up " + SimpleDateFormat("EEE h:mm a", Locale.getDefault()).format(Date(next))
                AlarmEngine.covered(app, saved, System.currentTimeMillis()) -> ""
                else -> "No wake-up alarm is set"
            }
            if (status.isNotEmpty()) col.addView(label2(status, 14f, if (next == null) Theme.warn else Theme.dim))
            r.addView(label2("\u203A", 30f, Theme.dim))
            r.contentDescription = "Tonight"
        }
    }

    /** One alarm: a big time, its switch and its pin. */
    private fun row(ui: Ui, a: Alarm) = ui.card {
        val r = hrow()
        val col = vcolumn(r)
        val fade = if (a.enabled) Theme.text else Theme.dim
        val clock = LinearLayout(act)
        clock.gravity = android.view.Gravity.BOTTOM
        val minutes = AlarmLogic.clockMinutes(a)
        val text = clockText(minutes)
        clock.addView(label2(text.substringBefore(' '), 40f, fade, light = true))
        clock.addView(label2(" " + text.substringAfter(' '), 16f, fade).also { it.setPadding(0, 0, 0, dp(7)) })
        if (a.enabled) clock.addView(badge(a.fireAt), LinearLayout.LayoutParams(-2, -2).also {
            it.marginStart = ui.dp(12)
            it.bottomMargin = ui.dp(9)
        })
        col.addView(clock)
        val extras = ArrayList<String>()
        extras.add(a.title)
        extras.add(if (a.repeatDays > 0 || !a.enabled) AlarmLogic.shortRepeat(a) else dayText(a.fireAt))
        if (a.snoozeCount > 0) extras.add(a.label)
        if (a.puzzle.isNotEmpty() || a.read.isNotEmpty()) extras.add("puzzle")
        if ((a.ring?.again ?: 0) > 0) extras.add("\"Not done yet\"")
        col.addView(label2(extras.joinToString(" · "), 13f, Theme.dim).also {
            it.maxLines = 1
            it.ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val picking = app.picked.isNotEmpty()
        fun toggle() {
            if (!app.picked.remove(a.id)) app.picked.add(a.id)
            app.render()
        }
        if (picking) {
            val on = a.id in app.picked
            r.addView(label2(if (on) "\u2713" else "\u25CB", 30f, if (on) Theme.accent else Theme.dim))
            if (on) box.background = rounded(Theme.surface, 24).apply { setStroke(dp(3), Theme.accent) }
            r.contentDescription = a.title + if (on) ", selected" else ", not selected"
        } else {
            r.addView(iconButton(
                if (a.pinned) R.drawable.ic_pin_on else R.drawable.ic_pin,
                (if (a.pinned) "Unpin " else "Pin ") + a.title, if (a.pinned) Theme.accent else Theme.dim
            ) {
                AlarmEngine.setPinned(app, a.id, !a.pinned)
                app.render()
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            r.addView(bareSwitch(a.enabled, a.title + " on or off") {
                AlarmEngine.setEnabled(app, a.id, it)
                app.render()
            })
        }
        box.setOnClickListener { if (picking) toggle() else edit(this, a) }
        box.setOnLongClickListener {
            toggle()
            true
        }
    }

    private fun dayText(at: Long): String {
        val name = day.format(Date(at))
        val now = System.currentTimeMillis()
        return when (name) {
            day.format(Date(now)) -> "Today"
            day.format(Date(Planner.nextClock(now, 0))) -> "Tomorrow"
            else -> name
        }
    }

    /** Closed it is one line with a switch; opened, the same settings as any other alarm. */
    private fun tomorrow(ui: Ui, waiting: List<Alarm>) = ui.card {
        val at = prefs.tomorrowAt
        val days = prefs.tomorrowDays
        val again = waiting.firstOrNull { it.role == Planner.TOMORROW && it.repeatDays == 0 }
        val under = when {
            again != null -> "Asking again at " + time.format(Date(again.fireAt))
            at < 0 -> "Off"
            else -> clockText(at) + " · " + if (days == 0) "Every day" else AlarmLogic.daysLabel(days)
        }
        fun changed() {
            AlarmEngine.ensureTomorrow(app)
            app.render()
        }
        val isOpen = "tomorrow" in app.open
        val next = waiting.filter { it.role == Planner.TOMORROW }.minOfOrNull { it.fireAt }
        val r = hrow()
        val col = vcolumn(r)
        val name = LinearLayout(ui.act)
        name.gravity = android.view.Gravity.CENTER_VERTICAL
        name.addView(label2((if (isOpen) "▾  " else "▸  ") + "Set alarm reminder", 17f))
        if (next != null && at >= 0) name.addView(badge(next), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = ui.dp(10) })
        col.addView(name)
        col.addView(label2(under, 13f, Theme.dim))
        col.background = pressable(frame(), Theme.ink(back))
        col.setPadding(dp(12), dp(8), dp(10), dp(8))
        col.setOnClickListener {
            if (!app.open.remove("tomorrow")) app.open.add("tomorrow")
            app.render()
        }
        r.addView(bareSwitch(at >= 0, "Set alarm reminder on or off") {
            prefs.tomorrowAt = if (it) 20 * 60 else -1
            AlarmEngine.ensureTomorrow(app)
            AlarmEngine.ringNextReminder(app)
            app.render()
        })
        if (!isOpen || at < 0) return@card
        setting("Asks at", clockText(at)) {
            askTime(at, "Ask me at") {
                prefs.tomorrowAt = it
                AlarmEngine.ensureTomorrow(app)
                AlarmEngine.ringNextReminder(app)
                app.render()
            }
        }
        val all = if (days == 0) 127 else days
        weekdays(all) { bit ->
            val new = all xor bit
            if (new == 0) app.toast("Pick at least one day") else {
                prefs.tomorrowDays = if (new == 127) 0 else new
                changed()
            }
        }
        val wait = prefs.nagMinutes
        switch("Keep asking until tomorrow is set", wait > 0) {
            prefs.nagMinutes = if (it) 30 else 0
            app.render()
        }
        if (wait > 0) setting("Asks again every", hoursText(wait)) {
            askNumber("Ask again every (minutes)", wait, 1, 600, listOf(5, 10, 15, 30, 60)) { n ->
                prefs.nagMinutes = n
                app.render()
            }
        }
        ringRows(prefs.tomorrowRing ?: prefs.usualRing().copy(snoozes = 0), app.open, app::render) {
            prefs.tomorrowRing = it
            AlarmEngine.ensureTomorrow(app)
        }
    }

    private fun askDelete(ui: Ui, a: Alarm) =
        ui.confirm("Delete \"${a.title}\" at ${time.format(Date(a.fireAt))}?", "Delete") {
            AlarmEngine.remove(app, setOf(a.id))
            app.render()
        }

    /** The one pop-up for a new or changed alarm. */
    fun edit(ui: Ui, old: Alarm?) {
        val c = Calendar.getInstance()
        c.timeInMillis = old?.fireAt ?: (System.currentTimeMillis() + AlarmLogic.HOUR)
        var minutes = if (old != null) AlarmLogic.clockMinutes(old) else c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        // Null means "the next time the clock shows this". Only a day he picks himself is kept.
        var date: Long? = old?.eventStart?.takeIf {
            old.enabled && (old.repeatDays == 0 || old.repeatDays == 7) && it > Planner.nextClock(System.currentTimeMillis(), minutes)
        }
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
        val openRows = HashSet<String>()

        ui.sheet(if (old == null) "New alarm" else "Change alarm") { d, redraw ->
            val warning = text("", Theme.bad, 16f, true)
            warning.gravity = android.view.Gravity.CENTER
            var dateShown: android.widget.TextView? = null
            // Follows the wheels without redrawing them under his thumb.
            fun told() {
                val now = System.currentTimeMillis()
                val dated = repeat == "once" || repeat == "weekly"
                val at = AlarmLogic.ringsAt(now, minutes, if (dated) date else null)
                val far = at > Planner.nextClock(now, minutes)
                warning.visibility = if (far) android.view.View.VISIBLE else android.view.View.GONE
                warning.text = "This alarm is set for ${AlarmLogic.hoursUntil(now, at)} hours from now"
                dateShown?.text = dayText(at)
            }
            timeWheels(minutes) { minutes = it; told() }
            field(name, "Alarm title...").addTextChangedListener(afterText { name = it })
            label("REPEAT")
            chips(listOf("once" to "Once", "daily" to "Every day", "days" to "Chosen days", "weekly" to "Weekly"), repeat) {
                repeat = it
                redraw()
            }
            if (repeat == "days") weekdays(days) { bit ->
                days = days xor bit
                redraw()
            }
            if (repeat == "once" || repeat == "weekly") {
                dateShown = setting("Date", "Today") {
                    askDate(AlarmLogic.ringsAt(System.currentTimeMillis(), minutes, date)) {
                        date = it
                        redraw()
                    }
                }
            }
            told()
            ringRows(ring, openRows, redraw, canAgain = true) { ring = it }
            puzzleRow(puzzle, read, openRows, redraw, ring.quiet, { ring = ring.copy(quiet = it) }) { p, r ->
                puzzle = p
                read = r
            }
            button("Save", true) {
                val alarm = make(name.ifBlank { "Alarm" }, minutes, date, repeat, days and 127, puzzle, read)
                    ?.copy(ring = ring, pinned = old?.pinned ?: false)
                if (alarm == null) app.toast(if (repeat == "days") "Pick at least one day" else "That time is already past")
                else {
                    d.dismiss()
                    if (old != null) AlarmEngine.remove(app, setOf(old.id))
                    AlarmEngine.put(app, alarm)
                    app.toast("Alarm set for " + dayText(alarm.fireAt) + " " + time.format(Date(alarm.fireAt)))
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
        name: String, minutes: Int, date: Long?, repeat: String, days: Int, puzzle: String, read: List<String>
    ): Alarm? {
        val now = System.currentTimeMillis()
        if (repeat == "days" && days == 0) return null
        val every = when (repeat) { "daily", "days" -> 1; "weekly" -> 7; else -> 0 }
        val mask = if (repeat == "days") days else 0
        val at = when (repeat) {
            "daily" -> Planner.nextClock(now, minutes)
            "days" -> AlarmLogic.firstOnDay(now, minutes, days)
            "weekly" -> {
                val c = Calendar.getInstance()
                c.timeInMillis = AlarmLogic.ringsAt(now, minutes, date)
                while (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 7)
                c.timeInMillis
            }
            else -> AlarmLogic.ringsAt(now, minutes, date)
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
