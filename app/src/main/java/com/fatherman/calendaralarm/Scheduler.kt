package com.fatherman.calendaralarm

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import java.util.Calendar
import java.util.TimeZone

object Scheduler {
    private const val MAX_ALARMS = 400
    private const val DAY = 24L * 60L * 60L * 1000L
    private val lock = Any()

    private class Planned(
        val fireAt: Long,
        val key: String,
        val title: String,
        val label: String,
        val allDay: Boolean,
        val eventStart: Long
    )

    fun hasCalendarPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    private fun ringIntent(ctx: Context, key: String): Intent =
        Intent(ctx, AlarmService::class.java)
            .setAction(AlarmService.ACTION_RING)
            .setData(Uri.parse("calalarm://alarm/$key"))

    private fun showAppPending(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** Reads the calendar and (re)schedules every upcoming alarm. Safe to call from any thread. */
    fun refresh(context: Context) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        synchronized(lock) {
            try {
                doRefresh(ctx, prefs)
                prefs.lastError = ""
            } catch (t: Throwable) {
                prefs.lastError = (t.javaClass.simpleName + ": " + (t.message ?: ""))
            }
            prefs.lastRefresh = System.currentTimeMillis()
        }
    }

    private fun doRefresh(ctx: Context, prefs: Prefs) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Cancel everything this app scheduled last time.
        for (key in prefs.scheduledKeys) {
            val old = PendingIntent.getForegroundService(
                ctx, 0, ringIntent(ctx, key),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (old != null) {
                am.cancel(old)
                old.cancel()
            }
        }
        prefs.scheduledKeys = emptySet()
        prefs.scheduleSummary = ""

        if (!hasCalendarPermission(ctx)) {
            throw IllegalStateException("Calendar permission is off")
        }

        val planned = plan(ctx, prefs).sortedBy { it.fireAt }.take(MAX_ALARMS)
        val showPi = showAppPending(ctx)
        val keys = HashSet<String>()
        val summary = StringBuilder()
        var lines = 0

        for (p in planned) {
            val intent = ringIntent(ctx, p.key)
                .putExtra(AlarmService.EXTRA_TITLE, p.title)
                .putExtra(AlarmService.EXTRA_LABEL, p.label)
                .putExtra(AlarmService.EXTRA_START, p.eventStart)
                .putExtra(AlarmService.EXTRA_ALL_DAY, p.allDay)
                .putExtra(AlarmService.EXTRA_SNOOZE_COUNT, 0)
            val pi = PendingIntent.getForegroundService(
                ctx, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            am.setAlarmClock(AlarmManager.AlarmClockInfo(p.fireAt, showPi), pi)
            keys.add(p.key)
            if (lines < 60) {
                summary.append(p.fireAt).append('\t')
                    .append(p.title.replace('\t', ' ').replace('\n', ' ')).append('\t')
                    .append(p.label).append('\n')
                lines++
            }
        }
        prefs.scheduledKeys = keys
        prefs.scheduleSummary = summary.toString()
    }

    private fun plan(ctx: Context, prefs: Prefs): List<Planned> {
        val now = System.currentTimeMillis()
        val windowEnd = now + prefs.lookaheadDays * DAY
        val selected = prefs.calendarIds
        val out = ArrayList<Planned>()
        val seen = HashSet<String>()
        val reminderCache = HashMap<Long, List<Int>>()

        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, now - 2 * DAY)
        ContentUris.appendId(builder, windowEnd)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS
        )

        val cursor = ctx.contentResolver.query(builder.build(), projection, null, null, "begin ASC")
            ?: throw IllegalStateException("Could not read the calendar")

