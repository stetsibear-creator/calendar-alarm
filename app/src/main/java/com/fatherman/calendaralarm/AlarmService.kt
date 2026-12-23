package com.fatherman.calendaralarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Rings every alarm marked as ringing in the saved list, until Dismiss or Snooze.
 * It holds no alarm data of its own, so if Android kills it, a restart carries on where it stopped.
 */
class AlarmService : Service() {

    companion object {
        const val ACTION_RING = "com.fatherman.calendaralarm.RING"
        const val ACTION_DISMISS = "com.fatherman.calendaralarm.DISMISS"
        const val ACTION_SNOOZE = "com.fatherman.calendaralarm.SNOOZE"
        const val ACTION_HEARTBEAT = "com.fatherman.calendaralarm.HEARTBEAT"
        const val ACTION_SHOW = "com.fatherman.calendaralarm.SHOW"
        const val ACTION_QUIET = "com.fatherman.calendaralarm.QUIET"
        const val ACTION_UPDATE = "com.fatherman.calendaralarm.UPDATE"
        const val EXTRA_ID = "id"
        /** Set only by the alarm screen after the puzzle. The service is private to this app. */
        const val EXTRA_SOLVED = "solved"
        /** The alarms that were on screen when the button was tapped. */
        const val EXTRA_SHOWN = "shown"

        private const val NOTIF_ID = 42

        /** True while sound is on. False after a crash or kill, because the process is new. */
        @Volatile
        var running = false
            private set
    }

    private var sound: AlarmSound? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val buzzAgain = Runnable { if (running) startVibration() }

    /** The button on a must-read alarm: silent for the chosen seconds, then back by itself. */
    private fun hush() {
        val s = sound ?: return
        val seconds = Prefs(this).quietSeconds
        s.quiet(seconds)
        getSystemService(Vibrator::class.java)?.cancel()
        handler.removeCallbacks(buzzAgain)
        handler.postDelayed(buzzAgain, seconds * 1000L)
        AlarmLog.add(this, "QUIET $seconds s")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            handle(intent)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Error in alarm service: " + t.javaClass.simpleName + ": " + t.message)
        }
        // Android requires this within seconds of every start, whatever the reason was.
        goForeground()
        if (AlarmEngine.ringing(this).isEmpty()) {
            finish(startId)
            return START_NOT_STICKY
        }
        ring()
        return START_STICKY
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_RING -> {
                val id = intent.getStringExtra(EXTRA_ID)
                // A new alarm is heard at once, even during a quiet spell.
                if (id != null && AlarmEngine.startRinging(this, id)) {
                    sound?.quiet(0)
                    if (running) buzzAgain.run()
                }
            }
            ACTION_DISMISS -> AlarmEngine.dismissRinging(
                this, intent.getBooleanExtra(EXTRA_SOLVED, false), intent.getStringArrayExtra(EXTRA_SHOWN)?.toSet()
            )
            ACTION_SNOOZE -> AlarmEngine.snoozeRinging(this)
            ACTION_SHOW -> {}
            ACTION_QUIET -> hush()
            else -> if (!running && AlarmEngine.ringing(this).isNotEmpty()) {
                AlarmLog.add(this, "RESTARTED ringing after the app was stopped")
            }
        }
    }

    private fun ring() {
        val first = !running
        running = true
        acquireWake()
        if (first) {
            sound = AlarmSound(this).also { it.start() }
            startVibration()
        }
        AlarmEngine.startHeartbeat(this)
        announce()
        val app = applicationContext
        Thread { AlarmEngine.syncSafely(app) }.start()
    }

    private fun finish(startId: Int) {
        quiet()
        // First, so the closing banner cannot light the screen again if the power button is pressed now.
        stopForeground(STOP_FOREGROUND_REMOVE)
        announce()
        AlarmEngine.stopHeartbeat(this)
        // A snooze must be handed to Android before the phone is allowed to sleep or stop this app.
        AlarmEngine.syncSafely(this)
        releaseWake()
        // With an id, a new alarm that arrived this instant is not cut off.
        stopSelf(startId)
    }

    private fun quiet() {
        running = false
        handler.removeCallbacksAndMessages(null)
        sound?.stop()
        sound = null
        getSystemService(Vibrator::class.java)?.cancel()
    }

    private fun releaseWake() {
        val wl = wakeLock
        wakeLock = null
        if (wl != null && wl.isHeld) wl.release()
    }

    override fun onDestroy() {
        val cutOff = running
        quiet()
        releaseWake()
        if (cutOff) AlarmEngine.startHeartbeat(this, 2_000L)
        super.onDestroy()
    }

    private fun announce() = sendBroadcast(Intent(ACTION_UPDATE).setPackage(packageName))

    private fun servicePending(code: Int, action: String, shown: List<Alarm>): PendingIntent = PendingIntent.getForegroundService(
        this, code,
        Intent(this, AlarmService::class.java).setAction(action)
            .putExtra(EXTRA_SHOWN, shown.map { it.id }.toTypedArray()),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun notification(): Notification {
        val list = AlarmEngine.ringing(this)
        val open = PendingIntent.getActivity(
            this, 1,
            Intent(this, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = Notification.Builder(this, Notices.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(
                when (list.size) {
                    0 -> "Alarm"
                    1 -> list[0].title
                    else -> list.size.toString() + " alarms ringing"
                }
            )
            .setContentText(if (list.size == 1) list[0].label else list.joinToString(", ") { it.title })
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (list.isEmpty()) return b.build()
        b.setFullScreenIntent(open, true)
            .setContentIntent(open)
            // Swiping the notification away brings it back; it does not stop the alarm.
            .setDeleteIntent(servicePending(4, ACTION_SHOW, list))
        b.addAction(
            if (Reminders.forAlarms(this, list).isNotEmpty()) {
                Notification.Action.Builder(null, "Read to turn off", open).build()
            } else if (AlarmLogic.puzzleFor(list).isEmpty()) {
                Notification.Action.Builder(null, "Dismiss", servicePending(2, ACTION_DISMISS, list)).build()
            } else {
                Notification.Action.Builder(null, "Solve puzzle to turn off", open).build()
            }
        )
        val prefs = Prefs(this)
        if (AlarmLogic.canSnooze(list, prefs.maxSnoozes)) {
            b.addAction(
                Notification.Action.Builder(
                    null, "Snooze " + prefs.snoozeMinutes + " min", servicePending(3, ACTION_SNOOZE, list)
                ).build()
            )
        }
        return b.build()
    }

    private fun goForeground() {
        Notices.createChannels(this)
        val n = notification()
        // "System exempted" is the type Android reserves for alarm apps. The others are fallbacks.
        val types = buildList {
            if (Build.VERSION.SDK_INT >= 34) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            if (Build.VERSION.SDK_INT >= 29) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }
        for (type in types) {
            try {
                startForeground(NOTIF_ID, n, type)
                return
            } catch (t: Throwable) {
                AlarmLog.add(this, "Foreground type $type refused: " + t.javaClass.simpleName)
            }
        }
        try {
            startForeground(NOTIF_ID, n)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Foreground start refused: " + t.javaClass.simpleName)
        }
    }

    private fun startVibration() {
        if (!Prefs(this).vibrate) return
        val v = getSystemService(Vibrator::class.java) ?: return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        @Suppress("DEPRECATION")
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 900, 500, 2500), 0), attrs)
    }

    @android.annotation.SuppressLint("WakelockTimeout")
    private fun acquireWake() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:ring").also { it.acquire() }
    }
}
