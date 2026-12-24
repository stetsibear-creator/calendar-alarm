package com.fatherman.calendaralarm

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import org.json.JSONObject

object RingJson {
    fun write(r: Ring): JSONObject = JSONObject()
        .put("sound", r.sound).put("loudness", r.loudness).put("fade", r.fade)
        .put("snoozeMinutes", r.snoozeMinutes).put("snoozes", r.snoozes).put("again", r.again)
        .put("vibrate", r.vibrate).put("power", r.power).put("strobe", r.strobe).put("scene", r.scene)
        .put("lightFade", r.lightFade).put("quiet", r.quiet)

    fun read(o: JSONObject?): Ring? {
        if (o == null) return null
        val d = Ring()
        return Ring(
            sound = o.optString("sound", d.sound), loudness = o.optInt("loudness", d.loudness),
            fade = o.optInt("fade", d.fade), snoozeMinutes = o.optInt("snoozeMinutes", d.snoozeMinutes),
            snoozes = o.optInt("snoozes", d.snoozes), again = o.optInt("again", d.again),
            vibrate = o.optString("vibrate", d.vibrate), power = o.optInt("power", d.power),
            strobe = o.optString("strobe", d.strobe), scene = o.optString("scene", d.scene),
            lightFade = o.optInt("lightFade", -1), quiet = o.optBoolean("quiet", true)
        )
    }

    fun parse(s: String): Ring? = try {
        if (s.isEmpty()) null else read(JSONObject(s))
    } catch (_: Throwable) {
        null
    }
}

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

    /** [power] is a percent; 100 is Android's own upper limit, so it cannot be pushed past what is safe. */
    fun start(ctx: Context, type: String, power: Int = 100) {
        try {
            val p = pattern(type) ?: return
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            val v = ctx.getSystemService(Vibrator::class.java) ?: return
            // Every second length is a pause.
            val strength = (255 * power.coerceIn(10, 100) / 100).coerceIn(1, 255)
            val effect = if (v.hasAmplitudeControl())
                VibrationEffect.createWaveform(p, IntArray(p.size) { if (it % 2 == 0) 0 else strength }, 0)
            else VibrationEffect.createWaveform(p, 0)
            @Suppress("DEPRECATION")
            v.vibrate(effect, attrs)
        } catch (_: Throwable) {
        }
    }

    fun stop(ctx: Context) {
        try {
            ctx.getSystemService(Vibrator::class.java)?.cancel()
        } catch (_: Throwable) {
        }
    }
}

/** Blinks the camera light, on its own thread so a slow camera can never hold up the sound. */
object Strobe {
    private val worker by lazy { Handler(HandlerThread("strobe").apply { start() }.looper) }
    private var camera: String? = null
    private var lit = false
    @Volatile private var used = false

    fun start(ctx: Context, type: String) {
        if (type.isEmpty()) return
        used = true
        val app = ctx.applicationContext
        val half = when (type) { "slow" -> 500L; "fast" -> 170L; else -> 0L }
        worker.removeCallbacksAndMessages(null)
        worker.post(object : Runnable {
            override fun run() {
                val ok = light(app, half == 0L || !lit, blinking = half > 0)
                // Another app may be using the camera; it is tried again until the alarm is off.
                if (half > 0 || !ok) worker.postDelayed(this, if (ok) half else 2_000L)
            }
        })
    }

    fun stop(ctx: Context) {
        if (!used) return
        used = false
        val app = ctx.applicationContext
        worker.removeCallbacksAndMessages(null)
        worker.post { light(app, false, blinking = false) }
    }

    /**
     * On a phone that can dim its light, a blink goes bright and dim instead of on and off: each
     * switching off made the phone drop its "Flashlight on" notice and add it again on the next flash.
     */
    private fun light(ctx: Context, on: Boolean, blinking: Boolean): Boolean = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = camera ?: cm.cameraIdList.first {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }.also { camera = it }
        val levels = if (android.os.Build.VERSION.SDK_INT >= 33)
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1 else 1
        if (android.os.Build.VERSION.SDK_INT >= 33 && levels > 1 && (on || blinking)) {
            cm.turnOnTorchWithStrengthLevel(id, if (on) levels else 1)
        } else cm.setTorchMode(id, on)
        lit = on
        true
    } catch (_: Throwable) {
        false
    }
}

/** The Test buttons: one part of an alarm, or all of it, right now and without the fade. One at a time. */
object RingTest {
    const val ALL = "all"
    const val SOUND = "sound"
    const val VIBRATION = "vibration"
    const val FLASH = "flash"

    private val handler = Handler(Looper.getMainLooper())
    private var sound: AlarmSound? = null
    private var app: Context? = null
    private var ended: (() -> Unit)? = null

    /** Which test is running, or null. */
    var what: String? = null
        private set
    /** The sound being tried, as an alarm names it. */
    var key = ""
        private set

    fun start(ctx: Context, r: Ring, part: String, onEnd: () -> Unit) {
        stop()
        if (AlarmService.running) return
        val c = ctx.applicationContext
        app = c
        ended = onEnd
        what = part
        key = r.sound
        if (part == ALL || part == SOUND) sound = AlarmSound(c, r.copy(fade = 0)).also { it.start() }
        if (part == ALL || part == VIBRATION) Buzz.start(c, r.vibrate, r.power)
        if (part == ALL || part == FLASH) Strobe.start(c, r.strobe)
        // Long enough to listen through a song.
        handler.postDelayed({ stop() }, if (part == SOUND) 600_000L else 20_000L)
    }

    fun stop() {
        if (what == null) return
        what = null
        handler.removeCallbacksAndMessages(null)
        sound?.stop()
        sound = null
        app?.let {
            Buzz.stop(it)
            Strobe.stop(it)
        }
        val e = ended
        ended = null
        e?.invoke()
    }

    fun volume(percent: Int) {
        sound?.loudness = percent
    }

    val position: Int get() = sound?.position() ?: 0
    val length: Int get() = sound?.length() ?: 0
    fun seek(ms: Int) {
        sound?.seek(ms)
    }
}
