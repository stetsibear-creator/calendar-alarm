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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/** Asks Alexa to start an alarm's music. Its own service, so nothing about the music can hold up or stop an alarm. */
class EchoService : Service() {

    companion object {
        private const val EXTRA_ECHO = "echo"
        private const val ACTION_PLAY = "com.fatherman.calendaralarm.ECHO_PLAY"
        private const val ACTION_STOP = "com.fatherman.calendaralarm.ECHO_STOP"
        private const val CHANNEL = "echo_line"
        private const val NOTIF_ID = 48
        private const val NOTIF_FAILED = 47
        /** The phone can be without internet for a moment after waking up. */
        private const val KEEP_TRYING = 90_000L
        /** How long a recording waits for other alarms to stop ringing. */
        private const val KEEP_WAITING = 600_000L
        /** A moment of silence after the alarm, so the Echo hears the recording from its first word. */
        internal var pause = 1_200L

        private fun send(ctx: Context, i: Intent) {
            try {
                try {
                    // Android ends the whole app, a ringing alarm included, when a service started the other way is
                    // late with its notice. This way needs the app to be in use, which it is during an alarm.
                    ctx.startService(i)
                } catch (_: IllegalStateException) {
                    ctx.startForegroundService(i)
                }
            } catch (t: Throwable) {
                AlarmLog.add(ctx, "Play after dismiss not started: " + t.javaClass.simpleName)
            }
        }

        internal fun playIntent(ctx: Context, e: Echo): Intent =
            Intent(ctx, EchoService::class.java).setAction(ACTION_PLAY).putExtra(EXTRA_ECHO, RingJson.write(e).toString())

        fun play(ctx: Context, e: Echo) {
            if (e.ready) send(ctx, playIntent(ctx, e))
        }

        /** A notice that stays until he sees it; tapping it opens the Echo settings. */
        private fun tell(ctx: Context, words: String) {
            try {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("echo_problem", "Play after dismiss problems", NotificationManager.IMPORTANCE_DEFAULT))
                val open = MainActivity.opening(ctx, 62, MainActivity.SETTINGS, SettingsScreen.ECHO)
                nm.notify(NOTIF_FAILED, Notification.Builder(ctx, "echo_problem").appIcon(ctx)
                    .setContentTitle("Play after dismiss").setContentText(words).setStyle(Notification.BigTextStyle().bigText(words))
                    .setContentIntent(open).setAutoCancel(true).build())
            } catch (_: Throwable) {
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    /** Starts still being asked for. They do not touch each other. */
    private var busy = 0
    private var lastStart = 0
    /** Goes up with each tap on Stop; what was asked for before it stays silent. */
    @Volatile
    private var stops = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        lastStart = startId
        if (intent?.action == ACTION_STOP) {
            stops++
            ClipPlayer.stop()
            AlarmLog.add(this, "STOPPED by him: play after dismiss")
        }
        val e = if (intent?.action == ACTION_PLAY) RingJson.echo(intent.getStringExtra(EXTRA_ECHO) ?: "")?.takeIf { it.ready } else null
        if (e != null) begin(e)
        // With an id, music asked for this instant is not cut off.
        if (busy == 0) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun begin(e: Echo) {
        // Held from here on, so the phone cannot fall asleep before the thread runs.
        val lock = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:echo")
        lock.setReferenceCounted(false)
        lock.acquire(KEEP_WAITING + (Clips.MAX_SECONDS + 60) * 1000L)
        busy++
        Thread {
            try {
                ask(e)
            } catch (t: Throwable) {
                val words = "It did not play. " + Alexa.why(t)
                AlarmLog.add(this, "PLAY AFTER DISMISS: $words")
                tell(this, words)
            } finally {
                lock.release()
                main.post {
                    busy--
                    if (busy == 0) stopSelf(lastStart)
                }
            }
        }.start()
    }

    private fun ask(e: Echo) {
        val there = Alexa.all(this).filter { it.id in e.ids }
        val m = there.randomOrNull() ?: throw Alexa.Refused(0, "Its file was deleted")
        if (m.clip != null) {
            speak(m)
            return
        }
        val until = SystemClock.elapsedRealtime() + KEEP_TRYING
        var wait = 2_000L
        while (true) {
            try {
                Alexa.start(m)
                break
            } catch (x: Alexa.Refused) {
                // Asking again cannot help when the address itself is wrong.
                if (x.code in 400..499 || SystemClock.elapsedRealtime() > until) throw x
            } catch (x: java.io.IOException) {
                if (SystemClock.elapsedRealtime() > until) throw x
            }
            Thread.sleep(wait)
            wait = minOf(wait * 2, 15_000L)
        }
        AlarmLog.add(this, "ROUTINE asked for: " + m.name)
        getSystemService(NotificationManager::class.java).cancel(NOTIF_FAILED)
    }

    /** Plays his recording once nothing rings any more. */
    private fun speak(m: Music) {
        val f = Clips.file(this, m.id)
        if (!f.exists()) throw Alexa.Refused(0, "The file \"${m.name}\" is missing")
        val until = SystemClock.elapsedRealtime() + KEEP_WAITING
        val asked = stops
        do {
            Thread.sleep(pause)
            if (stops != asked) return
            if (SystemClock.elapsedRealtime() > until) throw Alexa.Refused(0, "Another alarm kept ringing")
        } while (AlarmService.running)
        val over = java.util.concurrent.CountDownLatch(1)
        var whole = false
        main.post {
            if (stops != asked) {
                over.countDown()
                return@post
            }
            AlarmLog.add(this, "PLAYING after dismiss: " + m.name)
            ClipPlayer.play(this, f) {
                whole = it
                over.countDown()
            }
        }
        val ended = over.await(Clips.MAX_SECONDS + 15L, java.util.concurrent.TimeUnit.SECONDS)
        if (!ended) main.post { ClipPlayer.stop() }
        if (stops != asked) return
        if (!whole) throw Alexa.Refused(0, "\"${m.name}\" did not play to its end")
        AlarmLog.add(this, "PLAYED after dismiss: " + m.name)
        getSystemService(NotificationManager::class.java).cancel(NOTIF_FAILED)
    }

    private fun goForeground() {
        try {
            Notices.quietly(
                getSystemService(NotificationManager::class.java),
                NotificationChannel(CHANNEL, "Play after dismiss", NotificationManager.IMPORTANCE_LOW), "echo"
            )
            val stop = PendingIntent.getService(
                this, 63, Intent(this, EchoService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, CHANNEL).appIcon(this).setContentTitle("Playing after dismiss")
                .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build()
            if (Build.VERSION.SDK_INT < 34) {
                startForeground(NOTIF_ID, n)
                return
            }
            try {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } catch (_: SecurityException) {
                // Only alarm apps may use that type; if Android ever takes that away, this one still works.
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            }
        } catch (t: Throwable) {
            AlarmLog.add(this, "Echo notice refused: " + t.javaClass.simpleName)
        }
    }
}
