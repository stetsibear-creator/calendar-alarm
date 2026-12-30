package com.fatherman.calendaralarm

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONObject

object RingJson {
    fun write(r: Ring): JSONObject = JSONObject()
        .put("sound", r.sound).put("loudness", r.loudness).put("fade", r.fade)
        .put("snoozeMinutes", r.snoozeMinutes).put("snoozes", r.snoozes).put("again", r.again)
        .put("vibrate", r.vibrate).put("power", r.power).put("strobe", r.strobe).put("scene", r.scene)
        .put("lightFade", r.lightFade).put("lightWhen", r.lightWhen).put("lightEnd", r.lightEnd).put("countdown", r.countdown).put("pace", r.pace).put("quiet", r.quiet).put("flash", r.flash).put("blink", r.blink).put("up", r.up)
        .put("notesOn", r.notesOn).put("notes", r.notes).put("notesHush", r.notesHush).put("notesSec", r.notesSec).put("notesSize", r.notesSize)
        .also { if (r.echo != Echo()) it.put("echo", write(r.echo)) }
        .also { o -> r.stepTwo?.let { o.put("twoAfter", r.twoAfter).put("stepTwo", write(it)).put("twoStop", r.twoStop) } }

    fun write(e: Echo): JSONObject = JSONObject().put("on", e.on).put("lists", org.json.JSONArray(e.lists)).put("after", e.after).put("pick", e.pick)

    private fun echo(o: JSONObject?): Echo {
        val a = o?.optJSONArray("lists") ?: return Echo()
        val lists = (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }
        // Saved before build 55, one ticked file simply was the one it played.
        val pick = if (o.has("pick")) o.optString("pick") else lists.singleOrNull() ?: ""
        return Echo(o.optBoolean("on"), lists, o.optBoolean("after", true), pick)
    }

    fun echo(s: String): Echo? = try {
        echo(JSONObject(s))
    } catch (_: Throwable) {
        null
    }

    fun read(o: JSONObject?): Ring? {
        if (o == null) return null
        val d = Ring()
        return Ring(
            sound = o.optString("sound", d.sound), loudness = o.optInt("loudness", d.loudness),
            fade = o.optInt("fade", d.fade), snoozeMinutes = o.optInt("snoozeMinutes", d.snoozeMinutes),
            snoozes = o.optInt("snoozes", d.snoozes), again = o.optInt("again", d.again),
            vibrate = o.optString("vibrate", d.vibrate), power = o.optInt("power", d.power),
            strobe = o.optString("strobe", d.strobe), scene = o.optString("scene", d.scene),
            lightFade = o.optInt("lightFade", -1), lightWhen = o.optString("lightWhen", d.lightWhen), lightEnd = o.optInt("lightEnd", d.lightEnd), countdown = o.optBoolean("countdown", true), pace = o.optInt("pace", d.pace), quiet = o.optBoolean("quiet", true),
            flash = o.optInt("flash", d.flash), blink = o.optInt("blink", d.blink), echo = echo(o.optJSONObject("echo")),
            up = o.optInt("up", -1),
            notesOn = o.optBoolean("notesOn"), notes = o.optString("notes"), notesHush = o.optBoolean("notesHush"),
            notesSec = o.optInt("notesSec"), notesSize = o.optInt("notesSize", d.notesSize),
            twoAfter = o.optInt("twoAfter"), stepTwo = read(o.optJSONObject("stepTwo")), twoStop = o.optBoolean("twoStop")
        )
    }

    fun parse(s: String): Ring? = try {
        if (s.isEmpty()) null else read(JSONObject(s))
    } catch (_: Throwable) {
        null
    }
}

/** The fade in that sound, vibration and flashlight follow: a tenth at the start, all of it after [seconds]. */
internal fun fadeShare(sinceMs: Long, seconds: Int): Float =
    if (seconds <= 0) 1f else (0.1f + 0.9f * sinceMs / (seconds * 1000f)).coerceIn(0.1f, 1f)

