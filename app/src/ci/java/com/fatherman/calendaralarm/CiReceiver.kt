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
            // Any kind of alarm with any settings, through the same saving as in the app.
            "set" -> {
                val at = System.currentTimeMillis() + intent.getIntExtra("s", 10) * 1000L
                val name = intent.getStringExtra("id") ?: "ci"
                val kind = intent.getStringExtra("kind") ?: "own"
                val d = Ring()
                val ring = Ring(
                    sound = intent.getStringExtra("sound") ?: "", loudness = intent.getIntExtra("loud", 100), fade = intent.getIntExtra("fade", 0),
                    snoozeMinutes = 1, snoozes = intent.getIntExtra("snoozes", 0), choose = intent.getIntExtra("again", 0) > 0,
                    vibrate = intent.getStringExtra("vib") ?: "", power = intent.getIntExtra("power", 100),
                    strobe = intent.getStringExtra("strobe") ?: "", flash = intent.getIntExtra("flash", 100), quiet = d.quiet,
                    up = intent.getIntExtra("up", 0)
                )
                val group = "plan:2030-1-1"
                val a = when (kind) {
                    "calendar" -> Alarm("99_1_$at", Alarm.SOURCE_CALENDAR, name, "Starting now", at, at)
                    "timer" -> Alarm("timer:$name", Alarm.SOURCE_TIMER, name, "Timer", at, at, snoozeMax = 0)
                    "wake" -> Alarm("$group:wake:0:$at", Alarm.SOURCE_PLAN, name, "", at, at, group = group, role = Planner.WAKE)
                    "final" -> Alarm("$group:final:0:$at", Alarm.SOURCE_PLAN, name, "Get up", at, at, group = group, role = Planner.WAKE_FINAL, snoozeMax = 0)
                    "chime" -> Alarm("$group:soon:0:$at", Alarm.SOURCE_PLAN, name, "Leave in 5 min", at, at, group = group, role = Planner.LEAVE_SOON, quiet = true)
                    "ask" -> Alarm("tomorrow:1@$at", Alarm.SOURCE_REMINDER, name, "Every day", at, at, role = Planner.TOMORROW)
                    else -> Alarm("rem:$name@$at", Alarm.SOURCE_REMINDER, name, "Reminder", at, at)
                }
                AlarmEngine.put(context, a.copy(ring = ring, puzzle = intent.getStringExtra("puzzle") ?: ""))
            }
            // A full list to look at and to move things in.
            "demo" -> {
                AlarmEngine.remove(context, AlarmEngine.all(context).map { it.id }.toSet())
                val now = System.currentTimeMillis()
                Prefs(context).gradientSpeed = 0
                Prefs(context).hexSpeed = 0
                Folders.replace(context, listOf(Folder("work", "Work days", true), Folder("gym", "Gym")))
                fun a(n: Int, name: String, folder: String = "", pin: Boolean = false, on: Boolean = true) {
                    val at = Planner.nextClock(now, (6 * 60 + n * 47) % 1440)
                    AlarmEngine.put(context, Alarm("rem:d$n@$at", Alarm.SOURCE_REMINDER, name, "Reminder", at, at, folder = folder, pinned = pin, enabled = on))
                }
                a(1, "Vitamins", pin = true); a(2, "Leave for work", "work"); a(3, "Lunch", "work"); a(4, "Stretch", "gym")
                a(5, "Laundry"); a(6, "Trash out", on = false); a(7, "Water the plants"); a(8, "Call back"); a(9, "Charge the drill")
                // Snoozed a moment ago.
                AlarmEngine.put(context, Alarm("rem:d0@$now", Alarm.SOURCE_REMINDER, "Feed the cat", "Snoozed 1 of 3", now + 40 * AlarmLogic.MINUTE, now, snoozeCount = 1))
                val l = Loadouts.current(context)
                for (i in 0..1) {
                    val ready = Planner.nextClock(now, 7 * 60 + i * 30)
                    AlarmEngine.addGroup(context, emptySet()) { taken -> Planner.toAlarms(Planner.build(l, ready), now, taken = taken) }
                }
                AlarmLog.add(context, "CI DEMO " + AlarmEngine.all(context).size)
            }
            // Writes down where things are in every single picture the screen shows, for a few seconds.
            "still" -> {
                Prefs(context).gradientSpeed = 0
                Prefs(context).hexSpeed = 0
            }
            "eyes" -> Eyes.open(context)
            "watch" -> Eyes.watch(context, intent.getStringExtra("name") ?: "x", intent.getStringExtra("tag") ?: "", intent.getIntExtra("ms", 4_000))
            "scrollto" -> Eyes.scroll(intent.getStringExtra("what") ?: "")
            // A whole morning squeezed into minutes, built by the real planner.
            "plan" -> {
                val wake = System.currentTimeMillis() + 150_000L
                val l = Loadout(
                    "ci", "ci", listOf(
                        Step(Planner.BED_WARN, gap = 0), Step(Planner.BED_WIND, gap = 0), Step(Planner.BEDTIME, gap = 60),
                        Step(Planner.warning(0), gap = 1), Step(Planner.warning(1), gap = 1), Step(Planner.WAKE_FINAL, gap = 1, puzzle = Puzzles.MATH),
                        Step(Planner.LEAVE_SOON, gap = 9, notify = true), Step(Planner.LEAVE)
                    ), beEarly = false
                )
                val plan = Planner.build(l, wake + 10 * AlarmLogic.MINUTE)
                val alarms = Planner.toAlarms(plan, System.currentTimeMillis())
                AlarmEngine.addGroup(context, setOf(Planner.group(wake))) { alarms }
                AlarmLog.add(context, "CI PLAN " + alarms.size)
            }
            "read" -> {
                Reminders.save(
                    context, listOf(
                        Reminder("m", "Breathe slowly"), Reminder("t", "Take out the trash")
                    )
                )
                val at = System.currentTimeMillis() + intent.getIntExtra("s", 10) * 1000L
                AlarmEngine.put(context, Alarm("readme", Alarm.SOURCE_TEST, "readme", "CI alarm", at, at, read = listOf("m", "t")))
            }
            "ask" -> {
                val prefs = Prefs(context)
                prefs.skipMorning = ""
                prefs.nagMinutes = 1
                // Switched off, the reminder would not come back.
                prefs.tomorrowAt = 12 * 60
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
                    AlarmLog.add(context, "CI HAVE " + a.title + " | " + a.role + " | " + a.id + " | " + (a.fireAt - System.currentTimeMillis()) / 3_600_000 + if (a.enabled) " on" else " off")
                }
                AlarmLog.add(context, "CI HAVE END")
            }
            "sentence" -> Reminders.save(context, listOf(Reminder("s", "Feet on the floor, lights on.")))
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

