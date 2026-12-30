package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

/** The sums and rules of an alarm on a Bluetooth device, without anything of Android in them. */
object BlueRules {
    /** A press sooner than this after the sound began on the device does nothing. */
    const val EARLY = 3_000L

    fun counts(sinceStart: Long) = sinceStart >= EARLY

    /** Two thirds of the media volume, and never silent when it was not. */
    fun music(volume: Int): Int = if (volume <= 0) 0 else Math.round(volume * 2 / 3f).coerceAtLeast(1)

    /** A third of the alarm's set volume, in percent. */
    fun alarm(loudness: Int): Float = loudness.coerceIn(1, 100) / 3f

    /** Twice as long as on the phone. */
    fun fade(seconds: Int): Int = seconds * 2

    /**
     * The media volume while the alarm plays. Beside other media it is two thirds of [was], whatever the alarm needs.
     * With nothing else to hear it stays, or goes up as far as the alarm needs it.
     */
    fun media(was: Int, max: Int, othersPlay: Boolean, percent: Float): Int =
        if (othersPlay) music(was) else maxOf(was, ceil(max * percent / 100 - 0.001f).toInt()).coerceIn(0, max)

    /** How loud [percent] of the volume slider is, in decibels, also between two of its steps. [at] knows the steps. */
    fun decibels(percent: Float, max: Int, at: (Int) -> Float): Float {
        val place = max * percent / 100
        // Below the first step there is only silence to go by, so it is that step made quieter.
        if (place < 1) return at(1) + 20 * log10(place)
        val low = floor(place).toInt()
        if (low >= max) return at(max)
        return at(low) + (at(low + 1) - at(low)) * (place - low)
    }

    /** What the player has to be turned down to, so that [wanted] comes out where full would be [now]. Never above full. */
    fun gain(wanted: Float, now: Float): Float {
        val g = 10f.pow((wanted - now) / 20)
        return if (now.isNaN() || now.isInfinite() || g.isNaN()) 0f else g.coerceIn(0f, 1f)
    }

    /** For a phone that does not say how loud its steps are. */
    fun guess(step: Int, max: Int): Float = -50f * (1 - step.toFloat() / max)

    /** What to put the media volume back to, or null when it is no longer what was set here: he changed it. */
    fun back(was: Int, set: Int, now: Int): Int? = if (now == set) was else null

    /** Some devices answer a new volume with the nearest one they have themselves. That is not a press. */
    fun echoed(set: Int, now: Int, max: Int, sinceSet: Long): Boolean =
        !counts(sinceSet) && now > 0 && abs(now - set) <= maxOf(1, max / 15)

    /**
     * How many of other apps play media. [players] are all that Android names, without saying whose they are; [sessions] are
     * the apps that say they play, null when this app may not ask. During a [night] the Sleep page plays silence all the
     * time, which is one of [players], so then only what the apps say counts.
     */
    fun others(players: Int, sessions: Int?, night: Boolean): Int = when {
        sessions == null -> players
        night -> sessions
        else -> maxOf(players, sessions)
    }

    /** What happened to other apps' media, by how many of them played [before] and play [after]; null for nothing. */
    fun press(before: Int, after: Int): String? = when {
        before > 0 && after <= 0 -> "pause"
        before <= 0 && after > 0 -> "play"
        else -> null
    }

    /** "KEYCODE_MEDIA_PLAY_PAUSE" is "play pause". */
    fun name(key: String): String = key.removePrefix("KEYCODE_").removePrefix("MEDIA_").lowercase().replace('_', ' ')

    /** [list] with [id] as its newest, and only the last ten. */
    fun remember(list: String, id: String): String = (list.split('\n').filter { it.isNotEmpty() && it != id } + id).takeLast(10).joinToString("\n")
}

/**
 * The media volume from before an alarm on a Bluetooth device. It is written down before it is changed, for each device,
 * because Android keeps a volume for each: when one is gone, its volume can only be put back once it is there again.
 */
