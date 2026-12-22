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

    fun add(ctx: Context, text: String) {
        Log.i("AlarmCore", text)
        synchronized(lock) {
            try {
                val f = file(ctx)
                val stamp = SimpleDateFormat("MMM d, h:mm:ss a", Locale.US).format(Date())
                f.appendText(stamp + " - " + text.replace('\n', ' ') + "\n")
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
