package com.fatherman.calendaralarm

import android.app.AlarmManager
import android.content.Context
import java.util.Date

/** "Notify before": a notification some minutes before an alarm or timer goes off, which leaves once it does. */
object NoticeAhead {
    /** One to come: [key] changes with the alarm's time and with the minutes before it. */
    class Plan(val key: String, val alarm: Alarm, val ring: Ring, val at: Long)

    /** What is to be done now: [due] are sent, [keep] are the keys to remember, [next] is when to look again. */
    class Step(val due: List<Plan>, val keep: Set<String>, val next: Long?)

    fun plan(a: Alarm, usual: Ring, now: Long): Plan? {
        // One that only notifies needs none, and a snoozed one had its own already.
        if (!a.enabled || a.ringing || a.quiet || a.fireAt <= now || !LightTimes.fresh(a)) return null
        val r = Ring.of(a, usual)
        if (!r.ahead) return null
        val at = a.fireAt - r.aheadMin * AlarmLogic.MINUTE
        return Plan(a.id + "|" + a.fireAt + "|" + at, a, r, at)
    }

    /** Only what was [planned] while its time was still ahead is sent: an alarm set for sooner than that needs no notice. */
    fun step(all: List<Plan>, planned: Set<String>, now: Long): Step {
        val (due, ahead) = all.partition { it.at <= now }
        return Step(due.filter { it.key in planned }, ahead.map { it.key }.toSet(), ahead.minOfOrNull { it.at })
    }

    private fun noticeOf(p: Plan) = Alarm(
        "ahead:" + p.alarm.id.replace('@', '_'), Alarm.SOURCE_TIMER, p.alarm.title,
        "Goes off at " + ClockFormat("h:mm a").format(Date(p.alarm.fireAt)), p.at, p.at, quiet = true,
        ring = p.ring.aheadRing ?: p.ring.withAhead(true).aheadRing
    )

    /** Sends what is due, takes back what no longer holds, and has Android wake the app for the next. */
    @Synchronized
    fun sync(ctx: Context, list: List<Alarm>, now: Long) {
        val prefs = Prefs(ctx)
        val usual = prefs.usualRing()
        val all = list.mapNotNull { plan(it, usual, now) }
            // Already answered, this reminder will not ring.
            .filter { it.alarm.role != Planner.TOMORROW || !AlarmEngine.handled(ctx, list, it.alarm.fireAt) }
        // A line for each: "p" and the key while it waits, "s", the number of the notification and the key once it was sent.
        val lines = prefs.noticesAhead.split('\n').filter { it.length > 1 }
        val step = step(all, lines.filter { it[0] == 'p' }.map { it.drop(1) }.toSet(), now)
        val alive = all.map { it.key }.toSet()
        val (still, over) = lines.filter { it[0] == 's' }.partition { it.substringAfter(' ') in alive }
        val sent = step.due.map { "s" + ChimeService.noteId(noticeOf(it)) + " " + it.key }
        val new = (step.keep.map { "p$it" } + still + sent).joinToString("\n")
        // Written first, so a notification can't come twice.
        if (new != prefs.noticesAhead) prefs.noticesAhead = new
        for (s in over) s.drop(1).substringBefore(' ').toIntOrNull()?.let { ChimeService.clear(ctx, it) }
        for (p in step.due) {
            AlarmLog.add(ctx, "NOTIFIED before: " + p.alarm.title, AlarmLog.group(p.alarm))
            ChimeService.start(ctx, noticeOf(p))
        }
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = UpCheck.pending(ctx, CheckReceiver.NOTICE)
        // Not as an alarm clock alarm: the lock screen would show its time as the next alarm.
        if (step.next == null) am.cancel(pending)
        else try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, step.next, pending)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, step.next, pending)
        }
    }
}
