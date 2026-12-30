package com.fatherman.calendaralarm

import java.util.Calendar
import java.util.TimeZone

/**
 * One alarm of a loadout and the minutes until the next one. All are of the same kind; [id] only says what it started as,
 * so that WAKE UP NOW keeps its puzzle and the warnings their numbers. An empty [name] means the normal one.
 */
data class Step(
    val id: String,
    val name: String = "",
    /** Minutes to the next alarm; it means nothing on the last one. */
    val gap: Int = Planner.GAP,
    /** A notification with a sound instead of an alarm. */
    val notify: Boolean = false,
    /** Switched off, a notification stays in the loadout but is not planned. */
    val on: Boolean = true,
    /** The night countdown runs to it. */
    val count: Boolean = false,
    /** Named with its time on the wake-up folder. */
    val onFolder: Boolean = id == Planner.BED_WIND || id == Planner.WAKE_FINAL,
    val puzzle: String = "",
    val read: List<String> = emptyList(),
    val ring: Ring? = null
) {
    val role: String get() = id.substringBefore('#')

    /** Counted down to, both on the wake-up folder and in a notification. A notification of its own never is. */
    val ticked: Boolean get() = !notify && (count || onFolder)
}

/** A wake-up plan: its alarms in order, measured backwards from the last one. */
data class Loadout(
    val id: String,
    val name: String,
    val steps: List<Step> = Planner.usual,
    /** The time picked at the top, minutes after midnight; -1 until he picks one. */
    val readyAt: Int = -1,
    /** The last alarm rings this many minutes before that time, if [beEarly]. */
    val early: Int = 5,
    val beEarly: Boolean = true,
    /** The alarm "Start now from" counts from, or "" until he picks one. */
    val from: String = ""
) {
    val lead: Int get() = if (beEarly) early else 0

    fun step(id: String): Step? = steps.firstOrNull { it.id == id }

    /** What an alarm is called: his name for it, or the normal one. */
    fun nameOf(s: Step): String = s.name.ifEmpty { normalName(s) }

    fun normalName(s: Step): String {
        if (s.role != Planner.WAKE) return Planner.stepNames[s.role] ?: "Alarm"
        val all = steps.filter { it.role == Planner.WAKE }
        return "Wake-up warning ${all.indexOfFirst { it.id == s.id } + 1}/${all.size}"
    }

    fun change(id: String, edit: (Step) -> Step) = copy(steps = steps.map { if (it.id == id) edit(it) else it })

    /** Minutes from [id] to the last alarm. */
    fun toEnd(id: String): Int {
        val i = steps.indexOfFirst { it.id == id }
        return if (i < 0) 0 else steps.subList(i, steps.size - 1).sumOf { it.gap }
    }

    /** Takes an alarm out. Between two others, the two gaps around it become one new, normal one. The last one left stays. */
    fun without(id: String): Loadout {
        val i = steps.indexOfFirst { it.id == id }
        if (i < 0 || steps.size == 1) return this
        val rest = steps.toMutableList()
        rest.removeAt(i)
        if (i in 1 until steps.size - 1) rest[i - 1] = rest[i - 1].copy(gap = Planner.GAP)
        return copy(steps = rest, from = if (from == id) "" else from)
    }

    /** The gaps that go when [id] is deleted. */
    fun gapsAround(id: String): List<Int> {
        val i = steps.indexOfFirst { it.id == id }
        return if (i < 0 || steps.size == 1) emptyList() else
            listOfNotNull(steps.getOrNull(i - 1)?.gap, steps[i].gap.takeIf { i < steps.size - 1 })
    }

    /** Puts [s] in at [place], 0 being first. The alarms around it keep their times if there is room between them. */
    fun with(s: Step, place: Int): Loadout {
        val out = steps.toMutableList()
        var new = s.copy(gap = Planner.GAP)
        if (place in 1 until steps.size) {
            val whole = steps[place - 1].gap
            if (whole > Planner.GAP) {
                out[place - 1] = steps[place - 1].copy(gap = Planner.GAP)
                new = new.copy(gap = whole - Planner.GAP)
            } else {
                out[place - 1] = steps[place - 1].copy(gap = whole / 2)
                new = new.copy(gap = whole - whole / 2)
            }
        } else if (place >= steps.size) out[out.size - 1] = out.last().copy(gap = Planner.GAP)
        out.add(place.coerceIn(0, steps.size), new)
        return copy(steps = out)
    }

    /** The longest time between two alarms that ring. */
    fun longestGap(): Int {
        var most = 0
        var since = -1
        for (s in steps) {
            if (!s.notify) {
                if (since >= 0) most = maxOf(most, since)
                since = 0
            }
            if (since >= 0) since += s.gap
        }
        return most
    }
}

