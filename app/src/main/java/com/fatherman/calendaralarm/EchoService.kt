package com.fatherman.calendaralarm

import android.app.AlarmManager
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

/**
 * Starts a playlist on the Echo, raises its volume and stops it later. Its own service, so nothing about the
 * music can hold up or stop an alarm.
 */
class EchoService : Service() {

    companion object {
        private const val EXTRA_ECHO = "echo"
        private const val EXTRA_LIST = "list"
        private const val ACTION_PLAY = "com.fatherman.calendaralarm.ECHO_PLAY"
        private const val ACTION_PAUSE = "com.fatherman.calendaralarm.ECHO_PAUSE"
        /** The end of "stop after": only stops the playlist this app started. */
        private const val ACTION_END = "com.fatherman.calendaralarm.ECHO_END"
        private const val CHANNEL = "echo"
        private const val NOTIF_ID = 46
        private const val NOTIF_FAILED = 47
        /** A speaker that has been idle can take a while to answer. */
        private const val KEEP_TRYING = 120_000L

        private fun send(ctx: Context, i: Intent) {
            try {
                ctx.startForegroundService(i)
            } catch (t: Throwable) {
                AlarmLog.add(ctx, "Echo music not started: " + t.javaClass.simpleName)
            }
        }

        fun play(ctx: Context, e: Echo) {
            if (!e.ready) return
            send(ctx, Intent(ctx, EchoService::class.java).setAction(ACTION_PLAY).putExtra(EXTRA_ECHO, RingJson.write(e).toString()))
        }

        fun pause(ctx: Context) = send(ctx, Intent(ctx, EchoService::class.java).setAction(ACTION_PAUSE))

        private fun endPending(ctx: Context, list: String) = PendingIntent.getForegroundService(
            ctx, 12, Intent(ctx, EchoService::class.java).setAction(ACTION_END).putExtra(EXTRA_LIST, list),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        /** A notice that stays until he sees it; tapping it opens the Spotify settings. */
        fun tell(ctx: Context, words: String) {
            try {
                val nm = ctx.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(NotificationChannel("echo_problem", "Echo music problems", NotificationManager.IMPORTANCE_DEFAULT))
                val open = PendingIntent.getActivity(
                    ctx, 13, Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.SETTINGS)
                        .putExtra(MainActivity.EXTRA_PANEL, SettingsScreen.SPOTIFY)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                nm.notify(NOTIF_FAILED, Notification.Builder(ctx, "echo_problem").setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Echo music").setContentText(words).setStyle(Notification.BigTextStyle().bigText(words))
                    .setContentIntent(open).setAutoCancel(true).build())
            } catch (_: Throwable) {
            }
        }

        /** Spotify ends each sign-in after 6 months, which would otherwise only show when the music stays away. */
        fun remindSignIn(ctx: Context) {
            if (!Spotify.signInRunsOut(ctx)) return
            val prefs = Prefs(ctx)
            if (System.currentTimeMillis() - prefs.spotifyReminded < 24 * AlarmLogic.HOUR) return
            prefs.spotifyReminded = System.currentTimeMillis()
            tell(ctx, "Spotify ends its sign-in every 6 months. Sign in again so the music keeps working.")
        }
    }

    @Volatile
    private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        val work: (() -> Unit)? = when (intent?.action) {
            ACTION_PLAY -> RingJson.echo(intent.getStringExtra(EXTRA_ECHO) ?: "")?.let { e -> { start(e) } }
            ACTION_PAUSE -> ({ stop("") })
            ACTION_END -> ({ stop(intent.getStringExtra(EXTRA_LIST) ?: "") })
            else -> null
        }
        if (work == null) {
            if (worker == null) stopSelf()
            return START_NOT_STICKY
        }
        // The end of an earlier alarm's music must not break off a newer one that is still fading in.
        worker?.interrupt()
        worker = Thread { run(work) }.also { it.start() }
        return START_NOT_STICKY
    }

    private fun run(work: () -> Unit) {
        val me = Thread.currentThread()
        val lock = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:echo")
        try {
            lock.acquire(3 * AlarmLogic.HOUR)
            work()
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            if (!me.isInterrupted) {
                val why = t.message ?: t.javaClass.simpleName
                AlarmLog.add(this, "ECHO music failed: $why")
                tell(this, "The music did not start. $why")
            }
        } finally {
            if (lock.isHeld) lock.release()
            if (worker === me) {
                worker = null
                stopSelf()
            }
        }
    }

