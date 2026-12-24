package com.fatherman.calendaralarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The time left until WAKE UP NOW, shown from sleep time on. */
object Countdown {
    private const val CHANNEL = "night_count"
    private const val ID = 45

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
            val wake = AlarmStore(ctx).load()
                .filter { it.role == Planner.WAKE_FINAL && it.enabled && !it.ringing && it.fireAt > now + 1000L }
                .minByOrNull { it.fireAt }
            // What was noted when the night was set; an older night is worked out from the current loadout.
            val noted = Prefs(ctx).countNight.split('|').takeIf { it.size == 3 && it[0] == wake?.group }
            val l = Loadouts.all(ctx).firstOrNull { it.id == noted?.get(2) } ?: Loadouts.current(ctx)
            if (wake == null || !l.countdown) {
                am.cancel(again)
                nm.cancel(ID)
                return
            }
            val bedAt = noted?.get(1)?.toLongOrNull() ?: (wake.fireAt - (l.sleep + l.warnGaps.sum()) * AlarmLogic.MINUTE)
            if (now < bedAt) {
                nm.cancel(ID)
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, bedAt, again)
                return
            }
            val channel = NotificationChannel(CHANNEL, "Countdown to wake-up", NotificationManager.IMPORTANCE_DEFAULT)
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(channel)
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val live = android.os.Bundle()
            live.putBoolean("android.requestPromotedOngoing", true)
            nm.notify(
                ID, Notification.Builder(ctx, CHANNEL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Time left until " + wake.title)
                    .setContentText("Rings at " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(wake.fireAt)))
                    .setContentIntent(open)
                    .setWhen(wake.fireAt)
                    .setShowWhen(true)
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    // Android lets it be swiped away, so it is put back when that happens.
                    .setDeleteIntent(again)
                    .addExtras(live)
                    .setTimeoutAfter(wake.fireAt - now)
                    .build()
            )
        } catch (_: Throwable) {
        }
    }
}

class CountdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = Countdown.update(context)
}
