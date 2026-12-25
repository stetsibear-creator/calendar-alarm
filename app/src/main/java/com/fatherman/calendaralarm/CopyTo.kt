package com.fatherman.calendaralarm

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One alarm, or one calendar event, that can be given the settings of another; its puzzle stays if [paste] is told false. */
class CopyTarget(val part: String, val name: String, val paste: (CalendarExtras.Extra, Boolean) -> Unit)

/** A set of drop-down names whose rows can stand on one page with others of the same name. */
class Rows(val mark: String) : HashSet<String>()

/**
 * "Copy settings to...": a list to tick alarms in, which then get exactly the settings [from] this one. Only names, times
 * and days stay their own. [puzzle] is false for one that can't have any. [after] is for what has to happen once, after the last of them.
 */
fun Ui.copyTo(targets: List<CopyTarget>, from: () -> CalendarExtras.Extra, puzzle: Boolean = true, after: () -> String = { "" }) {
    if (targets.isEmpty()) return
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
                        val settings = from()
                        for (t in picked) t.paste(settings, puzzle)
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
        fun of(part: String, a: Alarm) = CopyTarget(part, time.format(Date(a.eventStart)) + "  " + a.title) { e, puzzle ->
            AlarmEngine.restyle(app, ListOrder.key(a), e, puzzle)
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
            if (!reminder || !app.prefs.showReminder) emptyList() else listOf(CopyTarget("Top of the alarm list", app.prefs.reminderName) { e, _ ->
                app.prefs.tomorrowRing = e.ring
                AlarmEngine.ensureTomorrow(app)
            })
    }

    /** The other calendar events; each gets the settings for all its reminders and dates. */
    fun events(app: MainActivity, but: Alarm): List<CopyTarget> {
        val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
        val prefs = app.prefs
        return AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_CALENDAR && !it.ringing }.sortedBy { it.fireAt }
            .distinctBy { CalendarExtras.main(prefs, it) }.filter { CalendarExtras.main(prefs, it) != CalendarExtras.main(prefs, but) }.take(60)
            .map { a -> CopyTarget("Calendar events", a.title + ", " + day.format(Date(a.eventStart))) { e, _ -> CalendarExtras.save(prefs, a, false, true, e) } }
    }
}
