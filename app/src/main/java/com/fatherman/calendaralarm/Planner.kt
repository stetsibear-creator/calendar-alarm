package com.fatherman.calendaralarm

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.pow
import kotlin.math.roundToInt

/** A saved set of nightly settings. All lengths are minutes. */
data class Loadout(
    val id: String,
    val name: String,
    /** Minutes from the first wake alarm to the time he must be awake. */
    val outOfBed: Int = 30,
    val wakeCount: Int = 5,
    /** Exact wake alarm times as "minutes before", e.g. "40,25,10"; blank spaces them automatically. */
    val customWake: String = "",
    /** "Bedtime" rings this long before the first wake alarm. */
    val sleep: Int = 510,
    /** In bed doing nothing, before bedtime. 0 turns that alarm off. */
    val wind: Int = 45,
    /** "Get ready to do nothing" rings this long before getting in bed. 0 turns it off. */
    val windWarn: Int = 15,
    /** More warnings, as minutes before bedtime, e.g. "180,120". */
    val extraBed: String = "",
    val getReady: Int = 20,
    val travel: Int = 15,
    val early: Int = 5,
    val leaveWarn: Int = 5,
    /** Minutes after midnight, or -1 for off. */
    val doneAt: Int = -1,
    val tomorrowAt: Int = 20 * 60,
    /** Which alarms need a puzzle: role to puzzle type. */
    val puzzles: Map<String, String> = mapOf(Planner.WAKE_FINAL to Puzzles.MATH)
)

data class Planned(val role: String, val title: String, val label: String, val at: Long, val quiet: Boolean = false)

/** Turns "be awake by this time" into every alarm around it. No Android code, so it is tested directly. */
object Planner {
    const val BED_WARN = "bed_warn"
    const val BED_WIND = "bed_wind"
    const val BED_EXTRA = "bed_extra"
    const val BEDTIME = "bedtime"
    const val WAKE = "wake"
    const val WAKE_FINAL = "wake_final"
    const val GET_READY = "get_ready"
    const val LEAVE_SOON = "leave_soon"
    const val LEAVE = "leave"
    const val DONE_WORK = "done_work"
    const val TOMORROW = "tomorrow"

    /** Roles that ring (and so can be given a puzzle), with the names shown in the app. */
    val ringingRoles = listOf(
        BED_WARN to "Get ready to do nothing", BED_WIND to "Get in bed", BED_EXTRA to "Extra bed warnings",
        BEDTIME to "Bedtime", WAKE to "Early wake-up alarms", WAKE_FINAL to "Last wake-up alarm",
        GET_READY to "Get ready", LEAVE to "Leave now", DONE_WORK to "Done working",
        TOMORROW to "Set tomorrow's alarms"
    )

    fun minutesList(text: String): List<Int> =
        text.split(',', ' ', ';').mapNotNull { it.trim().toIntOrNull() }.filter { it in 0..1440 }.distinct()

    /** Wake alarms as minutes before the awake time, earliest first. Gaps shrink toward the end. */
    fun wakeOffsets(outOfBed: Int, count: Int, custom: String): List<Int> {
        val mine = minutesList(custom)
        if (mine.isNotEmpty()) return (mine + 0).distinct().sortedDescending()
        if (count <= 1 || outOfBed <= 0) return listOf(0)
        return (0 until count).map {
            (outOfBed * ((count - 1 - it).toDouble() / (count - 1)).pow(1.5)).roundToInt()
        }.distinct().sortedDescending()
    }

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

    /** One name per wake day, so setting the same morning again replaces it. */
    fun group(awakeAt: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(zone)
        c.timeInMillis = awakeAt
        return "plan:" + c.get(Calendar.YEAR) + "-" + (c.get(Calendar.MONTH) + 1) + "-" + c.get(Calendar.DAY_OF_MONTH)
    }

    /**
     * Every alarm for one night and morning, in time order, including ones already in the past.
     * [arriveAt] is when he has to be somewhere, or null if he is not going anywhere.
     */
    fun build(l: Loadout, awakeAt: Long, arriveAt: Long?, zone: TimeZone = TimeZone.getDefault()): List<Planned> {
        val m = AlarmLogic.MINUTE
        val out = ArrayList<Planned>()
        val offsets = wakeOffsets(l.outOfBed, l.wakeCount, l.customWake)
        val bedtime = awakeAt - offsets.first() * m - l.sleep * m

        val inBed = bedtime - l.wind * m
        if (l.windWarn > 0) {
            out.add(Planned(BED_WARN, "Get ready to do nothing", "In bed in ${l.windWarn} min", inBed - l.windWarn * m))
        }
        if (l.wind > 0) out.add(Planned(BED_WIND, "Get in bed", "Bedtime in ${l.wind} min", inBed))
        for (before in minutesList(l.extraBed)) {
            if (before > 0) out.add(Planned(BED_EXTRA, "Bedtime is coming", "Bedtime in $before min", bedtime - before * m))
        }
        out.add(Planned(BEDTIME, "BEDTIME", "Lights out, no doubt about it", bedtime))

        offsets.forEachIndexed { i, off ->
            val at = awakeAt - off * m
            if (off == 0) out.add(Planned(WAKE_FINAL, "WAKE UP NOW", "Last wake-up alarm", at))
            else out.add(Planned(WAKE, "Wake up", "Alarm ${i + 1} of ${offsets.size}, $off min left", at))
        }

        if (arriveAt != null) {
            val leave = arriveAt - (l.travel + l.early) * m
            if (l.getReady > 0) out.add(Planned(GET_READY, "Get ready", "Leave in ${l.getReady} min", leave - l.getReady * m))
            if (l.leaveWarn > 0) {
                out.add(Planned(LEAVE_SOON, "Almost time to leave", "Leave in ${l.leaveWarn} min", leave - l.leaveWarn * m, quiet = true))
            }
            out.add(Planned(LEAVE, "LEAVE NOW", "You will be ${l.early} min early", leave))
        }

        if (l.doneAt >= 0) out.add(Planned(DONE_WORK, "Done working", "For the day", nextClock(awakeAt, l.doneAt, zone)))
        if (l.tomorrowAt >= 0) {
            out.add(Planned(TOMORROW, "Set tomorrow's alarms", "Open the app and tap Tonight", nextClock(awakeAt, l.tomorrowAt, zone)))
        }
        return out.sortedBy { it.at }
    }

    /** The saved-alarm form of a plan, leaving out times already past. */
    fun toAlarms(l: Loadout, plan: List<Planned>, awakeAt: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): List<Alarm> {
        val group = group(awakeAt, zone)
        return plan.filter { it.at > now }.mapIndexed { i, p ->
            Alarm(
                "$group:${p.role}:$i:${p.at}", Alarm.SOURCE_PLAN, p.title, p.label, p.at, p.at,
                puzzle = if (p.quiet) "" else l.puzzles[p.role] ?: "",
                snoozeMax = if (p.role == WAKE_FINAL) 0 else -1,
                group = group, role = p.role, quiet = p.quiet
            )
        }
    }
}
