package com.fatherman.calendaralarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.fatherman.lucidalarms.DayCue
import java.util.TimeZone

/**
 * Keeps Android's alarm clock matched to the saved list. Three layers:
 * 1. every alarm is registered as a real alarm clock alarm,
 * 2. a backup alarm 30 seconds later re-checks that it rang,
 * 3. while ringing, a check every minute restarts the ringing if Android killed the app.
 */
object AlarmEngine {
    private val lock = Any()
    const val HEARTBEAT_MS = 60_000L

    private fun am(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private const val UPDATE = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    private fun ringIntent(ctx: Context, id: String) = Intent(ctx, AlarmService::class.java)
        .setAction(AlarmService.ACTION_RING)
        .setData(Uri.Builder().scheme("calalarm").authority("alarm").appendPath(id).build())
        .putExtra(AlarmService.EXTRA_ID, id)

    private fun guardPending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 10, Intent(ctx, GuardReceiver::class.java), UPDATE
    )

    private fun heartbeatPending(ctx: Context) = PendingIntent.getForegroundService(
        ctx, 11, Intent(ctx, AlarmService::class.java).setAction(AlarmService.ACTION_HEARTBEAT), UPDATE
    )

    private fun clock(ctx: Context, at: Long, pi: PendingIntent) {
        val show = MainActivity.opening(ctx)
        try {
            am(ctx).setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } catch (t: Throwable) {
            // One refused alarm must not stop the rest from being set.
            AlarmLog.add(ctx, "Android refused an alarm: " + t.javaClass.simpleName)
            try {
                am(ctx).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (_: Throwable) {
            }
        }
    }

    /** Starts an overdue alarm without going through Android's alarm list. For the backup only. */
    fun ringDirectly(ctx: Context, id: String) {
        try {
            ctx.startForegroundService(ringIntent(ctx, id))
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Backup start refused: " + t.javaClass.simpleName)
        }
    }

    // ---------- reading ----------

    fun all(ctx: Context): List<Alarm> = synchronized(lock) { AlarmStore(ctx).load() }

    fun ringing(ctx: Context): List<Alarm> = all(ctx).filter { it.ringing }

    /** Nothing about the alarms changes, and none starts to ring, while [run] does its work. */
    fun <T> alone(run: () -> T): T = synchronized(lock) { run() }

    /** The puzzles [a] asks for now, see [AlarmLogic.puzzles]. */
    fun puzzles(ctx: Context, a: Alarm, now: Long = System.currentTimeMillis()): List<String> = Prefs(ctx).let {
        AlarmLogic.puzzles(a, now, a.source == Alarm.SOURCE_PLAN && a.group in it.awayGroups, it.placeMinutes)
    }

    // ---------- changing ----------

    /** Saves [alarm] in the place of the waiting ones in [old], in one step: a crash in between can't lose it. */
    fun put(ctx: Context, alarm: Alarm, old: Set<String> = emptySet()) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            val (gone, keep) = s.load().partition { it.id == alarm.id || it.id in old && !it.ringing }
            s.save(keep + alarm)
            s.addDone(gone.map { it.id } - alarm.id, System.currentTimeMillis())
            if (old.isNotEmpty()) AlarmLog.add(ctx, "CHANGED: " + alarm.title, AlarmLog.group(alarm))
        }
        sync(ctx)
    }

    /**
     * Adds one night's alarms as a group of their own and gives its name. [old] are groups to take away for it;
     * a ringing alarm of theirs is left alone.
     */
    fun addGroup(ctx: Context, old: Set<String>, build: (taken: Set<String>) -> List<Alarm>): List<Alarm> {
        val new = synchronized(lock) {
            val s = AlarmStore(ctx)
            val keep = s.load().filter { it.source != Alarm.SOURCE_PLAN || it.group !in old || it.ringing }
            val new = build(keep.map { it.group }.toSet())
            s.save(keep + new)
            new
        }
        BatteryCheck.noteSet(ctx)
        sync(ctx)
        return new
    }

    /** Deletes waiting alarms. A ringing one can only be turned off from the alarm screen. */
    fun remove(ctx: Context, ids: Set<String>) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            val (gone, keep) = s.load().partition { it.id in ids && !it.ringing }
            s.save(keep)
            s.addDone(gone.map { it.id }, System.currentTimeMillis())
            for (a in gone) AlarmLog.add(ctx, "DELETED: " + a.title, AlarmLog.group(a))
        }
        sync(ctx)
    }

    /** Gives the alarm with this key (see [ListOrder.key]), its snoozed copy included, the settings [c]. */
    fun restyle(ctx: Context, key: String, c: Copied) {
        val usual = Prefs(ctx).usualRing()
        synchronized(lock) {
            val s = AlarmStore(ctx)
            s.save(s.load().map {
                if (ListOrder.key(it) != key || it.ringing) it
                else {
                    val new = it.copy(ring = c.ring(Ring.of(it, usual), again = it.source == Alarm.SOURCE_REMINDER, up = true))
                    // Only a notification: nothing to solve.
                    if (it.quiet) new else new.copy(puzzle = c.puzzle(it.puzzle), read = c.read(it.read))
                }
            })
        }
        sync(ctx)
    }

    /** A folder's master switch. */
    fun switchFolder(ctx: Context, f: Folder, on: Boolean) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            s.save(AlarmLogic.switchFolder(s.load(), f.id, on, System.currentTimeMillis()))
            AlarmLog.add(ctx, (if (on) "FOLDER ON: " else "FOLDER OFF: ") + f.name)
        }
        sync(ctx)
    }

    /** A wake-up alarm switched on for a morning that was to have none takes "No wake-up alarm" back. */
    private fun wanted(ctx: Context, group: String) {
        val prefs = Prefs(ctx)
        if (prefs.skipMorning.isNotEmpty() && Planner.sameDay(group, prefs.skipMorning)) prefs.skipMorning = ""
    }

    /** The switch of one night's wake-up alarms. */
    fun switchPlan(ctx: Context, group: String, on: Boolean) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            s.save(AlarmLogic.switchPlan(s.load(), group, on, System.currentTimeMillis()))
            AlarmLog.add(ctx, if (on) "Wake-up alarms SWITCHED ON" else "Wake-up alarms SWITCHED OFF", group)
        }
        if (on) wanted(ctx, group)
        sync(ctx)
    }

    /** Puts alarms and their repeats in a folder, or takes them out with "". On or off stays as it is. */
    fun setFolder(ctx: Context, ids: Set<String>, folder: String) = synchronized(lock) {
        val s = AlarmStore(ctx)
        val names = ids.map { it.substringBefore('@') }.toSet()
        s.save(s.load().map { if (it.id.substringBefore('@') in names) it.copy(folder = folder, held = false) else it })
    }

    /** Brings back deleted alarms (Undo). */
    fun restore(ctx: Context, alarms: List<Alarm>) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            val ids = alarms.mapTo(HashSet()) { it.id }
            s.save(s.load().filter { it.id !in ids } + alarms)
            for (a in alarms) AlarmLog.add(ctx, "UNDELETED: " + a.title, AlarmLog.group(a))
        }
        sync(ctx)
    }

    /** The list's on/off switch. */
    fun setEnabled(ctx: Context, id: String, on: Boolean) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            val list = s.load()
            s.save(AlarmLogic.switchAlarm(list, id, on, System.currentTimeMillis()))
            list.firstOrNull { it.id == id }?.let {
                if (on && it.source == Alarm.SOURCE_PLAN && it.fireAt > System.currentTimeMillis()) wanted(ctx, it.group)
                AlarmLog.add(ctx, (if (on) "SWITCHED ON: " else "SWITCHED OFF: ") + it.title, AlarmLog.group(it))
            }
        }
        sync(ctx)
    }

    /** Keeps an alarm and its repeats at the top of the list. */
    fun setPinned(ctx: Context, id: String, pinned: Boolean) = synchronized(lock) {
        val s = AlarmStore(ctx)
        val series = id.substringBefore('@')
        s.save(s.load().map { if (it.id.substringBefore('@') == series) it.copy(pinned = pinned) else it })
    }

    fun replaceCalendar(ctx: Context, fresh: List<Alarm>) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            s.save(AlarmLogic.mergeCalendar(s.load(), s.doneIds(), fresh, System.currentTimeMillis()))
        }
        sync(ctx)
    }

    /** Marks an alarm as ringing. Returns false if it already rang, was deleted, or was moved. */
    fun startRinging(ctx: Context, id: String): Boolean = synchronized(lock) {
        val s = AlarmStore(ctx)
        val list = s.load()
        val now = System.currentTimeMillis()
        val a = list.firstOrNull { it.id == id }
        if (a == null || !AlarmLogic.canStartRinging(a, now)) return false
        // The question for this day has come up, whether it has to be asked or not.
        if (a.role == Planner.TOMORROW) Prefs(ctx).askedFor = Planner.comingMorning(now)
        // Already answered for the coming morning, so there is nothing to ask.
        if (a.role == Planner.TOMORROW && handled(ctx, list, now)) {
            s.addDone(listOf(id), now)
            s.save(list.filter { it.id != id } + listOfNotNull(AlarmLogic.nextRepeat(a, now)))
            AlarmLog.add(ctx, "Not needed, tomorrow is already set", AlarmLog.group(a))
            return false
        }
        // Its morning is over once its main alarm has rung, however long the folder stays.
        if (a.source == Alarm.SOURCE_PLAN && Planner.mainOf(list.filter { it.group == a.group })?.id == id) Prefs(ctx).nightOver = a.group
        val lateMs = now - a.fireAt
        // The next repeat is set now, so the series never depends on this one being turned off.
        val next = AlarmLogic.nextRepeat(a, now)
        val rest = list.filter { it.id != id } + listOfNotNull(next)
        if (a.quiet) {
            s.addDone(listOf(id), now)
            s.save(if (AlarmLogic.staysWhenDone(a)) rest + AlarmLogic.spent(a) else rest)
            AlarmLog.add(ctx, "NOTIFIED: " + a.title, AlarmLog.group(a))
            ChimeService.start(ctx, a)
            return false
        }
        // Rung again because he did not say he is up, it has its snoozes back.
        s.save(rest + a.copy(ringing = true, ringingSince = now, repeatDays = 0, snoozeCount = if (UpCheck.waits(a)) 0 else a.snoozeCount, upAt = 0L))
        AlarmLog.add(
            ctx, "RANG: " + a.title +
                (if (lateMs > 5_000) " (" + lateMs / 1000 + " seconds late)" else " (on time)"),
            AlarmLog.group(a)
        )
        true
    }

    /**
     * Turns off the ringing alarms in [ids], or all of them if null. An alarm that started after the
     * button was drawn is not in [ids], so it keeps ringing.
     * Returns false, changing nothing, if a puzzle is needed and was not solved. [askAgain] only puts off
     * the set-alarm reminder, so its music waits.
     */
    fun dismissRinging(ctx: Context, solved: Boolean, ids: Set<String>? = null, askAgain: Boolean = false): Boolean {
        val done = turnOff(ctx, solved, ids) ?: return false
        // Outside the lock, so a slow start of the music cannot hold up another alarm.
        val over = done.filter { !askAgain || it.role != Planner.TOMORROW }
        Echo.atDismiss(over)?.let { EchoService.play(ctx, it) }
        LightsAhead.dismissed(ctx, over)
        return true
    }

    /** The alarms that were turned off, or null if none was. */
    private fun turnOff(ctx: Context, solved: Boolean, ids: Set<String>?): List<Alarm>? = synchronized(lock) {
        val s = AlarmStore(ctx)
        val (ringing, rest) = s.load().partition { it.ringing && (ids == null || it.id in ids) }
        if (ringing.isEmpty()) return null
        val usual = Prefs(ctx).usualRing()
        // Notes are marked as read on the alarm screen, so only that screen may turn such an alarm off.
        val notes = ringing.any { a -> Ring.of(a, usual).let { it.notesOn && it.notes.isNotBlank() } }
        if (!solved && (notes || ringing.any { puzzles(ctx, it, System.currentTimeMillis()).isNotEmpty() } || Reminders.forAlarms(ctx, ringing).isNotEmpty())) {
            AlarmLog.add(ctx, "Not turned off: solve the puzzle or do the reading first")
            return null
        }
        val extra = AlarmLogic.leftoverWakes(rest, ringing)
        s.addDone(ringing.map { it.id } + extra, System.currentTimeMillis())
        var keep = rest.filter { it.id !in extra } +
            (ringing + rest.filter { it.id in extra }).filter { AlarmLogic.staysWhenDone(it) }.map { AlarmLogic.spent(it) }
        for (a in ringing) AlarmLog.add(ctx, "DISMISSED: " + a.title, AlarmLog.group(a))
        // Turning off "Set alarm reminder" is not an answer, so it comes back.
        val nag = ringing.firstOrNull { it.role == Planner.TOMORROW }
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        if (nag != null && prefs.nagMinutes > 0 && !handled(ctx, keep, now)) {
            val at = now + prefs.nagMinutes * AlarmLogic.MINUTE
            keep = keep.filter { it.role != Planner.TOMORROW || it.repeatDays > 0 } + nag.copy(
                id = "nag:$at", fireAt = at, eventStart = at, ringing = false, ringingSince = 0L,
                snoozeCount = 0, repeatDays = 0, label = "Still not set"
            )
        }
        keep = UpCheck.begin(keep, ringing, now, prefs.skipMorning, prefs.answerMinutes * AlarmLogic.MINUTE) { UpCheck.minutes(prefs, it) }
        s.save(keep)
        ringing
    }

    /**
     * The ringing alarm [id] ran out its own time and turns itself off. Nothing was done by him, so nothing that waits
     * for a dismiss happens: no music, no lights, no "Are you up?", and "Set alarm reminder" comes back.
     */
    fun timeOut(ctx: Context, id: String) = synchronized(lock) {
        val s = AlarmStore(ctx)
        val (ringing, rest) = s.load().partition { it.ringing && it.id == id }
        if (ringing.isEmpty()) return@synchronized
        val now = System.currentTimeMillis()
        s.addDone(listOf(id), now)
        var keep = rest + ringing.filter { AlarmLogic.staysWhenDone(it) }.map { AlarmLogic.spent(it) }
        for (a in ringing) AlarmLog.add(ctx, "TURNED OFF BY ITSELF: " + a.title, AlarmLog.group(a))
        val nag = ringing.firstOrNull { it.role == Planner.TOMORROW }
        val prefs = Prefs(ctx)
        if (nag != null && prefs.nagMinutes > 0 && !handled(ctx, keep, now)) {
            val at = now + prefs.nagMinutes * AlarmLogic.MINUTE
            keep = keep.filter { it.role != Planner.TOMORROW || it.repeatDays > 0 } + nag.copy(
                id = "nag:$at", fireAt = at, eventStart = at, ringing = false, ringingSince = 0L,
                snoozeCount = 0, repeatDays = 0, label = "Still not set"
            )
        }
        s.save(keep)
        // The reminder comes back by itself, so nothing was missed.
        for (a in ringing) if (a.role != Planner.TOMORROW) Notices.missed(ctx, listOf(a), 5000 + (a.id.hashCode() and 0xfff))
    }

    private fun late(ctx: Context) = Prefs(ctx).lateHours * AlarmLogic.HOUR

    /** "I'm up": the alarm that asked does not ring again. */
    fun imUp(ctx: Context, all: Boolean = false) {
        synchronized(lock) {
            val s = AlarmStore(ctx)
            val list = s.load()
            val new = UpCheck.answer(list, all)
            if (new != list) {
                s.save(new)
                AlarmLog.add(ctx, if (all) "\"Are you up?\" switched off" else "ANSWERED: I'm up")
            }
        }
        syncSafely(ctx)
    }

    // ---------- "Set alarm reminder" ----------

    /** True once the coming morning has its alarms, or he said it gets none. The reality checks are asked for beside it, see [handled]. */
    fun covered(ctx: Context, list: List<Alarm>, now: Long): Boolean {
        val morning = Planner.comingMorning(now)
        return Prefs(ctx).skipMorning == morning || Planner.sameDay(Prefs(ctx).nightOver, morning) || list.filter { it.source == Alarm.SOURCE_PLAN && Planner.sameDay(it.group, morning) }
            .groupBy { it.group }.values.any { Planner.mainOf(it)?.enabled == true }
    }

    /** What the reminder still has to ask about for the coming day: its alarms, its reality checks. Both false: nothing. */
    class Open(val alarms: Boolean, val checks: Boolean) {
        val any get() = alarms || checks
    }

    fun open(ctx: Context, list: List<Alarm> = all(ctx), now: Long = System.currentTimeMillis()) =
        // What he hid from the top of the alarm list is not asked for.
        Open(Prefs(ctx).showTonight && !covered(ctx, list, now), try {
            Prefs(ctx).showChecks && !DayCue.handled(ctx, now)
        } catch (t: Throwable) {
            // Then it asks about the alarms alone, as it always did.
            AlarmLog.add(ctx, "Reality checks not read: " + t.javaClass.simpleName)
            false
        })

    /** Alarms and reality checks are both set for the coming day, or marked as none. Only then does the reminder stop. */
    fun handled(ctx: Context, list: List<Alarm>, now: Long): Boolean = !open(ctx, list, now).any

    /** Call after anything of the coming day is set or marked as none: with nothing left to ask, the reminder does not come back. */
    fun answeredTomorrow(ctx: Context) {
        if (open(ctx).any) return
        val nags = all(ctx).filter { it.role == Planner.TOMORROW && it.repeatDays == 0 && !it.ringing }
        if (nags.isNotEmpty()) remove(ctx, nags.map { it.id }.toSet())
    }

    fun noAlarmTomorrow(ctx: Context) {
        val morning = Planner.comingMorning(System.currentTimeMillis())
        // Said twice for the same morning, the ones turned off the first time still count.
        val before = if (Prefs(ctx).skipMorning == morning) Prefs(ctx).skipped else emptySet()
        Prefs(ctx).skipMorning = morning
        AlarmLog.add(ctx, "No alarm tomorrow")
        val off = all(ctx).filter {
            it.source == Alarm.SOURCE_PLAN && Planner.sameDay(it.group, morning) && it.enabled && !it.ringing
        }.map { it.group }.toSet()
        for (g in off) switchPlan(ctx, g, false)
        Prefs(ctx).skipped = before + off
        answeredTomorrow(ctx)
    }

    /** Takes "No wake-up alarm" back: its alarms are on again, and if there are none he is asked again. */
    fun alarmTomorrowAfterAll(ctx: Context) {
        val prefs = Prefs(ctx)
        prefs.skipMorning = ""
        for (g in prefs.skipped) switchPlan(ctx, g, true)
        prefs.skipped = emptySet()
        askStill(ctx)
    }

    /** "No reality checks" for the coming day, or that taken back. */
    fun noChecksTomorrow(ctx: Context, on: Boolean) {
        DayCue.none(ctx, on)
        AlarmLog.add(ctx, if (on) "No reality checks tomorrow" else "Reality checks tomorrow after all")
        if (on) answeredTomorrow(ctx) else askStill(ctx)
    }

    /** Something of the coming day was taken back. If its question has already come up, it comes back by itself. */
    fun askStill(ctx: Context) {
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        val list = all(ctx)
        val daily = list.firstOrNull { it.role == Planner.TOMORROW && it.repeatDays > 0 } ?: return
        if (prefs.nagMinutes <= 0 || prefs.askedFor != Planner.comingMorning(now)) return
        if (list.any { it.role == Planner.TOMORROW && it.repeatDays == 0 } || !open(ctx, list, now).any) return
        val at = now + prefs.nagMinutes * AlarmLogic.MINUTE
        put(ctx, daily.copy(id = "nag:$at", fireAt = at, eventStart = at, repeatDays = 0, repeatAt = -1, label = "Still not set", snoozeCount = 0))
    }

    /** What to tell him after he picks the reminder's time or switches it on, if its next one stays silent; else empty. */
    fun silentReminder(ctx: Context): String {
        val list = all(ctx)
        val now = System.currentTimeMillis()
        val next = list.firstOrNull { it.role == Planner.TOMORROW && it.repeatDays > 0 } ?: return ""
        if (Planner.comingMorning(next.fireAt) != Planner.comingMorning(now) || !handled(ctx, list, now)) return ""
        return "Nothing is left to set for " + java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(java.util.Date(Planner.comingNoon(now))) + ", so it won't ring before that"
    }

    /** One of the entries at the top of the alarm list was hidden or shown again. */
    fun entriesChanged(ctx: Context) {
        ensureTomorrow(ctx)
        answeredTomorrow(ctx)
        askStill(ctx)
    }

    /** Keeps the daily "Set alarm reminder" matching its settings. */
    fun ensureTomorrow(ctx: Context) {
        val prefs = Prefs(ctx)
        val list = all(ctx)
        // Hidden, it is off; shown again, it is back as it was.
        val at = prefs.reminderAt
        val daily = list.filter { it.role == Planner.TOMORROW && it.repeatDays > 0 }
        // Builds up to 10 made one of these with each night's plan.
        val old = list.filter { it.role == Planner.TOMORROW && it.group.startsWith("plan:") && !it.ringing }
        // Switched off, it does not come back for tonight either.
        val nags = if (at < 0) list.filter { it.role == Planner.TOMORROW && it.repeatDays == 0 && !it.ringing } else emptyList()
        val good = daily.size == 1 && daily[0].title == prefs.reminderName && daily[0].repeatAt == at && daily[0].puzzle.isEmpty() &&
            daily[0].read.isEmpty() && daily[0].days == prefs.tomorrowDays && daily[0].ring == prefs.tomorrowRing
        if (old.isEmpty() && nags.isEmpty() && (good || (at < 0 && daily.isEmpty()))) return
        val gone = (old + nags + daily.filter { !good }).map { it.id }.toSet()
        synchronized(lock) {
            val s = AlarmStore(ctx)
            var keep = s.load().filter { it.id !in gone || it.ringing }
            if (!good && at >= 0 && keep.none { it.role == Planner.TOMORROW && it.repeatDays > 0 }) {
                val days = prefs.tomorrowDays
                val next = AlarmLogic.firstOnDay(System.currentTimeMillis(), at, days)
                keep = keep + Alarm(
                    "tomorrow:" + at + "@" + next, Alarm.SOURCE_REMINDER, prefs.reminderName,
                    if (days != 0) AlarmLogic.daysLabel(days) else "Every day", next, next,
                    role = Planner.TOMORROW, repeatDays = 1, repeatAt = at,
                    days = days, ring = prefs.tomorrowRing
                )
            }
            s.save(keep)
        }
        sync(ctx)
    }

    /** Returns false, changing nothing, when snooze is not allowed. */
    fun snoozeRinging(ctx: Context): Boolean = synchronized(lock) {
        val s = AlarmStore(ctx)
        val usual = Prefs(ctx).usualRing()
        val list = s.load()
        val ringing = list.filter { it.ringing }
        if (!AlarmLogic.canSnooze(ringing, usual)) return false
        val now = System.currentTimeMillis()
        val minutes = AlarmLogic.snoozeMinutes(ringing, usual)
        s.save(list.map { if (it.ringing) AlarmLogic.snooze(it, now, minutes, usual) else it })
        for (a in ringing) AlarmLog.add(ctx, "SNOOZED $minutes min: " + a.title, AlarmLog.group(a))
        true
    }

    /** Puts off the ringing calendar alarms in [ids]; any other ringing alarm keeps ringing. */
    fun remindLater(ctx: Context, ids: Set<String>, minutes: Int) =
        putOff(ctx, { it.id in ids && it.source == Alarm.SOURCE_CALENDAR }) { a, now ->
            AlarmLog.add(ctx, "REMIND LATER, ${hoursText(minutes)}: " + a.title, AlarmLog.group(a))
            AlarmLogic.later(a, now, minutes)
        }

    /** Puts off the ringing alarms in [ids] that are set to keep asking. */
    fun notDoneYet(ctx: Context, ids: Set<String>, minutes: Int = 0) {
        val usual = Prefs(ctx).usualRing()
        putOff(ctx, { it.id in ids && Ring.of(it, usual).again > 0 }) { a, now ->
            AlarmLog.add(ctx, "NOT YET, ${hoursText(minutes)}: " + a.title, AlarmLog.group(a))
            AlarmLogic.notDone(a, now, usual, minutes)
        }
    }

    private fun putOff(ctx: Context, which: (Alarm) -> Boolean, change: (Alarm, Long) -> Alarm) = synchronized(lock) {
        val s = AlarmStore(ctx)
        val now = System.currentTimeMillis()
        s.save(s.load().map { if (it.ringing && which(it)) change(it, now) else it })
    }

    // ---------- Android side ----------

    /** Makes Android's alarms match the saved list. Safe to call at any time, from any thread. */
    fun sync(context: Context) {
        val ctx = context.applicationContext ?: context
        val missed: List<Alarm>
        val asked: List<Alarm>
        synchronized(lock) {
            val s = AlarmStore(ctx)
            val now = System.currentTimeMillis()
            followTimeZone(ctx, s)
            val all = s.load()
            val finished = AlarmLogic.goneNights(all, s.doneTimes(), now)
            val (stale, rest) = all.partition { it.source == Alarm.SOURCE_PLAN && it.group in finished }
            val live = UpCheck.ask(rest, now, Prefs(ctx).answerMinutes * AlarmLogic.MINUTE, late(ctx))
            asked = if (live == rest) emptyList() else UpCheck.asked(live)
            if (stale.isNotEmpty() || asked.isNotEmpty()) s.save(live)
            // A list on screen is drawn again without them.
            if (stale.isNotEmpty()) ctx.sendBroadcast(Intent(AlarmService.ACTION_UPDATE).setPackage(ctx.packageName))
            val split = AlarmLogic.splitMissed(live, now, AlarmService.running, late(ctx))
            missed = split.missed
            var keep = split.keep
            if (missed.isNotEmpty()) {
                keep = keep + missed.mapNotNull { AlarmLogic.nextRepeat(it, now) } +
                    // One of his own that was missed stays in the list, switched off, like one that rang.
                    missed.filter { AlarmLogic.staysWhenDone(it) }.map { AlarmLogic.spent(it) }
                s.save(keep)
                s.addDone(missed.map { it.id }, now)
            }

            val wanted = AlarmLogic.toRegister(keep)
            val wantedIds = wanted.mapTo(HashSet()) { it.id }
            for (id in s.registered) {
                if (id in wantedIds) continue
                val old = PendingIntent.getForegroundService(
                    ctx, 0, ringIntent(ctx, id), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                if (old != null) {
                    am(ctx).cancel(old)
                    old.cancel()
                }
            }
            // Saved before registering: a crash in between can only leave an extra id, never a lost alarm.
            s.registered = wantedIds
            for (a in wanted) {
                // An overdue alarm (phone was off) is registered in the past, so Android fires it at once.
                clock(ctx, a.fireAt, PendingIntent.getForegroundService(ctx, 0, ringIntent(ctx, a.id), UPDATE))
            }

            val guard = AlarmLogic.guardTime(keep, now)
            if (guard != null) clock(ctx, guard, guardPending(ctx)) else am(ctx).cancel(guardPending(ctx))

            // Only to tidy the list, so it neither wakes the phone nor shows as an alarm.
            val gone = AlarmLogic.nextGone(keep, s.doneTimes(), now)
            val gonePending = PendingIntent.getBroadcast(ctx, 11, Intent(ctx, GuardReceiver::class.java), UPDATE)
            if (gone != null) am(ctx).set(AlarmManager.RTC, gone, gonePending) else am(ctx).cancel(gonePending)

            val ask = UpCheck.nextAsk(keep)
            val askPending = UpCheck.pending(ctx, CheckReceiver.ASK)
            if (ask != null) clock(ctx, ask, askPending) else am(ctx).cancel(askPending)

            // An alarm was ringing when the phone or app died: start it again.
            if (keep.any { it.ringing } && !AlarmService.running) startHeartbeat(ctx, 1_000L)
        }
        // One that only waited for his answer has rung before.
        val told = missed.filter { !UpCheck.waits(it) }
        for (a in told) AlarmLog.add(ctx, "MISSED (phone was off or app was stopped): " + a.title, AlarmLog.group(a))
        if (told.isNotEmpty()) Notices.missed(ctx, told)
        Countdown.update(ctx)
        UpCheck.update(ctx, asked)
        BatteryCheck.update(ctx)
        // Last, so trouble with the lights cannot touch the alarms.
        try {
            LightsAhead.sync(ctx, all(ctx), System.currentTimeMillis())
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Lights not planned: " + t.javaClass.simpleName)
        }
    }

    private fun followTimeZone(ctx: Context, s: AlarmStore) {
        val here = TimeZone.getDefault()
        val before = s.zone
        if (before == here.id) return
        if (before.isEmpty()) {
            s.save(s.load(), here.id)
            return
        }
        s.save(AlarmLogic.rezone(s.load(), TimeZone.getTimeZone(before), here), here.id)
        AlarmLog.add(ctx, "Time zone changed to " + here.id + ", alarms keep their clock times")
    }

    /** For background threads: a problem here is logged, never a crash that could cut off an alarm. */
    fun syncSafely(ctx: Context) {
        try {
            sync(ctx)
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Error setting alarms: " + t.javaClass.simpleName + ": " + t.message)
        }
    }

    fun startHeartbeat(ctx: Context, delay: Long = HEARTBEAT_MS) =
        clock(ctx, System.currentTimeMillis() + delay, heartbeatPending(ctx))

    fun stopHeartbeat(ctx: Context) = am(ctx).cancel(heartbeatPending(ctx))

    /** Rings a test alarm through exactly the same path as a real one. */
    fun scheduleTest(ctx: Context, seconds: Int) {
        val at = System.currentTimeMillis() + seconds * 1000L
        put(
            ctx, Alarm(
                "test_$at", Alarm.SOURCE_TEST, "Test alarm",
                "If you can see and hear this, it works", at, at
            )
        )
    }
}