/** Vibration of a ringing alarm; repeats until stopped. */
object Buzz {
    private fun pattern(type: String): LongArray? = when (type) {
        "" -> null
        "heartbeat" -> longArrayOf(0, 120, 130, 220, 900)
        "rapid" -> longArrayOf(0, 90, 90)
        "long" -> longArrayOf(0, 1500, 800)
        "nonstop" -> longArrayOf(0, 5000, 10)
        else -> longArrayOf(0, 500, 900, 500, 2500)
    }

    /** [pattern] at [pace] percent of its speed. Shorter than about 40 ms a motor neither starts nor stops. */
    internal fun timed(type: String, pace: Int): LongArray? = pattern(type)?.let { p ->
        if (type == "nonstop") p
        else LongArray(p.size) { if (p[it] == 0L) 0L else (p[it] * 100 / pace.coerceIn(SLOWEST, FASTEST)).coerceAtLeast(40L) }
    }

    const val SLOWEST = 30
    const val FASTEST = 300

    private val ramp by lazy { Handler(android.os.Looper.getMainLooper()) }

    /**
     * The one and only: Android ends a vibration only for the same Vibrator that began it, and gives every service and
     * screen another one. Started with one and stopped with another, it went on after the alarm was off.
     */
    private var one: Vibrator? = null

    @Synchronized
    private fun motor(ctx: Context): Vibrator? =
        one ?: ctx.applicationContext.getSystemService(Vibrator::class.java).also { one = it }

    /**
     * [power] is a percent; 100 is Android's own upper limit, so it cannot be pushed past what is safe.
     * With a [fade] in seconds it grows from a tenth of that, counted from [since]. [rise] takes the place of [power].
     */
    fun start(ctx: Context, type: String, power: Int = 100, pace: Int = 100, fade: Int = 0, since: Long = SystemClock.elapsedRealtime(), rise: Rise? = null) {
        ramp.removeCallbacksAndMessages(null)
        try {
            var p = timed(type, pace) ?: return
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val app = ctx.applicationContext
            val v = motor(app) ?: return
            val dims = v.hasAmplitudeControl()
            val share = if (dims) fadeShare(SystemClock.elapsedRealtime() - since, fade) else 1f
            val grows = share < 1f || dims && rise?.done == false
            // One without pauses is cut short while it grows, so that each step can be stronger.
            if (grows && type == "nonstop") p = longArrayOf(0, 1000)
            // Every second length is a pause.
            val strength = (255 * (rise?.level() ?: power).coerceIn(10, 100) / 100f * share).toInt().coerceIn(1, 255)
            val effect = if (dims)
                VibrationEffect.createWaveform(p, IntArray(p.size) { if (it % 2 == 0) 0 else strength }, 0)
            else VibrationEffect.createWaveform(p, 0)
            @Suppress("DEPRECATION")
            v.vibrate(effect, attrs)
            // Stronger again where the pattern comes round, so it is not cut in the middle.
            if (grows) {
                var next = p.sum()
                while (next < 1000L) next += p.sum()
                ramp.postDelayed({ start(app, type, power, pace, fade, since, rise) }, next)
            }
        } catch (_: Throwable) {
        }
    }

    /** Two short buzzes, once, as a notification does; for trying one out. */
    fun notice(ctx: Context) {
        try {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
            @Suppress("DEPRECATION")
            motor(ctx)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 250, 250, 250), -1), attrs)
        } catch (_: Throwable) {
        }
    }

    fun stop(ctx: Context) {
        ramp.removeCallbacksAndMessages(null)
        try {
            motor(ctx)?.cancel()
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "VIBRATION not stopped: " + t.javaClass.simpleName)
        }
    }
}

