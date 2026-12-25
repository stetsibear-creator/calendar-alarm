package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One alarm, or one calendar event, that can be given the settings of another. */
class CopyTarget(val part: String, val name: String, val paste: (Copied) -> Unit)

/** The settings [e] of one alarm on their way to others, and which of them its kind has. */
class Copied(val e: CalendarExtras.Extra, private val puzzle: Boolean, private val again: Boolean, private val up: Boolean, private val chime: Boolean) {
    /** For an alarm that has [old] now. [again] and [up] say whether it can have those settings at all. */
    fun ring(old: Ring, again: Boolean, up: Boolean): Ring = old.given(e.ring ?: old, chime, again && this.again, up && this.up)

    fun puzzle(old: String) = if (puzzle) e.puzzle else old
    fun read(old: List<String>) = if (puzzle) e.read else old
}

/** What a new alarm made from another one takes over besides the settings: its [name], to be counted on, and when it rings. */
class Twin(val name: String, val minutes: Int, val repeat: String = "once", val days: Int = 0, val date: Long? = null) {
    companion object {
        /** "Stonks" becomes "Stonks 2", "Stonks 2" becomes "Stonks 3", and so on past every name in [taken]. */
        fun next(name: String, taken: Collection<String>): String {
            val old = Regex("^(.*\\S)\\s+(\\d{1,4})$").find(name.trim())
            val base = old?.groupValues?.get(1) ?: name.trim().ifEmpty { "Alarm" }
            var n = (old?.groupValues?.get(2)?.toInt() ?: 1) + 1
            while (taken.any { it.trim().equals("$base $n", true) }) n++
            return "$base $n"
        }
    }
}

/** A set of drop-down names whose rows can stand on one page with others of the same name. */
class Rows(val mark: String) : HashSet<String>()

/**
 * "Copy settings to...": a list to tick alarms in, which then get exactly the settings [from] this one. Only names, times
 * and days stay their own. [puzzle], [again] and [up] are false for one that can't have them, [chime] is one that only notifies. [after] is for what has to happen once, after the last of them.
 * "New alarm" makes another one of his own with these settings, at the time of [twin], switched off.
 */
fun Ui.copyTo(
    targets: List<CopyTarget>, twin: () -> Twin, from: () -> CalendarExtras.Extra, puzzle: Boolean = true, again: Boolean = false,
    up: Boolean = true, chime: Boolean = false, after: () -> String = { "" }
) {
    wideButton(R.drawable.ic_copy, "Copy settings to...", "Copy all these settings to other alarms") {
        val app = act as MainActivity
        val picked = HashSet<CopyTarget>()
        sheet("Copy settings to") { d, redraw ->
            var all: android.widget.Button? = null
            fun told() {
                all?.text = if (picked.size == targets.size) "Unselect all" else "Select all"
            }
            if (targets.size > 1) all = button("Select all") {
                if (picked.size == targets.size) picked.clear() else picked.addAll(targets)
                redraw()
            }
            told()
            wideButton(R.drawable.ic_add, "New alarm", "Copy to a new alarm") {
                val t = twin()
                val taken = AlarmEngine.all(app).map { it.title } + app.prefs.reminderName
                askText("Name of the new alarm", Twin.next(t.name, taken)) { name ->
                    val title = name.ifEmpty { Twin.next(t.name, taken) }
                    if (AlarmsScreen(app).addTwin(title, t, Copied(from(), puzzle, again, up, chime))) {
                        // Others that are ticked still wait for "Copy".
                        if (picked.isEmpty()) d.dismiss()
                        app.toast("\"$title\" added to your alarms, switched off")
                        app.render()
                    } else app.toast("Pick at least one day")
                }
            }
            for ((part, list) in targets.groupBy { it.part }) {
                label(part.uppercase())
                for (t in list) check(t.name, t in picked) { on ->
                    if (on) picked.add(t) else picked.remove(t)
                    told()
                }
            }
            pictureRow(
                Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
                Choice(0, "Copy", main = true) {
                    if (picked.isEmpty()) app.toast("Tick at least one") else {
                        d.dismiss()
                        val settings = Copied(from(), puzzle, again, up, chime)
                        for (t in picked) t.paste(settings)
                        app.toast("Copied to ${picked.size}" + after())
                    }
                }, high = 56
            )
        }
    }
}

/** What an alarm can be copied to: his own alarms, the wake-up alarms that are set and "Set alarm reminder". */
object CopyTargets {
    /** [but] is the key of the alarm itself, see [ListOrder.key]. */
    fun alarms(app: MainActivity, but: String = "", reminder: Boolean = true): List<CopyTarget> {
        val time = ClockFormat("h:mm a")
        val all = AlarmEngine.all(app).filter { !it.ringing }
        fun of(part: String, a: Alarm) = CopyTarget(part, time.format(Date(a.eventStart)) + "  " + a.title) { c ->
            AlarmEngine.restyle(app, ListOrder.key(a), c)
        }
        val own = all.filter { it.source == Alarm.SOURCE_REMINDER && it.role != Planner.TOMORROW }
            // A snoozed one stands beside its own series.
            .sortedByDescending { it.repeatDays }.distinctBy { ListOrder.key(it) }.sortedBy { AlarmLogic.clockMinutes(it) }
        val nights = all.filter { it.source == Alarm.SOURCE_PLAN }.groupBy { it.group }
        return own.filter { ListOrder.key(it) != but }.map { of("My alarms", it) } +
            nights.flatMap { (group, list) ->
                val name = Picking.night(app, group, list).name
                list.sortedBy { it.eventStart }.filter { ListOrder.key(it) != but }.map { of(name, it) }
            } +
            if (!reminder || !app.prefs.showReminder) emptyList() else listOf(CopyTarget("Top of the alarm list", app.prefs.reminderName) { c ->
                app.prefs.tomorrowRing = c.ring(app.prefs.tomorrowRing ?: app.prefs.usualRing().copy(snoozes = 0), again = false, up = false)
                AlarmEngine.ensureTomorrow(app)
            })
    }

    /** The other calendar events; each gets the settings for all its reminders and dates. */
    fun events(app: MainActivity, but: Alarm): List<CopyTarget> {
        val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
        val prefs = app.prefs
        return AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_CALENDAR && !it.ringing }.sortedBy { it.fireAt }
            .distinctBy { CalendarExtras.main(prefs, it) }.filter { CalendarExtras.main(prefs, it) != CalendarExtras.main(prefs, but) }.take(60)
            .map { a -> CopyTarget("Calendar events", a.title + ", " + day.format(Date(a.eventStart))) { c -> CalendarExtras.save(prefs, a, false, true, c.e) } }
    }
}
