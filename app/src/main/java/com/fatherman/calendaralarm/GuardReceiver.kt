package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The backup check, 30 seconds after each alarm. If that alarm did not ring, sync fires it again. */
class GuardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val now = System.currentTimeMillis()
        val late = AlarmEngine.all(context).filter { !it.ringing && it.fireAt < now - 10_000L }
        for (a in late) AlarmLog.add(context, "BACKUP used, first try did not ring: " + a.title)
        AlarmEngine.sync(context)
    }
}
