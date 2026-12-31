package com.fatherman.calendaralarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.SystemClock

/**
 * Several alarms that ring at once. The newest one leads: its sound and patterns play, and its own fade in comes first.
 * Then the stronger of its settings and those of the ones before it fade in, and after two more minutes the volume goes
 * to one and a half times that. No Android code, so the rules can be tested.
 */
object Together {
    /** Seconds the stronger settings take to come in when the newest alarm has no fade of its own. */
    const val NO_FADE = 30
    /** So long the stronger settings ring before the volume goes up once more. */
    const val WAIT = 120_000L
    private const val LOUDER = 150

    /** One ringing alarm: since when, and all its settings, step two included. */
    class One(val since: Long, val ring: Ring) {
        fun at(now: Long): Ring =
            if (ring.twoAfter > 0 && ring.stepTwo != null && !ring.twoStop && since + ring.twoAfter * 1000L <= now) ring.stepped() else ring
    }

    /** [own] with the stronger volume and strengths of the two. What [own] does not have at all comes from [before]. */
    fun stronger(before: Ring, own: Ring): Ring {
        val sound = when {
            own.silent -> before
            before.silent -> own
            else -> own.copy(loudness = maxOf(own.loudness, before.loudness))
        }
        val buzz = when {
            own.vibrate.isEmpty() -> before
            before.vibrate.isEmpty() -> own
            else -> own.copy(power = maxOf(own.power, before.power))
        }
        val light = when {
            own.strobe.isEmpty() -> before
            before.strobe.isEmpty() -> own
            else -> own.copy(flash = maxOf(own.flash, before.flash))
        }
        return own.copy(
            sound = sound.sound, loudness = sound.loudness, vibrate = buzz.vibrate, power = buzz.power, pace = buzz.pace,
            strobe = light.strobe, flash = light.flash, blink = light.blink
        )
    }

    fun louder(percent: Int) = (percent * LOUDER / 100).coerceAtMost(100)

    /** From the newest alarm's [own] settings to the strongest of all, [target]. */
    class Mix(val own: Ring, val target: Ring, val from: Long, val length: Long) {
        val louderFrom = from + length + WAIT
        val ends = louderFrom + length

        private fun share(now: Long, start: Long) = ((now - start).toFloat() / length).coerceIn(0f, 1f)
        private val top = if (target.silent) 0 else target.loudness
        /** Without a sound of its own it never silences one that already rings. */
        private val first = if (own.silent) top else own.loudness

        fun loudness(now: Long): Int {
            val merged = first + (top - first) * share(now, from)
            return Math.round(merged + (louder(top) - top) * share(now, louderFrom))
        }

        /** What sounds, shakes and flashes from the start: its own settings, and what it does not have goes on as it was. */
        val begins: Ring = own.copy(
            sound = if (own.silent) target.sound else own.sound, loudness = first,
            vibrate = target.vibrate, power = if (own.vibrate.isEmpty()) target.power else own.power, pace = target.pace,
            strobe = target.strobe, flash = if (own.strobe.isEmpty()) target.flash else own.flash, blink = target.blink
        )
    }

    /** What the alarms in [list] make of each other at [now], or null for a single one. */
    fun mix(list: List<One>, now: Long): Mix? {
        if (list.size < 2) return null
        var before = list[0].at(list[1].since)
        for (i in 1 until list.size) {
            val one = list[i]
            val next = list.getOrNull(i + 1)
            val own = one.at(next?.since ?: now)
            val mix = Mix(own, stronger(before, own), one.since + one.ring.slowest * 1000L, (if (one.ring.soundIn > 0) one.ring.soundIn else NO_FADE) * 1000L)
            if (next == null) return mix
            // The next one goes by what these two had become when it came.
            before = if (next.since >= mix.louderFrom) mix.target.copy(loudness = louder(mix.target.loudness)) else mix.target
        }
        return null
    }
}

/** A strength in percent that goes from [low] to [high], beginning at [since] (elapsedRealtime). */
class Rise(private val low: Int, private val high: Int, private val since: Long, private val length: Long) {
    private fun share() = ((SystemClock.elapsedRealtime() - since).toFloat() / length).coerceIn(0f, 1f)
    fun level() = Math.round(low + (high - low) * share())
    /** The strength it will have at [at] (elapsedRealtime), and how long it still grows from there. */
    fun level(at: Long) = Math.round(low + (high - low) * ((at - since).toFloat() / length).coerceIn(0f, 1f))
    fun left(at: Long) = (since + length - at).coerceAtLeast(0L)
    val done get() = share() >= 1f
}

/** Whether he is on a call, or one is coming in. */
object Calls {
    /** No phone rings longer than this; past it the phone is stuck, and that must not mute an alarm. */
    private const val LONGEST_RING = 120_000L
    /** AudioManager.MODE_CALL_SCREENING, from Android 11 on. */
    private const val SCREENING = 4
    /** So long a call holds an alarm. Past it the call has been forgotten, or the phone is stuck in it. */
    const val LONGEST_CALL = 60 * 60_000L
    private var ringingFrom = 0L
    private var callFrom = 0L

    /** For the next alarm all of it counts anew. */
    fun forget() {
        ringingFrom = 0L
        callFrom = 0L
    }

    fun now(ctx: Context): Boolean {
        val audio = ctx.getSystemService(AudioManager::class.java)
        val mode = audio.mode
        val t = SystemClock.elapsedRealtime()
        if (mode != AudioManager.MODE_RINGTONE) ringingFrom = 0L
        if (mode == AudioManager.MODE_NORMAL) callFrom = 0L else if (callFrom == 0L) callFrom = t
        if (callFrom > 0 && t - callFrom >= LONGEST_CALL) return false
        return when (mode) {
            AudioManager.MODE_RINGTONE -> {
                if (ringingFrom == 0L) ringingFrom = t
                t - ringingFrom < LONGEST_RING
            }
            // Only the phone itself can set this one.
            AudioManager.MODE_IN_CALL, SCREENING -> true
            // Some apps leave this one on after their call, so voices must really go in or out.
            AudioManager.MODE_IN_COMMUNICATION -> talks(audio)
            else -> false
        }
    }

    private fun talks(audio: AudioManager): Boolean = try {
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION } ||
            audio.activeRecordingConfigurations.any { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION }
    } catch (_: Throwable) {
        false
    }
}
