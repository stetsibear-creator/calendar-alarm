package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reschedules alarms after a reboot, an app update, or a time or time zone change. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                CalendarJobService.arm(appContext)
                if (Scheduler.hasCalendarPermission(appContext)) Scheduler.refresh(appContext)
            } catch (_: Throwable) {
            } finally {
                pending.finish()
            }
        }.start()
    }
}
