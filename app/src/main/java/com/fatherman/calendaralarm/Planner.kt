package com.fatherman.calendaralarm

import java.util.Calendar
import java.util.TimeZone

/** An alarm he added himself: [minutes] after the alarm [near], or before it if negative. */
data class Added(val id: String, val name: String, val near: String = Planner.BEDTIME, val minutes: Int = 10) {
    val key: String get() = Planner.ADDED + "#" + id
}

/**
 * A wake-up plan. All lengths are minutes. The chain runs: get ready for bed, get in bed, sleep time,
 * the warnings, WAKE UP NOW, then leaving. Every step is measured backwards from when he walks out.
 */
data class Loadout(
    val id: String,
    val name: String,
    /** When he must be ready and heading out, minutes after midnight; -1 until he picks one. */
    val readyAt: Int = -1,
    /** Be out this many minutes early; 0 is off. */
    val early: Int = 5,
    val getReady: Int = 20,
    /** Added to getting ready on days he has to be somewhere. */
    val extra: Int = 15,
    /** One entry per wake-up warning: the gap from that warning to the next step. */
    val warnGaps: List<Int> = listOf(6, 6, 6, 6, 6),
    /** Sleep time to the first wake-up alarm. */
    val sleep: Int = 510,
    /** Get in bed to sleep time; 0 turns "get in bed" off. */
    val wind: Int = 45,
    /** Get ready for bed to get in bed; 0 turns it off. */
    val windWarn: Int = 15,
    val leaveWarn: Int = 5,
    /** Which steps need a puzzle: role to puzzle type. */
    val puzzles: Map<String, String> = mapOf(Planner.WAKE_FINAL to Puzzles.MATH),
    /** Which steps have reminders to read: role to reminder ids. */
    val reads: Map<String, List<String>> = emptyMap(),
    /** Sound, snooze and so on of a step. */
    val rings: Map<String, Ring> = emptyMap(),
    /** His own names, by step key. Steps without one use the normal name. */
    val names: Map<String, String> = emptyMap(),
    /** Steps he deleted. The times around them stay as they were. */
    val removed: Set<String> = emptySet(),
    val added: List<Added> = emptyList(),
    /** The steps the countdown notification runs to, one after the other, from the moment the night is set. */
    val countTo: Set<String> = setOf(Planner.BED_WIND, Planner.BEDTIME, Planner.WAKE_FINAL)
) {
    // A step key is its role; each warning has its own, "wake#0" being the first. Without one, the role counts.
    private fun <T> Map<String, T>.at(key: String): T? = this[key] ?: this[key.substringBefore('#')]

    fun puzzleAt(key: String): String = puzzles.at(key) ?: ""
    fun readsAt(key: String): List<String> = reads.at(key) ?: emptyList()
    fun ringAt(key: String): Ring? = rings.at(key)

    /** What a step is called: his name for it, or the normal one. */
    fun nameOf(key: String): String = names[key] ?: when {
        key.startsWith(Planner.WAKE + "#") -> "Wake-up warning ${key.substringAfter('#').toInt() + 1}/${warnGaps.size}"
        key.startsWith(Planner.ADDED + "#") -> added.firstOrNull { it.key == key }?.name ?: "Alarm"
        else -> Planner.stepNames[key] ?: "Alarm"
    }

    /** Every step this plan has, in the usual order, his own last. */
    fun steps(): List<String> =
        (listOf(Planner.BED_WARN, Planner.BED_WIND, Planner.BEDTIME) + warnGaps.indices.map { Planner.warning(it) } +
            listOf(Planner.WAKE_FINAL, Planner.LEAVE_SOON, Planner.LEAVE)).filter { it !in removed } + added.map { it.key }

    /** Takes a step out. WAKE UP NOW always stays, because everything is measured from it. */
    fun without(key: String): Loadout = when {
        key == Planner.WAKE_FINAL -> this
        key.startsWith(Planner.WAKE + "#") -> withoutWarning(key.substringAfter('#').toInt())
        key.startsWith(Planner.ADDED + "#") -> copy(
            added = added.filter { it.key != key }, puzzles = puzzles - key, reads = reads - key, rings = rings - key
        )
        else -> copy(removed = removed + key)
    }

    /** Takes out warning [i]; the later ones keep their settings under their new numbers. */
    fun withoutWarning(i: Int): Loadout {
        fun <T> Map<String, T>.shift(): Map<String, T> = entries.mapNotNull { (k, v) ->
            val n = if (k.startsWith(Planner.WAKE + "#")) k.substringAfter('#').toIntOrNull() else null
            when {
                n == null || n < i -> k to v
                n == i -> null
                else -> Planner.warning(n - 1) to v
            }
        }.toMap()
        return copy(
            warnGaps = warnGaps.filterIndexed { j, _ -> j != i },
            puzzles = puzzles.shift(), reads = reads.shift(), rings = rings.shift(), names = names.shift()
        )
    }
}

