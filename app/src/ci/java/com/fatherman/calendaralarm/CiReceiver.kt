package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CiReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getStringExtra("do")) {
            "add" -> {
                val at = System.currentTimeMillis() + intent.getIntExtra("s", 10) * 1000L
                val id = intent.getStringExtra("id") ?: "ci"
                AlarmEngine.put(context, Alarm(id, Alarm.SOURCE_TEST, id, "CI alarm", at, at))
            }
            "dismiss" -> context.startService(
                Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_DISMISS)
            )
            "snooze" -> {
                Prefs(context).snoozeMinutes = 1
                context.startService(Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE))
            }
            "refresh" -> {
                val pending = goAsync()
                Thread {
                    Scheduler.refresh(context)
                    for (a in AlarmEngine.all(context)) AlarmLog.add(context, "CI LIST " + a.title + " " + a.label)
                    AlarmLog.add(context, "CI LIST END error=" + Prefs(context).lastError)
                    pending.finish()
                }.start()
            }
            "crash" -> android.os.Handler(android.os.Looper.getMainLooper()).post { error("CI crash") }
            "badsound" -> {
                Sounds.customFile(context).writeText("not a sound")
                Prefs(context).soundKey = "custom"
            }
            "goodsound" -> Prefs(context).soundKey = "soft_chimes"
        }
    }
}
