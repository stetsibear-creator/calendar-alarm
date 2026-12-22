package com.fatherman.calendaralarm

/** One alarm. Saved to disk, so it survives a crash, an app update and a phone restart. */
data class Alarm(
    val id: String,
    val source: String,
    val title: String,
    val label: String,
    /** When it rings next. A snooze moves this. */
    val fireAt: Long,
    /** The time shown on screen (the event's start). */
    val eventStart: Long,
    val allDay: Boolean = false,
    val snoozeCount: Int = 0,
    val ringing: Boolean = false,
    val ringingSince: Long = 0L
) {
    companion object {
        const val SOURCE_CALENDAR = "calendar"
        const val SOURCE_TEST = "test"
    }
}

/** Every decision about alarms, kept free of Android code so it can be tested directly. */
object AlarmLogic {
    const val MINUTE = 60_000L
    const val HOUR = 60 * MINUTE

    /** An alarm that could not ring (phone was off) still rings if it is at most this late. */
    const val MAX_LATE = 2 * HOUR

    /** The backup alarm goes off this long after the real one. */
    const val GUARD_DELAY = 30_000L

    /** How long finished alarm ids are remembered, so a calendar re-read cannot ring them twice. */
    const val DONE_KEEP = 3 * 24 * HOUR

    /** A calendar alarm found this late (slow calendar sync) still rings. */
    const val CALENDAR_GRACE = 2 * MINUTE

    /** Android allows 500 per app. The rest get registered as earlier ones finish. */
    const val MAX_REGISTERED = 150

    class Split(val keep: List<Alarm>, val missed: List<Alarm>)

    /** Separates alarms that should still ring from ones too old to be useful. */
    fun splitMissed(alarms: List<Alarm>, now: Long, serviceRunning: Boolean): Split {
        val (missed, keep) = alarms.partition {
            if (it.ringing) !serviceRunning && now - it.ringingSince > MAX_LATE
            else now - it.fireAt > MAX_LATE
        }
        return Split(keep, missed)
    }

    /** Combines a fresh calendar reading with the saved alarms. */
    fun mergeCalendar(
        existing: List<Alarm>, doneIds: Set<String>, fresh: List<Alarm>, now: Long
    ): List<Alarm> {
        val freshById = fresh.associateBy { it.id }
        val out = ArrayList<Alarm>()
        for (a in existing) {
            if (a.source != Alarm.SOURCE_CALENDAR) {
                out.add(a)
                continue
            }
            val f = freshById[a.id]
            val busy = a.ringing || a.snoozeCount > 0 || a.fireAt <= now
            when {
                busy -> out.add(a)
                f != null -> out.add(f)
                // else: the event was deleted or moved, so its alarm goes too.
            }
        }
        val have = out.mapTo(HashSet()) { it.id }
        for (f in fresh) {
            if (f.id !in have && f.id !in doneIds && f.fireAt > now - CALENDAR_GRACE) out.add(f)
        }
        return out.sortedBy { it.fireAt }
    }

    fun canStartRinging(a: Alarm?, now: Long): Boolean =
        a != null && !a.ringing && a.fireAt <= now + 2_000L

    /** Snooze is offered only when every ringing alarm can be snoozed, so none is dropped. */
    fun canSnooze(ringing: List<Alarm>, maxSnoozes: Int): Boolean =
        maxSnoozes > 0 && ringing.isNotEmpty() && ringing.all { it.snoozeCount < maxSnoozes }

    fun snooze(a: Alarm, now: Long, minutes: Int, max: Int): Alarm = a.copy(
        fireAt = now + minutes * MINUTE,
        snoozeCount = a.snoozeCount + 1,
        label = "Snoozed " + (a.snoozeCount + 1) + " of " + max,
        ringing = false,
        ringingSince = 0L
    )

    /** Alarms waiting to ring, soonest first, limited to what Android accepts. */
    fun toRegister(alarms: List<Alarm>): List<Alarm> =
        alarms.filter { !it.ringing }.sortedBy { it.fireAt }.take(MAX_REGISTERED)

    /** When the backup check should run, or null if nothing is waiting. */
    fun guardTime(alarms: List<Alarm>, now: Long): Long? {
        val next = alarms.filter { !it.ringing }.minOfOrNull { it.fireAt } ?: return null
        return maxOf(next, now) + GUARD_DELAY
    }

    /** Phone volume step for a loudness percent. Never silent. */
    fun volumeStep(maxStep: Int, percent: Int): Int =
        ((maxStep * percent.coerceIn(1, 100) + 99) / 100).coerceIn(1, maxOf(1, maxStep))
}
