package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager

/**
 * The backup check, 30 seconds after each alarm. If that alarm did not ring, it is started directly,
 * so a problem with Android's alarm list cannot stop both tries. sync also sets it once more.
 */
class GuardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        // Keeps the phone awake until the alarm service has started and holds its own wake lock.
        context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:guard")?.acquire(20_000L)
        val now = System.currentTimeMillis()
        val late = AlarmEngine.all(context).filter { it.enabled && !it.ringing && it.fireAt < now - 10_000L }
        for (a in late) AlarmLog.add(context, "BACKUP used, first try did not ring: " + a.title, AlarmLog.group(a))
        // sync first: it drops alarms that are far too late, and those must not ring.
        AlarmEngine.syncSafely(context)
        val still = AlarmEngine.all(context).filter { !it.ringing }.mapTo(HashSet()) { it.id }
        for (a in late) if (a.id in still) AlarmEngine.ringDirectly(context, a.id)
    }
}