    /** Steps that help but are not needed: an answer of "no" does not stop the rest. */
    private fun maybe(step: () -> Unit) {
        try {
            step()
        } catch (_: Spotify.Refused) {
        } catch (_: java.io.IOException) {
        }
    }

    private fun start(e: Echo) {
        val list = e.lists.random()
        val known = Spotify.playlists(this).firstOrNull { it.uri == list }
        // Spotify always begins a shuffled playlist with its first song, so a random one is asked for.
        val songs = known?.count ?: 0
        var first = if (e.shuffle && songs > 1) (0 until songs).random() else -1
        val quiet = if (e.fade > 0) minOf(5, e.volume) else e.volume
        val until = System.currentTimeMillis() + KEEP_TRYING
        var speaker: Speaker
        var wait = 3_000L
        while (true) {
            var problem: Exception
            try {
                speaker = Spotify.findSpeaker(this)
                maybe { Spotify.wake(this, speaker.id) }
                Thread.sleep(1_200)
                // Before the music, so it never starts too loud.
                maybe { Spotify.volume(this, speaker.id, quiet) }
                maybe { Spotify.shuffle(this, speaker.id, e.shuffle) }
                Spotify.play(this, speaker.id, list, first)
                Thread.sleep(1_000)
                maybe { Spotify.shuffle(this, speaker.id, e.shuffle) }
                maybe { Spotify.volume(this, speaker.id, quiet) }
                if (playing(speaker)) break
                problem = IllegalStateException("The speaker did not start playing")
            } catch (x: Spotify.SignIn) {
                throw x
            } catch (x: Spotify.Refused) {
                // The playlist may have become shorter since it was loaded.
                if (x.code == 400) first = -1
                problem = x
            } catch (x: java.io.IOException) {
                problem = IllegalStateException("No internet, or Spotify did not answer")
            }
            if (System.currentTimeMillis() > until) throw problem
            Thread.sleep(wait)
            wait = minOf(wait * 2, 15_000L)
        }
        AlarmLog.add(this, "ECHO music started: " + (known?.name ?: "playlist") + if (e.shuffle) ", shuffled" else "")
        val am = getSystemService(AlarmManager::class.java)
        am.cancel(endPending(this, list))
        if (e.stop > 0) {
            val at = System.currentTimeMillis() + e.stop * AlarmLogic.MINUTE
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, endPending(this, list))
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, endPending(this, list))
            }
        }
        if (e.fade > 0) fade(speaker, list, quiet, e.volume, e.fade)
    }

    private fun playing(s: Speaker): Boolean {
        repeat(4) {
            val now = try { Spotify.now(this) } catch (_: java.io.IOException) { null }
            if (now != null && now.playing && (now.speaker == s.id || now.name == s.name)) return true
            Thread.sleep(1_500)
        }
        return false
    }

    /** Louder in small steps. If he changes the volume or the music himself, his choice stays. */
    private fun fade(s: Speaker, list: String, from: Int, to: Int, seconds: Int) {
        val steps = Echo.steps(from, to, seconds)
        val begin = android.os.SystemClock.elapsedRealtime()
        var last = from
        for ((ms, volume) in steps) {
            val wait = begin + ms - android.os.SystemClock.elapsedRealtime()
            if (wait > 0) Thread.sleep(wait)
            val now = try { Spotify.now(this) } catch (_: Exception) { null }
            if (now != null) {
                if (!now.playing || (now.from.isNotEmpty() && now.from != list)) return
                if (now.volume >= 0 && kotlin.math.abs(now.volume - last) > 4) return
            }
            maybe { Spotify.volume(this, s.id, volume) }
            last = volume
        }
    }

    /** [list] is the only playlist that may be stopped, or "" for whatever is playing on the Echo. */
    private fun stop(list: String) {
        val now = Spotify.now(this) ?: return
        val s = Spotify.speaker(this) ?: return
        if (!now.playing || (now.speaker != s.id && now.name != s.name)) return
        if (list.isNotEmpty() && now.from != list) return
        Spotify.pause(this, now.speaker)
        AlarmLog.add(this, "ECHO music stopped")
    }

    private fun goForeground() {
        try {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, "Echo music", NotificationManager.IMPORTANCE_LOW))
            val stop = PendingIntent.getForegroundService(
                this, 14, Intent(this, EchoService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_stat).setContentTitle("Echo music")
                .addAction(Notification.Action.Builder(null, "Stop music", stop).build()).build()
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(NOTIF_ID, n)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Echo notice refused: " + t.javaClass.simpleName)
        }
    }

    override fun onDestroy() {
        worker?.interrupt()
        worker = null
        super.onDestroy()
    }
}
