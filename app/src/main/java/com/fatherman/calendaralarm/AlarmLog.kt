package com.fatherman.calendaralarm

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A short history of what every alarm did, so a missed one can be explained. */
object AlarmLog {
    private const val MAX_LINES = 300
    private val lock = Any()

    private fun file(ctx: Context) = File(Storage.ctx(ctx).filesDir, "alarm_log.txt")

    /** One line of the log; [group] names the set of alarms it belongs to, "" for the rest. */
    class Line(val day: String, val time: String, val text: String, val group: String)

    /** What a line about [a] is filed under. */
    fun group(a: Alarm): String = when {
        a.source == Alarm.SOURCE_PLAN -> "Wake-up " + SimpleDateFormat("MMM d", Locale.US).format(Date(planDay(a)))
        a.source == Alarm.SOURCE_TIMER -> "Timers"
        a.role == Planner.TOMORROW -> a.title
        a.source == Alarm.SOURCE_CALENDAR -> "Calendar: " + a.title
        else -> a.title
    }

    private fun planDay(a: Alarm): Long = try {
        SimpleDateFormat("yyyy-M-d", Locale.US).parse(a.group.removePrefix("plan:").substringBefore('#'))!!.time
    } catch (_: Throwable) {
        a.fireAt
    }

    fun parse(line: String): Line {
        val tab = line.indexOf('\t')
        val body = if (tab < 0) line else line.substring(0, tab)
        val stamp = body.substringBefore(" - ", "")
        return Line(
            stamp.substringBefore(", ").ifEmpty { "Earlier" }, stamp.substringAfter(", ", ""),
            body.substringAfter(" - "), if (tab < 0) "" else line.substring(tab + 1)
        )
    }

    fun add(ctx: Context, text: String, group: String = "") {
        Log.i("AlarmCore", text)
        synchronized(lock) {
            try {
                val f = file(ctx)
                val stamp = SimpleDateFormat("MMM d, h:mm:ss a", Locale.US).format(Date())
                val tag = if (group.isEmpty()) "" else "\t" + group.replace('\n', ' ').replace('\t', ' ')
                f.appendText(stamp + " - " + text.replace('\n', ' ').replace('\t', ' ') + tag + "\n")
                if (f.length() > 60_000) {
                    f.writeText(f.readLines().takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** Newest first. */
    fun read(ctx: Context, count: Int): List<String> = synchronized(lock) {
        try {
            file(ctx).readLines().takeLast(count).reversed()
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
