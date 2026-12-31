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
    /** Used once the alarm screen is up: no banner, no sound. */
    const val CHANNEL_SHOWN = "alarms_shown"
    /** The heads-up; ChimeService makes its sound. */
    const val CHANNEL_CHIME = "headsup_buzz"
    private const val CHANNEL_NOTICE = "notices"
    private const val ID_MISSED = 43
    private const val ID_HEALTH = 44
    private const val CHANNEL_HEADS_UP = "headsup"
    private const val CHANNEL_TIMER = "timer_line"

    /** A countdown that stays at the top of the notifications while a timer runs; swiped away, it comes back. */
    fun timer(ctx: Context, id: String, name: String, endsAt: Long, paused: Long = -1L) {
        postTimer(ctx, id, name, endsAt, paused, System.currentTimeMillis() - 1_000L)
        orderTimers(ctx)
        // The notice of the next alarm is sent after them, so it stays above every timer.
        Countdown.update(ctx)
    }

    /** One timer's notice as [timerOrder] takes it: running ones have [endsAt], paused ones [paused]. */
    internal class Running(val id: String, val name: String, val endsAt: Long, val paused: Long = -1L)

    /** Top to bottom: the one that goes off soonest first, paused ones under all running ones. */
    internal fun timerOrder(list: List<Running>): List<Running> =
        list.sortedWith(compareBy<Running> { it.paused >= 0 }.thenBy { if (it.paused >= 0) it.paused else it.endsAt })

    /** The phone puts the notice with the later "when" higher, so all are sent again with theirs counting down in order. */
    private fun orderTimers(ctx: Context) {
        try {
            val now = System.currentTimeMillis()
            val running = AlarmEngine.all(ctx)
                .filter { it.source == Alarm.SOURCE_TIMER && !it.ringing && it.fireAt > now && it.ring?.countdown != false }
                .map { Running(it.id, it.title, it.fireAt) }
            val held = TimerScreen.paused(ctx).filter { TimerScreen.counts(ctx, it.key) }.map { Running(it.key, "", 0L, it.value) }
            val list = timerOrder(running + held)
            if (list.size < 2) return
            list.forEachIndexed { i, t -> postTimer(ctx, t.id, t.name, t.endsAt, t.paused, now - 1_000L * (i + 1)) }
        } catch (_: Throwable) {
        }
    }

    private fun postTimer(ctx: Context, id: String, name: String, endsAt: Long, paused: Long, place: Long) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(CHANNEL_TIMER, "Running timers", NotificationManager.IMPORTANCE_DEFAULT)
            channel.setSound(null, null)
            channel.enableVibration(false)
            channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            quietly(nm, channel, "timer", "timer_live")
            // Android lets any notification be swiped away, so this one is put back when that happens.
            val back = PendingIntent.getBroadcast(
                ctx, 6, Intent(ctx, TimerNoticeReceiver::class.java)
                    .setData(android.net.Uri.Builder().scheme("calalarm").authority("timer").appendPath(id).build())
                    .putExtra(TimerNoticeReceiver.EXTRA_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val open = MainActivity.opening(ctx, 61, MainActivity.TIMER)
            val (called, total) = TimerScreen.titleOf(ctx, id, name)
            val title = (called + "  " + total).trim()
            // Its own layout: what was set, under it, large, the time left, and the two buttons beside them.
            fun press(action: String) = PendingIntent.getBroadcast(
                ctx, 6, Intent(ctx, TimerNoticeReceiver::class.java).setAction(action).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                    .setData(android.net.Uri.Builder().scheme("calalarm").authority("timer").appendPath(id).build())
                    .putExtra(TimerNoticeReceiver.EXTRA_ID, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val held = paused >= 0
            val night = ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val view = android.widget.RemoteViews(ctx.packageName, R.layout.timer_notice)
            // The name stands out; the time it was set to keeps the layout's own faint gray.
            val words = android.text.SpannableString(if (held) title + " \u00B7 paused" else title)
            words.setSpan(android.text.style.ForegroundColorSpan(if (night) -1 else -0x1000000), 0, called.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            view.setTextViewText(R.id.timer_title, words)
            view.setChronometerCountDown(R.id.timer_time, true)
            val ms = if (held) paused else endsAt - System.currentTimeMillis()
            view.setChronometer(R.id.timer_time, android.os.SystemClock.elapsedRealtime() + ms, null, !held)
            view.setImageViewResource(R.id.timer_pause, if (held) R.drawable.ic_play else R.drawable.ic_pause)
            view.setContentDescription(R.id.timer_pause, if (held) "Resume" else "Pause")
            for (button in intArrayOf(R.id.timer_pause, R.id.timer_cancel))
                view.setInt(button, "setColorFilter", if (night) -1 else -0x1000000)
            view.setOnClickPendingIntent(R.id.timer_pause, press(if (held) TimerNoticeReceiver.RESUME else TimerNoticeReceiver.PAUSE))
            // The first tap makes it red, the second one cancels, as in the app.
            if (TimerNoticeReceiver.asks(id)) {
                view.setInt(R.id.timer_cancel, "setBackgroundResource", R.drawable.notice_button_sure)
                view.setInt(R.id.timer_cancel, "setColorFilter", -1)
                view.setContentDescription(R.id.timer_cancel, "Confirm: cancel timer")
            }
            view.setOnClickPendingIntent(R.id.timer_cancel, press(if (TimerNoticeReceiver.asks(id)) TimerNoticeReceiver.SURE else TimerNoticeReceiver.CANCEL))
            nm.notify(
                id, 0, Notification.Builder(ctx, CHANNEL_TIMER)
                    .appIcon(ctx)
                    .setContentTitle(title)
                    .setStyle(Notification.DecoratedCustomViewStyle())
                    // No opened form, so the phone has nothing to offer an arrow for.
                    .setCustomContentView(view)
                    .setContentIntent(open)
                    .setWhen(place)
                    .setShowWhen(false)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setDeleteIntent(back)
                    // Paused it stays. A long time, not none, so that the end it had while running is replaced.
                    .setTimeoutAfter(if (held) 30L * 24 * 3600 * 1000 else maxOf(ms, 1L))
                    .build()
            )
        } catch (_: Throwable) {
        }
    }

    fun clearTimer(ctx: Context, id: String) = ctx.getSystemService(NotificationManager::class.java).cancel(id, 0)

    /**
     * Makes a channel for a notice that only shows how something is going: it puts no dot or number on the app's icon.
     * Android keeps a channel as it was first made, so the [old] ones are taken away.
     */
    fun quietly(nm: NotificationManager, channel: NotificationChannel, vararg old: String) {
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
        for (id in old) try {
            nm.deleteNotificationChannel(id)
        } catch (_: Throwable) {
            // Still in use by a running service; the next time then.
        }
    }

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val alarm = NotificationChannel(CHANNEL_ALARM, "Alarms", NotificationManager.IMPORTANCE_HIGH)
        alarm.description = "Shows the ringing alarm"
        alarm.setSound(null, null)
        alarm.enableVibration(false)
        alarm.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        alarm.setBypassDnd(true)
        nm.createNotificationChannel(alarm)
        val shown = NotificationChannel(CHANNEL_SHOWN, "Alarm already on screen", NotificationManager.IMPORTANCE_LOW)
        shown.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(shown)
        val chime = NotificationChannel(CHANNEL_CHIME, "Loadout notifications", NotificationManager.IMPORTANCE_HIGH)
        chime.setSound(null, null)
        chime.enableVibration(true)
        chime.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        nm.createNotificationChannel(chime)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_HEADS_UP, "Heads-up before leaving", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_NOTICE, "Missed alarms and problems", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    fun missed(ctx: Context, alarms: List<Alarm>, id: Int = ID_MISSED) {
        val fmt = ClockFormat("h:mm a")
        post(
            ctx, id,
            if (alarms.size == 1) "Missed alarm" else alarms.size.toString() + " missed alarms",
            alarms.joinToString("\n") { fmt.format(Date(it.fireAt)) + " - " + it.title }, alertOnce = false
        )
    }

    /** A normal notification with the phone's notification sound, not a ringing alarm. */
    fun headsUp(ctx: Context, a: Alarm) = post(ctx, ChimeService.noteId(a), a.title, ChimeService.words(a), CHANNEL_HEADS_UP, false)

    /** Warns as soon as a phone setting could stop alarms, and clears itself once fixed. */
    fun health(ctx: Context) {
        // Lights that change in jumps do not stop an alarm.
        fun found() = Health.problems(ctx) - Health.extras
        var bad = found()
        // Right after an update a permission can look switched off for a moment.
        if (bad.isNotEmpty()) {
            Thread.sleep(4_000L)
            bad = found()
        }
        if (bad.isEmpty()) {
            ctx.getSystemService(NotificationManager::class.java).cancel(ID_HEALTH)
            return
        }
        post(ctx, ID_HEALTH, "Alarms may not ring", "Tap to fix: " + bad.joinToString(", ") { it.problem })
    }

    private fun post(ctx: Context, id: Int, title: String, text: String, channel: String = CHANNEL_NOTICE, alertOnce: Boolean = true) {
        try {
            createChannels(ctx)
            val open = MainActivity.opening(ctx)
            ctx.getSystemService(NotificationManager::class.java).notify(
                id, Notification.Builder(ctx, channel)
                    .appIcon(ctx)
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
