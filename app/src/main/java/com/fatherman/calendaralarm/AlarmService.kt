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
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator

class AlarmService : Service() {

    class Ring(
        val title: String,
        val label: String,
        val start: Long,
        val allDay: Boolean,
        val snoozeCount: Int
    )

    companion object {
        const val ACTION_RING = "com.fatherman.calendaralarm.RING"
        const val ACTION_DISMISS = "com.fatherman.calendaralarm.DISMISS"
        const val ACTION_SNOOZE = "com.fatherman.calendaralarm.SNOOZE"
        const val ACTION_UPDATE = "com.fatherman.calendaralarm.UPDATE"

        const val EXTRA_TITLE = "title"
        const val EXTRA_LABEL = "label"
        const val EXTRA_START = "start"
        const val EXTRA_ALL_DAY = "allDay"
        const val EXTRA_SNOOZE_COUNT = "snoozeCount"

        private const val CHANNEL_ALARM = "alarms"
        private const val CHANNEL_MISSED = "missed"
        private const val NOTIF_ID = 42
        private const val MISSED_ID = 43
        private const val AUTO_STOP_MS = 15L * 60L * 1000L

        private val ringsLock = Any()
        private val rings = ArrayList<Ring>()

        fun snapshot(): List<Ring> = synchronized(ringsLock) { ArrayList(rings) }
    }

    private var player: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var rampStep = 0

    private val autoStop = Runnable { stopAll(true) }

