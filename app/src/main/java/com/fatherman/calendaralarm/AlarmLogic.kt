package com.fatherman.calendaralarm

import java.util.Calendar
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat
import java.util.TimeZone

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
    val ringingSince: Long = 0L,
    /** Puzzle needed to turn it off (see Puzzles), or "". */
    val puzzle: String = "",
    /** Snoozes allowed when [ring] is null; -1 means the usual number. */
    val snoozeMax: Int = -1,
    /** Alarms set together (one night's plan) share this. */
    val group: String = "",
    val role: String = "",
    /** Shows a notification instead of ringing. */
    val quiet: Boolean = false,
    /** Days between repeats; 0 means once. */
    val repeatDays: Int = 0,
    /** Clock time of a repeating alarm, in minutes after midnight; -1 means take it from eventStart. */
    val repeatAt: Int = -1,
    /** Ids of reminders that must be read before it turns off. */
    val read: List<String> = emptyList(),
    /** For a daily alarm: which weekdays ring, bit 0 = Sunday. 0 means all of them. */
    val days: Int = 0,
    /** Its own sound, loudness, snooze and so on; null means the usual ones. */
    val ring: Ring? = null,
    /** Switched off in the list: kept, but it never rings. */
    val enabled: Boolean = true,
    val pinned: Boolean = false,
    /** Id of the folder it is in, or "". */
    val folder: String = "",
    /** It was on when its folder was switched off, so switching the folder on brings it back. */
    val held: Boolean = false,
    /** The night countdown runs to it. */
    val count: Boolean = false,
    /** When to ask "Are you up?" before it rings again, 1 once asked, 0 for an alarm like any other (see UpCheck). */
    val upAt: Long = 0L,
    /** This is alarm [part] of the [parts] its calendar event has; 0 if it has only one. */
    val part: Int = 0,
    val parts: Int = 0,
    /** Named on its wake-up folder; null in nights set before this was a choice. */
    val onFolder: Boolean? = null
) {
    val shown: Boolean get() = onFolder ?: (role == Planner.BED_WIND || role == Planner.WAKE_FINAL)

    companion object {
        const val SOURCE_CALENDAR = "calendar"
        const val SOURCE_TEST = "test"
        const val SOURCE_PLAN = "plan"
        const val SOURCE_REMINDER = "reminder"
        const val SOURCE_TIMER = "timer"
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
    /** How long a finished night of wake-ups stays in the list. */
    const val NIGHT_STAYS = HOUR

    /** A calendar alarm found this late (slow calendar sync) still rings. */
    const val CALENDAR_GRACE = 2 * MINUTE

    /** Android allows 500 per app. The rest get registered as earlier ones finish. */
    const val MAX_REGISTERED = 150

    class Split(val keep: List<Alarm>, val missed: List<Alarm>)

    /** Separates alarms that should still ring from ones too old to be useful. */
    fun splitMissed(alarms: List<Alarm>, now: Long, serviceRunning: Boolean, late: Long = MAX_LATE): Split {
        val (missed, keep) = alarms.partition {
            if (!it.enabled) false
            else if (it.ringing) !serviceRunning && now - it.ringingSince > late
            else now - it.fireAt > late
        }
        return Split(keep, missed)
    }

    /** Gives the alarms of one event their place among [ids], the ids "event_begin_time" of every alarm it has. */
    fun numbered(list: List<Alarm>, ids: Collection<String>): List<Alarm> {
        val times = ids.groupBy({ it.substringBeforeLast('_') }, { it.substringAfterLast('_').toLong() }).mapValues { it.value.sorted() }
        return list.map { a ->
            val all = times[a.id.substringBeforeLast('_')].orEmpty()
            if (all.size < 2) a else a.copy(part = all.indexOf(a.id.substringAfterLast('_').toLong()) + 1, parts = all.size)
        }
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
            // One that is off has nothing left to do once its time has passed.
            val busy = a.ringing || a.snoozeCount > 0 || a.enabled && a.fireAt <= now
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

    /** The clock time of an alarm, in minutes after midnight. */
    fun clockMinutes(a: Alarm, zone: TimeZone = TimeZone.getDefault()): Int {
        if (a.repeatAt >= 0) return a.repeatAt
        val c = Calendar.getInstance(zone)
        c.timeInMillis = a.eventStart
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    /**
     * A one-time alarm of his stays in the list, switched off, after it has rung, as in other clock apps.
     * A wake-up alarm does too, until all of its night are over.
     */
    fun staysWhenDone(a: Alarm) = a.source == Alarm.SOURCE_PLAN || a.source == Alarm.SOURCE_REMINDER && a.repeatAt < 0 && a.role != Planner.TOMORROW

    /** What a calendar alarm says while it waits. "Starting now" and "until event" are only true once it rings. */
    fun whenItRings(label: String) = if (label == "Starting now") "When it starts" else label.replace(" until event", " before")

    fun spent(a: Alarm): Alarm = a.copy(
        enabled = false, ringing = false, ringingSince = 0L, snoozeCount = 0, fireAt = a.eventStart,
        label = if (a.source == Alarm.SOURCE_PLAN) a.label else "Reminder", held = false, upAt = 0L
    )

    /** The on/off switch of one of his alarms, snoozed and repeating copies included. */
    fun switchAlarm(list: List<Alarm>, id: String, on: Boolean, now: Long, zone: TimeZone = TimeZone.getDefault()): List<Alarm> {
        fun series(a: Alarm) = a.id.substringBefore('@')
        val target = list.firstOrNull { it.id == id } ?: return list
        val mine = list.filter { series(it) == series(target) && !it.ringing }
        // A snoozed copy of a repeating alarm goes; the series itself stays.
        val repeats = mine.any { it.repeatDays > 0 }
        val drop = if (repeats) mine.filter { it.repeatDays == 0 }.map { it.id }.toSet() else emptySet()
        return list.filter { it.id !in drop }.map { a ->
            when {
                series(a) != series(target) || a.ringing -> a
                !on -> if (a.snoozeCount > 0) spent(a) else a.copy(enabled = false, held = false)
                a.fireAt > now -> a.copy(enabled = true, held = false)
                // It belongs to its one night: over is over.
                a.source == Alarm.SOURCE_PLAN -> a.copy(held = false)
                a.repeatDays > 0 -> nextRepeat(a, now, zone)!!.copy(enabled = true, pinned = a.pinned, held = false)
                else -> {
                    val at = Planner.nextClock(now, clockMinutes(a, zone), zone)
                    a.copy(
                        id = series(a) + "@" + at, fireAt = at, eventStart = at, enabled = true,
                        snoozeCount = 0, label = "Reminder", held = false
                    )
                }
            }
        }
    }

    /**
     * A folder's master switch. Off remembers which alarms were on; on brings back just those, or all of
     * them if none is remembered. A ringing alarm is left alone.
     */
    fun switchFolder(list: List<Alarm>, folder: String, on: Boolean, now: Long, zone: TimeZone = TimeZone.getDefault()): List<Alarm> {
        fun series(a: Alarm) = a.id.substringBefore('@')
        val inside = list.filter { it.folder == folder && folder.isNotEmpty() && !it.ringing }
        val change = if (!on) inside.filter { it.enabled }
            else inside.filter { it.held && !it.enabled }.ifEmpty { inside.filter { !it.enabled } }
        val names = change.map { series(it) }.toSet()
        var out = list
        for (a in change.distinctBy { series(it) }) out = switchAlarm(out, a.id, on, now, zone)
        return if (on) out else out.map { if (series(it) in names && !it.ringing) it.copy(held = true) else it }
    }

    /** The switch of one night's wake-up alarms. Times that are over stay off, never moved to another day. */
    fun switchPlan(list: List<Alarm>, group: String, on: Boolean, now: Long): List<Alarm> {
        fun mine(a: Alarm) = a.source == Alarm.SOURCE_PLAN && a.group == group && !a.ringing
        // Like a folder: on brings back just the ones that were on, or all of them if none is remembered.
        val some = list.any { mine(it) && it.held && it.fireAt > now }
        return list.map {
            when {
                !mine(it) -> it
                on && !it.enabled && it.fireAt <= now -> it.copy(held = false)
                on -> it.copy(enabled = it.enabled || it.held || !some, held = false)
                else -> it.copy(enabled = false, held = it.held || it.enabled)
            }
        }
    }

    /** True for one that rings again after a snooze: its time is no longer the one it was set for. */
    fun again(a: Alarm) = a.enabled && a.repeatDays == 0 && a.fireAt != a.eventStart

    /** Rung, or switched off and past its time. */
    private fun over(a: Alarm, now: Long) = !a.enabled && !a.ringing && a.fireAt <= now

    /** The nights of which every alarm has rung or was off at its time: they stay [NIGHT_STAYS], then go as a whole. */
    fun finishedNights(list: List<Alarm>, now: Long): Set<String> =
        list.filter { it.source == Alarm.SOURCE_PLAN }.groupBy { it.group }.filter { (_, l) -> l.all { over(it, now) } }.keys

    /** When the last of a finished night was over: its time, or when it was turned off ([done]), whichever is later. */
    private fun endedAt(night: List<Alarm>, done: Map<String, Long>) = night.maxOf { maxOf(it.fireAt, done[it.id] ?: 0L) }

    private fun ends(list: List<Alarm>, done: Map<String, Long>, now: Long): Map<String, Long> {
        val over = finishedNights(list, now)
        return list.filter { it.source == Alarm.SOURCE_PLAN && it.group in over }.groupBy { it.group }
            .mapValues { endedAt(it.value, done) + NIGHT_STAYS }
    }

    /** The finished nights that have stayed their hour, to be deleted. */
    fun goneNights(list: List<Alarm>, done: Map<String, Long>, now: Long): Set<String> =
        ends(list, done, now).filterValues { it <= now }.keys

    /** When the next finished night goes, or null. */
    fun nextGone(list: List<Alarm>, done: Map<String, Long>, now: Long): Long? =
        ends(list, done, now).values.filter { it > now }.minOrNull()

    fun canStartRinging(a: Alarm?, now: Long): Boolean =
        a != null && a.enabled && !a.ringing && a.fireAt <= now + 2_000L

    /**
     * What a snooze puts off: all that ring if every one of them can be snoozed. Else those whose time he picks himself;
     * the others go on ringing, so none is dropped.
     */
    /**
     * The words under a ringing wake-up alarm: what rings next and how long from [now] that is. The last one of a night
     * says how early he is instead, while that is still so. "" when there is nothing left to say.
     */
    fun nextWords(a: Alarm, all: List<Alarm>, now: Long): String {
        // Its place in the night is the time it was set for, which a snooze does not change.
        val set = a.id.substringAfterLast(':').toLongOrNull() ?: a.fireAt
        val next = all.filter { it.source == Alarm.SOURCE_PLAN && it.group == a.group && it.id != a.id && it.enabled && !it.ringing && it.fireAt > now && it.fireAt > set }
            .minByOrNull { it.fireAt }
        fun left(to: Long) = hoursText(((to - now + MINUTE - 1) / MINUTE).toInt())
        if (next != null) return next.title + " in " + left(next.fireAt)
        if (!a.label.startsWith("You will be ")) return ""
        val hours = Regex("(\\d+) h").find(a.label)?.groupValues?.get(1)?.toInt() ?: 0
        val minutes = Regex("(\\d+) min").find(a.label)?.groupValues?.get(1)?.toInt() ?: 0
        val due = set + (hours * 60 + minutes) * MINUTE
        return if (due - now >= MINUTE) "You will be " + hoursText(((due - now) / MINUTE).toInt()) + " early" else ""
    }

    fun snoozable(ringing: List<Alarm>, usual: Ring): List<Alarm> =
        if (canSnooze(ringing, usual)) ringing else ringing.filter { a -> Ring.of(a, usual).let { it.choose && a.snoozeCount < it.snoozes } }

    /** True if every ringing alarm can be snoozed. */
    fun canSnooze(ringing: List<Alarm>, usual: Ring): Boolean =
        ringing.isNotEmpty() && ringing.all { it.snoozeCount < Ring.of(it, usual).snoozes }

    /** One button snoozes them all, so the shortest length counts; 0 if none has one. */
    fun snoozeMinutes(ringing: List<Alarm>, usual: Ring): Int =
        ringing.map { Ring.of(it, usual).snoozeMinutes }.filter { it > 0 }.minOrNull() ?: 0

    /**
     * The snoozed copies of repeating alarms, by their series. In the list such a copy is no card of its own, only a
     * thin tab under the alarm it belongs to.
     */
    fun askedAgain(list: List<Alarm>): Map<String, List<Alarm>> {
        fun series(a: Alarm) = a.id.substringBefore('@')
        val repeating = list.filter { it.repeatDays > 0 }.map { series(it) }.toSet()
        return list.filter { again(it) && !it.ringing && series(it) in repeating }.sortedBy { it.fireAt }.groupBy { series(it) }
    }

    /** When such a tab says it rings: the day of the week, or month and day from a week away on. */
    fun tabDay(at: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        fun noon(t: Long) = Calendar.getInstance(zone).apply {
            timeInMillis = t
            set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = Math.round((noon(at) - noon(now)) / (24.0 * HOUR))
        return SimpleDateFormat(if (days >= 7) "MMM d" else "EEE", Locale.getDefault()).apply { timeZone = zone }.format(Date(at))
    }

    fun snooze(a: Alarm, now: Long, minutes: Int, usual: Ring): Alarm = a.copy(
        fireAt = now + minutes * MINUTE,
        snoozeCount = a.snoozeCount + 1,
        label = Ring.of(a, usual).snoozes.let { if (it >= Ring.NO_LIMIT) "Snoozed" else "Snoozed " + (a.snoozeCount + 1) + " of " + it },
        ringing = false,
        ringingSince = 0L
    )

    /** What an alarm said that was put off with "Not yet", before that became a part of Snooze. */
    val NOT_YET = listOf("Not yet", "Not done yet")

    /** Minutes of ringing after which a puzzle that can only be solved in one place is no longer asked. */
    const val PLACE_MINUTES = 10

    /** When [a] stops asking for a code to be scanned, or null if it does not ask for one. */
    fun placeEnds(a: Alarm, minutes: Int = PLACE_MINUTES): Long? =
        if (a.ringingSince > 0 && Puzzles.has(a.puzzle, Puzzles.SCAN)) a.ringingSince + minutes * MINUTE else null

    /**
     * What [a] asks at [now], one puzzle after another. [away] from home there is no code to scan, so if that was all
     * it asks for, a memory pattern takes its place.
     */
    fun puzzles(a: Alarm, now: Long, away: Boolean = false, minutes: Int = PLACE_MINUTES): List<String> {
        val all = Puzzles.split(a.puzzle)
        val rest = all.filter { Puzzles.type(it) != Puzzles.SCAN }
        return when {
            rest.size == all.size -> all
            away -> if (rest.isEmpty() && a.read.isEmpty()) listOf(Puzzles.AWAY) else rest
            placeEnds(a, minutes)?.let { it <= now } == true -> rest
            else -> all
        }
    }

    /** After the last wake-up is turned off, snoozed earlier ones of that morning are dropped. */
    fun leftoverWakes(remaining: List<Alarm>, dismissed: List<Alarm>): Set<String> {
        val done = dismissed.filter { it.role == Planner.WAKE_FINAL }.associate { it.group to it.eventStart }
        // One he moved to after the last wake-up still rings.
        return remaining.filter { it.role == Planner.WAKE && it.eventStart <= (done[it.group] ?: Long.MIN_VALUE) }.map { it.id }.toSet()
    }

    /** The next one in a repeating series, at the same clock time, or null if it does not repeat. */
    fun nextRepeat(a: Alarm, now: Long, zone: TimeZone = TimeZone.getDefault()): Alarm? {
        if (a.repeatDays <= 0) return null
        val c = Calendar.getInstance(zone)
        c.timeInMillis = a.eventStart
        // Kept separately: 2:30 AM does not exist on one night a year, and that must not move the series.
        val clock = if (a.repeatAt >= 0) a.repeatAt else c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        do {
            c.add(Calendar.DAY_OF_MONTH, a.repeatDays)
            c.set(Calendar.HOUR_OF_DAY, clock / 60)
            c.set(Calendar.MINUTE, clock % 60)
        } while (c.timeInMillis <= now || !onDay(a.days, c))
        val at = c.timeInMillis
        return a.copy(
            id = a.id.substringBefore('@') + "@" + at, fireAt = at, eventStart = at,
            snoozeCount = 0, ringing = false, ringingSince = 0L, label = if (a.days != 0) daysLabel(a.days) else repeatLabel(a.repeatDays),
            repeatAt = clock
        )
    }

    fun onDay(days: Int, c: Calendar): Boolean =
        days and 127 == 0 || days and (1 shl (c.get(Calendar.DAY_OF_WEEK) - 1)) != 0

    val dayNames = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

    fun daysLabel(days: Int): String = dayNames.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(" ")

    /** The first ring of a new alarm at [minutes] past midnight that may only ring on [days]. */
    fun firstOnDay(now: Long, minutes: Int, days: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        var at = Planner.nextClock(now, minutes, zone)
        val c = Calendar.getInstance(zone)
        repeat(8) {
            c.timeInMillis = at
            if (onDay(days, c)) return at
            at = Planner.nextClock(at, minutes, zone)
        }
        return at
    }

    /** After a time zone change, planned alarms and reminders keep their clock time: 6:30 stays 6:30. */
    fun rezone(alarms: List<Alarm>, from: TimeZone, to: TimeZone): List<Alarm> = alarms.map { a ->
        val ours = a.source == Alarm.SOURCE_PLAN || a.source == Alarm.SOURCE_REMINDER
        // A snooze or "Ask me again" is so many minutes from now, so it does not move.
        if (!ours || a.ringing || a.snoozeCount > 0 || a.repeatDays == 0 && (a.fireAt != a.eventStart || a.id.startsWith("nag:"))) a
        else a.copy(fireAt = sameClock(a.fireAt, from, to), eventStart = sameClock(a.eventStart, from, to))
    }

    private fun sameClock(at: Long, from: TimeZone, to: TimeZone): Long {
        val old = Calendar.getInstance(from)
        old.timeInMillis = at
        val new = Calendar.getInstance(to)
        new.clear()
        new.set(
            old.get(Calendar.YEAR), old.get(Calendar.MONTH), old.get(Calendar.DAY_OF_MONTH),
            old.get(Calendar.HOUR_OF_DAY), old.get(Calendar.MINUTE), old.get(Calendar.SECOND)
        )
        return new.timeInMillis
    }

    /**
     * When an alarm at [minutes] past midnight rings: the very next time the clock shows that, unless he
     * chose a [date]. A chosen day that is over gives a time in the past.
     */
    fun ringsAt(now: Long, minutes: Int, date: Long?, zone: TimeZone = TimeZone.getDefault()): Long {
        val next = Planner.nextClock(now, minutes, zone)
        if (date == null) return next
        val c = Calendar.getInstance(zone)
        c.timeInMillis = now
        val today = c.get(Calendar.YEAR) to c.get(Calendar.DAY_OF_YEAR)
        c.timeInMillis = date
        val chosen = c.get(Calendar.YEAR) to c.get(Calendar.DAY_OF_YEAR)
        c.set(Calendar.HOUR_OF_DAY, minutes / 60)
        c.set(Calendar.MINUTE, minutes % 60)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return if (chosen == today) next else c.timeInMillis
    }

    /** Whole hours until [at], rounded, for "set for 31 hours from now". */
    fun hoursUntil(now: Long, at: Long): Long = (at - now + HOUR / 2) / HOUR

    /** Hours with the rest in sixths, so every sixth is 10 minutes: 440 minutes are "7 2/6". */
    fun sixths(minutes: Long): String {
        val n = (minutes + 5) / 10
        return if (n % 6 == 0L) "${n / 6}" else "${n / 6} ${n % 6}/6"
    }

    const val CUSTOM = "Custom"

    /** [words] with its list of days given up for [CUSTOM]. */
    fun brief(words: String, days: String) = if (',' in days) words.replace(days, CUSTOM) else words

    fun shortDays(days: Int): String = when (days and 127) {
        0, 127 -> "Every day"
        0b0111110 -> "Weekdays"
        0b1000001 -> "Weekends"
        // By name. Where that does not fit a card, the card says [CUSTOM].
        else -> dayNames.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
    }

    /** The days it rings, as short as possible. */
    fun shortRepeat(a: Alarm, zone: TimeZone = TimeZone.getDefault()): String = when {
        a.days != 0 -> shortDays(a.days)
        a.repeatDays == 7 -> {
            val c = Calendar.getInstance(zone)
            c.timeInMillis = a.eventStart
            "Every " + dayNames[c.get(Calendar.DAY_OF_WEEK) - 1]
        }
        a.repeatDays > 0 -> repeatLabel(a.repeatDays)
        a.repeatAt >= 0 -> "Repeats"
        else -> "Once"
    }

    fun repeatLabel(days: Int): String = when (days) {
        0 -> "Reminder"
        1 -> "Every day"
        7 -> "Every week"
        else -> "Every $days days"
    }

    /** Alarms waiting to ring, soonest first, limited to what Android accepts. */
    fun toRegister(alarms: List<Alarm>): List<Alarm> =
        alarms.filter { it.enabled && !it.ringing }.sortedBy { it.fireAt }.take(MAX_REGISTERED)

    /** When the backup check should run, or null if nothing is waiting. */
    fun guardTime(alarms: List<Alarm>, now: Long): Long? {
        val next = alarms.filter { it.enabled && !it.ringing }.minOfOrNull { it.fireAt } ?: return null
        return maxOf(next, now) + GUARD_DELAY
    }

    /** Phone volume step for a loudness percent. Never silent. */
    fun volumeStep(maxStep: Int, percent: Int): Int =
        ((maxStep * percent.coerceIn(1, 100) + 99) / 100).coerceIn(1, maxOf(1, maxStep))
}