        cursor.use { c ->
            while (c.moveToNext()) {
                val eventId = c.getLong(0)
                val begin = c.getLong(1)
                val rawTitle = c.getString(2)
                val title = if (rawTitle.isNullOrBlank()) "(No title)" else rawTitle
                val allDay = c.getInt(3) == 1
                val calId = c.getLong(4).toString()
                val status = c.getInt(5)
                val selfStatus = c.getInt(6)

                // 2 = cancelled event, 2 = you declined the invite.
                if (status == 2 || selfStatus == 2) continue
                if (selected != null && !selected.contains(calId)) continue

                if (allDay) {
                    if (!prefs.allDayEnabled) continue
                    // All-day events are stored as UTC midnight. Read the date, then use the phone's own time zone.
                    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                    utc.timeInMillis = begin
                    val y = utc.get(Calendar.YEAR)
                    val m = utc.get(Calendar.MONTH)
                    val d = utc.get(Calendar.DAY_OF_MONTH)
                    val mins = prefs.allDayMinutes
                    val ringAt = Calendar.getInstance().apply {
                        clear()
                        set(y, m, d, mins / 60, mins % 60, 0)
                    }.timeInMillis
                    val dayStart = Calendar.getInstance().apply {
                        clear()
                        set(y, m, d, 0, 0, 0)
                    }.timeInMillis
                    addPlanned(out, seen, now, windowEnd, eventId, begin, ringAt, title, "All-day event", true, dayStart)
                    if (prefs.allDayUseReminders) {
                        for (min in reminders(ctx, eventId, reminderCache)) {
                            addPlanned(
                                out, seen, now, windowEnd, eventId, begin,
                                dayStart - min * 60_000L, title, "All-day event", true, dayStart
                            )
                        }
                    }
                } else {
                    if (prefs.alarmAtStart) {
                        addPlanned(out, seen, now, windowEnd, eventId, begin, begin, title, "Starting now", false, begin)
                    }
                    if (prefs.useReminders) {
                        for (min in reminders(ctx, eventId, reminderCache)) {
                            val label = if (min == 0) "Starting now" else "Starts in " + describe(min)
                            addPlanned(
                                out, seen, now, windowEnd, eventId, begin,
                                begin - min * 60_000L, title, label, false, begin
                            )
                        }
                    }
                }
            }
        }
        return out
    }

    private fun addPlanned(
        out: MutableList<Planned>, seen: MutableSet<String>, now: Long, windowEnd: Long,
        eventId: Long, begin: Long, fireAt: Long, title: String, label: String,
        allDay: Boolean, eventStart: Long
    ) {
        if (fireAt <= now + 3000L || fireAt > windowEnd) return
        val key = eventId.toString() + "_" + begin + "_" + fireAt
        if (!seen.add(key)) return
        out.add(Planned(fireAt, key, title, label, allDay, eventStart))
    }

    private fun reminders(ctx: Context, eventId: Long, cache: HashMap<Long, List<Int>>): List<Int> {
        val cached = cache[eventId]
        if (cached != null) return cached
        val list = ArrayList<Int>()
        val c = ctx.contentResolver.query(
            CalendarContract.Reminders.CONTENT_URI,
            arrayOf(CalendarContract.Reminders.MINUTES, CalendarContract.Reminders.METHOD),
            CalendarContract.Reminders.EVENT_ID + " = ?",
            arrayOf(eventId.toString()),
            null
        )
        c?.use {
            while (it.moveToNext()) {
                val min = it.getInt(0)
                val method = it.getInt(1)
                // method 0 = default, 1 = alert. Skip email and SMS reminders.
                if (min >= 0 && (method == 0 || method == 1)) list.add(min)
            }
        }
        val result = list.distinct()
        cache[eventId] = result
        return result
    }

    private fun describe(min: Int): String {
        fun plural(n: Int, unit: String) = "$n $unit" + (if (n == 1) "" else "s")
        return when {
            min % 1440 == 0 -> plural(min / 1440, "day")
            min % 60 == 0 -> plural(min / 60, "hour")
            else -> plural(min, "minute")
        }
    }

    /** Rings a test alarm a few seconds from now. Not tracked, so refresh never cancels it. */
    fun scheduleTest(context: Context, seconds: Int) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = System.currentTimeMillis() + seconds * 1000L
        val intent = Intent(ctx, AlarmService::class.java)
            .setAction(AlarmService.ACTION_RING)
            .setData(Uri.parse("calalarm://test/$at"))
            .putExtra(AlarmService.EXTRA_TITLE, "Test alarm")
            .putExtra(AlarmService.EXTRA_LABEL, "If you can see and hear this, it works")
            .putExtra(AlarmService.EXTRA_START, at)
            .putExtra(AlarmService.EXTRA_ALL_DAY, false)
            .putExtra(AlarmService.EXTRA_SNOOZE_COUNT, 0)
        val pi = PendingIntent.getForegroundService(
            ctx, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.setAlarmClock(AlarmManager.AlarmClockInfo(at, showAppPending(ctx)), pi)
    }
}
