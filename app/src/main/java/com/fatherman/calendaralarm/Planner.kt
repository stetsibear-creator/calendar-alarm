package com.fatherman.calendaralarm

import java.util.Calendar
import java.util.TimeZone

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
    val warnGaps: List<Int> = listOf(11, 8, 7, 4),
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
    val rings: Map<String, Ring> = emptyMap()
) {
    // A step key is its role; each warning has its own, "wake#0" being the first. Without one, the role counts.
    private fun <T> Map<String, T>.at(key: String): T? = this[key] ?: this[key.substringBefore('#')]

    fun puzzleAt(key: String): String = puzzles.at(key) ?: ""
    fun readsAt(key: String): List<String> = reads.at(key) ?: emptyList()
    fun ringAt(key: String): Ring? = rings.at(key)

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
            puzzles = puzzles.shift(), reads = reads.shift(), rings = rings.shift()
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

    fun warning(i: Int) = "$WAKE#$i"

    /** Steps that ring (and so can have a puzzle or reminders), with the names shown in the app. */
    val ringingRoles = listOf(
        BED_WARN to "Get ready for bed", BED_WIND to "Get in bed", BEDTIME to "Sleep time",
        WAKE to "Wake-up warnings", WAKE_FINAL to "WAKE UP NOW", LEAVE to "Leave now"
    )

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

    /** One name per wake day, so setting the same morning again replaces it. */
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

    /** Every alarm for one night and morning, in time order, including ones already in the past. */
    fun build(l: Loadout, readyAt: Long, somewhere: Boolean): List<Planned> {
        val m = AlarmLogic.MINUTE
        val out = ArrayList<Planned>()
        val wake = wakeAt(l, readyAt, somewhere)
        val offsets = offsets(l.warnGaps)
        val bedtime = wake - (offsets.first() + l.sleep) * m
        val inBed = bedtime - l.wind * m
        if (l.windWarn > 0) {
            out.add(Planned(BED_WARN, "Get ready for bed", "In bed in ${l.windWarn} min", inBed - l.windWarn * m))
        }
        if (l.wind > 0) out.add(Planned(BED_WIND, "Get in bed", "Sleep in ${l.wind} min", inBed))
        out.add(Planned(BEDTIME, "Sleep time", "Lights out", bedtime))

        offsets.forEachIndexed { i, off ->
            val at = wake - off * m
            if (off == 0) out.add(Planned(WAKE_FINAL, "WAKE UP NOW", "Get up", at))
            else out.add(Planned(WAKE, "Wake-up warning", "Warning ${i + 1} of ${offsets.size - 1}, $off min left", at, key = warning(i)))
        }

        val leave = readyAt - l.early * m
        if (l.leaveWarn > 0) {
            out.add(Planned(LEAVE_SOON, "Almost time to leave", "Leave in ${l.leaveWarn} min", leave - l.leaveWarn * m, quiet = true))
        }
        out.add(Planned(LEAVE, "LEAVE NOW", if (l.early > 0) "You will be ${l.early} min early" else "Head out", leave))
        return out.sortedBy { it.at }
    }

    /** The saved-alarm form of a plan, leaving out times already past. */
    fun toAlarms(l: Loadout, plan: List<Planned>, now: Long, zone: TimeZone = TimeZone.getDefault()): List<Alarm> {
        val wake = plan.firstOrNull { it.role == WAKE_FINAL } ?: return emptyList()
        val group = group(wake.at, zone)
        return plan.filter { it.at > now }.mapIndexed { i, p ->
            Alarm(
                "$group:${p.role}:$i:${p.at}", Alarm.SOURCE_PLAN, p.title, p.label, p.at, p.at,
                puzzle = if (p.quiet) "" else l.puzzleAt(p.key),
                snoozeMax = if (p.role == WAKE_FINAL) 0 else -1,
                group = group, role = p.role, quiet = p.quiet,
                read = if (p.quiet) emptyList() else l.readsAt(p.key),
                ring = if (p.quiet) null else l.ringAt(p.key)
            )
        }
    }
}
