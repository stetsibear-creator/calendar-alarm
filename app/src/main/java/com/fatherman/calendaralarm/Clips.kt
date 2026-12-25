package com.fatherman.calendaralarm

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** Which part of a recording is played, in thousandths of a second, and how loud. */
data class Clip(val from: Int, val to: Int, val volume: Int = 100)

/**
 * His recordings, like "Alexa, shuffle my morning playlist", played by the phone for the Echo to hear.
 * The whole recording is kept beside the finished file, so the cut can be changed again later.
 */
object Clips {
    const val MAX_SECONDS = 60
    /** The shortest piece that can be cut. */
    const val LEAST = 300

    class Sound(val rate: Int, val data: ShortArray) {
        val ms get() = (data.size * 1000L / rate).toInt()
    }

    private fun dir(ctx: Context) = File(Storage.ctx(ctx).filesDir, "clips").apply { mkdirs() }
    fun original(ctx: Context, id: String) = File(dir(ctx), "$id.whole.wav")
    /** The one that is played: already cut, at its own volume. */
    fun file(ctx: Context, id: String) = File(dir(ctx), "$id.wav")
    /** What the editor plays before anything is saved. */
    fun draft(ctx: Context) = File(ctx.cacheDir, "draft.wav")

    fun delete(ctx: Context, id: String) {
        original(ctx, id).delete()
        file(ctx, id).delete()
    }

    /** One-channel WAV. Written beside [f] first, so a half-written file never replaces a good one. */
    fun write(f: File, s: Sound) {
        val bytes = s.data.size * 2
        val b = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + bytes).put("WAVEfmt ".toByteArray()).putInt(16)
        b.putShort(1).putShort(1).putInt(s.rate).putInt(s.rate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(bytes)
        b.asShortBuffer().put(s.data)
        val part = File(f.path + ".part")
        part.writeBytes(b.array())
        if (!part.renameTo(f)) throw java.io.IOException("Could not save")
    }

    /** Reads what [write] wrote. */
    fun read(f: File): Sound? = try {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val rate = b.getInt(24)
        b.position(44)
        val data = ShortArray(b.remaining() / 2)
        b.asShortBuffer().get(data)
        if (rate <= 0 || data.isEmpty()) null else Sound(rate, data)
    } catch (_: Exception) {
        null
    }

    /**
     * The chosen part at the chosen volume. 100% is as loud as it goes without distortion, however quiet the
     * recording was; more than that squashes the loudest moments.
     */
    fun cut(s: Sound, c: Clip): Sound {
        val a = (c.from.toLong() * s.rate / 1000).toInt().coerceIn(0, s.data.size)
        val z = (c.to.toLong() * s.rate / 1000).toInt().coerceIn(a, s.data.size)
        val out = s.data.copyOfRange(a, z)
        val peak = out.maxOfOrNull { abs(it.toInt()) } ?: 0
        if (peak == 0) return Sound(s.rate, out)
        // Near silence is not blown up into noise.
        val gain = minOf(32_000f / peak, 40f) * c.volume / 100f
        // A few thousandths of a second in and out, so the cut does not click.
        val soft = minOf(s.rate / 100, out.size / 2)
        for (i in out.indices) {
            val edge = minOf(1f, minOf(i, out.size - 1 - i).toFloat() / maxOf(1, soft))
            out[i] = (out[i] * gain).coerceIn(-32_767f, 32_767f).times(edge).toInt().toShort()
        }
        return Sound(s.rate, out)
    }

    fun save(ctx: Context, id: String, whole: Sound, c: Clip) = write(file(ctx, id), cut(whole, c))

    /** The loudest moment in each of [n] equal parts, 0 to 1, for drawing. */
    fun peaks(s: Sound, n: Int): FloatArray {
        val top = (s.data.maxOfOrNull { abs(it.toInt()) } ?: 0).coerceAtLeast(1)
        return FloatArray(n) { i ->
            val a = (i.toLong() * s.data.size / n).toInt()
            val z = ((i + 1L) * s.data.size / n).toInt()
            var m = 0
            for (k in a until z) m = maxOf(m, abs(s.data[k].toInt()))
            m.toFloat() / top
        }
    }