object MediaBack {
    private fun sp(ctx: Context) = Storage.ctx(ctx).getSharedPreferences("bluetooth", Context.MODE_PRIVATE)
    private const val VOLUME = "volume "
    private const val OFF = "off"

    fun waiting(ctx: Context): Boolean = sp(ctx).all.keys.any { it.startsWith(VOLUME) }

    internal fun held(ctx: Context, device: String): Pair<Int, Int>? {
        val p = (sp(ctx).getString(VOLUME + device, "") ?: "").split('|').mapNotNull { it.toIntOrNull() }
        return if (p.size == 2) p[0] to p[1] else null
    }

    fun hold(ctx: Context, device: String, was: Int, set: Int) {
        if (was == set) forget(ctx, device) else sp(ctx).edit().putString(VOLUME + device, "$was|$set").commit()
    }

    fun forget(ctx: Context, device: String) {
        if (sp(ctx).contains(VOLUME + device)) sp(ctx).edit().remove(VOLUME + device).commit()
    }

    /** Puts it back if the device is there and he has not changed it. True when nothing is left to put back. */
    fun now(ctx: Context): Boolean {
        if (!waiting(ctx)) return true
        val audio = ctx.getSystemService(AudioManager::class.java)
        // On a call the volume asked for may be another device's.
        if (audio.mode != AudioManager.MODE_NORMAL) return false
        val id = BluetoothRing.idOf(BluetoothRing.device(ctx) ?: return false)
        val (was, set) = held(ctx, id) ?: return false
        val here = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val to = BlueRules.back(was, set, here)
        if (to == null) {
            AlarmLog.add(ctx, "BLUETOOTH media volume stays at $here, changed by him")
        } else {
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0)
            // Android can refuse without a word; then it is tried again.
            if (audio.getStreamVolume(AudioManager.STREAM_MUSIC) != to) return false
            AlarmLog.add(ctx, "BLUETOOTH media volume back to $to")
        }
        forget(ctx, id)
        return !waiting(ctx)
    }

    /** Now, and if that does not work every few seconds for ten minutes. After that the next start or connection does it. */
    fun soon(ctx: Context, after: Long = 0L, left: Int = 60) {
        val app = ctx.applicationContext ?: ctx
        BluetoothRing.thread().postDelayed({
            try {
                if (!BluetoothRing.playing && !now(app) && left > 0) soon(app, 10_000L, left - 1)
            } catch (t: Throwable) {
                AlarmLog.add(app, "Media volume not put back: " + t.javaClass.simpleName)
            }
        }, after)
    }

    /** The ringing [id] was stopped on the device, also after a restart of the app. */
    fun stopped(ctx: Context, id: String): Boolean = id in (sp(ctx).getString(OFF, "") ?: "").split('\n')

    fun stop(ctx: Context, id: String) = sp(ctx).edit().putString(OFF, BlueRules.remember(sp(ctx).getString(OFF, "") ?: "", id)).apply()
}

/** A Bluetooth device is connected again whose media volume still has to go back. */
class BlueBackReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            if (MediaBack.waiting(context)) MediaBack.soon(context, 3_000L)
        } catch (_: Throwable) {
        }
    }
}

/**
 * An alarm on the connected Bluetooth speaker or headphones, beside the one the phone plays: a third as loud, with a fade
 * twice as long, and other apps' media on two thirds. A press on the device ends it there, and only there.
 * A Test plays at the full set volume instead, and pauses other apps' media until it ends.
 *
 * It has its own thread and its own player and shares nothing with [AlarmSound], so whatever fails or hangs here, the phone
 * rings on. Nothing in here may throw to the outside. It also waits for a device that is connected while the alarm rings.
 */