data class Planned(
    val role: String, val title: String, val label: String, val at: Long, val quiet: Boolean = false, val key: String = role
)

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
    /** The steps he can have a countdown to. */
    val counted = listOf(BED_WARN, BED_WIND, BEDTIME, WAKE_FINAL, LEAVE)
    /** The time between getting up and leaving. */
    const val READY = "ready"

    fun warning(i: Int) = "$WAKE#$i"

    /** The normal names of the steps, except the numbered warnings. */
    val stepNames = mapOf(
        BED_WARN to "Get ready for bed", BED_WIND to "Get in bed", BEDTIME to "Sleep time",
        WAKE_FINAL to "WAKE UP NOW", LEAVE_SOON to "Heads-up before leaving", LEAVE to "LEAVE NOW"
    )

    /** The five quick times offered for each kind of gap until he changes them. All warnings share one set. */
    val quickTimes = mapOf(
        BED_WARN to listOf(10, 15, 20, 30, 45), BED_WIND to listOf(15, 30, 45, 60, 90),
        BEDTIME to listOf(420, 450, 480, 510, 540), WAKE to listOf(3, 6, 10, 15, 20),
        READY to listOf(10, 20, 30, 45, 60), LEAVE_SOON to listOf(3, 5, 10, 15, 20), ADDED to listOf(5, 10, 15, 30, 60)
    )
    /** The gap a new warning starts with. */
    const val WARNING_GAP = 6

    /** Wake alarms as minutes before WAKE UP NOW, earliest first, ending in 0. */
    fun offsets(gaps: List<Int>): List<Int> {
        var total = 0
        val out = ArrayList<Int>()
        out.add(0)
        for (g in gaps.asReversed()) {
            total += g.coerceAtLeast(1)
            out.add(total)
        }
        return out.asReversed()
    }

    /** Minutes from WAKE UP NOW to walking out. */
    fun morning(l: Loadout, somewhere: Boolean): Int = l.getReady + (if (somewhere) l.extra else 0)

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

    /** The next ready-by time whose WAKE UP NOW is still ahead. */
    fun nextReady(now: Long, l: Loadout, readyMinutes: Int, somewhere: Boolean, zone: TimeZone = TimeZone.getDefault()): Long {
        val lead = (l.early + morning(l, somewhere)) * AlarmLogic.MINUTE
        return nextClock(now + lead, readyMinutes, zone)
    }

    fun wakeAt(l: Loadout, readyAt: Long, somewhere: Boolean): Long =
        readyAt - (l.early + morning(l, somewhere)) * AlarmLogic.MINUTE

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

    /** The morning that setting alarms is about: today before noon, otherwise tomorrow. */
    fun comingMorning(now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = now
        if (c.get(Calendar.HOUR_OF_DAY) >= 12) c.add(Calendar.DAY_OF_MONTH, 1)
        return group(c.timeInMillis, zone)
    }

    /** When each step falls, deleted ones included, because others may be measured from them. */
    fun times(l: Loadout, readyAt: Long, somewhere: Boolean): Map<String, Long> {
        val m = AlarmLogic.MINUTE
        val wake = wakeAt(l, readyAt, somewhere)
        val offsets = offsets(l.warnGaps)
        val bedtime = wake - (offsets.first() + l.sleep) * m
        val leave = readyAt - l.early * m
        val out = LinkedHashMap<String, Long>()
        out[BED_WARN] = bedtime - (l.wind + l.windWarn) * m
        out[BED_WIND] = bedtime - l.wind * m
        out[BEDTIME] = bedtime
        for (i in l.warnGaps.indices) out[warning(i)] = wake - offsets[i] * m
        out[WAKE_FINAL] = wake
        out[LEAVE_SOON] = leave - l.leaveWarn * m
        out[LEAVE] = leave
        for (a in l.added) out[a.key] = (out[a.near] ?: wake) + a.minutes * m
        return out
    }

    /** Every alarm for one night and morning, in time order, including ones already in the past. */
    fun build(l: Loadout, readyAt: Long, somewhere: Boolean): List<Planned> {
        val times = times(l, readyAt, somewhere)
        val wake = times.getValue(WAKE_FINAL)
        return l.steps().map { key ->
            val at = times.getValue(key)
            val role = key.substringBefore('#')
            val label = when (role) {
                BED_WARN -> "In bed in ${l.windWarn} min"
                BED_WIND -> "Sleep in ${l.wind} min"
                BEDTIME -> "Lights out"
                WAKE -> "${(wake - at) / AlarmLogic.MINUTE} min until you must be up"
                WAKE_FINAL -> "Get up"
                LEAVE_SOON -> "Leave in ${l.leaveWarn} min"
                LEAVE -> if (l.early > 0) "You will be ${l.early} min early" else "Head out"
                else -> ""
            }
            Planned(role, l.nameOf(key), label, at, quiet = role == LEAVE_SOON, key = key)
        }.sortedBy { it.at }
    }

    /** The saved-alarm form of a plan, leaving out times already past. */
    fun toAlarms(l: Loadout, plan: List<Planned>, now: Long, zone: TimeZone = TimeZone.getDefault(), taken: Set<String> = emptySet()): List<Alarm> {
        val wake = plan.firstOrNull { it.role == WAKE_FINAL } ?: return emptyList()
        val group = freeGroup(group(wake.at, zone), taken)
        return plan.filter { it.at > now }.mapIndexed { i, p ->
            Alarm(
                "$group:${p.role}:$i:${p.at}", Alarm.SOURCE_PLAN, p.title, p.label, p.at, p.at,
                puzzle = if (p.quiet) "" else l.puzzleAt(p.key),
                snoozeMax = if (p.role == WAKE_FINAL) 0 else -1,
                group = group, role = p.role, quiet = p.quiet,
                read = if (p.quiet) emptyList() else l.readsAt(p.key),
                ring = l.ringAt(p.key)
            )
        }
    }
}
