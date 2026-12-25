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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/**
 * Starts a playlist on the Echo, raises its volume and stops it later. Its own service, so nothing about the
 * music can hold up or stop an alarm.
 */
class EchoService : Service() {

    companion object {
        private const val EXTRA_ECHO = "echo"
        private const val EXTRA_LIST = "list"
        /** What Spotify said was playing once it had started; "" if it did not say. */
        private const val EXTRA_SEEN = "seen"
        private const val EXTRA_TURN = "turn"
        private const val ACTION_PLAY = "com.fatherman.calendaralarm.ECHO_PLAY"
        private const val ACTION_PAUSE = "com.fatherman.calendaralarm.ECHO_PAUSE"
        /** The end of "stop after": only stops the playlist this app started. */
        private const val ACTION_END = "com.fatherman.calendaralarm.ECHO_END"
        private const val CHANNEL = "echo"
        private const val NOTIF_ID = 48
        private const val NOTIF_FAILED = 47
        /** A speaker that has been idle can take a while to answer. */
        private const val KEEP_TRYING = 120_000L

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
                AlarmLog.add(ctx, "Echo music not started: " + t.javaClass.simpleName)
            }
        }

        internal fun playIntent(ctx: Context, e: Echo): Intent =
            Intent(ctx, EchoService::class.java).setAction(ACTION_PLAY).putExtra(EXTRA_ECHO, RingJson.write(e).toString())

        internal fun endIntent(ctx: Context, list: String, seen: String, turn: Long): Intent =
            Intent(ctx, EchoService::class.java).setAction(ACTION_END).putExtra(EXTRA_LIST, list).putExtra(EXTRA_SEEN, seen)
                .putExtra(EXTRA_TURN, turn)

        fun play(ctx: Context, e: Echo) {
            if (e.ready) send(ctx, playIntent(ctx, e))
        }

        fun pause(ctx: Context) = send(ctx, Intent(ctx, EchoService::class.java).setAction(ACTION_PAUSE))

        private fun endPending(ctx: Context, list: String = "", seen: String = "", turn: Long = 0L) = PendingIntent.getForegroundService(
            ctx, 12, endIntent(ctx, list, seen, turn), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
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
            tell(ctx, "Your Spotify sign-in ends soon. Tap to sign in again.")
        }
    }

    private val main = Handler(Looper.getMainLooper())
    /** The one thread that may talk to the Echo; an older one stops at its next step. */
    @Volatile
    private var worker: Thread? = null
    /** Which start of the music [worker] is busy with, or 0. */
    private var busyWith = 0L
    /** A "stop after" that came while newer music was starting. It counts only if that music fails. */
    private var late: Intent? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        lastStart = startId
        try {
            take(intent)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Echo music: " + t.javaClass.simpleName)
        }
        // With an id, music asked for this instant is not cut off.
        if (worker == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    private fun take(i: Intent?) {
        when (i?.action) {
            ACTION_PLAY -> {
                val e = RingJson.echo(i.getStringExtra(EXTRA_ECHO) ?: "")?.takeIf { it.ready } ?: return
                val turn = maxOf(System.currentTimeMillis(), busyWith + 1)
                begin(turn, "Music did not start. ", e.fade * 1000L + 5 * KEEP_TRYING) { start(e, turn) }
            }
            ACTION_PAUSE -> {
                late = null
                getSystemService(AlarmManager::class.java).cancel(endPending(this))
                begin(0L, "Music did not stop. ", 2 * KEEP_TRYING) { stop(20_000L) { true } }
            }
            ACTION_END -> {
                val turn = i.getLongExtra(EXTRA_TURN, 0L)
                val list = i.getStringExtra(EXTRA_LIST) ?: return
                val seen = i.getStringExtra(EXTRA_SEEN) ?: ""
                if (worker != null && busyWith != turn) late = i
                else begin(turn, "Music did not stop. ", 3 * KEEP_TRYING) {
                    if (turn == Spotify.turn(this)) stop(KEEP_TRYING) { it == seen || Echo.same(it, list) }
                }
            }
        }
    }

    private fun begin(turn: Long, failed: String, atMost: Long, work: () -> Unit) {
        // Held from here on, so the phone cannot fall asleep before the thread runs.
        val lock = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:echo")
        lock.setReferenceCounted(false)
        lock.acquire(atMost)
        val before = worker
        busyWith = turn
        val next = Thread { run(before, lock, failed, work) }
        worker = next
        before?.interrupt()
        next.start()
    }

    private fun run(before: Thread?, lock: PowerManager.WakeLock, failed: String, work: () -> Unit) {
        val me = Thread.currentThread()
        try {
            // Two at once would undo each other's steps.
            before?.join(15_000L)
            alive()
            work()
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            if (worker === me) {
                val words = failed + Spotify.why(t)
                AlarmLog.add(this, "ECHO: $words")
                tell(this, words)
                if (MainActivity.showing) main.post { android.widget.Toast.makeText(this, words, android.widget.Toast.LENGTH_LONG).show() }
            }
        } finally {
            lock.release()
            main.post { ended(me) }
        }
    }

    private fun ended(me: Thread) {
        if (worker !== me) return
        worker = null
        late?.let {
            late = null
            take(it)
        }
        if (worker == null) stopSelf(lastStart)
    }

    /** Going online can swallow an interruption, so this is asked before every step instead. */
    private fun alive() {
        if (worker !== Thread.currentThread()) throw InterruptedException()
    }

    private fun pause(ms: Long) {
        alive()
        if (ms > 0) Thread.sleep(ms)
        alive()
    }

    /** Steps that help but are not needed: an answer of "no" does not stop the rest. */
    private fun maybe(step: () -> Unit): Boolean {
        alive()
        try {
            step()
            return true
        } catch (_: Spotify.Refused) {
        } catch (_: java.io.IOException) {
        }
        alive()
        return false
    }

    private fun look(): Spotify.Now? {
        var now: Spotify.Now? = null
        maybe { now = Spotify.now(this) }
        return now
    }

    private fun on(s: Speaker, now: Spotify.Now) = now.speaker == s.id || now.name.equals(s.name, true)

    private fun start(e: Echo, turn: Long) {
        val list = e.lists.random()
        val known = Spotify.playlists(this).firstOrNull { it.uri == list }
        val quiet = if (e.fade > 0) minOf(5, e.volume) else e.volume
        val (speaker, now) = reach(e, list, known?.count ?: 0, quiet)

        Spotify.setTurn(this, turn)
        AlarmLog.add(this, "ECHO music started: " + (known?.name ?: "playlist") + if (e.shuffle) ", shuffled" else "")
        getSystemService(NotificationManager::class.java).cancel(NOTIF_FAILED)
        // Replaces the end of whatever played before.
        val am = getSystemService(AlarmManager::class.java)
        am.cancel(endPending(this))
        if (e.stop > 0) {
            val at = System.currentTimeMillis() + e.stop * AlarmLogic.MINUTE
            val end = endPending(this, list, now.from, turn)
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, end)
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, end)
            }
        }
        try {
            if (now.volume >= 0 && now.volume != quiet) maybe { Spotify.volume(this, speaker.id, quiet) }
            if (e.fade > 0) fade(speaker, list, now.from, quiet, e.volume, e.fade)
        } catch (x: IllegalStateException) {
            // It does play, so it must not be reported as not started.
            AlarmLog.add(this, "ECHO volume: " + Spotify.why(x))
        }
    }

    /** Tries until the playlist really plays. */
    private fun reach(e: Echo, list: String, songs: Int, quiet: Int): Pair<Speaker, Spotify.Now> {
        val until = SystemClock.elapsedRealtime() + KEEP_TRYING
        var wait = 3_000L
        var tries = 0
        var asked = false
        while (true) {
            alive()
            tries++
            val problem: Exception = try {
                val speaker = Spotify.findSpeaker(this)
                // It may have begun after all since the last try; asking again would jump to another song.
                if (asked) playing(speaker, list, 1)?.let { return speaker to it }
                maybe { Spotify.wake(this, speaker.id) }
                pause(1_200)
                // Before the music, so it never starts too loud.
                maybe { Spotify.volume(this, speaker.id, quiet) }
                maybe { Spotify.shuffle(this, speaker.id, e.shuffle) }
                // Spotify begins a shuffled playlist with its first song, so a random one is asked for. That one
                // may be gone or not playable, so later tries leave it out.
                val first = if (e.shuffle && songs > 1 && tries <= 3) (0 until songs).random() else -1
                alive()
                Spotify.play(this, speaker.id, list, first)
                asked = true
                pause(1_000)
                maybe { Spotify.shuffle(this, speaker.id, e.shuffle) }
                maybe { Spotify.volume(this, speaker.id, quiet) }
                if (e.shuffle && first < 0 && songs != 1) maybe { Spotify.next(this, speaker.id) }
                playing(speaker, list, 4)?.let { return speaker to it }
                IllegalStateException("The Echo did not play it")
            } catch (x: Spotify.SignIn) {
                throw x
            } catch (x: Spotify.Refused) {
                x
            } catch (x: java.io.IOException) {
                x
            }
            if (SystemClock.elapsedRealtime() > until) throw problem
            pause(wait)
            wait = minOf(wait * 2, 15_000L)
        }
    }

    /** What the Echo plays once it plays, looking up to [looks] times. */
    private fun playing(s: Speaker, list: String, looks: Int): Spotify.Now? {
        var other: Spotify.Now? = null
        for (i in 1..looks) {
            if (i > 1) pause(1_500)
            val now = look() ?: continue
            if (!now.playing || !on(s, now)) continue
            if (now.from.isEmpty() || Echo.same(now.from, list)) return now
            other = now
        }
        // Asked for and playing, only under another name.
        return if (looks > 1) other else null
    }

    /** Louder in small steps. If he changes the volume or the music himself, his choice stays. */
    private fun fade(s: Speaker, list: String, seen: String, low: Int, high: Int, seconds: Int) {
        val steps = Echo.steps(low, high, seconds)
        val begin = SystemClock.elapsedRealtime()
        var before = low
        var last = low
        var silent = 0
        for ((ms, volume) in steps) {
            pause(maxOf(0L, begin + ms - SystemClock.elapsedRealtime()))
            val now = look()
            if (now != null) {
                // A short gap between two songs is not him.
                silent = if (now.playing) 0 else silent + 1
                if (silent >= 3 || !on(s, now) || !(now.from.isEmpty() || now.from == seen || Echo.same(now.from, list))) return
                if (Echo.touched(now.volume, before, last)) return
            }
            var set = maybe { Spotify.volume(this, s.id, volume) }
            // The last one is the volume he chose, so it is worth more tries.
            if (volume == high) repeat(3) {
                if (!set) {
                    pause(3_000)
                    set = maybe { Spotify.volume(this, s.id, volume) }
                }
            }
            if (set) {
                before = last
                last = volume
            }
        }
    }

    /** [ours] is given what the Echo plays from and says whether that may be stopped. */
    private fun stop(keepTrying: Long, ours: (String) -> Boolean) {
        val until = SystemClock.elapsedRealtime() + keepTrying
        while (true) {
            alive()
            try {
                halt(ours)
                // Music that was only just asked for starts a moment later.
                pause(2_500)
                halt(ours)
                return
            } catch (x: Spotify.Refused) {
                if (SystemClock.elapsedRealtime() > until) throw x
            } catch (x: java.io.IOException) {
                if (SystemClock.elapsedRealtime() > until) throw x
            }
            pause(4_000)
        }
    }

    private fun halt(ours: (String) -> Boolean) {
        val now = Spotify.now(this) ?: return
        val s = Spotify.speaker(this) ?: return
        if (!now.playing || !on(s, now) || !ours(now.from)) return
        alive()
        try {
            Spotify.pause(this, now.speaker)
        } catch (x: Spotify.Refused) {
            // The answer when it has just stopped by itself.
            if (x.code != 403) throw x
        }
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

    override fun onDestroy() {
        val w = worker
        worker = null
        late = null
        w?.interrupt()
        super.onDestroy()
    }
}