class BluetoothRing(
    context: Context,
    /** The sound as it plays, with a random one already picked: [AlarmSound.key]. */
    private var key: String,
    /** As set for the alarm, in percent. The third is taken here. */
    private var loudness: Int,
    /** As set for the alarm, in seconds. It is doubled here. */
    private var fade: Int,
    private val chime: Boolean = false,
    /** Played by a Test button: it ends when the device is gone instead of waiting for one. */
    private val test: Boolean = false,
    /** Whether there is a device that gets the alarm; other apps' media is to be paused when there is none. On the main thread. */
    private val here: (Boolean) -> Unit = {},
    /** It ended by itself: by a press on the device, or as a test because the device is gone. On the main thread. */
    private val ended: (byPress: Boolean) -> Unit = {}
) {
    private val app: Context = context.applicationContext ?: context
    private val audio = app.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val own = Handler(thread().looper)

    /** [stop] was called, or it ended by itself. */
    @Volatile private var over = false
    private var told: Boolean? = null
    private var fails = 0
    /** A device that was just connected needs a moment. */
    private var readyAt = 0L
    private var calledAt = -CALL_OVER
    /** The log has said that a call is in the way. */
    private var waits = false

    private var player: MediaPlayer? = null
    private var session: MediaSession? = null
    private var output = ""
    private var sourceIndex = 0
    /** When it began on the device: the three seconds count from here. */
    private var startedAt = 0L
    /** When the present sound's fade began. */
    private var fadeFrom = 0L
    private var quietUntil = 0L

    /** The media volume before, and the one set here. */
    private var was = 0
    private var set = 0
    private var setAt = 0L
    /** He changed the volume himself in the first seconds, so it is his from then on. */
    private var his = false
    private var gain = 0f
    /** Held by a test, so that other apps' media is paused until it ends. */
    private var focus: AudioFocusRequest? = null

    /** The players of media as last heard of, and how many of other apps play. */
    private var known = emptySet<Int>()
    private var others = 0
    private var changedAt = 0L

    // ---------- from outside, on any thread ----------

    fun start() {
        run {
            look()
            own.postDelayed(tick, TICK)
        }
    }

    /** Another sound in the same ringing, as step two brings. One that he stopped on the device stays stopped. */
    fun change(key: String, loudness: Int, fade: Int) = run {
        this.key = key
        this.loudness = loudness
        this.fade = fade
        sourceIndex = 0
        if (player != null) {
            val next = prepared(device(app) ?: return@run)
            val old = player
            player = next
            drop(old)
            fadeFrom = SystemClock.elapsedRealtime()
            level(others > 0)
            next.start()
            AlarmLog.add(app, "BLUETOOTH next sound, " + volumes())
        }
    }

    /** The volume bar of a test, while it plays. */
    fun loudness(percent: Int) = run {
        loudness = percent
        if (player != null) level(others > 0)
    }

    /** Silent for a while, together with the phone. 0 ends it. */
    fun quiet(seconds: Int) = run {
        quietUntil = if (seconds <= 0) 0L else SystemClock.elapsedRealtime() + seconds * 1000L
        apply()
        if (seconds > 0) own.postDelayed({ safely { apply() } }, seconds * 1000L)
    }

    /** The end of the ringing. The media volume goes back. */
    fun stop() {
        if (over) return
        over = true
        own.removeCallbacksAndMessages(null)
        own.post { safely { if (player != null) halt("BLUETOOTH off") } }
    }

    val position: Int get() = try {
        player?.currentPosition ?: 0
    } catch (_: Throwable) {
        0
    }
    val length: Int get() = try {
        player?.duration ?: 0
    } catch (_: Throwable) {
        0
    }

    fun seek(ms: Int) = run { player?.seekTo(ms) }

    // ---------- on its own thread ----------

    private fun safely(what: () -> Unit) {
        try {
            what()
        } catch (t: Throwable) {
            AlarmLog.add(app, "Bluetooth sound failed, the phone rings on: " + t.javaClass.simpleName + ": " + t.message)
            fails++
            try {
                if (player != null) halt("BLUETOOTH off")
            } catch (_: Throwable) {
            }
        }
    }

    private fun run(what: () -> Unit) {
        own.post { if (!over) safely(what) }
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (over) return
            safely { look() }
            // Something that fails every time is not tried all night.
            if (!over && fails < 6) own.postDelayed(this, if (SystemClock.elapsedRealtime() - fadeFrom < BlueRules.fade(fade) * 1000L) 100L else TICK)
        }
    }

    private fun tell(there: Boolean) {
        if (told == there) return
        told = there
        main.post { if (!over) here(there) }
    }

    private fun end(byPress: Boolean) {
        over = true
        own.removeCallbacksAndMessages(null)
        main.post { ended(byPress) }
    }

    private fun onCall(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (audio.mode != AudioManager.MODE_NORMAL) calledAt = now
        // Media pauses for a call and comes back after it, and Android plays it elsewhere meanwhile: none of that is a press.
        return now - calledAt < CALL_OVER
    }

    private fun look() {
        val there = device(app)
        val call = onCall()
        if (player != null) {
            // Another device in its place has a volume of its own.
            if (!call && (there == null || idOf(there) != output)) return gone()
            apply()
            if (!call) watchVolume()
            if (player != null) hear(playingNow())
            return
        }
        if (fails >= 3 || (there == null && test)) {
            tell(false)
            if (test) end(false)
            return
        }
        // During a call Android may play media elsewhere for a while; the device itself is still there.
        if (there == null) return tell(call && AlarmSound.bluetoothOutput(audio) != null)
        if (told == false) readyAt = SystemClock.elapsedRealtime() + SETTLE
        tell(true)
        if (call) {
            if (!waits) AlarmLog.add(app, "BLUETOOTH waits for the end of a call")
            waits = true
        } else if (SystemClock.elapsedRealtime() >= readyAt) begin(there)
    }

    private fun begin(there: AudioDeviceInfo) {
        MediaBack.now(app)
        // First, so that nothing has been changed yet if no sound can be played.
        val mp = prepared(there)
        player = mp
        playing = true
        output = idOf(there)
        his = false
        if (test) pauseOthers()
        set = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        // Still as an earlier alarm left it: what was there before that one counts.
        was = MediaBack.held(app, output)?.takeIf { it.second == set }?.first ?: set
        // A test has paused it: there is nothing to play beside, and its pause is no press.
        others = if (test) 0 else playingNow()
        known = audio.activePlaybackConfigurations.filter { isMedia(it) }.map { it.hashCode() }.toSet()
        changedAt = 0L
        startedAt = SystemClock.elapsedRealtime()
        fadeFrom = startedAt
        level(others > 0)
        mp.start()
        listen()
        AlarmLog.add(app, "BLUETOOTH on" + (if (test) " (test)" else "") + ": " + kindOf(there) + ", " + volumes())
    }

    private fun volumes(): String {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        return (if (others > 0) "other media " else "nothing else playing, media volume ") + "$was to $set of $max, alarm at " +
            Math.round(target()) + "%" + (if (test) "" else " (a third of $loudness%)") + ", player at " + Math.round(gain * 100) + "%, fade " + BlueRules.fade(fade) + " s"
    }

    private fun target(): Float = if (test) loudness.coerceIn(1, 100).toFloat() else BlueRules.alarm(loudness)

    /** Music apps pause for this and go on by themselves when it is given back. */
    private fun pauseOthers() {
        try {
            val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(mine)
                .setOnAudioFocusChangeListener { }.build()
            audio.requestAudioFocus(f)
            focus = f
        } catch (_: Throwable) {
        }
    }

    private fun letOthers() {
        val f = focus ?: return
        focus = null
        // The volume goes back first, or the music would come back loud.
        MediaBack.now(app)
        audio.abandonAudioFocusRequest(f)
    }

    /** Sets the media volume, and the player so that the alarm is a third of what is set for it, whatever that volume is. Without [touch] only the player. */
    private fun level(othersPlay: Boolean, touch: Boolean = true) {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val wanted = target()
        val to = BlueRules.media(was, max, othersPlay, wanted)
        if (touch && !his && to != set) {
            MediaBack.hold(app, output, was, to)
            setAt = SystemClock.elapsedRealtime()
            try {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0)
            } finally {
                set = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                MediaBack.hold(app, output, was, set)
            }
        }
        val at = steps(max)
        val step = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        gain = if (step <= 0) 0f else BlueRules.gain(BlueRules.decibels(wanted, max, at), at(step))
        apply()
    }

    /** How loud each step of the media volume is on this kind of device, as Android tells it. */
    private fun steps(max: Int): (Int) -> Float {
        if (Build.VERSION.SDK_INT >= 28) for (kind in listOfNotNull(device(app)?.type, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).distinct()) {
            try {
                val all = (0..max).map { audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, it, kind) }
                val real = all.drop(1)
                if (real.all { !it.isNaN() && !it.isInfinite() } && real.last() > real.first() && real.zipWithNext().all { (a, b) -> b >= a }) return { all[it] }
            } catch (_: Throwable) {
            }
        }
        return { BlueRules.guess(it, max) }
    }

    private fun apply() {
        val now = SystemClock.elapsedRealtime()
        // Never into a call.
        val v = if (now < quietUntil || onCall()) 0f else gain * fadeGain(fadeShare(now - fadeFrom, BlueRules.fade(fade)))
        player?.setVolume(v, v)
    }

    private fun watchVolume() {
        val v = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (v == set) return
        val now = SystemClock.elapsedRealtime()
        if (!his && BlueRules.echoed(set, v, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), now - setAt)) {
            set = v
            MediaBack.hold(app, output, was, v)
            level(others > 0, touch = false)
            return
        }
        if (press("volume", now)) return
        his = true
        set = v
        MediaBack.forget(app, output)
        level(others > 0)
    }

    /** Something was pressed. True if that ended the alarm on the device. */
    private fun press(what: String, at: Long): Boolean {
        if (over || player == null) return false
        val since = at - startedAt
        if (!BlueRules.counts(since)) {
            AlarmLog.add(app, "BLUETOOTH press ignored ($what), only " + since / 1000 + "." + since % 1000 / 100 + " s after it began")
            return false
        }
        halt("BLUETOOTH stopped by a press ($what), the phone rings on")
        end(true)
        return true
    }

    private fun gone() {
        halt("BLUETOOTH device gone")
        readyAt = SystemClock.elapsedRealtime() + SETTLE
        tell(false)
        if (test) end(false)
    }

    /** Ends the sound on the device, whatever comes next. Each step on its own, so one that fails does not keep the others. */
    private fun halt(why: String) {
        val steps = listOf<() -> Unit>(
            { player?.setVolume(0f, 0f) },
            { audio.unregisterAudioPlaybackCallback(playback) },
            { audio.unregisterAudioDeviceCallback(devices) },
            // Before the player: when that ends, Android looks for the next app that gets the presses.
            { session?.release() },
            { drop(player) },
            { AlarmLog.add(app, why) },
            { playing = false; player = null; session = null; own.removeCallbacks(settled) },
            { letOthers() },
            { MediaBack.soon(app) }
        )
        for (s in steps) try {
            s()
        } catch (_: Throwable) {
        }
    }

    // ---------- its player ----------

    private fun prepared(there: AudioDeviceInfo): MediaPlayer {
        val sources = AlarmSound.playable(app, key, chime)
        var last: Throwable? = null
        repeat(sources.size) {
            val mp = MediaPlayer()
            try {
                mp.setAudioAttributes(mine)
                sources[sourceIndex % sources.size](mp)
                mp.isLooping = !chime
                mp.prepare()
                // Without it the sound could come out of the phone a second time.
                if (Build.VERSION.SDK_INT >= 28) mp.setPreferredDevice(there)
                mp.setOnErrorListener { p, what, extra ->
                    if (p === player) safely { throw IllegalStateException("player $what/$extra") }
                    true
                }
                if (Build.VERSION.SDK_INT >= 28) mp.addOnRoutingChangedListener({ r ->
                    val to = r.routedDevice
                    if (mp === player && to != null && to.type !in AlarmSound.blueKinds) safely {
                        mp.setVolume(0f, 0f)
                        if (!onCall()) {
                            fails++
                            gone()
                        }
                    }
                }, own)
                mp.setVolume(0f, 0f)
                return mp
            } catch (t: Throwable) {
                last = t
                drop(mp)
                sourceIndex++
            }
        }
        throw last ?: IllegalStateException("no sound")
    }

    private fun drop(p: MediaPlayer?) {
        if (p == null) return
        p.setOnErrorListener(null)
        try {
            p.stop()
        } catch (_: Throwable) {
        }
        p.release()
    }

    // ---------- presses on the device ----------

    /**
     * Android gives a press to the media session of the app that last began to play a sound, not to the one that plays the
     * music. So this alarm has a session of its own while it is on the device, and gets the press itself.
     * Should another app get it after all, its music stops or starts, or the volume moves: the second and third way.
     */
    private fun listen() {
        audio.registerAudioPlaybackCallback(playback, own)
        audio.registerAudioDeviceCallback(devices, own)
        try {
            val s = MediaSession(app, "alarm on bluetooth")
            session = s
            s.setCallback(keys, own)
            // The phone's own volume buttons stay with the alarm volume.
            s.setPlaybackToLocal(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            s.setPlaybackState(
                PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0L, 1f).setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND
                ).build()
            )
            s.isActive = true
        } catch (t: Throwable) {
            AlarmLog.add(app, "Bluetooth presses only seen by what they do: " + t.javaClass.simpleName)
        }
    }

    private val keys = object : MediaSession.Callback() {
        private fun pressed(what: String) = safely { press(what, SystemClock.elapsedRealtime()) }

        override fun onMediaButtonEvent(i: Intent): Boolean {
            safely {
                @Suppress("DEPRECATION")
                val e = i.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                if (e != null && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) press(BlueRules.name(KeyEvent.keyCodeToString(e.keyCode)), SystemClock.elapsedRealtime())
            }
            return true
        }

        // Some devices, like a car or a watch, ask for these without a key.
        override fun onPlay() = pressed("play")
        override fun onPause() = pressed("pause")
        override fun onStop() = pressed("stop")
        override fun onSkipToNext() = pressed("next")
        override fun onSkipToPrevious() = pressed("previous")
        override fun onFastForward() = pressed("fast forward")
        override fun onRewind() = pressed("rewind")
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = safely {
            if (player != null && removed.any { it.type in AlarmSound.blueKinds && idOf(it) == output }) gone()
        }
    }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = safely {
            if (player != null) {
                // Whoever began to play last gets the next press, so this app has to begin once more. A song that takes over
                // from another can be a new player without there being more of them.
                val ids = configs.filter { isMedia(it) }.map { it.hashCode() }.toSet()
                if (!known.containsAll(ids)) claim()
                known = ids
                hear(playingNow())
            }
        }
    }

    private fun playingNow() = BlueRules.others(
        audio.activePlaybackConfigurations.count { isMedia(it) }, sessions(app), com.fatherman.lucidalarms.NightService.running
    )

    /** [n] of other apps play now. */
    private fun hear(n: Int) {
        if (test) return
        if (BlueRules.press(others, n) == null) {
            changedAt = 0L
            own.removeCallbacks(settled)
        } else if (changedAt == 0L) {
            changedAt = SystemClock.elapsedRealtime()
            // At once, or music that begins would be louder than he had it.
            if (n > 0) level(true)
            own.postDelayed(settled, SETTLE)
        }
    }

    /** From one song to the next there can be a moment of nothing; only what lasts was a press. */
    private val settled = Runnable {
        if (!over && player != null) safely {
            val n = playingNow()
            val what = BlueRules.press(others, n)
            val at = changedAt
            changedAt = 0L
            others = n
            if (what != null && (onCall() || !press("$what, other media", at))) level(n > 0)
        }
    }

    /** A tenth of a second of silence on the device. */
    private fun claim() {
        try {
            val n = 2_205
            val t = AudioTrack.Builder().setAudioAttributes(mine)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(22_050).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(n * 2).build()
            thread().postDelayed({
                try {
                    t.release()
                } catch (_: Throwable) {
                }
            }, 1_000L)
            device(app)?.let { t.setPreferredDevice(it) }
            t.write(ShortArray(n), 0, n)
            t.play()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TICK = 500L
        private const val SETTLE = 1_500L
        private const val CALL_OVER = 3_000L

        /** Media like any other, but marked as a sound effect: Android does not say whose a player is, so this tells it apart. */
        private val mine: AudioAttributes by lazy {
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        }

        private fun isMedia(p: AudioPlaybackConfiguration): Boolean = p.audioAttributes.let {
            (it.usage == AudioAttributes.USAGE_MEDIA || it.usage == AudioAttributes.USAGE_UNKNOWN) && it.contentType != AudioAttributes.CONTENT_TYPE_SONIFICATION
        }

        /** How many other apps say they play. Null without the notification access that Sleep sounds asks for. */
        private fun sessions(ctx: Context): Int? = try {
            ctx.getSystemService(MediaSessionManager::class.java).getActiveSessions(com.fatherman.lucidalarms.NotifListener.comp(ctx))
                .count { it.packageName != ctx.packageName && (it.playbackState?.state ?: PlaybackState.STATE_NONE) in going }
        } catch (_: Throwable) {
            null
        }

        /** Also between two songs. */
        private val going = setOf(
            PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS, PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM
        )

        /** An alarm is on the device now, so its media volume is not put back yet. */
        @Volatile internal var playing = false

        private var worker: HandlerThread? = null
        private var posts: Handler? = null

        /** One for all, so that one alarm has put everything back before the next begins. */
        @Synchronized internal fun thread(): Handler {
            val t = worker
            posts?.let { if (t != null && t.isAlive) return it }
            val fresh = HandlerThread("bluering").apply { start() }
            worker = fresh
            return Handler(fresh.looper).also { posts = it }
        }

        internal fun idOf(d: AudioDeviceInfo): String = d.type.toString() + " " + (if (Build.VERSION.SDK_INT >= 28) d.address else "")

        internal fun kindOf(d: AudioDeviceInfo): String = when (d.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "speaker or headphones"
            23 -> "hearing aid"
            26 -> "LE headphones"
            27 -> "LE speaker"
            else -> "device"
        } + (d.productName?.toString()?.takeIf { it.isNotBlank() }?.let { " \"$it\"" } ?: "")

        /** The Bluetooth device that media plays on now, or null: also null while he has media play on the phone itself. */
        internal fun device(ctx: Context): AudioDeviceInfo? = try {
            val audio = ctx.getSystemService(AudioManager::class.java)
            val any = AlarmSound.bluetoothOutput(audio)
            val to = if (any == null || Build.VERSION.SDK_INT < 33) emptyList()
            else audio.getAudioDevicesForAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            if (to.isEmpty()) any else to.firstOrNull { it.type in AlarmSound.blueKinds }
        } catch (_: Throwable) {
            null
        }

        /** Whether an alarm that rings now is also heard on a Bluetooth device. */
        fun connected(ctx: Context): Boolean = device(ctx) != null
    }
}
