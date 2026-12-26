package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Sets alarms again after a restart, an app update, or a time or time zone change. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                when (intent?.action) {
                    Intent.ACTION_LOCKED_BOOT_COMPLETED -> AlarmLog.add(appContext, "Phone restarted, alarms set again")
                    Intent.ACTION_MY_PACKAGE_REPLACED -> AlarmLog.add(appContext, "App updated, alarms set again")
                }
                // Saved alarms first: this works even before the first unlock after a restart.
                AlarmEngine.syncSafely(appContext)
                UpCheck.afterRestart(appContext)
                // A restart or an update takes the running timers' countdowns away.
                val now = System.currentTimeMillis()
                for (t in AlarmEngine.all(appContext)) if (t.source == Alarm.SOURCE_TIMER && !t.ringing && t.fireAt > now && t.ring?.countdown != false) Notices.timer(appContext, t.id, t.title, t.fireAt)
                for ((id, left) in TimerScreen.paused(appContext)) if (TimerScreen.counts(appContext, id)) Notices.timer(appContext, id, "", 0L, left)
                if (Storage.isUnlocked(appContext)) {
                    Storage.migrate(appContext)
                    CalendarJobService.arm(appContext)
                    if (Scheduler.hasCalendarPermission(appContext)) Scheduler.refresh(appContext)
                }
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }.start()
    }
}
