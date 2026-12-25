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

/**
 * Sets one light scene, changing slowly from how the bulbs are now if it asks for that. Its own service, so a fade goes on after the alarm
 * is turned off, and nothing about the lights can hold up the sound.
 */
class LightService : Service() {

    companion object {
        private const val EXTRA_SCENE = "scene"
        private const val EXTRA_FADE = "fade"
        private const val EXTRA_RESTART = "restart"
        private const val ACTION_STOP = "com.fatherman.calendaralarm.LIGHTS_STOP"
        private const val CHANNEL = "lights_line"
        private const val NOTIF_ID = 49

        /** [fade] is in seconds; -1 uses the length once saved with the scene. [restart] is for the Try buttons: start over even if this scene is already fading. */
        fun start(ctx: Context, scene: String, fade: Int, restart: Boolean = false) {
            // A scene set at once is done in a moment and is never cut off half way.
            testing = restart && fade > 0
            try {
                ctx.startForegroundService(
                    Intent(ctx, LightService::class.java).putExtra(EXTRA_SCENE, scene).putExtra(EXTRA_FADE, fade)
                        .putExtra(EXTRA_RESTART, restart)
                )
            } catch (t: Throwable) {
                AlarmLog.add(ctx, "Lights not started: " + t.javaClass.simpleName)
            }
        }

        /** The change that goes on now is only him trying it out. */
        @Volatile
        var testing = false
            private set

        fun stopTest(ctx: Context) {
            if (!testing) return
            testing = false
            stop(ctx)
        }

        /** Leaves the lights as they are now. */
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, LightService::class.java))
        }
    }

    @Volatile
    private var failed = 0
    @Volatile
    private var worker: Thread? = null
    private var scene = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        val id = intent?.getStringExtra(EXTRA_SCENE) ?: ""
        if (intent?.action == ACTION_STOP || id.isEmpty()) {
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
        worker = Thread { run(id, fade) }.also { it.start() }
        return START_NOT_STICKY
    }

    private fun run(id: String, fade: Int) {
        val me = Thread.currentThread()
        // From here, so asking and preparing the bulbs does not make it end late.
        val begin = SystemClock.elapsedRealtime()
        failed = 0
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

            if (seconds > 0) AlarmLog.add(this, "LIGHTS start: " + s.name + ", over " + Counting.countdown(seconds * 1000L))
            val plan = ArrayList<Move>()
            for (b in s.bulbs) {
                if (b.mode.isEmpty()) continue
                var now: BulbState? = null
                if (seconds > 0) attempt(b) { now = Govee.state(key, b) }
                val state = now
                if (b.mode == "off") {
                    // A lit bulb dims down first and is switched off at the end.
                    val down = if (state?.on == true) Fade.steps(state.brightness, 1, seconds) else emptyList()
                    if (down.isEmpty()) attempt(b) { Govee.power(key, b, false) }
                    else down.forEach { plan.add(Move(b, it, null)) }
                    continue
                }
                val from = when {
                    seconds <= 0 -> b.brightness
                    state == null -> if (recent) b.brightness else 1
                    state.on -> state.brightness
                    else -> 1
                }
                val target = if (b.mode == "white") Fade.white(b.kelvin) else b.color and 0xFFFFFF
                // Color blends only on a bulb that is already lit.
                val old = state?.takeIf { it.on }?.rgb?.takeIf { Fade.differs(it, target) }
                if (state?.on != true) {
                    attempt(b) { Govee.brightness(key, b, from) }
                    attempt(b) { Govee.tint(key, b) }
                    attempt(b) { Govee.power(key, b, true) }
                    // A bulb may forget a brightness it was given while off.
                    if (seconds > 0) attempt(b, 2) { Govee.brightness(key, b, from) }
                } else if (old == null) {
                    attempt(b) { Govee.tint(key, b) }
                }
                if (seconds > 0) Fade.steps(from, b.brightness, seconds, old != null).forEach { plan.add(Move(b, it, old)) }
            }
            if (plan.isNotEmpty()) {
                plan.sortBy { it.step.atMs }
                for ((i, move) in plan.withIndex()) {
                    val (b, step, old) = move
                    val final = step.part >= 1f
                    // Running behind, only the newest step of a bulb counts.
                    val now = SystemClock.elapsedRealtime() - begin
                    if (!final && (i + 1 until plan.size).any { plan[it].bulb == b && plan[it].step.atMs <= now }) continue
                    val wait = begin + step.atMs - SystemClock.elapsedRealtime()
                    if (wait > 0) Thread.sleep(wait)
                    if (me.isInterrupted) return
                    if (old != null) attempt(b, if (final) 6 else 1) {
                        if (final) Govee.tint(key, b)
                        else Govee.color(key, b, Fade.mix(old, if (b.mode == "white") Fade.white(b.kelvin) else b.color, step.part))
                    }
                    // The last one must arrive, or the bulb stays short of its goal.
                    attempt(b, if (final) 6 else 1) { Govee.brightness(key, b, step.brightness) }
                    if (b.mode == "off" && final) attempt(b) { Govee.power(key, b, false) }
                }
            }
            prefs.lightsLast = "$id|" + System.currentTimeMillis()
            val took = ((SystemClock.elapsedRealtime() - begin) / 1000).toInt()
            AlarmLog.add(
                this, "LIGHTS set: " + s.name + (if (seconds > 0) ", took " + Counting.countdown(took * 1000L) else "") +
                    if (failed > 0) ", $failed commands failed" else ""
            )
        } catch (_: InterruptedException) {
            AlarmLog.add(this, "LIGHTS stopped before the end")
        } catch (t: Throwable) {
            AlarmLog.add(this, "Lights failed: " + (t.message ?: t.javaClass.simpleName))
        } finally {
            if (lock.isHeld) lock.release()
            // A newer scene may have taken over; only the last one closes the service.
            if (worker === me) {
                worker = null
                stopSelf()
            }
        }
    }

    /** One timed change to one bulb; [old] is the color it blends away from. */
    private data class Move(val bulb: Bulb, val step: Fade.Step, val old: Int?)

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
                if (i == tries) failed++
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
