package com.fatherman.calendaralarm

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.util.Date

/** At bedtime: warns if the battery may be empty before the last wake-up alarm. */
object BatteryCheck {
    private const val CHANNEL = "battery_low"
    private const val NOTIF_ID = 50
    private const val JOB_PLUGGED = 3

    /** Percent that must be left over: old batteries give up before 0. */
    const val RESERVE = 10
    /** Percent an hour a phone that lies there at night loses at most, with room to spare. */
    const val USUAL = 2.0
    private const val MOST = 5.0
    /** A shorter gap between two alarms is not the night's sleep. */
    private const val SLEEP = 3 * AlarmLogic.HOUR
    /** Without an alarm at bedtime, this long before the first alarm. */
    private const val NIGHT = 8 * AlarmLogic.HOUR

    // ---------- rules ----------

    /** When to look at the battery for one [night]: at the last alarm before its longest gap. A time already past means at once. */
    fun checkAt(night: List<Alarm>): Long {
        val times = night.map { it.eventStart }.sorted()
        val gap = times.zipWithNext().maxByOrNull { (a, b) -> b - a }
        return if (gap != null && gap.second - gap.first >= SLEEP) gap.first else times.first() - NIGHT
    }

    /** The last wake-up alarm still to ring, or the night's last alarm if it has none. */
    fun until(night: List<Alarm>, now: Long): Long? {
        val ahead = night.filter { it.enabled && !it.ringing && it.fireAt > now }
        return ahead.filter { it.role == Planner.WAKE || it.role == Planner.WAKE_FINAL }.maxOfOrNull { it.fireAt } ?: ahead.maxOfOrNull { it.fireAt }
    }

    /**
     * Percent an hour to reckon with. The evening's own drain shows a weak battery, but the phone is in use then,
     * so half of it counts. [before] is the level [hours] ago, or -1.
     */
    fun drain(before: Int, level: Int, hours: Double): Double =
        if (before < 0 || hours < 1.0) USUAL else ((before - level) / hours / 2).coerceIn(USUAL, MOST)

    /** The level needed now to last [hours]. */
    fun needed(hours: Double, drain: Double): Int = Math.ceil(hours * drain).toInt() + RESERVE

    fun words(until: Long) = "Plug in your phone, or it may die before " + ClockFormat("h:mm a").format(Date(until)) + "."

    // ---------- the phone's side ----------

    /** Level in percent and whether it is plugged in, or null if the phone does not say. */
    private fun battery(ctx: Context): Pair<Int, Boolean>? {
        val i = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return null
        return level * 100 / scale to (i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0)
    }

    /** Remembers the level when a night is set, to see how fast it falls. */
    fun noteSet(ctx: Context) {
        try {
            val (level, _) = battery(ctx) ?: return
            Prefs(ctx).batterySet = "$level|" + System.currentTimeMillis()
        } catch (_: Throwable) {
        }
    }

    /** Checks what is due, plans the next check and takes away a warning that is over. Safe to call at any time. */
    @Synchronized
    fun update(ctx: Context) {
        try {
            look(ctx)
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Battery check failed: " + t.javaClass.simpleName)
        }
    }

    private fun look(ctx: Context) {
        val prefs = Prefs(ctx)
        val now = System.currentTimeMillis()
        val nights = if (!prefs.batteryWarn) emptyMap() else AlarmEngine.all(ctx).filter { it.source == Alarm.SOURCE_PLAN }
            .groupBy { it.group }.filter { (_, l) -> until(l, now) != null }
        val warned = prefs.batteryWarned
        if (warned.isNotEmpty() && (warned !in nights || battery(ctx)?.second == true)) clear(ctx)

        val seen = prefs.batteryChecked.filterKeys { it in nights }.toMutableMap()
        var next: Long? = null
        for ((group, l) in nights) {
            val at = checkAt(l)
            if ((seen[group] ?: Long.MIN_VALUE) >= at) continue
            // Heard after the bedtime alarm, not under it: a moment later, and again a minute later while it rings.
            val wait = if (at + LATER > now) at + LATER else if (AlarmService.running) now + AlarmLogic.MINUTE else 0L
            if (wait > 0L) next = minOf(next ?: wait, wait)
            else {
                seen[group] = now
                check(ctx, group, l, now)
            }
        }
        if (seen != prefs.batteryChecked) prefs.batteryChecked = seen
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = UpCheck.pending(ctx, CheckReceiver.BATTERY)
        if (next == null) am.cancel(pi) else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
    }

    private const val LATER = 5_000L

    private fun check(ctx: Context, group: String, night: List<Alarm>, now: Long) {
        val until = until(night, now) ?: return
        val (level, plugged) = battery(ctx) ?: return
        val set = Prefs(ctx).batterySet.split('|')
        val hours = (until - now) / AlarmLogic.HOUR.toDouble()
        val since = set.getOrNull(1)?.toLongOrNull()?.let { (now - it) / AlarmLogic.HOUR.toDouble() } ?: 0.0
        val need = needed(hours, drain(set[0].toIntOrNull() ?: -1, level, since))
        AlarmLog.add(ctx, "Battery at bedtime $level%" + if (plugged) ", charging" else ", needs $need%", AlarmLog.group(night[0]))
        if (plugged || level >= need) return
        UpCheck.loudChannel(ctx, CHANNEL, "Low battery at bedtime")
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        ctx.getSystemService(NotificationManager::class.java).notify(
            NOTIF_ID, Notification.Builder(ctx, CHANNEL).appIcon(ctx)
                .setContentTitle("Battery $level%")
                .setContentText(words(until))
                .setStyle(Notification.BigTextStyle().bigText(words(until)))
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(open)
                .setTimeoutAfter(until - now)
                .build()
        )
        Prefs(ctx).batteryWarned = group
        waitForPlug(ctx.applicationContext)
    }

    private var plug: BroadcastReceiver? = null

    /** The first works at once while the app is alive, the second also when Android has stopped it. */
    private fun waitForPlug(app: Context) {
        if (plug == null) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent?) = clear(app)
            }
            app.registerReceiver(r, IntentFilter(Intent.ACTION_POWER_CONNECTED))
            plug = r
        }
        app.getSystemService(JobScheduler::class.java).schedule(
            JobInfo.Builder(JOB_PLUGGED, ComponentName(app, PluggedJob::class.java)).setRequiresCharging(true).build()
        )
    }

    @Synchronized
    internal fun clear(ctx: Context) {
        try {
            Prefs(ctx).batteryWarned = ""
            ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
            plug?.let { ctx.applicationContext.unregisterReceiver(it) }
            plug = null
            ctx.getSystemService(JobScheduler::class.java).cancel(JOB_PLUGGED)
        } catch (_: Throwable) {
        }
    }
}

/** Runs once the phone charges and takes the warning away. */
class PluggedJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        BatteryCheck.clear(applicationContext)
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}
