package com.fatherman.calendaralarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Notices {
    const val CHANNEL_ALARM = "alarms"
    private const val CHANNEL_NOTICE = "notices"
    private const val ID_MISSED = 43
    private const val ID_HEALTH = 44
    private const val CHANNEL_HEADS_UP = "headsup"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val alarm = NotificationChannel(CHANNEL_ALARM, "Alarms", NotificationManager.IMPORTANCE_HIGH)
        alarm.description = "Shows the ringing alarm"
        alarm.setSound(null, null)
        alarm.enableVibration(false)
        alarm.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        alarm.setBypassDnd(true)
        nm.createNotificationChannel(alarm)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_HEADS_UP, "Heads-up before leaving", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NOTICE, "Missed alarms and problems", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun missed(ctx: Context, alarms: List<Alarm>) {
        val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
        post(
            ctx, ID_MISSED,
            if (alarms.size == 1) "Missed alarm" else alarms.size.toString() + " missed alarms",
            alarms.joinToString("\n") { fmt.format(Date(it.fireAt)) + " - " + it.title }, alertOnce = false
        )
    }

    /** A normal notification with the phone's notification sound, not a ringing alarm. */
    fun headsUp(ctx: Context, a: Alarm) = post(ctx, 1000 + (a.role.hashCode() and 0xff), a.title, a.label, CHANNEL_HEADS_UP, false)

    /** Warns as soon as a phone setting could stop alarms, and clears itself once fixed. */
    fun health(ctx: Context) {
        val bad = Health.problems(ctx)
        if (bad.isEmpty()) {
            ctx.getSystemService(NotificationManager::class.java).cancel(ID_HEALTH)
            return
        }
        post(ctx, ID_HEALTH, "Alarms may not ring", "Tap to fix: " + bad.joinToString(", ") { it.label })
    }

    private fun post(ctx: Context, id: Int, title: String, text: String, channel: String = CHANNEL_NOTICE, alertOnce: Boolean = true) {
        try {
            createChannels(ctx)
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            ctx.getSystemService(NotificationManager::class.java).notify(
                id, Notification.Builder(ctx, channel)
                    .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .setOnlyAlertOnce(alertOnce)
                    .build()
            )
        } catch (_: Throwable) {
        }
    }
}
