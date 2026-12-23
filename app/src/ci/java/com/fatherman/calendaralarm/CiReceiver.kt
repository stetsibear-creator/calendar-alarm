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
                val wake = System.currentTimeMillis() + 150_000L
                val l = Loadout(
                    "ci", "ci", early = 0, getReady = 10, extra = 0, warnGaps = listOf(1, 1), sleep = 60,
                    wind = 0, windWarn = 0, leaveWarn = 9
                )
                val plan = Planner.build(l, wake + 10 * AlarmLogic.MINUTE, false)
                val alarms = Planner.toAlarms(l, plan, System.currentTimeMillis())
                AlarmEngine.replaceGroup(context, Planner.group(wake), alarms)
                AlarmLog.add(context, "CI PLAN " + alarms.size)
            }
            "read" -> {
                Reminders.save(
                    context, listOf(
                        Reminder("m", "Breathe slowly", Reminder.MIND), Reminder("t", "Take out the trash", Reminder.TODO)
                    )
                )
                val at = System.currentTimeMillis() + intent.getIntExtra("s", 10) * 1000L
                AlarmEngine.put(context, Alarm("readme", Alarm.SOURCE_TEST, "readme", "CI alarm", at, at, read = listOf("m", "t")))
            }
            "ask" -> {
                val prefs = Prefs(context)
                prefs.skipMorning = ""
                prefs.nagMinutes = 1
                AlarmEngine.remove(context, AlarmEngine.all(context).map { it.id }.toSet())
                val at = System.currentTimeMillis() + intent.getIntExtra("s", 10) * 1000L
                AlarmEngine.put(
                    context, Alarm("ask", Alarm.SOURCE_REMINDER, "Set tomorrow's alarms", "CI alarm", at, at, role = Planner.TOMORROW)
                )
            }
            "notomorrow" -> {
                Prefs(context).tomorrowAt = -1
                AlarmEngine.ensureTomorrow(context)
            }
            "icon" -> {
                Prefs(context).iconIndex = intent.getIntExtra("i", 0)
                AppIcon.apply(context)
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