data class Planned(val step: Step, val title: String, val label: String, val at: Long) {
    val quiet: Boolean get() = step.notify
}

/** Turns "be ready by this time" into every alarm before it. No Android code, so it is tested directly. */
object Planner {
    const val BED_WARN = "bed_warn"
    const val BED_WIND = "bed_wind"
    const val BEDTIME = "bedtime"
    const val WAKE = "wake"
    const val WAKE_FINAL = "wake_final"
    const val LEAVE_SOON = "leave_soon"
    const val LEAVE = "leave"
    const val TOMORROW = "tomorrow"
    const val ADDED = "added"
    /** The time a new gap starts with. */
    const val GAP = 10
    /** A night without a gap this long has no room to sleep. */
    const val SLEEP = 300

    fun warning(i: Int) = "$WAKE#$i"

    /** The normal names of the steps, except the numbered warnings. */
    val stepNames = mapOf(
        BED_WARN to "Get ready for bed", BED_WIND to "Get in bed", BEDTIME to "Sleep time",
        WAKE_FINAL to "WAKE UP NOW", LEAVE_SOON to "Heads-up before leaving", LEAVE to "LEAVE NOW"
    )

    /** The alarms a loadout starts with. */
    val usual = listOf(
        Step(BED_WARN, gap = 15), Step(BED_WIND, gap = 45), Step(BEDTIME, gap = 510),
        Step(warning(0), gap = 6), Step(warning(1), gap = 6), Step(warning(2), gap = 6), Step(warning(3), gap = 6), Step(warning(4), gap = 6),
        Step(WAKE_FINAL, gap = 15, puzzle = Puzzles.MATH), Step(LEAVE_SOON, gap = 5, notify = true), Step(LEAVE)
    )

    /** The quick times for every gap, until he changes them. */
    val quickTimes = listOf(5, 10, 15, 20, 30, 45, 60, 480, 510, 540)

    /** The first time after [after] that the clock shows [minutes] past midnight. */
    fun nextClock(after: Long, minutes: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = after
        fun set() {
            c.set(Calendar.HOUR_OF_DAY, minutes / 60)
            c.set(Calendar.MINUTE, minutes % 60)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
        }
        set()
        if (c.timeInMillis <= after) {
            c.add(Calendar.DAY_OF_MONTH, 1)
            set()
        }
        return c.timeInMillis
    }

    /** The next time the clock shows the picked time with WAKE UP NOW, or else the last alarm, still ahead. */
    fun nextReady(now: Long, l: Loadout, zone: TimeZone = TimeZone.getDefault()): Long {
        val must = l.steps.firstOrNull { it.role == WAKE_FINAL } ?: l.steps.last()
        return nextClock(now + (l.lead + l.toEnd(must.id)) * AlarmLogic.MINUTE, l.readyAt, zone)
    }

    /** The time to put at the top so that [Loadout.from] is now: nothing between it and the last alarm gets shorter. */
    fun readyFrom(now: Long, l: Loadout): Long =
        (now - now % AlarmLogic.MINUTE + (l.toEnd(l.from) + l.lead) * AlarmLogic.MINUTE)
            // Started from the last one itself, it is for the coming minute, not for tomorrow.
            .let { if (it > now) it else it + AlarmLogic.MINUTE }

    /** The alarm a night is about: WAKE UP NOW, or the last one that rings. */
    fun mainOf(list: List<Alarm>): Alarm? =
        list.firstOrNull { it.role == WAKE_FINAL && !it.quiet } ?: list.filter { !it.quiet }.maxByOrNull { it.eventStart }

