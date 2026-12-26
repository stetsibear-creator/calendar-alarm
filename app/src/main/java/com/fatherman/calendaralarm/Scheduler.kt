package com.fatherman.calendaralarm

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import java.util.Calendar
import java.util.TimeZone

object Scheduler {
    private const val MAX_ALARMS = 400
    private const val DAY = 24L * 60L * 60L * 1000L
    private val lock = Any()

    fun hasCalendarPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Reads the calendar and updates its alarms. Safe to call from any thread. */
    fun refresh(context: Context) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        synchronized(lock) {
            try {
                doRefresh(ctx, prefs)
                prefs.lastError = ""
            } catch (t: Throwable) {
                prefs.lastError = (t.javaClass.simpleName + ": " + (t.message ?: ""))
                // A calendar problem must not cost the other alarms their regular re-check.
                AlarmEngine.syncSafely(ctx)
            }
            prefs.lastRefresh = System.currentTimeMillis()
        }
    }

    private fun doRefresh(ctx: Context, prefs: Prefs) {
        // Any failure here throws before the saved alarms are touched, so they keep working.
        if (!hasCalendarPermission(ctx)) throw IllegalStateException("Calendar permission is off")
        try {
            CalendarExtras.keepSeries(prefs, repeating(ctx))
        } catch (_: Throwable) {
            // What was known before stays; the alarms themselves do not depend on it.
        }
        val fresh = plan(ctx, prefs).sortedBy { it.fireAt }.take(MAX_ALARMS)
            .let { CalendarExtras.apply(prefs, it) }
        AlarmEngine.replaceCalendar(ctx, fresh)
    }

    /** Events that repeat, and single dates of them that were changed, each with the event it belongs to. */
    private fun repeating(ctx: Context): Map<String, String> {
        val out = HashMap<String, String>()
        val e = CalendarContract.Events.ORIGINAL_ID
        val rule = CalendarContract.Events.RRULE
        val dates = CalendarContract.Events.RDATE
        val c = ctx.contentResolver.query(
            CalendarContract.Events.CONTENT_URI, arrayOf(CalendarContract.Events._ID, e, rule, dates),
            "$rule IS NOT NULL OR $dates IS NOT NULL OR $e IS NOT NULL", null, null
        ) ?: throw IllegalStateException("Could not read the events")
        c.use {
            while (it.moveToNext()) {
                val main = it.getString(1)
                if (main.isNullOrEmpty() && it.getString(2).isNullOrEmpty() && it.getString(3).isNullOrEmpty()) continue
                out[it.getLong(0).toString()] = if (main.isNullOrEmpty()) it.getLong(0).toString() else main
            }
        }
        return out
    }

    private fun plan(ctx: Context, prefs: Prefs): List<Alarm> {
        val now = System.currentTimeMillis()
        val windowEnd = now + prefs.lookaheadDays * DAY
        val selected = CalendarList.selectedIds(ctx, prefs)
        val out = ArrayList<Alarm>()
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
                if (!selected.contains(calId)) continue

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
                            val label = if (min == 0) "Starting now" else describe(min) + " until event"
                            addPlanned(
                                out, seen, now, windowEnd, eventId, begin,
                                begin - min * 60_000L, title, label, false, begin
                            )
                        }
                    }
                }
            }
        }
        return AlarmLogic.numbered(out, seen)
    }

    private fun addPlanned(
        out: MutableList<Alarm>, seen: MutableSet<String>, now: Long, windowEnd: Long,
        eventId: Long, begin: Long, fireAt: Long, title: String, label: String,
        allDay: Boolean, eventStart: Long
    ) {
        val key = eventId.toString() + "_" + begin + "_" + fireAt
        // Those already over or still far off count too: "2/3" stays right.
        if (!seen.add(key)) return
        if (fireAt <= now - AlarmLogic.CALENDAR_GRACE || fireAt > windowEnd) return
        out.add(Alarm(key, Alarm.SOURCE_CALENDAR, title, label, fireAt, eventStart, allDay))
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
}