/** Blinks the camera light, on its own thread so a slow camera can never hold up the sound. */
object Strobe {
    private val worker by lazy { Handler(HandlerThread("strobe").apply { start() }.looper) }
    private var camera: String? = null
    @Volatile private var used = false
    /** Goes up with every start and stop, so a blinking that is just busy cannot carry on beside the new one. */
    @Volatile private var turn = 0

    /**
     * [percent] is how bright, where the phone can dim its light. There a [fade] in seconds makes it grow
     * from a tenth of that, counted from [since].
     */
    fun start(ctx: Context, type: String, percent: Int = 100, speed: Int = 100, fade: Int = 0, since: Long = SystemClock.elapsedRealtime(), rise: Rise? = null) {
        if (type.isEmpty()) return
        used = true
        val app = ctx.applicationContext
        val mine = ++turn
        worker.removeCallbacksAndMessages(null)
        worker.post(object : Runnable {
            private var beats = Ring.beats(type, speed)
            private var at = 0
            private var shown = -1f
            private var shownAt = -1

            override fun run() {
                if (mine != turn) return
                val share = fadeShare(SystemClock.elapsedRealtime() - since, fade)
                val now = Math.round((rise?.level() ?: percent) * share).coerceAtLeast(1)
                if (beats.isEmpty()) {
                    // Another app may be using the camera; it is tried again until the alarm is off.
                    if (!light(app, 1f, now, blinking = false)) worker.postDelayed(this, 2_000L)
                    else if (share < 1f || rise?.done == false) worker.postDelayed(this, 500L)
                    return
                }
                if (at >= beats.size) {
                    at = 0
                    beats = Ring.beats(type, speed)
                }
                val b = beats[at]
                // Two dark steps in a row need only one command.
                val ok = (b.level == shown && now == shownAt) || light(app, b.level, now, blinking = true)
                if (ok) {
                    shown = b.level
                    shownAt = now
                    at++
                }
                worker.postDelayed(this, if (ok) b.ms else 2_000L)
            }
        })
    }

    fun stop(ctx: Context) {
        if (!used) return
        used = false
        turn++
        val app = ctx.applicationContext
        worker.removeCallbacksAndMessages(null)
        worker.post { light(app, 0f, 100, blinking = false) }
    }

    private fun find(cm: CameraManager): String = camera ?: cm.cameraIdList.first {
        cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    }.also { camera = it }

    /** How many steps of brightness the light has; 1 is only on and off. */
    private fun levels(cm: CameraManager, id: String): Int = if (android.os.Build.VERSION.SDK_INT >= 33)
        cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1 else 1

    fun canDim(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        levels(cm, find(cm)) > 1
    } catch (_: Throwable) {
        false
    }

    /**
     * Which of the phone's [most] steps of light to use, 0 for off. The low part of a blink goes down with the high one, as far
     * as the phone has steps for it; only when the high part is on the lowest step itself is there nothing dimmer but off.
     */
    internal fun step(level: Float, percent: Int, most: Int, blinking: Boolean): Int {
        val top = Math.round(most * percent.coerceIn(1, 100) / 100f).coerceIn(1, most)
        val now = Math.round(top * level)
        return if (now >= 1 || !blinking || top < 2) now else Math.round(top * LOW).coerceIn(1, top - 1)
    }

    /** The low part of a blink, as a share of the high one. */
    private const val LOW = 0.05f

    /**
     * On a phone that can dim its light, a blink goes bright and dim instead of on and off: each
     * switching off made the phone drop its "Flashlight on" notice and add it again on the next flash.
     */
    private fun light(ctx: Context, level: Float, percent: Int, blinking: Boolean): Boolean = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = find(cm)
        val most = levels(cm, id)
        if (android.os.Build.VERSION.SDK_INT >= 33 && most > 1) {
            val now = step(level, percent, most, blinking)
            if (now > 0) cm.turnOnTorchWithStrengthLevel(id, now) else cm.setTorchMode(id, false)
        } else cm.setTorchMode(id, level >= 0.5f)
        true
    } catch (_: Throwable) {
        false
    }
}

