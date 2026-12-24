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
        .put("sound", r.sound).put("loudness", r.loudness).put("boost", r.boost).put("fade", r.fade)
        .put("snoozeMinutes", r.snoozeMinutes).put("snoozes", r.snoozes).put("again", r.again)
        .put("vibrate", r.vibrate).put("strobe", r.strobe).put("scene", r.scene)

    fun read(o: JSONObject?): Ring? {
        if (o == null) return null
        val d = Ring()
        return Ring(
            o.optString("sound", d.sound), o.optInt("loudness", d.loudness), o.optBoolean("boost", d.boost),
            o.optInt("fade", d.fade), o.optInt("snoozeMinutes", d.snoozeMinutes), o.optInt("snoozes", d.snoozes),
            o.optInt("again", d.again), o.optString("vibrate", d.vibrate), o.optString("strobe", d.strobe),
            o.optString("scene", d.scene)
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

    fun start(ctx: Context, type: String) {
        try {
            val p = pattern(type) ?: return
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            @Suppress("DEPRECATION")
            ctx.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(p, 0), attrs)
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
                val ok = light(app, half == 0L || !lit)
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
        worker.post { light(app, false) }
    }

    private fun light(ctx: Context, on: Boolean): Boolean = try {
        val cm = ctx.getSystemService(CameraManager::class.java)
        val id = camera ?: cm.cameraIdList.first {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }.also { camera = it }
        cm.setTorchMode(id, on)
        lit = on
        true
    } catch (_: Throwable) {
        false
    }
}

/** The Test button: plays an alarm's settings now, at full loudness for that alarm, without the fade. */
object RingTest {
    private val handler = Handler(Looper.getMainLooper())
    private var sound: AlarmSound? = null
    private var app: Context? = null
    private var ended: (() -> Unit)? = null

    val playing: Boolean get() = sound != null

    fun start(ctx: Context, r: Ring, onEnd: () -> Unit) {
        stop()
        if (AlarmService.running) return
        val c = ctx.applicationContext
        app = c
        ended = onEnd
        sound = AlarmSound(c, r.copy(fade = 0)).also { it.start() }
        Buzz.start(c, r.vibrate)
        Strobe.start(c, r.strobe)
        handler.postDelayed({ stop() }, 20_000L)
    }

    fun stop() {
        val s = sound ?: return
        sound = null
        handler.removeCallbacksAndMessages(null)
        s.stop()
        app?.let {
            Buzz.stop(it)
            Strobe.stop(it)
        }
        val e = ended
        ended = null
        e?.invoke()
    }
}
