package com.fatherman.calendaralarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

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
        const val ACTION_LATER = "com.fatherman.calendaralarm.LATER"
        const val ACTION_NOT_DONE = "com.fatherman.calendaralarm.NOT_DONE"
        const val EXTRA_MINUTES = "minutes"
        const val ACTION_UPDATE = "com.fatherman.calendaralarm.UPDATE"
        const val EXTRA_ID = "id"
        /** Set only by the alarm screen after the puzzle. The service is private to this app. */
        const val EXTRA_SOLVED = "solved"
        /** "Ask me again" on the set-alarm reminder: put off, not done with. */
        const val EXTRA_ASK_AGAIN = "askAgain"
        /** The alarms that were on screen when the button was tapped. */
        const val EXTRA_SHOWN = "shown"

        private const val NOTIF_ID = 42
        /** Takes turns with [NOTIF_ID]: see [notice]. */
        private const val NOTIF_ID2 = 52

        /** True while sound is on. False after a crash or kill, because the process is new. */
        @Volatile
        var running = false
            private set

        private var live: AlarmService? = null

        /** When step two takes over (System.currentTimeMillis), 0 while none is coming. */
        var stepTwoAt = 0L
        /** At [stepTwoAt] the alarm turns off instead. */
        var stopsThen = false
            private set

        /** When the current quiet spell ends (elapsedRealtime), or a time already past. */
        var quietUntil = 0L
            private set

        /** Silent for the chosen seconds, then back by itself. Called on every touch, so it stays light. */
        fun quietNow() {
            live?.hush()
        }

        /** When the quiet spell of the button under the notes ends (elapsedRealtime). */
        var noteUntil = 0L

        /** The button under the notes: the whole time again from now, however often it is pressed. */
        fun noteQuiet(seconds: Int) {
            live?.hush(seconds)
        }

        /** Ends the quiet spell at once. */
        fun loudNow() {
            live?.unhush()
        }

        /** The alarm screen is up, so the notification steps back and shows no banner. */
        fun screenShown() {
            live?.let {
                it.seen = true
                it.loud = false
                it.goForeground()
            }
        }
    }

    private var sound: AlarmSound? = null
    /** The same alarm on a connected Bluetooth device. The phone's own sound never waits for it. */
    private var blue: BluetoothRing? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    /** The alarm whose settings are playing, and those settings. */
    private var playing = ""
    private var ring = Ring()
    /** When the fade in of [ring] began; a quiet spell does not start it over. */
    private var fadeFrom = 0L
    /** The sound of each alarm that rings, so a random one stays the same when another alarm rang in between. */
    private val picked = HashMap<String, String>()
    /** What an alarm that just began to ring starts with it. */
    private var music: Echo? = null
    private val buzzAgain = Runnable {
        if (running) {
            Buzz.start(this, ring.vibrate, ring.power, ring.pace, ring.fade, fadeFrom)
            Strobe.start(this, ring.strobe, ring.flash, ring.blink, ring.fade, fadeFrom)
        }
    }

    private val stepper = android.os.Handler(android.os.Looper.getMainLooper())

    /** Separate from [handler], which is emptied whenever the sound changes. */
    private val screen = android.os.Handler(android.os.Looper.getMainLooper())
    /** The alarm screen has been up for this alarm. */
    private var seen = false
    /**
     * Android lights a dark screen only for a notification that is new. So an alarm that starts while another one is
     * still ringing gets one of its own instead of changing the words of the first.
     */
    private var notice = NOTIF_ID

    /** The alarm screen is up and the phone is lit: on a dark phone nothing is being looked at. */
    private fun onScreen() = AlarmActivity.visible && getSystemService(PowerManager::class.java).isInteractive

    private fun back() = Prefs(this).backSeconds * 1000L

    /** The screen could not be opened directly, so a banner has to do. */
    private var loud = false

    /** Checks that the alarm screen really came up, and brings it back if he left it while it still rings. */
    private val watchScreen = object : Runnable {
        override fun run() {
            if (!running) return
            if (!onScreen()) {
                if (!seen) {
                    if (!loud) {
                        loud = true
                        goForeground()
                    }
                    if (canTakeOver()) openScreen()
                } else if (inUse() && canTakeOver()) openScreen()
            }
            screen.postDelayed(this, back())
        }
    }

    /** Empties with the end of the ringing only: a new alarm does not start the 10 seconds over. */
    private val dark = android.os.Handler(android.os.Looper.getMainLooper())

    /** The power button makes the screen dark but not the alarm quiet; 10 seconds later the alarm screen is back. */
    private val power = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            dark.removeCallbacksAndMessages(null)
            dark.postDelayed(relight, back())
        }
    }
    private var watching = false

    private fun lit() = getSystemService(PowerManager::class.java).isInteractive

    private val relight = object : Runnable {
        override fun run() {
            if (!running || lit() || !Prefs(this@AlarmService).relight) return
            if (!onCall()) {
                // Lights it the way an alarm does that starts in the dark: see [notice].
                seen = false
                loud = true
                notice = if (notice == NOTIF_ID) NOTIF_ID2 else NOTIF_ID
                goForeground()
                dark.postDelayed(wakeScreen, 1_500L)
            }
            // Still dark then, it is tried again.
            dark.postDelayed(this, back())
        }
    }

    /** The second way, should the notice not have done it. */
    private val wakeScreen = Runnable {
        if (running && !lit() && !onCall()) try {
            // From target SDK 35 on Android wants the TURN_SCREEN_ON permission for this.
            @Suppress("DEPRECATION")
            getSystemService(PowerManager::class.java).newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "calendaralarm:relight"
            ).acquire(3_000L)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Could not light the screen: " + t.javaClass.simpleName)
        }
    }

    private fun watchPower(on: Boolean) {
        if (on == watching) return
        watching = on
        dark.removeCallbacksAndMessages(null)
        try {
            if (on) registerReceiver(power, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF)) else unregisterReceiver(power)
        } catch (_: Throwable) {
        }
    }

    /** Unlocked and lit, which is when Android would show only a banner. */
    private fun inUse() = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

    /** Android lets this app open its screen over others with "Appear on top", or when it is already in front. */
    private fun canTakeOver(): Boolean {
        // A phone call is never covered.
        return !onCall() && (MainActivity.showing || android.provider.Settings.canDrawOverlays(this))
    }

    private fun onCall() = getSystemService(android.media.AudioManager::class.java).mode != android.media.AudioManager.MODE_NORMAL

    private fun screenIntent() = Intent(this, AlarmActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun openScreen() {
        try {
            startActivity(screenIntent())
        } catch (t: Throwable) {
            AlarmLog.add(this, "Could not open the alarm screen: " + t.javaClass.simpleName)
        }
    }

    private fun unhush() {
        if (sound == null) return
        quietUntil = 0L
        noteUntil = 0L
        sound?.quiet(0)
        beside { blue?.quiet(0) }
        handler.removeCallbacks(buzzAgain)
        buzzAgain.run()
    }

    /** [again] is for the button under the notes, which starts the time over. */
    private fun hush(again: Int = 0) {
        val s = sound ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        // A quiet spell is never made longer while it is running.
        if (again == 0 && now < quietUntil) return
        val seconds = if (again > 0) again else Prefs(this).quietSeconds
        s.quiet(seconds)
        beside { blue?.quiet(seconds) }
        if (now >= quietUntil) {
            Buzz.stop(this)
            Strobe.stop(this)
            AlarmLog.add(this, "QUIET $seconds s")
        }
        quietUntil = now + seconds * 1000L
        if (again > 0) noteUntil = quietUntil
        handler.removeCallbacks(buzzAgain)
        handler.postDelayed(buzzAgain, seconds * 1000L)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            handle(intent)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Error in alarm service: " + t.javaClass.simpleName + ": " + t.message)
        }
        safely("The alarm's notice") {
            val newest = AlarmEngine.ringing(this).maxByOrNull { it.ringingSince }
            if (newest != null && newest.id != playing) {
                seen = onScreen()
                loud = false
                if (playing.isNotEmpty() && !seen) notice = if (notice == NOTIF_ID) NOTIF_ID2 else NOTIF_ID
            }
        }
        // Android requires this within seconds of every start, whatever the reason was.
        goForeground()
        if (AlarmEngine.ringing(this).isEmpty()) {
            finish(startId)
            return START_NOT_STICKY
        }
        // Whatever goes wrong in it, the check that starts the ringing again is set.
        AlarmEngine.startHeartbeat(this)
        safely("Ringing") { ring() }
        // Last, so nothing about it can hold up the sound.
        music?.let { safely("Play with the alarm") { EchoService.play(this, it) } }
        music = null
        return START_STICKY
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_RING -> {
                val id = intent.getStringExtra(EXTRA_ID)
                // ring() then switches to it at once, even during a quiet spell.
                if (id != null && AlarmEngine.startRinging(this, id)) {
                    music = AlarmEngine.ringing(this).firstOrNull { it.id == id }?.let { Echo.atRing(it) }
                }
            }
            ACTION_DISMISS -> AlarmEngine.dismissRinging(
                this, intent.getBooleanExtra(EXTRA_SOLVED, false), intent.getStringArrayExtra(EXTRA_SHOWN)?.toSet(),
                intent.getBooleanExtra(EXTRA_ASK_AGAIN, false)
            )
            ACTION_SNOOZE -> AlarmEngine.snoozeRinging(this)
            ACTION_SHOW -> {}
            ACTION_LATER -> AlarmEngine.remindLater(
                this, intent.getStringArrayExtra(EXTRA_SHOWN)?.toSet() ?: emptySet(),
                intent.getIntExtra(EXTRA_MINUTES, 5).coerceAtLeast(1)
            )
            ACTION_NOT_DONE -> AlarmEngine.notDoneYet(
                this, intent.getStringArrayExtra(EXTRA_SHOWN)?.toSet() ?: emptySet(), intent.getIntExtra(EXTRA_MINUTES, 0)
            )
            else -> if (!running && AlarmEngine.ringing(this).isNotEmpty()) {
                AlarmLog.add(this, "RESTARTED ringing after the app was stopped")
            }
        }
    }

    /** One part that fails must not take the others, or the whole alarm, down with it. */
    private fun safely(what: String, run: () -> Unit) {
        try {
            run()
        } catch (t: Throwable) {
            AlarmLog.add(this, "$what failed, the alarm goes on: " + t.javaClass.simpleName + ": " + t.message)
        }
    }

    /** The sound of [r], playing; if that can't be done at all, the app's own one. */
    private fun sounding(r: Ring): AlarmSound? {
        for (one in listOf(r, Ring(sound = Sounds.builtins[0].key, loudness = r.loudness))) try {
            return AlarmSound(this, one).also {
                it.pauses(try { !BluetoothRing.connected(this) } catch (_: Throwable) { true })
                it.start()
            }
        } catch (t: Throwable) {
            AlarmLog.add(this, "Alarm sound failed: " + t.javaClass.simpleName + ": " + t.message)
        }
        return null
    }

    private fun ring() {
        val first = !running
        running = true
        acquireWake()
        live = this
        // The newest alarm's own settings play. Switching never drops back to a quiet fade-in.
        val a = AlarmEngine.ringing(this).maxByOrNull { it.ringingSince }
        if (a != null && (first || a.id != playing)) {
            if (first) {
                safely("Ending a test") { RingTest.stop() }
                safely("Ending a test") { com.fatherman.lucidalarms.PageTest.stop() }
                safely("Ending a notification") { ChimeService.hush() }
                safely("Ending a dream alarm") { quietDream() }
            }
            safely("Ending the sound before") { hushOutput() }
            playing = a.id
            safely("Opening the screen") { if (!onScreen() && inUse() && canTakeOver()) openScreen() }
            screen.removeCallbacksAndMessages(null)
            screen.postDelayed(watchScreen, 1_500L)
            ring = Ring.of(a, Prefs(this).usualRing()).let { r ->
                r.copy(sound = picked.getOrPut(a.id + "|" + a.ringingSince) { RandomSound.pick(this, r.sound) })
            }
            // Only the very first start fades in, not one that goes on after Android had closed the app.
            val fresh = first && System.currentTimeMillis() - a.ringingSince < 10_000L
            // Its time runs from when it began to ring, also over a restart of the app.
            val at = if (ring.twoAfter > 0 && ring.stepTwo != null) a.ringingSince + ring.twoAfter * 1000L else 0L
            stopsThen = ring.twoStop
            val past = at > 0 && at <= System.currentTimeMillis() && !ring.twoStop
            if (past) {
                ring = ring.stepped().let { it.copy(sound = RandomSound.pick(this, it.sound)) }
            }
            if (!fresh) ring = ring.copy(fade = 0)
            fadeFrom = android.os.SystemClock.elapsedRealtime()
            sound = sounding(ring)
            safely("Vibration or flashlight") { buzzAgain.run() }
            beside { onBluetooth(a) }
            watchPower(true)
            safely("Lights") { LightsAhead.rang(this, a, ring) }
            stepTwoAt = if (past) 0L else at
            if (stepTwoAt > 0) stepper.postDelayed({ stepTwo(a) }, maxOf(0L, stepTwoAt - System.currentTimeMillis()))
        }
        announce()
        val app = applicationContext
        Thread { AlarmEngine.syncSafely(app) }.start()
    }

    /** For what goes on beside the ringing: it may fail, the alarm not. */
    private fun beside(what: () -> Unit) {
        try {
            what()
        } catch (t: Throwable) {
            AlarmLog.add(this, "Bluetooth sound failed, the phone rings on: " + t.javaClass.simpleName)
        }
    }

    /** [a] on a Bluetooth device too, now or once one is connected, unless he stopped this very ringing there before. */
    private fun onBluetooth(a: Alarm) {
        val s = sound ?: return
        val id = a.id + "|" + a.ringingSince
        if (MediaBack.stopped(this, id)) return
        blue = BluetoothRing(
            this, s.key, ring.loudness, ring.fade,
            // Always the sound that plays now: step two brings a new one.
            here = { sound?.pauses(!it) },
            ended = { byPress -> if (byPress) MediaBack.stop(this, id) }
        ).also { it.start() }
    }

    /** The soft dream alarm of the Lucid tab wants him to sleep on: it ends where a real alarm begins. */
    private fun quietDream() {
        if (!com.fatherman.lucidalarms.AlarmService.ringing || com.fatherman.lucidalarms.AlarmService.curKind != "deild") return
        try {
            startService(Intent(this, com.fatherman.lucidalarms.AlarmService::class.java)
                .setAction(com.fatherman.lucidalarms.AlarmService.ACTION_STOP).putExtra("how", "cut"))
        } catch (t: Throwable) {
            AlarmLog.add(this, "Dream alarm not ended: " + t.javaClass.simpleName)
        }
    }

    /** Nothing was done about [a] for long enough: step two's sound, flashlight and lights take over. */
    private fun stepTwo(a: Alarm) {
        stepTwoAt = 0L
        if (!running || playing != a.id) return
        try {
            if (ring.twoStop) {
                AlarmEngine.timeOut(this, a.id)
                // The usual way from here: the next ringing alarm takes over, or the ringing ends.
                startService(Intent(this, AlarmService::class.java).setAction(ACTION_SHOW))
                return
            }
            val lights = ring.stepTwo?.scene.orEmpty()
            ring = ring.stepped().let { it.copy(sound = RandomSound.pick(this, it.sound)) }
            AlarmLog.add(this, "STEP TWO " + a.title)
            val pauses = sound?.pauses != false
            sound?.stop()
            sound = AlarmSound(this, ring).also {
                it.pauses(pauses)
                it.start()
            }
            beside { sound?.let { blue?.change(it.key, ring.loudness, ring.fade) } }
            fadeFrom = android.os.SystemClock.elapsedRealtime()
            Strobe.stop(this)
            // A quiet spell goes on; what follows it is step two.
            val left = quietUntil - android.os.SystemClock.elapsedRealtime()
            if (left > 0) sound?.quiet(((left + 999) / 1000).toInt()) else buzzAgain.run()
            if (lights.isNotEmpty()) {
                LightsAhead.took(this, a)
                LightService.start(this, ring.scene, ring.lightFade, restart = true, why = "step two, alarm " + a.title, homeOnly = LightsAhead.homeOnly(this, a))
            }
        } catch (t: Throwable) {
            AlarmLog.add(this, "Step two failed: " + t.javaClass.simpleName)
        }
    }

    private fun finish(startId: Int) {
        quiet()
        AlarmSound.stopStrays(this)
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
        live = null
        playing = ""
        picked.clear()
        screen.removeCallbacksAndMessages(null)
        watchPower(false)
        hushOutput()
    }

    private fun hushOutput() {
        handler.removeCallbacksAndMessages(null)
        stepper.removeCallbacksAndMessages(null)
        stepTwoAt = 0L
        quietUntil = 0L
        noteUntil = 0L
        sound?.stop()
        sound = null
        beside { blue?.stop() }
        blue = null
        Buzz.stop(this)
        Strobe.stop(this)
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
        // With the full screen up or about to come up, a banner on top of it would only be in the way.
        val still = list.isEmpty() || onScreen() || seen || (!loud && inUse() && canTakeOver())
        val open = PendingIntent.getActivity(
            this, 1, screenIntent(),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = Notification.Builder(this, if (still) Notices.CHANNEL_SHOWN else Notices.CHANNEL_ALARM)
            .appIcon(this)
            .setContentTitle(
                when (list.size) {
                    0 -> "Alarm"
                    1 -> list[0].title
                    else -> list.size.toString() + " alarms ringing"
                }
            )
            .setContentText("Tap to open the alarm")
            .setCategory(Notification.CATEGORY_ALARM)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        if (list.isEmpty()) return b.build()
        if (!still) b.setFullScreenIntent(open, true)
        // No buttons: it can only be turned off on its own screen.
        b.setContentIntent(open)
            // Swiping the notification away brings it back; it does not stop the alarm.
            .setDeleteIntent(servicePending(4, ACTION_SHOW, list))
        return b.build()
    }

    /** With nothing in it that could fail: without a notice Android ends the ringing. */
    private fun plainNotice(): Notification {
        val open = PendingIntent.getActivity(this, 1, screenIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, Notices.CHANNEL_ALARM).setSmallIcon(R.drawable.ic_stat1).setContentTitle("Alarm")
            .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setContentIntent(open).setFullScreenIntent(open, true).build()
    }

    private fun goForeground() {
        val n = try {
            Notices.createChannels(this)
            notification()
        } catch (t: Throwable) {
            AlarmLog.add(this, "Alarm notice failed, a plain one is used: " + t.javaClass.simpleName)
            plainNotice()
        }
        // "System exempted" is the type Android reserves for alarm apps. The others are fallbacks.
        val types = buildList {
            if (Build.VERSION.SDK_INT >= 34) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            if (Build.VERSION.SDK_INT >= 29) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        }
        for (type in types) {
            try {
                startForeground(notice, n, type)
                return
            } catch (t: Throwable) {
                AlarmLog.add(this, "Foreground type $type refused: " + t.javaClass.simpleName)
            }
        }
        try {
            startForeground(notice, n)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Foreground start refused: " + t.javaClass.simpleName)
        }
    }

    @android.annotation.SuppressLint("WakelockTimeout")
    private fun acquireWake() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:ring").also { it.acquire() }
    }
}