    private val ramp = object : Runnable {
        override fun run() {
            val p = player ?: return
            rampStep++
            val v = minOf(1f, 0.15f + rampStep * 0.0425f)
            try {
                p.setVolume(v, v)
            } catch (_: Throwable) {
            }
            if (v < 1f) handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        val alarmChannel = NotificationChannel(CHANNEL_ALARM, "Alarms", NotificationManager.IMPORTANCE_HIGH)
        alarmChannel.description = "Rings when a calendar event is coming up"
        alarmChannel.setSound(null, null)
        alarmChannel.enableVibration(false)
        alarmChannel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        alarmChannel.setBypassDnd(true)
        nm.createNotificationChannel(alarmChannel)
        val missedChannel = NotificationChannel(CHANNEL_MISSED, "Missed alarms", NotificationManager.IMPORTANCE_DEFAULT)
        nm.createNotificationChannel(missedChannel)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RING -> onRing(intent)
            ACTION_DISMISS -> stopAll(false)
            ACTION_SNOOZE -> snoozeAll()
            else -> if (snapshot().isEmpty()) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopSound()
        stopVibration()
        releaseWake()
        super.onDestroy()
    }

    private fun onRing(intent: Intent) {
        val ring = Ring(
            intent.getStringExtra(EXTRA_TITLE) ?: "Event",
            intent.getStringExtra(EXTRA_LABEL) ?: "",
            intent.getLongExtra(EXTRA_START, System.currentTimeMillis()),
            intent.getBooleanExtra(EXTRA_ALL_DAY, false),
            intent.getIntExtra(EXTRA_SNOOZE_COUNT, 0)
        )
        synchronized(ringsLock) { rings.add(ring) }
        showNotification()
        acquireWake()
        if (player == null) startSound()
        startVibration()
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, AUTO_STOP_MS)
        sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName))
    }

    private fun canSnooze(list: List<Ring>): Boolean {
        val max = Prefs(this).maxSnoozes
        return max > 0 && list.any { it.snoozeCount < max }
    }

    private fun showNotification() {
        val prefs = Prefs(this)
        val list = snapshot()
        val last = list.lastOrNull() ?: return
        val title = if (list.size == 1) last.title else list.size.toString() + " alarms ringing"
        val text = if (list.size == 1) last.label else list.joinToString(", ") { it.title }

        val openIntent = Intent(this, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val openPi = PendingIntent.getActivity(
            this, 1, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismissPi = PendingIntent.getService(
            this, 2, Intent(this, AlarmService::class.java).setAction(ACTION_DISMISS),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snoozePi = PendingIntent.getService(
            this, 3, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val b = Notification.Builder(this, CHANNEL_ALARM)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setFullScreenIntent(openPi, true)
            .setContentIntent(openPi)
            .addAction(Notification.Action.Builder(0, "Dismiss", dismissPi).build())
        if (canSnooze(list)) {
            b.addAction(
                Notification.Action.Builder(0, "Snooze " + prefs.snoozeMinutes + " min", snoozePi).build()
            )
        }
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun alarmAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

    private fun createPlayer(prefs: Prefs): MediaPlayer {
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(alarmAttributes())
            if (prefs.soundKey == "custom" && Sounds.hasCustom(this)) {
                mp.setDataSource(Sounds.customFile(this).absolutePath)
            } else {
                val afd = resources.openRawResourceFd(Sounds.builtinFor(prefs.soundKey).resId)
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
            }
            mp.isLooping = true
            mp.prepare()
            return mp
        } catch (t: Throwable) {
            mp.release()
            throw t
        }
    }

    private fun startSound() {
        val prefs = Prefs(this)
        var mp: MediaPlayer? = try {
            createPlayer(prefs)
        } catch (_: Throwable) {
            null
        }
        if (mp == null) {
            // Fallback: the phone's own alarm sound.
            mp = try {
                val m = MediaPlayer()
                m.setAudioAttributes(alarmAttributes())
                m.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                m.isLooping = true
                m.prepare()
                m
            } catch (_: Throwable) {
                null
            }
        }
        player = mp
        if (mp == null) return
        rampStep = 0
        val startVolume = if (prefs.rampUp) 0.15f else 1f
        mp.setVolume(startVolume, startVolume)
        mp.start()
        if (prefs.rampUp) handler.postDelayed(ramp, 1000L)
    }

    private fun stopSound() {
        handler.removeCallbacks(ramp)
        val p = player
        player = null
        if (p != null) {
            try {
                p.stop()
            } catch (_: Throwable) {
            }
            p.release()
        }
    }

    private fun startVibration() {
        if (!Prefs(this).vibrate) return
        val v = getSystemService(Vibrator::class.java) ?: return
        val pattern = longArrayOf(0, 500, 900, 500, 2500)
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        v.vibrate(VibrationEffect.createWaveform(pattern, 0), attrs)
    }

    private fun stopVibration() {
        getSystemService(Vibrator::class.java)?.cancel()
    }

    private fun acquireWake() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:ring")
        wl.acquire(AUTO_STOP_MS + 60_000L)
        wakeLock = wl
    }

    private fun releaseWake() {
        val wl = wakeLock
        wakeLock = null
        if (wl != null && wl.isHeld) wl.release()
    }

    private fun snoozeAll() {
        val prefs = Prefs(this)
        val list = snapshot()
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = System.currentTimeMillis() + prefs.snoozeMinutes * 60_000L
        val showPi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val max = prefs.maxSnoozes
        for (r in list) {
            if (max > 0 && r.snoozeCount < max) {
                val next = r.snoozeCount + 1
                val intent = Intent(this, AlarmService::class.java)
                    .setAction(ACTION_RING)
                    .setData(Uri.parse("calalarm://snooze/" + System.nanoTime()))
                    .putExtra(EXTRA_TITLE, r.title)
                    .putExtra(EXTRA_LABEL, "Snoozed " + next + " of " + max)
                    .putExtra(EXTRA_START, r.start)
                    .putExtra(EXTRA_ALL_DAY, r.allDay)
                    .putExtra(EXTRA_SNOOZE_COUNT, next)
                val pi = PendingIntent.getForegroundService(
                    this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                am.setAlarmClock(AlarmManager.AlarmClockInfo(at, showPi), pi)
            }
        }
        stopAll(false)
    }

    private fun stopAll(missed: Boolean) {
        val list: List<Ring> = synchronized(ringsLock) {
            val copy = ArrayList(rings)
            rings.clear()
            copy
        }
        handler.removeCallbacksAndMessages(null)
        stopSound()
        stopVibration()
        releaseWake()
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (missed && list.isNotEmpty()) postMissed(list)
        sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName))
        stopSelf()
    }

    private fun postMissed(list: List<Ring>) {
        val nm = getSystemService(NotificationManager::class.java)
        val openPi = PendingIntent.getActivity(
            this, 4, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, CHANNEL_MISSED)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Missed alarm")
            .setContentText(list.joinToString(", ") { it.title })
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        nm.notify(MISSED_ID, n)
    }
}