/** The Test buttons: one part of an alarm or all of it, just as it will ring. One at a time. */
object RingTest {
    const val ALL = "all"
    const val SOUND = "sound"
    const val VIBRATION = "vibration"
    const val FLASH = "flash"

    private val handler = Handler(Looper.getMainLooper())
    private var sound: AlarmSound? = null
    /** The same on the Bluetooth device, when that is where he wants to hear it. */
    private var blue: BluetoothRing? = null
    private var app: Context? = null
    private var ended: (() -> Unit)? = null

    /** Which test is running, or null. */
    var what: String? = null
        private set
    /** The sound being tried, as an alarm names it. */
    var key = ""
        private set
    /** When the test that is running ends by itself. */
    private var until = 0L
    val left: Long get() = until - SystemClock.elapsedRealtime()

    /** The test that is running is heard over Bluetooth. */
    var bluetooth = false
        private set

    fun start(ctx: Context, r: Ring, part: String, chime: Boolean = false, onBluetooth: Boolean = false, onEnd: () -> Unit) {
        stop()
        if (AlarmService.running || !Testing.allowed(ctx)) return
        val c = ctx.applicationContext
        app = c
        ended = onEnd
        what = part
        bluetooth = onBluetooth
        val heard = (part == ALL || part == SOUND) && (chime || !r.silent)
        // One of the random ones is picked here, so its row in the list shows that it plays.
        key = if (chime) Sounds.notice(c, RandomSound.pick(c, r.sound)) else if (heard) RandomSound.pick(c, r.sound) else r.sound
        if (heard && onBluetooth) {
            val plays = if (chime) key else Sounds.played(c, Prefs(c), key)
            lateinit var mine: BluetoothRing
            // It ends by itself after a press on the device, and when that is gone.
            mine = BluetoothRing(c, plays, r.loudness, r.fade, chime, test = true, ended = { if (blue === mine) stop() })
            blue = mine
            mine.start()
        } else if (heard) sound = AlarmSound(c, r.copy(sound = key), chime).also {
            // As a real alarm does beside a Bluetooth device.
            if (!chime) it.pauses(!BluetoothRing.connected(c))
            it.start()
        }
        if (chime && part == ALL) Buzz.notice(c)
        if (!chime && (part == ALL || part == VIBRATION)) Buzz.start(c, r.vibrate, r.power, r.pace, if (part == ALL) r.fade else 0)
        if (!chime && (part == ALL || part == FLASH)) Strobe.start(c, r.strobe, r.flash, r.blink, if (part == ALL) r.fade else 0)
        // Long enough to listen through a song, and all together at least until it is as loud as it gets.
        val lasts = if (chime) Sounds.NOTICE_MS else when (part) {
            SOUND -> 600_000L
            ALL -> maxOf(20_000L, (if (onBluetooth) BlueRules.fade(r.fade) else r.fade) * 1000L + 10_000L)
            else -> 20_000L
        }
        until = SystemClock.elapsedRealtime() + lasts
        handler.postDelayed({ stop() }, lasts)
        Testing.watch(ctx)
    }

    fun stop() {
        hush()?.invoke()
    }

    /** Ends the test at once and gives back what draws its buttons again. */
    fun hush(): (() -> Unit)? {
        if (what == null) return null
        what = null
        handler.removeCallbacksAndMessages(null)
        sound?.stop()
        sound = null
        blue?.stop()
        blue = null
        app?.let {
            Buzz.stop(it)
            Strobe.stop(it)
        }
        val e = ended
        ended = null
        return e ?: {}
    }

    fun volume(percent: Int) {
        sound?.loudness = percent
        blue?.loudness(percent)
    }

    val position: Int get() = blue?.position ?: sound?.position() ?: 0
    val length: Int get() = blue?.length ?: sound?.length() ?: 0
    fun seek(ms: Int) {
        sound?.seek(ms)
        blue?.seek(ms)
    }
}