    /** The sound of a video or sound file, as one channel, at most [MAX_SECONDS] long. Null if it has none. */
    fun decode(path: String): Sound? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(path)
            val track = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(track)
            val format = ex.getTrackFormat(track)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            var data = ShortArray(rate * 8)
            var size = 0
            val info = MediaCodec.BufferInfo()
            var fed = false
            val until = System.nanoTime() + 60_000_000_000L
            while (System.nanoTime() < until) {
                if (!fed) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fed = true
                        } else {
                            c.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat
                    rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    floats = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
                if (o < 0) continue
                val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                b.position(info.offset)
                b.limit(info.offset + info.size)
                val frames = info.size / ((if (floats) 4 else 2) * channels)
                if (size + frames > data.size) data = data.copyOf(maxOf(data.size * 2, size + frames))
                for (f in 0 until frames) {
                    var sum = 0f
                    for (k in 0 until channels) sum += if (floats) b.float * 32_767f else b.short.toFloat()
                    data[size++] = (sum / channels).coerceIn(-32_767f, 32_767f).toInt().toShort()
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || size >= rate * MAX_SECONDS) break
            }
            size = minOf(size, rate * MAX_SECONDS)
            return if (size < rate * LEAST / 1000) null else Sound(rate, data.copyOf(size))
        } finally {
            try {
                codec?.release()
            } catch (_: Throwable) {
            }
            ex.release()
        }
    }
}

/** Plays one recording at a time through the phone's own speaker. Used on the main thread only. */
object ClipPlayer {
    /** Id of the recording he is testing in the app, or "". */
    var testing = ""
        private set
    private var player: MediaPlayer? = null
    private var over: ((Boolean) -> Unit)? = null
    private var focus: AudioFocusRequest? = null
    private var app: Context? = null

    /** A test puts its own here, as nothing can be heard there. */
    internal var begin: (Context, File, (Boolean) -> Unit) -> Unit = ::open

    /** [done] hears whether it played to its end. */
    fun play(ctx: Context, f: File, test: String = "", done: (Boolean) -> Unit) {
        stop()
        testing = test
        over = done
        app = ctx.applicationContext
        try {
            begin(ctx.applicationContext, f) { finish(it) }
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Recording not played: " + t.javaClass.simpleName)
            finish(false)
        }
    }

    fun stop() {
        if (over != null) finish(false)
    }

    /** Leaving the app ends a test, but never a recording that an alarm started. */
    fun stopTest() {
        if (testing.isNotEmpty()) stop()
    }

    private fun finish(whole: Boolean) {
        val tell = over ?: return
        over = null
        testing = ""
        val p = player
        player = null
        try {
            p?.setOnErrorListener(null)
            p?.setOnCompletionListener(null)
            p?.release()
        } catch (_: Throwable) {
        }
        app?.let { quieter(it) }
        tell(whole)
    }

    private fun open(ctx: Context, f: File, end: (Boolean) -> Unit) {
        val audio = ctx.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(attrs)
        mp.setDataSource(f.absolutePath)
        mp.prepare()
        // Out loud in the room, also with earbuds or the Echo itself connected.
        if (Build.VERSION.SDK_INT >= 28) audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }?.let { mp.setPreferredDevice(it) }
        mp.setOnCompletionListener { end(true) }
        mp.setOnErrorListener { _, _, _ ->
            end(false)
            true
        }
        try {
            val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).setOnAudioFocusChangeListener { }.build()
            audio.requestAudioFocus(r)
            focus = r
        } catch (_: Throwable) {
        }
        louder(ctx, audio)
        mp.start()
    }

    /** The phone's alarm volume goes all the way up; the recording's own volume is in its file. */
    private fun louder(ctx: Context, audio: AudioManager) {
        try {
            val top = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val now = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            if (now == top) return
            val store = AlarmStore(ctx)
            // Shared with the alarm sound, so whichever ends last puts his own volume back.
            if (store.savedVolume < 0) store.savedVolume = now
            audio.setStreamVolume(AudioManager.STREAM_ALARM, top, 0)
        } catch (_: Throwable) {
        }
    }

    private fun quieter(ctx: Context) {
        val audio = ctx.getSystemService(AudioManager::class.java)
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
        // An alarm that began meanwhile needs the volume, and puts it back itself.
        if (AlarmService.running) return
        val store = AlarmStore(ctx)
        val v = store.savedVolume
        if (v < 0) return
        try {
            audio.setStreamVolume(AudioManager.STREAM_ALARM, v, 0)
        } catch (_: Throwable) {
        }
        store.savedVolume = -1
    }
}

/** The one file the phone's camera app may write its video to. Nothing else can be reached through it. */
class VideoOut : ContentProvider() {
    companion object {
        private const val NAME = "recording.mp4"
        fun file(ctx: Context) = File(ctx.cacheDir, NAME)
        fun uri(ctx: Context): Uri = Uri.parse("content://${ctx.packageName}.recording/$NAME")
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "video/mp4"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (uri.path != "/$NAME") throw java.io.FileNotFoundException()
        return ParcelFileDescriptor.open(file(context!!), ParcelFileDescriptor.parseMode(mode))
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val names = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(names)
        c.addRow(names.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> NAME
                OpenableColumns.SIZE -> file(context!!).length()
                else -> null
            }
        })
        return c
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
