package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.abs

/** Name, length and volume of one recording. Nothing is kept until "Save". */
fun Ui.editClip(app: MainActivity, old: Music, isNew: Boolean, done: (Music) -> Unit) {
    val whole = Clips.read(Clips.original(app, old.id))
    if (whole == null) {
        app.toast("This recording is missing")
        return
    }
    val peaks = Clips.peaks(whole, 90)
    var name = old.name
    var clip = (old.clip ?: Clip(0, whole.ms)).let { it.copy(to = it.to.coerceAtMost(whole.ms)) }
    var since = 0L
    var saved = false
    fun seconds(ms: Int) = String.format(Locale.US, "%.1f s", ms / 1000f)
    val d = sheet(if (isNew) "New recording" else "Change recording") { d, redraw ->
        field(name, "Name, like Morning playlist").addTextChangedListener(afterText { name = it })
        label("LENGTH")
        val shown = label2("", 15f)
        fun words() {
            shown.text = "${seconds(clip.to - clip.from)}   (${seconds(clip.from)} to ${seconds(clip.to)})"
        }
        words()
        val trim = TrimView(act, peaks, whole.ms, clip.from, clip.to, Theme.fit(Theme.accent, back), Theme.fit(Theme.dim, back), Theme.bg) { a, z ->
            ClipPlayer.stopTest()
            clip = clip.copy(from = a, to = z)
            words()
        }
        trim.since = since
        box.addView(trim, LinearLayout.LayoutParams(-1, dp(92)).also { it.topMargin = dp(4) })
        shown.gravity = Gravity.CENTER
        box.addView(shown, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
        slider("Volume", clip.volume, 10, 300, { ClipPlayer.stopTest() }) { clip = clip.copy(volume = it) }
        val playing = since > 0
        pictureRow(
            Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
            Choice(if (playing) R.drawable.ic_stop else R.drawable.ic_play, if (playing) "Stop" else "Play") {
                if (playing) ClipPlayer.stopTest()
                else {
                    val f = Clips.draft(app)
                    Clips.write(f, Clips.cut(whole, clip))
                    since = SystemClock.uptimeMillis()
                    ClipPlayer.play(app, f, "draft") {
                        since = 0
                        if (d.isShowing) redraw()
                    }
                    if (since > 0) redraw()
                }
            },
            Choice(0, "Save", main = true) {
                if (name.isBlank()) app.toast("Give it a name")
                else {
                    val m = Music(old.id, name.trim(), "", clip)
                    try {
                        Clips.save(app, m.id, whole, clip)
                        Alexa.save(app, m)
                        saved = true
                    } catch (_: Exception) {
                        app.toast("Could not save it. Is the phone's storage full?")
                    }
                    if (saved) {
                        d.dismiss()
                        done(m)
                    }
                }
            }, high = 56
        )
    }
    d.setOnDismissListener {
        ClipPlayer.stopTest()
        // A new one that was not saved leaves nothing behind.
        if (isNew && !saved) Clips.delete(app, old.id)
    }
}

/** The recording drawn as bars, with a handle at each end of the part that is kept. */
class TrimView(
    ctx: Context, private val peaks: FloatArray, private val length: Int, private var from: Int, private var to: Int,
    private val on: Int, private val off: Int, private val inside: Int, private val onChange: (Int, Int) -> Unit
) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val side = 16 * d
    private var holding = 0
    private var grab = 0f
    /** When it began to play, or 0. */
    var since = 0L

    init {
        contentDescription = "Length: drag either end"
    }

    private fun x(ms: Int) = side + (width - 2 * side) * ms / length

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        paint.style = Paint.Style.FILL
        paint.color = inside
        c.drawRoundRect(0f, 0f, width.toFloat(), h, 12 * d, 12 * d, paint)
        val step = (width - 2 * side) / peaks.size
        for (i in peaks.indices) {
            val mid = side + step * (i + 0.5f)
            paint.color = if (mid >= x(from) && mid <= x(to)) on else (off and 0x00FFFFFF) or 0x66000000
            val tall = maxOf(2 * d, peaks[i] * (h - 24 * d) / 2)
            c.drawRoundRect(mid - step * 0.32f, h / 2 - tall, mid + step * 0.32f, h / 2 + tall, step, step, paint)
        }
        for (at in listOf(x(from), x(to))) {
            paint.color = on
            c.drawRoundRect(at - 2 * d, 4 * d, at + 2 * d, h - 4 * d, 2 * d, 2 * d, paint)
            c.drawCircle(at, h - 13 * d, 9 * d, paint)
            paint.color = Theme.ink(on)
            c.drawCircle(at, h - 13 * d, 3.5f * d, paint)
        }
        if (since > 0) {
            val now = from + (SystemClock.uptimeMillis() - since).toInt()
            if (now < to) {
                paint.color = Theme.ink(inside)
                c.drawRect(x(now) - d, 4 * d, x(now) + d, h - 4 * d, paint)
                postInvalidateDelayed(30)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                holding = if (abs(e.x - x(from)) == abs(e.x - x(to))) (if (e.x < x(from)) 1 else 2)
                else if (abs(e.x - x(from)) < abs(e.x - x(to))) 1 else 2
                // It moves with the finger, wherever on it the finger landed.
                grab = (e.x - x(if (holding == 1) from else to)).takeIf { abs(it) < 24 * d } ?: 0f
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                holding = 0
                return true
            }
        }
        if (holding == 0) return true
        val ms = ((e.x - grab - side) / (width - 2 * side) * length).toInt().coerceIn(0, length)
        val least = minOf(Clips.LEAST, length)
        if (holding == 1) from = minOf(ms, to - least).coerceAtLeast(0) else to = maxOf(ms, from + least).coerceAtMost(length)
        since = 0
        onChange(from, to)
        invalidate()
        return true
    }
}
