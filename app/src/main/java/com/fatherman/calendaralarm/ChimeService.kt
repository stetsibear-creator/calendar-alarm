package com.fatherman.calendaralarm

import android.app.Notification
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

/**
 * A notification, like the heads-up before leaving or one of his own alarms that he made one: its own short sound and the phone's usual vibration.
 * It is not an alarm, so nothing has to be turned off and the notification stays afterwards.
 */
class ChimeService : Service() {

    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_RING = "ring"
        private const val ACTION_STOP = "com.fatherman.calendaralarm.CHIME_STOP"
        private const val EXTRA_NOTE = "note"
        private const val EXTRA_MADE = "made"

        /** One place per notification, so two of them can stand beside each other. A repeat takes the place of the last one. */
        fun noteId(a: Alarm) = 100_000 + (a.id.substringBefore('@').hashCode() and 0xffff)

        /** Under its name. How often it repeats is nothing to be told then. */
        fun words(a: Alarm) = if (a.source == Alarm.SOURCE_REMINDER) "" else a.label

        /** The longest fade in, in seconds: the whole sound is over in six. */
        const val MOST_FADE = 5

        private var live: ChimeService? = null

        fun start(ctx: Context, a: Alarm) {
            // Beside a ringing alarm it would only be in the way.
            if (AlarmService.running) return Notices.headsUp(ctx, a)
            try {
                val ring = a.ring ?: Prefs(ctx).usualRing()
                ctx.startForegroundService(
                    Intent(ctx, ChimeService::class.java).putExtra(EXTRA_TITLE, a.title).putExtra(EXTRA_TEXT, words(a)).putExtra(EXTRA_NOTE, noteId(a))
                        .putExtra(EXTRA_RING, RingJson.write(ring).toString())
                )
            } catch (t: Throwable) {
                AlarmLog.add(ctx, "Heads-up sound not started: " + t.javaClass.simpleName)
                Notices.headsUp(ctx, a)
            }
        }

        /** Plays [ring] as a notification's sound under [note], which is shown as [id] already: "Are you up?". */
        fun play(ctx: Context, ring: Ring, id: Int, note: Notification) {
            ctx.startForegroundService(
                Intent(ctx, ChimeService::class.java).putExtra(EXTRA_NOTE, id).putExtra(EXTRA_MADE, note)
                    .putExtra(EXTRA_RING, RingJson.write(ring).toString())
            )
        }

        /** Takes the notification [id] away, with its sound if that still plays. */
        fun clear(ctx: Context, id: Int) = Handler(Looper.getMainLooper()).post {
            live?.takeIf { it.noteId == id }?.let {
                it.silence()
                it.stopForeground(STOP_FOREGROUND_REMOVE)
                it.stopSelf()
            }
            ctx.getSystemService(android.app.NotificationManager::class.java).cancel(id)
        }

        /** A real alarm takes over the sound, vibration and flashlight. */
        fun hush() {
            live?.end()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var sound: AlarmSound? = null
    private var wake: PowerManager.WakeLock? = null
    private var note: Notification? = null
    private var noteId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            // An older one was swiped away while a new one plays.
            if (note != null && intent.getIntExtra(EXTRA_NOTE, noteId) != noteId) return START_NOT_STICKY
            note?.let { foreground(it) }
            silence()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        // The one before it stays where it is.
        if (note != null) stopForeground(STOP_FOREGROUND_DETACH)
        noteId = intent?.getIntExtra(EXTRA_NOTE, 0)?.takeIf { it != 0 } ?: 100_000
        @Suppress("DEPRECATION")
        val n = intent?.getParcelableExtra<Notification>(EXTRA_MADE)
            ?: build(intent?.getStringExtra(EXTRA_TITLE) ?: "Heads-up", intent?.getStringExtra(EXTRA_TEXT) ?: "")
        note = n
        foreground(n)
        val ring = (RingJson.parse(intent?.getStringExtra(EXTRA_RING) ?: "") ?: Prefs(this).usualRing()).let { it.copy(fade = minOf(it.soundIn, MOST_FADE), soundFade = 0) }
        val lasts = Sounds.NOTICE_MS
        silence()
        if (AlarmService.running) {
            end()
            return START_NOT_STICKY
        }
        live = this
        RingTest.stop()
        com.fatherman.lucidalarms.PageTest.stop()
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:chime").also { it.acquire(lasts + 5_000L) }
        sound = AlarmSound(this, ring, chime = true).also { it.start() }
        handler.postDelayed({ end() }, lasts)
        return START_NOT_STICKY
    }

    private fun build(title: String, text: String): Notification {
        Notices.createChannels(this)
        val open = MainActivity.opening(this)
        // Swiping it away also ends the sound.
        val stop = PendingIntent.getService(
            this, noteId, Intent(this, ChimeService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_NOTE, noteId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, Notices.CHANNEL_CHIME).appIcon(this)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setDeleteIntent(stop)
            .setAutoCancel(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PUBLIC).build()
    }

    private fun foreground(n: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(noteId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(noteId, n)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Heads-up notice refused: " + t.javaClass.simpleName)
        }
    }

    private fun silence() {
        handler.removeCallbacksAndMessages(null)
        val s = sound
        sound = null
        s?.stop()
        wake?.let { if (it.isHeld) it.release() }
        wake = null
        live = null
    }

    /** The sound ends; the words stay until he clears them. */
    private fun end() {
        silence()
        stopForeground(STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onDestroy() {
        silence()
        super.onDestroy()
    }
}
