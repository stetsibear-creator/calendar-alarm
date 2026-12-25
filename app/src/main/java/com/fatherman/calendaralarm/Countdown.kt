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
    private const val CHANNEL = "night_top"
    internal const val ID = 45
    /** Notification.FLAG_PROMOTED_ONGOING, whose name is only in newer Android kits: the phone took it as a live one. */
    private const val PINNED = 0x00040000

    /**
     * Whether the phone lets this be a live notice, which it keeps above all others. Samsung refuses that unless
     * "Live notifications for all apps" is on. Null until tried.
     */
    @Volatile
    private var live: Boolean? = null
    private val hand by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

    private fun tryLive() = android.os.Build.VERSION.SDK_INT >= 36 && live != false

    /** He may have changed that switch since. */
    fun retry(ctx: Context) {
        if (live != false || android.os.Build.VERSION.SDK_INT < 36) return
        live = null
        update(ctx)
    }

    /** Looks at what the phone made of it. Refused, it gets his own layout back. */
    internal fun check(ctx: Context) {
        if (!tryLive()) return
        val app = ctx.applicationContext
        hand.removeCallbacksAndMessages(null)
        hand.postDelayed({
            try {
                val sent = app.getSystemService(NotificationManager::class.java).activeNotifications
                    .firstOrNull { it.id == ID && it.tag == null }?.notification
                if (sent != null) {
                    live = sent.flags and PINNED != 0
                    if (live == false) update(app)
                }
            } catch (_: Throwable) {
            }
        }, 800L)
    }

    /** The alarm to count down to: the first one still to come, of the first night, that is of a kind he picked. */
    internal fun next(alarms: List<Alarm>, now: Long, kinds: (String) -> Set<String>): Alarm? {
        val night = alarms.filter {
            // A snoozed one has had its time.
            it.source == Alarm.SOURCE_PLAN && it.enabled && !it.ringing && it.snoozeCount == 0 && it.fireAt > now + 1000L
        }.sortedBy { it.fireAt }
        val first = night.firstOrNull() ?: return null
        val picked = kinds(first.group)
        val mine = night.filter { it.group == first.group }
        // Nights set until build 68 do not have it noted in the alarms.
        return mine.firstOrNull { it.count } ?: if (alarms.any { it.group == first.group && it.count }) null else mine.firstOrNull { it.role in picked }
    }

    /** Shows, plans or removes the countdown to match the alarms. Safe to call at any time. */
    fun update(ctx: Context) {
        try {
            val n = build(ctx, true)
            if (n == null) {
                // One that is only starting finds out by itself; stopping it before its notice is up would end the app.
                if (CountdownService.running) ctx.stopService(Intent(ctx, CountdownService::class.java))
                ctx.getSystemService(NotificationManager::class.java).cancel(ID)
            } else if (CountdownService.running) {
                ctx.getSystemService(NotificationManager::class.java).notify(ID, n)
                check(ctx)
            }
            else show(ctx)
        } catch (_: Throwable) {
        }
    }

    /** Android keeps only a colored notice of a running service at the very top. If it refuses the service, a plain notice is shown. */
    private fun show(ctx: Context) {
        val i = Intent(ctx, CountdownService::class.java)
        try {
            // Tried first, because a late service started the other way ends the whole app.
            ctx.startService(i)
        } catch (_: Throwable) {
            try {
                ctx.startForegroundService(i)
            } catch (_: Throwable) {
                plain(ctx)
            }
        }
    }

    internal fun plain(ctx: Context) {
        build(ctx, false)?.let { ctx.getSystemService(NotificationManager::class.java).notify(ID, it) }
    }

    /** For a service that has nothing to show after all. */
    internal fun nothing(ctx: Context): Notification {
        channel(ctx)
        return Notification.Builder(ctx, CHANNEL).appIcon(ctx).build()
    }

    private fun channel(ctx: Context) {
        val channel = NotificationChannel(CHANNEL, "Night countdown", NotificationManager.IMPORTANCE_HIGH)
        channel.setSound(null, null)
        channel.enableVibration(false)
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        Notices.quietly(ctx.getSystemService(NotificationManager::class.java), channel, "night_count", "night_line")
    }

    /** The notice as it should be now, or null for none. Also plans the next change. [colored] only works for a running service. */
    internal fun build(ctx: Context, colored: Boolean): Notification? {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val again = PendingIntent.getBroadcast(
            ctx, 45, Intent(ctx, CountdownReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val now = System.currentTimeMillis()
        val alarms = AlarmStore(ctx).load()
        val next = next(alarms, now) { group ->
            // The loadout noted when the night was set; an older night goes by the current one.
            val noted = Prefs(ctx).nightLoadout(group)
            (Loadouts.all(ctx).firstOrNull { it.id == noted } ?: Loadouts.current(ctx)).steps.filter { it.count }.map { it.role }.toSet()
        }
        if (next == null) {
            am.cancel(again)
            return null
        }
        // Its turn is over then, whether or not the alarm itself comes through here.
        am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.fireAt + 1_500L, again)
        channel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        if (colored && tryLive()) return pinned(ctx, next, now, open, again)
        // Its own layout, so the ticking time can be the big line.
        val view = RemoteViews(ctx.packageName, R.layout.countdown)
        view.setTextViewText(R.id.count_title, "Time left until " + next.title)
        view.setChronometerCountDown(R.id.count_time, true)
        view.setChronometer(R.id.count_time, SystemClock.elapsedRealtime() + (next.fireAt - now), null, true)
        view.setTextViewText(R.id.count_at, "(rings at " + ClockFormat("h:mm a").format(Date(next.fireAt)) + ")")
        if (colored) {
            val color = IconList.tints[IconList.color(Prefs(ctx).iconIndex.coerceIn(0, IconList.images.size - 1))]
            val ink = Theme.ink(color)
            for (id in intArrayOf(R.id.count_title, R.id.count_time, R.id.count_at)) view.setTextColor(id, ink)
        }
        return Notification.Builder(ctx, CHANNEL)
            .appIcon(ctx)
            .setColorized(colored)
            .setContentTitle("Time left until " + next.title)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(view)
            .setCustomBigContentView(view)
            .setContentIntent(open)
            // The newest stands highest among its kind, and this one is sent again and again.
            .setWhen(now)
            .setShowWhen(false)
            .quiet()
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            // Android lets it be swiped away, so it is put back when that happens.
            .setDeleteIntent(again)
            .setTimeoutAfter(next.fireAt - now)
            .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }

    /** Important enough for the top, but it never pops up: only a group's summary may, and there is none. */
    private fun Notification.Builder.quiet() = setGroup("night").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)

    /** What Android asks of a live notice: no layout or background of its own. Its minutes are right because it is sent again and again. */
    private fun pinned(ctx: Context, next: Alarm, now: Long, open: PendingIntent, again: PendingIntent): Notification {
        val minutes = ((next.fireAt - now + 59_999L) / 60_000L).toInt()
        return Notification.Builder(ctx, CHANNEL)
            .appIcon(ctx)
            .setContentTitle(hoursText(minutes) + " until " + next.title)
            .setContentText("Rings at " + ClockFormat("h:mm a").format(Date(next.fireAt)))
            .setContentIntent(open)
            .setWhen(next.fireAt)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .quiet()
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setDeleteIntent(again)
            .setTimeoutAfter(next.fireAt - now)
            .addExtras(android.os.Bundle().also { it.putBoolean("android.requestPromotedOngoing", true) })
            .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()
    }
}

class CountdownReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = Countdown.update(context)
}

/** Does nothing but hold the countdown's notice, which Android then keeps at the top. */
class CountdownService : android.app.Service() {
    companion object {
        @Volatile
        var running = false
            private set
    }

    override fun onBind(intent: Intent?) = null

    private val hand = android.os.Handler(android.os.Looper.getMainLooper())

    /** Sent again when the screen turns on and with each new minute, so newer notices do not stay above it. */
    private val again = object : Runnable {
        override fun run() {
            hand.removeCallbacks(this)
            if (!getSystemService(android.os.PowerManager::class.java).isInteractive) return
            if (running) Countdown.update(this@CountdownService)
            hand.postDelayed(this, 60_200L - System.currentTimeMillis() % 60_000L)
        }
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) = again.run()
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screen, android.content.IntentFilter(Intent.ACTION_SCREEN_ON).also { it.addAction(Intent.ACTION_USER_PRESENT) })
        hand.postDelayed(again, 60_200L - System.currentTimeMillis() % 60_000L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = try {
            Countdown.build(this, true)
        } catch (_: Throwable) {
            null
        }
        try {
            // Android wants a notice even from a service that ends at once.
            val shown = n ?: Countdown.nothing(this)
            if (android.os.Build.VERSION.SDK_INT >= 34)
                startForeground(Countdown.ID, shown, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(Countdown.ID, shown)
            running = true
            if (n != null) Countdown.check(this)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Countdown not kept at the top: " + t.javaClass.simpleName)
            try {
                Countdown.plain(this)
            } catch (_: Throwable) {
            }
            stopSelf()
            return START_NOT_STICKY
        }
        if (n == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        hand.removeCallbacks(again)
        unregisterReceiver(screen)
        super.onDestroy()
    }
}
