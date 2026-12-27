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
 * The heads-up before leaving: a notification with its own sound, vibration and flashlight for a few seconds.
 * It is not an alarm, so nothing has to be turned off and the notification stays afterwards.
 */
class ChimeService : Service() {

    companion object {
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_RING = "ring"
        private const val ACTION_STOP = "com.fatherman.calendaralarm.CHIME_STOP"
        private const val NOTIF_ID = 46
        /** How long it plays at its full volume; a fade in comes before that. */
        private const val LASTS = 10_000L
        /** The longest fade in, in seconds. */
        const val MOST_FADE = 60

        private var live: ChimeService? = null

        fun start(ctx: Context, a: Alarm) {
            // Beside a ringing alarm it would only be in the way.
            if (AlarmService.running) return Notices.headsUp(ctx, a)
            try {
                val ring = a.ring ?: Prefs(ctx).usualRing()
                ctx.startForegroundService(
                    Intent(ctx, ChimeService::class.java).putExtra(EXTRA_TITLE, a.title).putExtra(EXTRA_TEXT, a.label)
                        .putExtra(EXTRA_RING, RingJson.write(ring).toString())
                )
            } catch (t: Throwable) {
                AlarmLog.add(ctx, "Heads-up sound not started: " + t.javaClass.simpleName)
                Notices.headsUp(ctx, a)
            }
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            note?.let { foreground(it) }
            silence()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val n = build(intent?.getStringExtra(EXTRA_TITLE) ?: "Heads-up", intent?.getStringExtra(EXTRA_TEXT) ?: "")
        note = n
        foreground(n)
        val ring = (RingJson.parse(intent?.getStringExtra(EXTRA_RING) ?: "") ?: Prefs(this).usualRing()).let { it.copy(fade = minOf(it.fade, MOST_FADE)) }
        val lasts = LASTS + ring.fade * 1000L
        silence()
        if (AlarmService.running) {
            end()
            return START_NOT_STICKY
        }
        live = this
        RingTest.stop()
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:chime").also { it.acquire(lasts + 5_000L) }
        sound = AlarmSound(this, ring).also { it.start() }
        Buzz.start(this, ring.vibrate, ring.power, ring.pace)
        Strobe.start(this, ring.strobe, ring.flash, ring.blink)
        handler.postDelayed({ end() }, lasts)
        return START_NOT_STICKY
    }

    private fun build(title: String, text: String): Notification {
        Notices.createChannels(this)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        // Swiping it away also ends the sound.
        val stop = PendingIntent.getService(
            this, 8, Intent(this, ChimeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, Notices.CHANNEL_CHIME).appIcon(this)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setDeleteIntent(stop)
            .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PUBLIC).build()
    }

    private fun foreground(n: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(NOTIF_ID, n)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Heads-up notice refused: " + t.javaClass.simpleName)
        }
    }

    private fun silence() {
        handler.removeCallbacksAndMessages(null)
        val s = sound
        sound = null
        if (s != null) {
            s.stop()
            Buzz.stop(this)
            Strobe.stop(this)
        }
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
