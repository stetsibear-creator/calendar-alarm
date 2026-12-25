package com.fatherman.calendaralarm

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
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

private var iconMade: Pair<Int, Bitmap>? = null

/**
 * An alarm clock beside the phone's time, and the app icon he picked at the right of the notification. The phone's own
 * picture on the left can't follow his pick, so the manifest makes it a plain dark shape that blends in.
 */
fun Notification.Builder.appIcon(ctx: Context): Notification.Builder {
    val index = Prefs(ctx).iconIndex.coerceIn(0, IconList.images.size - 1)
    setSmallIcon(R.drawable.ic_stat1)
    setColor(IconList.tints[IconList.color(index)])
    // A notification must never fail over its picture.
    try {
        val made = iconMade?.takeIf { it.first == index } ?: run {
            val size = (48 * ctx.resources.displayMetrics.density).toInt()
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val d = ctx.getDrawable(IconList.images[index])!!
            d.setBounds(0, 0, size, size)
            d.draw(Canvas(b))
            (index to b).also { iconMade = it }
        }
        setLargeIcon(made.second)
    } catch (_: Throwable) {
    }
    return this
}
