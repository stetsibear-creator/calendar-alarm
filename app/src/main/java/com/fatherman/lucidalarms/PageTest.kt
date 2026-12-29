package com.fatherman.lucidalarms

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.fatherman.calendaralarm.AlarmSound

/**
 * What the Sleep page plays to try a sound out, the way the real thing plays. One at a time, on the main thread; a real alarm ends it.
 * While a Bluetooth device is connected he picks where: [PHONE] is the phone alone, [BLUE] the device alone.
 */
object PageTest {
    const val PHONE = "phone"
    const val BLUE = "bt"

    private val h = Handler(Looper.getMainLooper())
    private var app: Context? = null
    @Volatile private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var media = false
    @Volatile private var over = false

    private fun attrs(usage: Int) = AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()

    private fun audio(c: Context) = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun prepared(c: Context, path: String, usage: Int): MediaPlayer {
        stop()
        app = c.applicationContext ?: c
        over = false
        return MediaPlayer().also {
            player = it
            it.setAudioAttributes(attrs(usage))
            it.setDataSource(path)
            it.prepare()
            it.setOnCompletionListener { p -> if (p === player) { over = true; back() } }
        }
    }

    private fun only(c: Context, mp: MediaPlayer, out: String) {
        if (Build.VERSION.SDK_INT < 28) return
        val to = when (out) {
            PHONE -> audio(c).getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            BLUE -> AlarmSound.bluetoothOutput(audio(c))
            else -> null
        }
        if (to != null) mp.setPreferredDevice(to)
    }

    /**
     * A cue, reality check or chime at [v] (0 to 1): as media, on a Bluetooth device as a share of its own volume.
     * On the phone although the device has the media, it goes the way of the alarms: Android would keep the device's media volume.
     */
    fun cue(c: Context, path: String, v: Double, day: Boolean, out: String) {
        val phone = out == PHONE
        val mp = prepared(c, path, if (phone) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA)
        volume(v)
        // A reality check beside music: that pauses for it and its volume stays, see DayCueService.
        val playing = audio(c).isMusicActive
        val blue = out == BLUE
        val music = day && !phone && !blue && playing
        var lead = 0L
        if (phone) {
            only(c, mp, out)
            alarmUp(c)
        } else if (blue) {
            // As loud as on the phone, with other media paused until it ends.
            pauseOthers(c)
            media = true
            MediaVol.max(c)
            lead = maxOf(MediaVol.btLead(c).toLong(), if (playing) 1000L else 0L)
        } else if (music) {
            pauseOthers(c)
            lead = 1000L
        } else {
            media = true
            MediaVol.max(c)
            lead = MediaVol.btLead(c)
        }
        SleepRecService.quiet(mp.duration + lead + 3000L)
        if (lead > 0) h.postDelayed({ if (mp === player) try { mp.start() } catch (e: Exception) { stop() } }, lead) else mp.start()
    }

    /** An alarm's file, which has its volume and its fades in it: the alarm volume goes to the top. */
    fun alarm(c: Context, path: String, out: String) {
        val mp = prepared(c, path, AudioAttributes.USAGE_ALARM)
        only(c, mp, out)
        if (out == BLUE) pauseOthers(c)
        alarmUp(c)
        SleepRecService.quiet(mp.duration + 3000L)
        mp.start()
    }

    /** Music apps pause for this and go on by themselves when [back] gives it up. */
    private fun pauseOthers(c: Context) {
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs(AudioAttributes.USAGE_MEDIA))
            .setOnAudioFocusChangeListener { }.build().also { audio(c).requestAudioFocus(it) }
    }

    /** The strength is squared, as at night. */
    fun volume(v: Double) {
        val g = (v * v).toFloat().coerceIn(0f, 1f)
        try { player?.setVolume(g, g) } catch (e: Exception) { }
    }

    fun seek(ms: Int) { try { player?.seekTo(ms) } catch (e: Exception) { } }

    /** In ms; -1 when nothing plays, -2 when it is over. */
    fun position(): Int {
        val p = player ?: return -1
        return if (over) -2 else try { p.currentPosition } catch (e: Exception) { -1 }
    }

    fun stop() {
        h.removeCallbacksAndMessages(null)
        val p = player
        player = null
        try { p?.release() } catch (e: Exception) { }
        // A real alarm calls this first: nothing here may keep it from ringing.
        try { back() } catch (e: Exception) { app?.let { NightService.err(it, "testBack", e) } }
    }

    private fun alarmUp(c: Context) {
        val am = audio(c)
        val p = Store.prefs(c)
        if (p.getInt("savedVolT", -1) < 0) p.edit().putInt("savedVolT", AlarmVolume.before(c, am.getStreamVolume(AudioManager.STREAM_ALARM))).apply()
        // Do Not Disturb can forbid it; then it plays at the volume there is.
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) } catch (e: Exception) { }
    }

    /** The volumes and other apps' music as they were. */
    private fun back() {
        val c = app ?: return
        if (media) { media = false; MediaVol.restore(c) }
        focus?.let { audio(c).abandonAudioFocusRequest(it) }
        focus = null
        val p = Store.prefs(c)
        val was = p.getInt("savedVolT", -1)
        if (was < 0) return
        if (!AlarmVolume.clockHolds(c)) try { audio(c).setStreamVolume(AudioManager.STREAM_ALARM, was, 0) } catch (e: Exception) { }
        p.edit().putInt("savedVolT", -1).apply()
    }
}
