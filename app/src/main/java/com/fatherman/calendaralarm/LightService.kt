package com.fatherman.calendaralarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sets one light scene, changing slowly from how the bulbs are now if it asks for that. Its own service, so a fade goes on after the alarm
 * is turned off, and nothing about the lights can hold up the sound.
 */
class LightService : Service() {

    companion object {
        private const val EXTRA_SCENE = "scene"
        private const val EXTRA_FADE = "fade"
        private const val EXTRA_RESTART = "restart"
        private const val EXTRA_BY = "by"
        private const val EXTRA_WHY = "why"
        private const val EXTRA_HOME = "home"
        private const val ACTION_STOP = "com.fatherman.calendaralarm.LIGHTS_STOP"
        private const val CHANNEL = "lights_line"
        private const val NOTIF_ID = 49

        /** [fade] is in seconds; -1 uses the length once saved with the scene. [restart] is for the Try buttons: start over even if this scene is already fading.
         * [by]: it has to be done [fade] seconds from now; otherwise it takes [fade] seconds once the bulbs are ready. [why] is for the Alarm log. */
        fun start(ctx: Context, scene: String, fade: Int, restart: Boolean = false, by: Boolean = false, why: String = "", homeOnly: Boolean = false) {
            // A scene set at once is done in a moment and is never cut off half way.
            testing = restart && fade > 0
            testEnds = 0L
            // A screen that switched itself off would end the test half way.
            keepScreen(ctx, testing)
            try {
                ctx.startForegroundService(
                    Intent(ctx, LightService::class.java).putExtra(EXTRA_SCENE, scene).putExtra(EXTRA_FADE, fade)
                        .putExtra(EXTRA_RESTART, restart).putExtra(EXTRA_BY, by).putExtra(EXTRA_WHY, why).putExtra(EXTRA_HOME, homeOnly)
                )
            } catch (t: Throwable) {
                testing = false
                AlarmLog.add(ctx, "Lights not started: " + t.javaClass.simpleName)
            }
        }

        /** The change that goes on now is only him trying it out. */
        @Volatile
        var testing = false
            private set

        /** When the test's change is due to be done, or 0 while the bulbs are still being called. */
        @Volatile
        var testEnds = 0L
            private set

        fun stopTest(ctx: Context, why: String = "") {
            if (!testing) return
            testing = false
            keepScreen(ctx, false)
            if (why.isNotEmpty()) {
                AlarmLog.add(ctx, "Light test stopped because $why")
                android.widget.Toast.makeText(ctx.applicationContext, "Light test stopped: $why", android.widget.Toast.LENGTH_LONG).show()
            }
            stop(ctx)
        }

        /** The window a test holds the screen on for. */
        private var held: java.lang.ref.WeakReference<android.view.Window>? = null

        private fun keepScreen(ctx: Context, on: Boolean) {
            val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                held?.get()?.clearFlags(flag)
                held = null
                val window = (ctx as? android.app.Activity)?.window
                if (on && window != null) {
                    window.addFlags(flag)
                    held = java.lang.ref.WeakReference(window)
                }
            }
        }

