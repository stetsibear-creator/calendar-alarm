package com.fatherman.calendaralarm

import android.app.Notification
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
        if (running && callFrom == 0L) {
            val m = mix
            val t = now()
            // What this one does not have goes on as it was in the one that still rang when it came.
            val r = m?.begins ?: ring
            val since = android.os.SystemClock.elapsedRealtime() - (if (m != null) t - m.from else 0L)
            // Its strength grows to that of the stronger one.
            fun rise(low: Int, high: Int) = if (m != null && t >= m.from) Rise(low, high, since, m.length) else null
            Buzz.start(this, r.vibrate, r.power, r.pace, if (ring.vibrate.isEmpty()) 0 else ring.fade, fadeFrom, rise(r.power, m?.target?.power ?: r.power))
            Strobe.start(this, r.strobe, r.flash, r.blink, if (ring.strobe.isEmpty()) 0 else ring.fade, fadeFrom, rise(r.flash, m?.target?.flash ?: r.flash))
        }
    }

    private val stepper = android.os.Handler(android.os.Looper.getMainLooper())

    // ---------- several alarms at once ----------

    /** What the ringing alarms make of each other; null while only one rings. */
    private var mix: Together.Mix? = null
    /** The alarms [mix] was made of. */
    private var among = emptySet<String>()
    /** The patterns of [Together.Mix.target] have begun. */
    private var merged = false

    /** The clock and the time since the phone started, both from when the leading alarm took over. */
    private var clockAt = 0L
    private var upAt = 0L

    /** The time for the merging: it stands still during a phone call and does not jump when the phone's clock is set. */
    private fun now() = clockAt + android.os.SystemClock.elapsedRealtime() - upAt - heldMs

    /** The settings of [a] with its random sound already picked. */
    private fun own(a: Alarm): Ring = Ring.of(a, Prefs(this).usualRing()).let { r ->
        r.copy(sound = picked.getOrPut(a.id + "|" + a.ringingSince) { RandomSound.pick(this, r.sound) })
    }

    /** Works out [mix] for the alarms that ring now, with [a] as the one that leads. */
    private fun remix(a: Alarm) {
        val list = AlarmEngine.ringing(this)
        among = list.map { it.id + "|" + it.ringingSince }.toSet()
        merged = false
        mix = null
        safely("Merging the alarms") {
            val all = list.filter { it.id != a.id }.sortedBy { it.ringingSince } + a
            mix = Together.mix(all.map { Together.One(it.ringingSince, own(it)) }, now())?.let { Together.Mix(ring, Together.stronger(it.target, ring), it.from, it.length) }
        }
    }

    /** What is to be heard now. */
    private fun heard(): Ring {
        val m = mix ?: return ring
        val t = now()
        val sound = if (ring.silent) RandomSound.pick(this, m.target.sound) else ring.sound
        // Another alarm's sound just goes on.
        return ring.copy(sound = sound, loudness = m.loudness(t).coerceAtLeast(1), fade = if (ring.silent) 0 else ring.fade)
    }

    /** Brings the sound to what [heard] says. */
    private fun level() {
        val h = heard()
        val s = sound
        if (s == null || s.mute != h.silent) {
            s?.stop()
            sound = sounding(h)
            stayQuiet()
            beside {
                blue?.stop()
                blue = null
            }
            AlarmEngine.ringing(this).firstOrNull { it.id == playing }?.let { a -> beside { onBluetooth(a) } }
        } else if (!h.silent && s.loudness != h.loudness) {
            s.loudness = h.loudness
            beside { blue?.loudness(h.loudness) }
        }
    }

    /** Vibration and flashlight anew, unless it is quiet just now. */
    private fun buzz() {
        Buzz.stop(this)
        Strobe.stop(this)
        handler.removeCallbacks(buzzAgain)
        val left = quietUntil - android.os.SystemClock.elapsedRealtime()
        if (left > 0) handler.postDelayed(buzzAgain, left) else buzzAgain.run()
    }

    /** A new sound joins a quiet spell that goes on. */
    private fun stayQuiet() {
        val left = quietUntil - android.os.SystemClock.elapsedRealtime()
        if (left > 0) sound?.quiet(((left + 999) / 1000).toInt())
    }

    private val mixer = object : Runnable {
        override fun run() {
            val m = mix ?: return
            if (!running || callFrom > 0) return
            safely("Merging the alarms") {
                level()
                if (!merged && now() >= m.from) {
                    merged = true
                    AlarmLog.add(this@AlarmService, "MERGED with an alarm that still rang, volume to ${m.loudness(m.from + m.length)}%")
                    buzz()
                }
            }
            if (now() <= m.ends) stepper.postDelayed(this, 1_000L)
        }
    }

    // ---------- phone calls ----------

    private val phone = android.os.Handler(android.os.Looper.getMainLooper())
    /** Since when a phone call holds the alarm (elapsedRealtime), 0 while none does. */
    private var callFrom = 0L
    /** How long calls have held the alarm that leads. */
    private var heldMs = 0L

    private val callWatch = object : Runnable {
        override fun run() {
            if (!running) return
            safely("Looking for a call") { checkCall() }
            phone.postDelayed(this, 1_000L)
        }
    }

    /** A call puts sound, vibration, flashlight and step two on hold; afterwards they go on where they were. */
    private fun checkCall() {
        val on = Calls.now(this)
        if (on == callFrom > 0) return
        val t = android.os.SystemClock.elapsedRealtime()
        if (on) {
            callFrom = t
            AlarmLog.add(this, "PAUSED for a phone call")
            stepper.removeCallbacksAndMessages(null)
            handler.removeCallbacks(buzzAgain)
            Buzz.stop(this)
            Strobe.stop(this)
            sound?.hold(true)
            return
        }
        val held = t - callFrom
        callFrom = 0L
        heldMs += held
        fadeFrom += held
        AlarmLog.add(this, "RESUMED after the phone call")
        safely("The sound after a call") { sound?.hold(false) }
        // Another alarm may have been put off meanwhile.
        safely("Merging the alarms") { level() }
        safely("Vibration or flashlight") { buzz() }
        if (stepTwoAt > 0) stepTwoAt += held
        planStepTwo()
        if (mix != null) stepper.post(mixer)
        // The call may have covered or closed the alarm screen.
        screen.removeCallbacksAndMessages(null)
        screen.postDelayed(watchScreen, 1_500L)
    }

    private fun planStepTwo() {
        val a = AlarmEngine.ringing(this).firstOrNull { it.id == playing } ?: return
        if (stepTwoAt > 0 && callFrom == 0L) stepper.postDelayed({ stepTwo(a) }, maxOf(0L, stepTwoAt - System.currentTimeMillis()))
    }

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
                    if (canTakeOver()) openScreen("it had not come up")
                } else if (lit()) bringBack("it was covered")
            }
            screen.postDelayed(this, back())
        }
    }

    /**
     * The phone is lit and the alarm screen is not on it, locked or not. Before, it came back only on a phone that was unlocked,
     * so one covered by the lock screen stayed a notice. Opened straight away; without "Appear on top" a new notice with the
     * full screen does it, since Android shows that only for a notice that is new.
     */
    private fun bringBack(why: String) {
        if (!running || onScreen() || onCall()) return
        if (canTakeOver()) {
            openScreen(why)
            return
        }
        seen = false
        loud = true
        notice = if (notice == NOTIF_ID) NOTIF_ID2 else NOTIF_ID
        AlarmLog.add(this, "SCREEN brought back by a new notice ($why; Appear on top is off)")
        goForeground()
    }

    /** Empties with the end of the ringing only: a new alarm does not start the 10 seconds over. */
    private val dark = android.os.Handler(android.os.Looper.getMainLooper())

    /** The power button makes the screen dark but not the alarm quiet; 10 seconds later the alarm screen is back. */
    private val power = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_OFF) {
                // Lit again, by him or by anything else: the alarm screen is the first thing he sees, over the lock screen too.
                screen.postDelayed({ bringBack("the phone was lit again") }, 300L)
                return
            }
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
            if (on) registerReceiver(power, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }) else unregisterReceiver(power)
        } catch (_: Throwable) {
        }
    }

    private fun lockedNow() = try { getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked } catch (_: Throwable) { false }

    /** Unlocked and lit, which is when Android would show only a banner. */
    private fun inUse() = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked

    /** Android lets this app open its screen over others with "Appear on top", or when it is already in front. */
    private fun canTakeOver(): Boolean {
        // A phone call is never covered.
        return !onCall() && (MainActivity.showing || android.provider.Settings.canDrawOverlays(this))
    }

    private fun onCall() = Calls.now(this)

    private fun screenIntent() = Intent(this, AlarmActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    private fun openScreen(why: String = "") {
        try {
            if (why.isNotEmpty()) AlarmLog.add(this, "SCREEN opened again: $why" + if (lockedNow()) ", phone locked" else "")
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
                it.hold(callFrom > 0)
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
        // The newest alarm leads, with its own fade in; what is stronger in the ones before it joins in after that.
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
            heldMs = 0L
            clockAt = System.currentTimeMillis()
            upAt = android.os.SystemClock.elapsedRealtime()
            callFrom = if (try { Calls.now(this) } catch (_: Throwable) { false }) android.os.SystemClock.elapsedRealtime() else 0L
            if (callFrom > 0) AlarmLog.add(this, "WAITS for the end of a phone call")
            phone.removeCallbacksAndMessages(null)
            phone.postDelayed(callWatch, 1_000L)
            if (a.role == Planner.TOMORROW) safely("Reading what is set") {
                val open = AlarmEngine.open(this)
                AlarmLog.add(this, "REMINDER: alarms " + (if (open.alarms) "NOT set" else "set") + ", reality checks " +
                    (if (open.checks) "NOT set" else "set") + " (" + com.fatherman.lucidalarms.DayCue.seen(this) + ")")
            }
            safely("Opening the screen") {
                if (!onScreen() && inUse() && canTakeOver()) openScreen()
                val full = Build.VERSION.SDK_INT < 34 || getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
                AlarmLog.add(this, "SCREEN: " + (if (lit()) "lit" else "dark") + (if (lockedNow()) ", locked" else ", unlocked") +
                    ", full screen " + (if (full) "allowed" else "NOT allowed") + ", Appear on top " + (if (android.provider.Settings.canDrawOverlays(this)) "on" else "off"))
            }
            screen.removeCallbacksAndMessages(null)
            screen.postDelayed(watchScreen, 1_500L)
            ring = own(a)
            // Only an alarm that just began fades in, not one that goes on after Android had closed the app.
            val fresh = System.currentTimeMillis() - a.ringingSince < 10_000L
            // Its time runs from when it began to ring, also over a restart of the app.
            val planned = if (ring.twoAfter > 0 && ring.stepTwo != null) a.ringingSince + ring.twoAfter * 1000L else 0L
            stopsThen = ring.twoStop
            // One that is to turn itself off gets its whole time again after a restart: a call may have kept it silent.
            val at = if (ring.twoStop && planned in 1..System.currentTimeMillis()) System.currentTimeMillis() + ring.twoAfter * 1000L else planned
            val past = at > 0 && at <= System.currentTimeMillis() && !ring.twoStop
            if (past) {
                ring = ring.stepped().let { it.copy(sound = RandomSound.pick(this, it.sound)) }
            }
            if (!fresh) ring = ring.copy(fade = 0)
            fadeFrom = android.os.SystemClock.elapsedRealtime()
            remix(a)
            sound = sounding(try { heard() } catch (_: Throwable) { ring })
            safely("Vibration or flashlight") { buzzAgain.run() }
            beside { onBluetooth(a) }
            watchPower(true)
            safely("Lights") { LightsAhead.rang(this, a, ring) }
            stepTwoAt = if (past) 0L else at
            planStepTwo()
            if (mix != null) stepper.postDelayed(mixer, 1_000L)
        } else if (a != null && AlarmEngine.ringing(this).map { it.id + "|" + it.ringingSince }.toSet() != among) {
            // One of the others was put off: what it brought goes with it.
            remix(a)
            safely("Merging the alarms") {
                stepper.removeCallbacks(mixer)
                if (callFrom == 0L) {
                    level()
                    buzz()
                    if (mix != null) stepper.postDelayed(mixer, 1_000L)
                }
            }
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
        if (s.mute) return
        val id = a.id + "|" + a.ringingSince
        if (MediaBack.stopped(this, id)) return
        blue = BluetoothRing(
            this, s.key, s.loudness, heard().fade,
            // Always the sound that plays now: step two brings a new one.
            here = { sound?.pauses(!it) },
            ended = { byPress -> if (byPress) MediaBack.stop(this, id) }
        ).also { it.start() }
        // A quiet spell that goes on counts there too.
        val left = quietUntil - android.os.SystemClock.elapsedRealtime()
        if (left > 0) blue?.quiet(((left + 999) / 1000).toInt())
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
        // It waits for the end of a call.
        if (callFrom > 0) return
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
            stepper.removeCallbacks(mixer)
            remix(a)
            val plays = heard()
            val pauses = sound?.pauses != false
            sound?.stop()
            sound = sounding(plays)?.also { it.pauses(pauses) }
            beside {
                val s = sound
                if (s == null || s.mute || blue == null) {
                    blue?.stop()
                    blue = null
                    onBluetooth(a)
                } else blue?.change(s.key, s.loudness, plays.fade)
            }
            if (mix != null) stepper.postDelayed(mixer, 1_000L)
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
        phone.removeCallbacksAndMessages(null)
        Calls.forget()
        callFrom = 0L
        heldMs = 0L
        among = emptySet()
        screen.removeCallbacksAndMessages(null)
        watchPower(false)
        hushOutput()
    }

    private fun hushOutput() {
        handler.removeCallbacksAndMessages(null)
        stepper.removeCallbacksAndMessages(null)
        stepTwoAt = 0L
        mix = null
        merged = false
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
        // Seen before counts only while he uses the phone: covered by the lock screen it needs the full screen again.
        val still = list.isEmpty() || onScreen() || (seen && inUse()) || (!loud && inUse() && canTakeOver())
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