    /** The alarm that says to get in bed; without the normal one, the last before the night's long gap. */
    fun bedOf(list: List<Alarm>): Alarm? = list.firstOrNull { it.role == BED_WIND }
        ?: list.filter { !it.quiet }.sortedBy { it.eventStart }.zipWithNext().maxByOrNull { (a, b) -> b.eventStart - a.eventStart }
            ?.takeIf { (a, b) -> b.eventStart - a.eventStart >= SLEEP * AlarmLogic.MINUTE }?.first

    /** The last alarm of a night that is on, out of those on its folder if any of them is. */
    fun nightEnd(list: List<Alarm>): Alarm? {
        val on = list.filter { it.enabled && !it.quiet }
        return on.filter { it.shown }.ifEmpty { on }.maxByOrNull { it.fireAt }
    }

    /** True for every set of alarms of that day: a second one is called "plan:2027-1-12#2". */
    fun sameDay(group: String, day: String) = group.substringBefore('#') == day.substringBefore('#')

    /** The first name of that day that no set of alarms has yet. */
    fun freeGroup(day: String, taken: Set<String>): String =
        if (day !in taken) day else generateSequence(2) { it + 1 }.map { "$day#$it" }.first { it !in taken }

    /** The name of a wake day. */
    fun group(wakeAt: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = wakeAt
        return "plan:" + c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1) + "-" + c.get(Calendar.DAY_OF_MONTH)
    }

    const val NOON = 12 * 60
    /** From this minute of the day on, it is about tomorrow. A copy of [Prefs.dayTurn]. */
    @Volatile
    var turn = NOON

    /** The morning that setting alarms is about: today before [turn], otherwise tomorrow. */
    fun comingMorning(now: Long, zone: TimeZone = TimeZone.getDefault()): String = group(comingNoon(now, zone), zone)

    /** Noon of that day, to name it by. */
    fun comingNoon(now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = now
        if (c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE) >= turn) c.add(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 12)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /** When each alarm of the loadout rings. */
    fun times(l: Loadout, readyAt: Long): Map<String, Long> =
        l.steps.associate { it.id to readyAt - (l.lead + l.toEnd(it.id)) * AlarmLogic.MINUTE }

    /** Every alarm for one night and morning, in order, including ones already in the past. */
    fun build(l: Loadout, readyAt: Long): List<Planned> {
        val times = times(l, readyAt)
        return l.steps.mapIndexedNotNull { i, s ->
            if (s.notify && !s.on) return@mapIndexedNotNull null
            val next = l.steps.getOrNull(i + 1)
            val label = when {
                next != null -> l.nameOf(next) + " in " + hoursText(s.gap)
                l.lead > 0 -> "You will be ${hoursText(l.lead)} early"
                else -> ""
            }
            Planned(s, l.nameOf(s), label, times.getValue(s.id))
        }
    }

    /** The saved-alarm form of a plan. Times already past are kept, switched off. */
    fun toAlarms(plan: List<Planned>, now: Long, zone: TimeZone = TimeZone.getDefault(), taken: Set<String> = emptySet()): List<Alarm> {
        val group = freeGroup(group(dayOf(plan), zone), taken)
        return plan.mapIndexed { i, p ->
            Alarm(
                "$group:${p.step.role}:$i:${p.at}", Alarm.SOURCE_PLAN, p.title, p.label, p.at, p.at,
                puzzle = if (p.quiet) "" else p.step.puzzle,
                snoozeMax = if (p.step.role == WAKE_FINAL) 0 else -1,
                group = group, role = p.step.role, quiet = p.quiet,
                read = if (p.quiet) emptyList() else p.step.read,
                ring = p.step.ring, enabled = p.at > now, count = p.step.ticked, onFolder = p.step.ticked
            )
        }
    }

    /** "WAKE UP NOW was 2 min ago" once the alarm a night is about is over, else "". */
    fun lateWords(plan: List<Planned>, now: Long): String {
        val main = plan.firstOrNull { it.step.role == WAKE_FINAL && !it.quiet } ?: plan.lastOrNull { !it.quiet } ?: return ""
        if (main.at > now) return ""
        val minutes = ((now - main.at) / AlarmLogic.MINUTE).toInt()
        return main.title + " was " + if (minutes < 1) "just now" else hoursText(minutes) + " ago"
    }

    /** The time whose day names the night. */
    fun dayOf(plan: List<Planned>): Long = (plan.firstOrNull { it.step.role == WAKE_FINAL } ?: plan.last()).at
}
