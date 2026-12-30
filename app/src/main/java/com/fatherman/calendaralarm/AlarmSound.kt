package com.fatherman.calendaralarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Plays the alarm and keeps it playing. Every 2 seconds it checks that sound is really moving and
 * that the phone's alarm volume is still high enough. If a sound fails, it moves on to the next one.
 */
class AlarmSound(
    private val ctx: Context, private val ring: Ring, private val chime: Boolean = false
) {
    /** A notification's sound is heard once, from its own list. */
    val key = if (chime) Sounds.notice(ctx, RandomSound.pick(ctx, ring.sound)) else Sounds.played(ctx, Prefs(ctx), RandomSound.pick(ctx, ring.sound))
    /** An alarm without a sound: nothing is played, paused or turned up. */
    val mute = !chime && key == Sounds.OFF
    private val store = AlarmStore(ctx)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var player: MediaPlayer? = null
    /** Percent of the phone's highest alarm volume; the Test slider moves it while it plays. */
    var loudness = ring.loudness
        set(v) {
            field = v
            if (active && !mute && heldAt == 0L) keepVolumeUp()
        }
    private var sourceIndex = 0
    private var active = false
    private var startedAt = 0L
    private var stalls = 0
    private var focus: AudioFocusRequest? = null
    private var quietUntil = 0L
    /** When a phone call put it on hold (elapsedRealtime), 0 while it is not. */
    private var heldAt = 0L
    /** Off while a Bluetooth device plays other apps' media: [BluetoothRing] then turns that down instead. */
    var pauses = true
        private set

    private val unquiet = Runnable {
        quietUntil = 0L
        applyRamp()
    }

    /** Silent for a while, by his button. It comes back by itself. 0 ends the silence at once. */
    fun quiet(seconds: Int) {
        handler.removeCallbacks(unquiet)
        if (seconds <= 0) {
            unquiet.run()
            return
        }
        quietUntil = SystemClock.elapsedRealtime() + seconds * 1000L
        applyRamp()
        handler.postDelayed(unquiet, seconds * 1000L)
    }

    private val sources = playable(ctx, key, chime)

    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            if (heldAt == 0L) keepVolumeUp()
            applyRamp()
            handler.postDelayed(this, if (rampLevel() < 1f) 500L else 2_000L)
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            if (!active) return
            if (heldAt > 0) {
                handler.postDelayed(this, 2_000L)
                return
            }
            val before = position()
            handler.postDelayed({ checkMoved(before) }, 300L)
        }
    }

    fun position(): Int = try {
        val p = player
        if (p != null && p.isPlaying) p.currentPosition else -1
    } catch (_: Throwable) {
        -1
    }

    fun length(): Int = try {
        player?.duration ?: 0
    } catch (_: Throwable) {
        0
    }

    fun seek(ms: Int) {
        try {
            player?.seekTo(ms)
        } catch (_: Throwable) {
        }
    }

    private fun checkMoved(before: Int) {
        if (!active) return
        // A call came in between the two looks.
        if (heldAt > 0) {
            handler.postDelayed(watchdog, 2_000L)
            return
        }
        if (before >= 0 && position() != before) {
            stalls = 0
        } else {
            stalls++
            AlarmLog.add(ctx, "Sound stopped by itself, restarting it")
            if (stalls >= 2) next() else {
                release()
                play()
            }
        }
        handler.postDelayed(watchdog, 2_000L)
    }

    /** Pauses other apps' media while this plays, or lets it go on. */
    fun pauses(on: Boolean) {
        pauses = on
        if (!active || mute || heldAt > 0) return
        if (on) pauseOthers() else letOthers()
    }

    /** Pauses it for a phone call; afterwards it goes on where it was, its fade in too. */
    fun hold(on: Boolean) {
        val t = SystemClock.elapsedRealtime()
        if (on) {
            if (heldAt > 0) return
            heldAt = t
            if (!active || mute) return
            try {
                player?.pause()
            } catch (_: Throwable) {
            }
            letOthers()
        } else {
            if (heldAt == 0L) return
            if (active) startedAt += t - maxOf(heldAt, startedAt)
            heldAt = 0L
            if (!active || mute) return
            if (pauses) pauseOthers()
            stalls = 0
            keepVolumeUp()
            applyRamp()
            val p = player
            if (p == null) play() else try {
                p.start()
            } catch (_: Throwable) {
                release()
                play()
            }
        }
    }

    fun start() {
        if (active) return
        active = true
        if (mute) {
            startedAt = SystemClock.elapsedRealtime()
            return
        }
        on.add(this)
        AlarmLog.add(ctx, "SOUND on" + if (chime) " (notification)" else "")
        startedAt = SystemClock.elapsedRealtime()
        if (pauses && heldAt == 0L) pauseOthers()
        if (heldAt == 0L) keepVolumeUp()
        play()
        handler.post(tick)
        if (!chime) handler.postDelayed(watchdog, 4_000L)
    }

    fun stop() {
        if (on.remove(this)) AlarmLog.add(ctx, "SOUND off")
        active = false
        handler.removeCallbacksAndMessages(null)
        release()
        restoreVolume()
        letOthers()
        heldAt = 0L
    }

    private fun letOthers() {
        val f = focus
        focus = null
        if (f != null) audio.abandonAudioFocusRequest(f)
    }

    /** Pauses a video or music still playing in bed. The alarm rings whether or not Android agrees. */
    private fun pauseOthers() {
        if (focus != null) return
        try {
            val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                .setOnAudioFocusChangeListener { }
                .build()
            audio.requestAudioFocus(f)
            focus = f
        } catch (_: Throwable) {
        }
    }

    private fun next() {
        release()
        sourceIndex = (sourceIndex + 1) % sources.size
        play()
    }

    private fun play() {
        // One pass over every sound; if all fail, the watchdog tries again in 2 seconds.
        repeat(sources.size) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                sources[sourceIndex](mp)
                mp.isLooping = !chime
                mp.prepare()
                preferSpeaker(mp)
                mp.setOnErrorListener { _, what, extra ->
                    AlarmLog.add(ctx, "Sound error $what/$extra, switching sound")
                    if (active) next()
                    true
                }
                player = mp
                applyRamp()
                if (heldAt == 0L) mp.start()
                return
            } catch (t: Throwable) {
                AlarmLog.add(ctx, "Could not play sound " + (sourceIndex + 1) + ": " + t.javaClass.simpleName)
                player = null
                mp.release()
                sourceIndex = (sourceIndex + 1) % sources.size
            }
        }
    }

    private fun release() {
        val p = player
        player = null
        if (p != null) {
            p.setOnErrorListener(null)
            try {
                p.stop()
            } catch (_: Throwable) {
            }
            p.release()
        }
    }

    /** Full volume belongs in the room, not in someone's ears: use the phone's speaker, not earbuds. */
    private fun preferSpeaker(mp: MediaPlayer) {
        if (Build.VERSION.SDK_INT < 28) return
        val speaker = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: return
        mp.setPreferredDevice(speaker)
    }

    private fun rampLevel(): Float {
        if (ring.fade <= 0) return 1f
        val seconds = (SystemClock.elapsedRealtime() - startedAt) / 1000f
        return (0.1f + 0.9f * seconds / ring.fade).coerceIn(0.1f, 1f)
    }

    private fun applyRamp() {
        // On a call the phone may be at someone's ear: a notification stays quiet there. An alarm is on hold meanwhile.
        val onCall = chime && (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION)
        val quiet = SystemClock.elapsedRealtime() < quietUntil
        val v = if (quiet) 0f else if (onCall) 0.05f else rampLevel()
        try {
            player?.setVolume(v, v)
        } catch (_: Throwable) {
        }
    }

    private fun keepVolumeUp() {
        try {
            val target = AlarmLogic.volumeStep(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), loudness)
            val now = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (now == target) return
            if (store.savedVolume < 0) store.savedVolume = com.fatherman.lucidalarms.AlarmVolume.before(ctx, now)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
        } catch (_: Throwable) {
            // Do Not Disturb can block volume changes; the sound still plays at the current volume.
        }
    }

    private fun restoreVolume() {
        val v = store.savedVolume
        if (v < 0) return
        try {
            // An alarm of the Lucid tab that still rings needs it at the top, and puts it back afterwards.
            val to = if (com.fatherman.lucidalarms.AlarmService.ringing) audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) else v
            audio.setStreamVolume(AudioManager.STREAM_ALARM, to, 0)
        } catch (_: Throwable) {
        }
        store.savedVolume = -1
    }

    companion object {
        private val on = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<AlarmSound, Boolean>())

        /** For when nothing rings any more: anything still playing is stopped, and the log says so. */
        fun stopStrays(ctx: Context) {
            for (s in on.toList()) {
                AlarmLog.add(ctx, "STRAY SOUND stopped")
                s.stop()
            }
        }

        /** What can play for [key], best first: the sound itself, then every other one, then the phone's own. */
        internal fun playable(ctx: Context, key: String, chime: Boolean): List<(MediaPlayer) -> Unit> = buildList {
            val mine = Sounds.fileFor(ctx, key)
            if (mine != null) add { it.setDataSource(mine.absolutePath) }
            val first = Sounds.builtinFor(key)
            for (b in listOf(first) + (if (chime) Sounds.notices else Sounds.builtins).filter { it.key != first.key }) {
                add { mp ->
                    ctx.resources.openRawResourceFd(b.resId).use { mp.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                }
            }
            add { it.setDataSource(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)) }
        }

        /** The kinds by number: some are newer than the oldest Android this runs on. A2DP, hearing aid, LE headset, LE speaker. */
        internal val blueKinds = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 23, 26, 27)

        /** The Bluetooth speaker or headphones connected now, or null. */
        fun bluetoothOutput(audio: AudioManager): AudioDeviceInfo? {
            return audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in blueKinds }
        }
    }
}