        /** Leaves the lights as they are now. */
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, LightService::class.java))
        }
    }

    private val failed = AtomicInteger()
    @Volatile
    private var worker: Thread? = null
    private var scene = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        val id = intent?.getStringExtra(EXTRA_SCENE) ?: ""
        if (intent?.action == ACTION_STOP || id.isEmpty()) {
            testing = false
            keepScreen(this, false)
            worker?.interrupt()
            worker = null
            stopSelf()
            return START_NOT_STICKY
        }
        // Several alarms with one scene must not start the fade over.
        if (worker != null && id == scene && intent?.getBooleanExtra(EXTRA_RESTART, false) != true) return START_NOT_STICKY
        worker?.interrupt()
        scene = id
        val fade = intent?.getIntExtra(EXTRA_FADE, 0) ?: 0
        val by = intent?.getBooleanExtra(EXTRA_BY, false) == true
        val why = intent?.getStringExtra(EXTRA_WHY).orEmpty()
        val homeOnly = intent?.getBooleanExtra(EXTRA_HOME, false) == true
        worker = Thread { run(id, fade, by, why, homeOnly) }.also { it.start() }
        return START_NOT_STICKY
    }

    private fun run(id: String, fade: Int, by: Boolean, reason: String, homeOnly: Boolean) {
        val me = Thread.currentThread()
        // From here, so asking and preparing the bulbs does not make it end late.
        val begin = SystemClock.elapsedRealtime()
        failed.set(0)
        val kids = ArrayList<Thread>()
        // For the Alarm log, if the change is cut off: which bulbs had answered and which had not.
        val answered = java.util.Collections.synchronizedList(ArrayList<String>())
        var waiting = emptyList<String>()
        val lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:lights")
        try {
            val s = Govee.scenes(this).firstOrNull { it.id == id } ?: return
            val prefs = Prefs(this)
            val key = prefs.goveeKey
            if (key.isEmpty()) return
            // Only used if a bulb will not say how it is: just set a short while ago means it is there already.
            val last = prefs.lightsLast.split('|')
            val recent = last.getOrNull(0) == id &&
                System.currentTimeMillis() - (last.getOrNull(1)?.toLongOrNull() ?: 0L) < 30 * 60_000L
            val seconds = if (fade < 0) s.fadeMinutes * 60 else fade
            lock.acquire(seconds * 1000L + 120_000L)
            // A wake-up group not allowed away from home: no bulb in Bluetooth range counts as away.
            if (homeOnly && !BulbLink.near(this, s.bulbs.filter { it.mode.isNotEmpty() })) {
                AlarmLog.add(this, "LIGHTS skipped: " + s.name + ", no light in Bluetooth range (away from home)")
                return
            }

            AlarmLog.add(
                this, "LIGHTS start: " + s.name + (if (seconds > 0) ", over " + Counting.countdown(seconds * 1000L) else ", at once, no change time") +
                    if (reason.isEmpty()) "" else " ($reason)"
            )
            // Each bulb on its own, so a slow one does not hold up the others.
            val near = AtomicInteger()
            val reached = AtomicInteger()
            val missed = java.util.Collections.synchronizedList(ArrayList<String>())
            val bulbs = s.bulbs.filter { it.mode.isNotEmpty() }
            val found = if (seconds <= 0) emptyMap() else
                BulbLink.seek(this, bulbs.filter { BulbLink.obstacle(this, it).isEmpty() }) { AlarmLog.add(this, it) }
            // All of them begin at the same moment, once each is ready or was not reached.
            val ready = CountDownLatch(bulbs.size)
            if (seconds > 0) waiting = bulbs.map { it.name }
            // Trying it out, he is told that something is going on while the bulbs are called.
            val told = java.util.concurrent.atomic.AtomicBoolean()
            val said = java.util.concurrent.atomic.AtomicBoolean()
            if (testing && seconds > 0) say("Calling " + bulbs.size + (if (bulbs.size == 1) " light..." else " lights..."))
            for (b in bulbs) kids.add(Thread {
                var counted = false
                fun together(meanwhile: () -> Unit) {
                    if (counted) return
                    counted = true
                    ready.countDown()
                    // One that is slow to answer joins when it can; the others do not sit still for it.
                    val latest = SystemClock.elapsedRealtime() + 8_000
                    while (!ready.await(500, TimeUnit.MILLISECONDS) && SystemClock.elapsedRealtime() < latest) meanwhile()
                    if (testing && seconds > 0 && told.compareAndSet(false, true)) testEnds = SystemClock.elapsedRealtime() + seconds * 1000L
                    if (testing && seconds > 0 && said.compareAndSet(false, true)) say("${answered.size} of ${bulbs.size} lights answered, changing now")
                }
                val onReady = { link: BulbLink ->
                    reached.incrementAndGet()
                    answered.add(b.name)
                    together { link.stay() }
                }
                try {
                    var done = false
                    var why = ""
                    if (seconds > 0) {
                        var first = true
                        why = BulbLink.obstacle(this, b).ifEmpty {
                            change(b, {
                                val giveUp = first
                                first = false
                                BulbLink.open(this, b, found[b.device], { AlarmLog.add(this, "Light " + b.name + ": " + it) }) {
                                    giveUp && found.isEmpty() && reached.get() == 0 && missed.size >= 1
                                }
                            }, seconds, begin, by, onReady)
                        }
                        if (why.isEmpty()) {
                            done = true
                            near.incrementAndGet()
                        }
                    }
                    if (!done) {
                        if (seconds > 0) {
                            missed.add(why)
                            AlarmLog.add(this, "Light " + b.name + ": not over Bluetooth, " + why + "; using the internet, in jumps")
                            together {}
                        }
                        overInternet(key, b, seconds, begin, recent)
                    }
                } catch (_: InterruptedException) {
                } catch (t: Throwable) {
                    failed.incrementAndGet()
                    AlarmLog.add(this, "Light " + b.name + ": " + (t.message ?: t.javaClass.simpleName))
                }
            }.also { it.start() })
            for (k in kids) k.join()
            val trying = testing
            if (trying && missed.isNotEmpty()) android.os.Handler(mainLooper).post {
                android.widget.Toast.makeText(
                    this, "${missed.size} of ${bulbs.size} lights not reached over Bluetooth (${missed[0]}), so they changed in jumps",
                    android.widget.Toast.LENGTH_LONG
                ).show()
            }
            prefs.lightsLast = "$id|" + System.currentTimeMillis()
            val took = ((SystemClock.elapsedRealtime() - begin) / 1000).toInt()
            AlarmLog.add(
                this, "LIGHTS set: " + s.name + (if (seconds > 0) ", took " + Counting.countdown(took * 1000L) else "") +
                    (if (seconds > 0) ", ${near.get()} of ${bulbs.size} over Bluetooth" else "") +
                    if (failed.get() > 0) ", $failed commands failed" else ""
            )
        } catch (_: InterruptedException) {
            val late = waiting.filter { it !in answered }
            AlarmLog.add(
                this, "LIGHTS stopped before the end, after " + Counting.countdown(SystemClock.elapsedRealtime() - begin) +
                    if (waiting.isEmpty()) "" else ", answered: " + answered.toList().joinToString().ifEmpty { "none" } +
                        ", not yet: " + late.joinToString().ifEmpty { "none" }
            )
        } catch (t: Throwable) {
            AlarmLog.add(this, "Lights failed: " + (t.message ?: t.javaClass.simpleName))
        } finally {
            for (k in kids) k.interrupt()
            if (lock.isHeld) lock.release()
            // A newer scene may have taken over; only the last one closes the service.
            if (worker === me) {
                if (testing) keepScreen(this, false)
                // Over by itself, so leaving later has nothing to report as cut off.
                testing = false
                worker = null
                stopSelf()
            }
        }
    }

    /**
     * Changes [b] in small steps, the next one only once the bulb has confirmed the last. [connect] is used again if the bulb is lost. [onReady] waits
     * for the other bulbs. Returns "" once it is done, or why it did not work.
     */
    private fun change(b: Bulb, connect: () -> BulbLink, seconds: Int, begin: Long, by: Boolean, onReady: (BulbLink) -> Unit): String {
        var link: BulbLink? = null
        var drops = 0
        var sentBefore = 0
        val off = b.mode == "off"
        val white = b.mode == "white"
        val goal = if (off) 0f else b.brightness.toFloat()
        val goalRgb = if (white) Fade.white(b.kelvin) else b.color and 0xFFFFFF
        fun note(text: String) = AlarmLog.add(this, "Light " + b.name + ": " + text)
        /** How far into the change, as m:ss. */
        fun into() = Counting.countdown(SystemClock.elapsedRealtime() - begin)
        fun secs(ms: Long) = String.format(java.util.Locale.US, "%.1f s", ms / 1000.0)
        fun how(n: BulbLink.Now) = if (!n.on) "off" else "on at ${n.brightness}%, " +
            if (n.kelvin > 0) "white ${n.kelvin} K" else if (n.rgb == 0) "a scene or effect" else String.format("color %06X", n.rgb)
        /** What the bulb itself says, or that it says nothing. A bulb too busy to answer is no reason to give up on it. */
        fun says(l: BulbLink): String = try {
            how(l.now())
        } catch (e: IOException) {
            if (l.lost) throw e
            "nothing"
        }
        try {
            val calledAt = SystemClock.elapsedRealtime()
            val opened = connect()
            link = opened
            val was = opened.now()
            note(
                "ready over Bluetooth after " + secs(SystemClock.elapsedRealtime() - calledAt) + ", was " +
                    how(was) +
                    (if (opened.signal != 0) ", signal ${opened.signal} dBm" else "") +
                    ", goal " + how(BulbLink.Now(!off, b.brightness, if (white) 0 else goalRgb, if (white) b.kelvin else 0))
            )
            onReady(opened)
            if (off && !was.on) return ""
            fun tint(l: BulbLink) = if (white) l.white(b.kelvin) else l.color(goalRgb)
            val wasWhite = was.kelvin > 0
            // Its color may be written darker than it is, as this does for low light.
            val strong = if (was.on && !wasWhite && was.rgb != 0) Fade.strongest(was.rgb) else 255
            val wasRgb = if (wasWhite) Fade.white(was.kelvin) else Fade.mix(0, was.rgb, 255f / strong).let { it and 0xFFFFFF }
            // Two whites go through the whites between them; everything else blends as colors.
            val whites = was.on && white && wasWhite && was.kelvin != b.kelvin
            val blend = was.on && !off && !whites && wasRgb != 0 && Fade.differs(wasRgb, goalRgb)
            // Only a color can be made darker than 1 percent and in steps finer than that.
            val fine = if (off) !wasWhite && wasRgb != 0 else blend || !white
            val low = if (fine) Fade.DARKEST else 1f
            val from = if (was.on) maxOf(low, was.brightness * strong / 255f) else low
            val to = maxOf(low, goal)

            var bright = -1
            var shade = -1
            /** Brings the bulb to [part] of the change. Returns how many commands that took. */
            fun show(l: BulbLink, part: Float): Int {
                var commands = 0
                val level = Fade.fine(from, to, part)
                val (next, share) = if (fine) Fade.split(level) else Math.round(level).coerceIn(1, 100) to 1f
                val color = when {
                    whites -> Math.round((was.kelvin + (b.kelvin - was.kelvin) * part) / 100) * 100
                    fine -> Fade.darker(if (blend) Fade.mix(wasRgb, goalRgb, part) else if (off) wasRgb else goalRgb, share)
                    blend -> Fade.mix(wasRgb, goalRgb, part) and 0xFFFFFF
                    else -> shade
                }
                // The darker color first, so the higher brightness that goes with it is never seen.
                if (color != shade) {
                    if (whites) l.white(color) else l.color(color)
                    shade = color
                    commands++
                }
                if (next != bright) {
                    l.brightness(next)
                    bright = next
                    commands++
                }
                return commands
            }
            if (!was.on) {
                opened.brightness(1)
                if (fine) show(opened, 0f) else tint(opened)
                val kept = says(opened)
                opened.power(true)
                // A bulb may forget a brightness it was given while off.
                bright = -1
                shade = -1
                // Or its color.
                if (!fine) tint(opened)
                show(opened, 0f)
                note("switched on at " + into() + "; while off it said $kept, now it says " + says(opened))
            } else if (!off && !whites && !fine && !blend) tint(opened)

            val start = SystemClock.elapsedRealtime()
            val end = if (by) maxOf(begin + seconds * 1000L, start + 1_000) else start + seconds * 1000L
            var shown = 0f
            var lastPass = start
            var quarter = 1
            var lostAt = 0L
            while (shown < 1f) {
                var commands = 0
                var at = SystemClock.elapsedRealtime()
                try {
                    val l = link ?: connect().also {
                        link = it
                        at = SystemClock.elapsedRealtime()
                        // The time away does not count as a step.
                        lastPass = at
                        note("back at " + into() + " after " + secs(at - lostAt) + ", carrying on from where it was")
                    }
                    val next = Fade.ease(shown, ((at - start).toFloat() / (end - start)).coerceAtMost(1f), at - lastPass, end - start)
                    lastPass = at
                    commands = show(l, next)
                    shown = next
                    l.stay()
                    if (quarter < 4 && shown >= quarter / 4f) {
                        val tinted = if (shade < 0) "" else if (whites) ", white $shade K" else String.format(", color %06X", shade)
                        note("${quarter * 25}% of the way at " + into() + ": sent $bright%$tinted, light says " + says(l))
                        quarter++
                    }
                } catch (e: IOException) {
                    sentBefore += link?.sent ?: 0
                    link?.close()
                    link = null
                    lostAt = SystemClock.elapsedRealtime()
                    if (++drops > 6) return (e.message ?: "lost") + ", $drops times"
                    note((e.message ?: "lost") + " at " + into() + " with $bright% sent, calling again")
                    bright = -1
                    shade = -1
                }
                Thread.sleep(maxOf(5L, 300L * maxOf(1, commands) - (SystemClock.elapsedRealtime() - at)))
            }
            val l = link ?: connect().also { link = it }
            var last = ""
            for (i in 1..3) {
                if (off) l.power(false) else {
                    l.brightness(b.brightness)
                    tint(l)
                }
                Thread.sleep(300)
                last = says(l)
                if (last.startsWith(if (off) "off" else "on at ${b.brightness}%")) break
            }
            note(
                "done over Bluetooth at " + into() + ", ${sentBefore + l.sent} sent, ${l.confirmed} confirmed in " +
                    (if (l.confirmed > 0) "${l.waited / l.confirmed} ms each, slowest ${l.slowest} ms" else "no time") +
                    ", ${l.repeated} repeated, $drops drops, light says " + last
            )
            return ""
        } catch (e: IOException) {
            return e.message ?: "lost"
        } catch (e: RuntimeException) {
            // Bluetooth or its permission went away.
            return e.javaClass.simpleName
        } finally {
            link?.close()
        }
    }

    /** Govee's internet service: 10 commands a minute for each bulb, so few and larger steps. */
    private fun overInternet(key: String, b: Bulb, seconds: Int, begin: Long, recent: Boolean) {
        var state: BulbState? = null
        if (seconds > 0) attempt(b) { state = Govee.state(key, b) }
        val was = state
        var used = 0
        fun plan(from: Int, target: Int, color: Boolean): Pair<Long, List<Fade.Step>> {
            // From now on, so time already gone does not end in one big jump.
            val now = SystemClock.elapsedRealtime()
            val left = ((begin + seconds * 1000L - now) / 1000).toInt().coerceAtLeast(0)
            return now to Fade.steps(from, target, left, color, Fade.gap(left, color, used))
        }
        if (b.mode == "off") {
            // A lit bulb dims down first and is switched off at the end.
            if (seconds > 0 && was?.on == true) {
                used = 1
                val (start, down) = plan(was.brightness, 1, false)
                for (step in down) {
                    sleepUntil(start + step.atMs)
                    attempt(b, 1) { Govee.brightness(key, b, step.brightness) }
                }
            }
            attempt(b, 6) { Govee.power(key, b, false) }
            return
        }
        val from = when {
            seconds <= 0 -> b.brightness
            was == null -> if (recent) b.brightness else 1
            was.on -> was.brightness
            else -> 1
        }
        val target = if (b.mode == "white") Fade.white(b.kelvin) else b.color and 0xFFFFFF
        // Color blends only on a bulb that is already lit.
        val old = was?.takeIf { it.on }?.rgb?.takeIf { Fade.differs(it, target) }
        if (was?.on != true) {
            attempt(b) { Govee.brightness(key, b, from) }
            attempt(b) { Govee.tint(key, b) }
            attempt(b) { Govee.power(key, b, true) }
            // A bulb may forget a brightness it was given while off.
            if (seconds > 0) attempt(b, 2) { Govee.brightness(key, b, from) }
            used = 4
        } else if (old == null) {
            attempt(b) { Govee.tint(key, b) }
            used = 1
        }
        if (seconds <= 0) return
        val (start, steps) = plan(from, b.brightness, old != null)
        for ((i, step) in steps.withIndex()) {
            val final = i == steps.lastIndex
            // Running behind, only the newest step counts.
            if (!final && start + steps[i + 1].atMs <= SystemClock.elapsedRealtime()) continue
            sleepUntil(start + step.atMs)
            if (old != null) attempt(b, if (final) 6 else 1) {
                if (final) Govee.tint(key, b) else Govee.color(key, b, Fade.mix(old, target, step.part))
            }
            // The last one must arrive, or the bulb stays short of its goal.
            attempt(b, if (final) 6 else 1) { Govee.brightness(key, b, step.brightness) }
        }
    }

    private fun say(words: String) {
        android.os.Handler(mainLooper).post { android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun sleepUntil(at: Long) = Thread.sleep(maxOf(0L, at - SystemClock.elapsedRealtime()))

    /** A bulb that does not answer must not stop the others. */
    private fun attempt(b: Bulb, tries: Int = 5, send: () -> Unit) {
        for (i in 1..tries) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            try {
                send()
                Thread.sleep(550)
                return
            } catch (e: InterruptedException) {
                throw e
            } catch (t: Throwable) {
                if (i == tries) failed.incrementAndGet()
                if (i == tries) AlarmLog.add(this, "Light " + b.name + ": " + (t.message ?: t.javaClass.simpleName))
                else Thread.sleep(if (i < 3) 2_000 else 12_000)
            }
        }
    }

    private fun goForeground() {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            Notices.quietly(manager, NotificationChannel(CHANNEL, "Lights", NotificationManager.IMPORTANCE_LOW), "lights")
            val stop = PendingIntent.getForegroundService(
                this, 7, Intent(this, LightService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, CHANNEL).appIcon(this)
                .setContentTitle("Setting the lights")
                .addAction(Notification.Action.Builder(null, "Stop", stop).build())
                .build()
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(NOTIF_ID, n)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Lights notice refused: " + t.javaClass.simpleName)
        }
    }

    override fun onDestroy() {
        worker?.interrupt()
        worker = null
        super.onDestroy()
    }
}