/** Follows the screen, frame by frame. */
object Eyes {
    private var act: android.app.Activity? = null
    private var on = false

    fun open(ctx: Context) {
        if (on) return
        on = true
        (ctx.applicationContext as android.app.Application).registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: android.app.Activity) { act = a }
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {}
            override fun onActivityStarted(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) { if (act === a) act = null }
        })
    }

    private fun all(v: android.view.View, out: ArrayList<android.view.View> = ArrayList()): ArrayList<android.view.View> {
        out.add(v)
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out)
        return out
    }

    /** Brings the view with this description into the lower part of the screen. */
    fun scroll(what: String) {
        val root = act?.window?.decorView ?: return
        val v = all(root).lastOrNull { it.contentDescription?.toString() == what } ?: return
        var p: android.view.ViewParent? = v.parent
        while (p != null && p !is android.widget.ScrollView) p = p.parent
        val s = p as? android.widget.ScrollView ?: return
        val r = android.graphics.Rect(0, 0, v.width, v.height)
        s.offsetDescendantRectToMyCoords(v, r)
        s.scrollTo(0, r.top - s.height * 2 / 3)
    }

    fun watch(ctx: Context, name: String, tag: String, ms: Int) {
        val root = act?.window?.decorView ?: return
        val out = StringBuilder()
        val begin = android.os.SystemClock.uptimeMillis()
        val see = android.view.ViewTreeObserver.OnPreDrawListener {
            val views = all(root)
            out.append(android.os.SystemClock.uptimeMillis() - begin)
            for (v in views) if (v is android.widget.ScrollView) out.append(" |S ").append(System.identityHashCode(v) and 0xfff).append(' ')
                .append(v.translationX.toInt()).append(' ').append(v.scrollY).append(' ').append(v.getChildAt(0).translationY.toInt()).append(' ').append(v.getChildAt(0).height)
            val at = IntArray(2)
            for (v in views) if (v.tag != null && (v.tag.toString() == tag || tag == "drag:" && v.tag.toString().startsWith(tag))) {
                v.getLocationOnScreen(at)
                out.append(" |T ").append(v.tag.toString().replace(' ', '_')).append(' ').append(at[1])
            }
            out.append('\n')
            true
        }
        root.viewTreeObserver.addOnPreDrawListener(see)
        root.postDelayed({
            root.viewTreeObserver.removeOnPreDrawListener(see)
            java.io.File(Storage.ctx(ctx).filesDir, "motion_$name.txt").writeText(out.toString())
        }, ms.toLong())
    }
}
