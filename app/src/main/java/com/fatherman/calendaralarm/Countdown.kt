package com.fatherman.calendaralarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The time left until the next step of the night: get in bed, then sleep time, then WAKE UP NOW, or what he picked. */
object Countdown {
    private const val CHANNEL = "night_count"
    private const val ID = 45

    /** The alarm to count down to: the first one still to come, of the first night, that is of a kind he picked. */
    internal fun next(alarms: List<Alarm>, now: Long, kinds: (String) -> Set<String>): Alarm? {
        val night = alarms.filter {
            // A snoozed one has had its time.
            it.source == Alarm.SOURCE_PLAN && it.enabled && !it.ringing && it.snoozeCount == 0 && it.fireAt > now + 1000L
        }.sortedBy { it.fireAt }
        val first = night.firstOrNull() ?: return null
        val picked = kinds(first.group)
        return night.firstOrNull { it.group == first.group && it.role in picked }
    }

    /** Shows, plans or removes the countdown to match the alarms. Safe to call at any time. */
    fun update(ctx: Context) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val am = ctx.getSystemService(AlarmManager::class.java)
            val again = PendingIntent.getBroadcast(
                ctx, 45, Intent(ctx, CountdownReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val now = System.currentTimeMillis()
            val alarms = AlarmStore(ctx).load()
            val next = next(alarms, now) { group ->
                // The loadout noted when the night was set; an older night goes by the current one.
                val noted = Prefs(ctx).countNight.split('|').takeIf { it.size == 3 && it[0] == group }
                (Loadouts.all(ctx).firstOrNull { it.id == noted?.get(2) } ?: Loadouts.current(ctx)).countTo
            }
            if (next == null) {
                am.cancel(again)
                nm.cancel(ID)
                return
            }
            // Its turn is over then, whether or not the alarm itself comes through here.
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fireAt + 1_500L, again)
            val channel = NotificationChannel(CHANNEL, "Night countdown", NotificationManager.IMPORTANCE_DEFAULT)
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(channel)
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            // Its own layout, so the ticking time can be the big line.
            val view = RemoteViews(ctx.packageName, R.layout.countdown)
            view.setTextViewText(R.id.count_title, "Time left until " + next.title)
            view.setChronometerCountDown(R.id.count_time, true)
            view.setChronometer(R.id.count_time, SystemClock.elapsedRealtime() + (next.fireAt - now), null, true)
            view.setTextViewText(R.id.count_at, "(rings at " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(next.fireAt)) + ")")
            nm.notify(
                ID, Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Time left until " + next.title)
                    .setStyle(Notification.DecoratedCustomViewStyle())
                    .setCustomContentView(view)
                    .setCustomBigContentView(view)
                    .setContentIntent(open)
                    .setShowWhen(false)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    // Android lets it be swiped away, so it is put back when that happens.
                    .setDeleteIntent(again)
                    .setTimeoutAfter(next.fireAt - now)
                    .build()
            )
        } catch (_: Throwable) {
        }
    }
}

class CountdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = Countdown.update(context)
}
