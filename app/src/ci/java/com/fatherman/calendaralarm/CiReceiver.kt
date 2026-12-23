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
                AlarmEngine.put(
                    context, Alarm(
                        id, if (intent.hasExtra("repeat")) Alarm.SOURCE_REMINDER else Alarm.SOURCE_TEST, id, "CI alarm", at, at,
                        puzzle = intent.getStringExtra("puzzle") ?: "",
                        repeatDays = intent.getIntExtra("repeat", 0)
                    )
                )
            }
            // A whole morning squeezed into minutes, built by the real planner.
            "plan" -> {
                val awake = System.currentTimeMillis() + 150_000L
                val l = Loadout(
                    "ci", "ci", outOfBed = 2, wakeCount = 3, sleep = 60, wind = 0, windWarn = 0,
                    getReady = 0, travel = 0, early = 0, leaveWarn = 9, doneAt = -1, tomorrowAt = -1
                )
                val plan = Planner.build(l, awake, awake + 10 * AlarmLogic.MINUTE)
                val alarms = Planner.toAlarms(l, plan, awake, System.currentTimeMillis())
                AlarmEngine.replaceGroup(context, Planner.group(awake), alarms)
                AlarmLog.add(context, "CI PLAN " + alarms.size)
            }
            "list" -> {
                for (a in AlarmEngine.all(context)) {
                    AlarmLog.add(context, "CI HAVE " + a.title + " | " + a.role + " | " + a.id + " | " + (a.fireAt - System.currentTimeMillis()) / 3_600_000)
                }
                AlarmLog.add(context, "CI HAVE END")
            }
            "sentence" -> Prefs(context).sentences = listOf("Feet on the floor, lights on.")
            "addlost" -> {
                val at = System.currentTimeMillis() + intent.getIntExtra("s", 10) * 1000L
                val id = intent.getStringExtra("id") ?: "ci"
                AlarmEngine.put(context, Alarm(id, Alarm.SOURCE_TEST, id, "CI alarm", at, at))
                // Same intent the engine registered; cancelling it leaves only the backup.
                val real = android.app.PendingIntent.getForegroundService(
                    context, 0,
                    Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_RING)
                        .setData(android.net.Uri.parse("calalarm://alarm/$id")),
                    android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
                )
                checkNotNull(real) { "real alarm was not registered" }
                context.getSystemService(android.app.AlarmManager::class.java).cancel(real)
            }
            // "cheat" is what the alarm screen sends after a solved puzzle.
            "dismiss" -> context.startService(
                Intent(context, AlarmService::class.java).setAction(AlarmService.ACTION_DISMISS)
                    .putExtra(AlarmService.EXTRA_SOLVED, intent.getBooleanExtra("cheat", false))
                    .putExtra(AlarmService.EXTRA_SHOWN, intent.getStringExtra("only")?.let { arrayOf(it) })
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
            "health" -> AlarmLog.add(context, "CI HEALTH [" + Health.problems(context).joinToString { it.name } + "]")
            "clear" -> {
                Prefs(context).calendarIds = null
                AlarmEngine.remove(context, AlarmEngine.all(context).map { it.id }.toSet())
            }
            "sync" -> android.content.ContentResolver.setMasterSyncAutomatically(intent.getBooleanExtra("on", true))
            "goodsound" -> Prefs(context).soundKey = "soft_chimes"
        }
    }
}
