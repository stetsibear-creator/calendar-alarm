package com.fatherman.calendaralarm

import android.app.AlarmManager
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Starts the light changes that go by the clock and not by the ringing itself: done at the alarm, or some minutes after it. */
object LightsAhead {
    /** What the app remembers of a change: [begun], or still to come after its alarm has rung. */
    private class Note(val change: LightTimes.Change, val alarmAt: Long, val begun: Boolean)

    private fun load(ctx: Context): List<Note> = try {
        val a = JSONArray(Prefs(ctx).lightsAhead.ifEmpty { "[]" })
        (0 until a.length()).map { a.getJSONObject(it) }.map {
            Note(
                LightTimes.Change(it.getString("key"), it.getString("scene"), it.getLong("start"), it.getLong("end")),
                it.getLong("alarm"), it.getBoolean("begun")
            )
        }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun save(ctx: Context, list: List<Note>) {
        val a = JSONArray()
        for (n in list) a.put(
            JSONObject().put("key", n.change.key).put("scene", n.change.scene).put("start", n.change.start).put("end", n.change.end)
                .put("alarm", n.alarmAt).put("begun", n.begun)
        )
        Prefs(ctx).lightsAhead = if (list.isEmpty()) "" else a.toString()
    }

    /** How long the change of [r] takes; an old alarm has the length saved with its scene. */
    private fun seconds(ctx: Context, r: Ring) =
        if (r.lightFade >= 0) r.lightFade else (Govee.scenes(ctx).firstOrNull { it.id == r.scene }?.fadeMinutes ?: 0) * 60

    private fun changeOf(ctx: Context, a: Alarm, r: Ring) = LightTimes.change(a, r, seconds(ctx, r))

    /** A wake-up alarm of a group not ticked "Allow away from home". */
    fun homeOnly(ctx: Context, a: Alarm?) = a != null && a.source == Alarm.SOURCE_PLAN && a.group !in Prefs(ctx).awayGroups

    private fun homeOnly(ctx: Context, c: LightTimes.Change) =
        homeOnly(ctx, AlarmEngine.all(ctx).firstOrNull { it.id == c.key.substringBeforeLast('@') })

    /** Started late, it is done in time all the same. */
    private fun begin(ctx: Context, c: LightTimes.Change, now: Long) =
        LightService.start(ctx, c.scene, (minOf(c.end - now, c.end - c.start).coerceAtLeast(0L) / 1000).toInt(), by = true, why = "timed to end with the alarm", homeOnly = homeOnly(ctx, c))

    /** Begins what is due, stops a change whose alarm was switched off, deleted or moved, and has Android wake the app for the next. */
    @Synchronized
    fun sync(ctx: Context, list: List<Alarm>, now: Long) {
        val usual = Prefs(ctx).usualRing()
        val coming = list.filter { it.enabled && !it.ringing && it.fireAt > now && LightTimes.fresh(it) }
            // Already answered, this reminder will not ring.
            .filter { it.role != Planner.TOMORROW || it.fireAt == Prefs(ctx).tomorrowForce || !AlarmEngine.covered(ctx, list, now) }
            .mapNotNull { a -> changeOf(ctx, a, Ring.of(a, usual))?.let { Note(it, a.fireAt, false) } }
        val old = load(ctx)
        val gone = old.filter { it.begun && it.alarmAt > now && it.change.end > now && coming.none { c -> c.change == it.change } }
        if (gone.isNotEmpty()) LightService.stop(ctx)
        var notes = old.filter { it !in gone && (if (it.begun) it.alarmAt > now - AlarmLogic.HOUR else it.change.end > now - 5 * AlarmLogic.MINUTE) }
        val open = (notes.filter { !it.begun } + coming).filter { c -> notes.none { it.begun && it.change.key == c.change.key } }.distinctBy { it.change.key }
        val due = open.filter { it.change.start <= now }
        // The one that started last is the one to see.
        due.maxByOrNull { it.change.start }?.let { begin(ctx, it.change, now) }
        notes = notes.filter { n -> due.none { it.change.key == n.change.key } } + due.map { Note(it.change, it.alarmAt, true) }
        if (notes.isNotEmpty() || old.isNotEmpty()) save(ctx, notes)

        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = UpCheck.pending(ctx, CheckReceiver.LIGHTS)
        val next = open.filter { it.change.start > now }.minOfOrNull { it.change.start }
        // Not as an alarm clock alarm: the lock screen would show its time as the next alarm.
        if (next == null) am.cancel(pending)
        else try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pending)
        }
    }

    /** [a] starts to ring with the settings [r]. */
    @Synchronized
    fun rang(ctx: Context, a: Alarm, r: Ring) {
        if (r.scene.isEmpty() || r.lightWhen == Ring.LIGHTS_DISMISS) return
        val first = LightTimes.fresh(a)
        val c = changeOf(ctx, a, r)
        // A snoozed alarm ringing again goes straight to the full scene.
        if (c == null) return LightService.start(ctx, r.scene, if (a.snoozeCount == 0) r.lightFade else 0, why = if (a.snoozeCount == 0) "alarm " + a.title else "snoozed alarm again " + a.title, homeOnly = homeOnly(ctx, a))
        if (!first) {
            if (r.lightWhen == Ring.LIGHTS_END) LightService.start(ctx, r.scene, 0, why = "alarm again " + a.title, homeOnly = homeOnly(ctx, a))
            return
        }
        val notes = load(ctx)
        if (notes.any { it.begun && it.change.key == c.key }) return
        val now = System.currentTimeMillis()
        val due = c.start <= now
        save(ctx, notes.filter { it.change.key != c.key } + Note(c, a.fireAt, due))
        // Android woke the app too late for it: a short change is still better than a jump.
        if (due && c.end - now < 5_000L && c.end > c.start) LightService.start(
            ctx, c.scene, (minOf(30_000L, c.end - c.start) / 1000).toInt(), why = "late, alarm " + a.title, homeOnly = homeOnly(ctx, a)
        ) else if (due) begin(ctx, c, now)
    }

    /** Step two has the lights now: a change of [a] still to come by the clock is dropped. */
    @Synchronized
    fun took(ctx: Context, a: Alarm) {
        val c = changeOf(ctx, a, Ring.of(a, Prefs(ctx).usualRing())) ?: return
        save(ctx, load(ctx).filter { it.change.key != c.key } + Note(c, a.fireAt, true))
    }

    /** These were turned off: the lights of the last one that waited for it. */
    fun dismissed(ctx: Context, done: List<Alarm>) {
        val usual = Prefs(ctx).usualRing()
        val a = done.filter { !it.quiet && Ring.of(it, usual).let { r -> r.scene.isNotEmpty() && r.lightWhen == Ring.LIGHTS_DISMISS } }
            .maxByOrNull { it.ringingSince } ?: return
        val r = Ring.of(a, usual)
        LightService.start(ctx, r.scene, r.lightFade, why = "dismissed " + a.title, homeOnly = homeOnly(ctx, a))
    }
}
