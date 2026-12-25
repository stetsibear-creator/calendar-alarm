package com.fatherman.calendaralarm

import android.app.Notification
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Whether the hour of 12:30 AM and 12:30 PM is written as 12 or as 00. */
object Hours {
    @Volatile
    var zero = false

    /** [hour] from 0 to 23, as it is written on a clock with AM and PM. */
    fun word(hour: Int): String = if (hour % 12 == 0) (if (zero) "00" else "12") else (hour % 12).toString()

    fun pattern(p: String, hour: Int) = if (zero && hour % 12 == 0) p.replace("h", "'00'") else p

    /** A clock time that was written down with a 12, such as a line of the alarm log. */
    fun shown(time: String) = if (zero && time.startsWith("12:")) "00" + time.substring(2) else time
}

/** Writes clock times such as "h:mm a" his way. */
class ClockFormat(private val pattern: String) {
    fun format(at: Date): String {
        val c = Calendar.getInstance()
        c.time = at
        return SimpleDateFormat(Hours.pattern(pattern, c.get(Calendar.HOUR_OF_DAY)), Locale.getDefault()).format(at)
    }
}

/** An alarm clock beside the phone's time. The one icon in the notification is the app's own (android:icon in the manifest). */
fun Notification.Builder.appIcon(ctx: Context): Notification.Builder {
    val index = Prefs(ctx).iconIndex.coerceIn(0, IconList.images.size - 1)
    return setSmallIcon(R.drawable.ic_stat1).setColor(IconList.tints[IconList.color(index)])
}
