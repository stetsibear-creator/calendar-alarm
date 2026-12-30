package com.fatherman.calendaralarm

import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One alarm, or one calendar event, that can be given the settings of another. */
class CopyTarget(
    val part: String, val name: String,
    /** Two folders may have one name, so this tells the parts of the list apart. */
    val group: String = part,
    /** A wake-up alarm made by Tonight: copying onto it asks once more, in red. */
    val generated: Boolean = false,
    val paste: (Copied) -> Unit
)

/** The settings [e] of one alarm on their way to others, and which of them its kind has. */
class Copied(val e: CalendarExtras.Extra, private val puzzle: Boolean, private val again: Boolean, private val up: Boolean, private val chime: Boolean) {
    /** For an alarm that has [old] now. [again] and [up] say whether it can have those settings at all. */
    fun ring(old: Ring, again: Boolean, up: Boolean, toChime: Boolean = false): Ring = old.given(e.ring ?: old, chime, again && this.again, up && this.up, toChime)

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
 * "New alarm" makes another one of his own with these settings, at the time of [twin], switched off; with no [twin] there is no such button.
 */
fun Ui.copyTo(
    targets: List<CopyTarget>, twin: (() -> Twin)?, from: () -> CalendarExtras.Extra, puzzle: Boolean = true, again: Boolean = false,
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
            if (twin != null) wideButton(R.drawable.ic_add, "New alarm", "Copy to a new alarm") {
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
            var asked = {}
            for ((_, list) in targets.groupBy { it.group }) {
                label((if (list[0].generated) "\u26A0 " else "") + list[0].part.uppercase())
                for (t in list) check(t.name, t in picked) { on ->
                    if (on) picked.add(t) else picked.remove(t)
                    told()
                    asked()
                }
            }
            val warning = text("", Theme.bad, 15f, true)
            warning.gravity = android.view.Gravity.CENTER
            warning.visibility = android.view.View.GONE
            asked = confirmRow(d, warning, { picked.toList() }) {
                d.dismiss()
                val settings = Copied(from(), puzzle, again, up, chime)
                for (t in picked) t.paste(settings)
                app.toast("Copied to ${picked.size}" + after())
            }
        }
    }
}

/**
 * Cancel and "Copy". The first tap asks; only the second one copies. With a generated wake-up alarm among the [picked]
 * the question is red, says why, and stays until it is answered. Gives back what takes a question back again.
 */
private fun Ui.confirmRow(d: android.app.Dialog, warning: android.widget.TextView, picked: () -> List<CopyTarget>, copy: () -> Unit): () -> Unit {
    val r = hrow(8)
    r.addView(pictureButton(R.drawable.ic_close, "", "Cancel", false) { d.dismiss() }, LinearLayout.LayoutParams(dp(64), dp(56)))
    val b = plainButton("Copy", true)
    r.addView(b, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(8) })
    b.minHeight = dp(56)
    b.minimumHeight = b.minHeight
    val look = b.background
    val ink = b.currentTextColor
    var asked = false
    val back = Runnable {
        asked = false
        b.text = "Copy"
        b.background = look
        b.setTextColor(ink)
        warning.visibility = android.view.View.GONE
    }
    b.twice(true)
    b.setOnClickListener {
        val to = picked()
        val wake = to.count { it.generated }
        if (to.isEmpty()) act.let { a -> (a as MainActivity).toast("Tick at least one") }
        else if (asked) {
            b.removeCallbacks(back)
            back.run()
            copy()
        } else {
            asked = true
            if (wake == 0) {
                b.text = "Confirm"
                b.postDelayed(back, ASKS)
            } else {
                warning.text = "\u26A0 Are you sure? This changes " + (if (wake == 1) "a generated wake-up alarm" else "$wake generated wake-up alarms") + " that may be what gets you up."
                warning.visibility = android.view.View.VISIBLE
                b.text = "\u26A0 Yes, change them"
                b.background = pressable(outlined(Theme.bad, 16, style = Hex.POINTED), Theme.ink(Theme.bad))
                b.setTextColor(Theme.ink(Theme.bad))
                // So the words above the button are on screen.
                warning.post { warning.requestRectangleOnScreen(android.graphics.Rect(0, 0, warning.width, warning.height + b.height + dp(24))) }
            }
        }
    }
    return {
        b.removeCallbacks(back)
        back.run()
    }
}

/** What an alarm can be copied to: his own alarms and the wake-up alarms that Tonight has set. */
object CopyTargets {
    /**
     * [but] is the key of the alarm itself, see [ListOrder.key]. Pinned folders, pinned alarms, the other folders, the other
     * alarms, each in the order of the list; the generated wake-ups come last.
     */
    fun alarms(app: MainActivity, but: String = ""): List<CopyTarget> {
        val time = ClockFormat("h:mm a")
        val all = AlarmEngine.all(app).filter { !it.ringing }
        fun of(part: String, a: Alarm, group: String = part, generated: Boolean = false) =
            CopyTarget(part, time.format(Date(a.eventStart)) + "  " + a.title, group, generated) { c ->
                AlarmEngine.restyle(app, ListOrder.key(a), c)
            }
        // A snoozed one stands beside its own series.
        val mine = Picking.mine(all).sortedByDescending { it.repeatDays }.distinctBy { ListOrder.key(it) }
            .sortedWith(compareBy({ !it.pinned }, { AlarmLogic.clockMinutes(it) }, { it.fireAt }))
        val order = app.prefs.listOrder
        val folders = Folders.all(app)
        val known = folders.map { it.id }.toSet()
        val own = listOf(true, false).flatMap { pinned ->
            val inFolders = ListOrder.sorted(folders.filter { it.pinned == pinned }, order) { ListOrder.key(it) }.flatMap { f ->
                val inside = mine.filter { it.folder == f.id && ListOrder.key(it) != but }
                listOf(true, false).flatMap { p -> ListOrder.sorted(inside.filter { it.pinned == p }, order) { ListOrder.key(it) } }
                    .map { of(f.name, it, "f:" + f.id) }
            }
            val loose = ListOrder.sorted(mine.filter { it.pinned == pinned && it.folder !in known && ListOrder.key(it) != but }, order) { ListOrder.key(it) }
            inFolders + loose.map { of(if (pinned) "Pinned alarms" else "Unpinned alarms", it) }
        }
        val over = AlarmLogic.finishedNights(all, System.currentTimeMillis())
        val nights = all.filter { it.source == Alarm.SOURCE_PLAN && it.group !in over }.groupBy { it.group }
        return own + nights.flatMap { (group, list) ->
            val name = Picking.night(app, group, list).name
            list.sortedBy { it.eventStart }.filter { ListOrder.key(it) != but }.map { of(name, it, "n:$group", true) }
        }
    }

    /** The other calendar events; each gets the settings for all its reminders and dates. */
    fun events(app: MainActivity, but: Alarm): List<CopyTarget> {
        val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
        val prefs = app.prefs
        return AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_CALENDAR && !it.ringing }.sortedBy { it.fireAt }
            .distinctBy { CalendarExtras.main(prefs, it) }.filter { CalendarExtras.main(prefs, it) != CalendarExtras.main(prefs, but) }.take(60)
            .map { a -> CopyTarget("Calendar events", a.title + ", " + day.format(Date(a.eventStart))) { c -> CalendarExtras.save(prefs, a, false, true, c.e.like(CalendarExtras.whole(prefs, a))) } }
    }
}
