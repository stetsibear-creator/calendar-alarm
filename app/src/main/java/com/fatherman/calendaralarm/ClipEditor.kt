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

/** Name, cut and volume of one file. Nothing is kept until "Save". */
fun Ui.editClip(app: MainActivity, old: Music, changed: () -> Unit) {
    val whole = Clips.read(Clips.original(app, old.id))
    if (whole == null) {
        confirm("The file \"${old.name}\" is missing. Remove it from the list?", "Remove") {
            Alexa.delete(app, old.id)
            changed()
        }
        return
    }
    ClipPlayer.stopTest()
    val peaks = Clips.peaks(whole, 90)
    var name = old.name
    var clip = (old.clip ?: Clip(0, whole.ms)).let { it.copy(to = it.to.coerceAtMost(whole.ms)) }
    var since = 0L
    fun at(ms: Int) = (ms / 60_000).toString() + String.format(Locale.US, ":%04.1f", ms % 60_000 / 1000f)
    val d = sheet("Sound settings") { d, redraw ->
        field(name, "Name").addTextChangedListener(afterText { name = it })
        val times = hrow(10)
        val from = label2("", 15f)
        val long = label2("", 15f, Theme.accent)
        val to = label2("", 15f)
        long.gravity = Gravity.CENTER
        times.addView(from)
        times.addView(long, LinearLayout.LayoutParams(0, -2, 1f))
        times.addView(to)
        fun words() {
            from.text = at(clip.from)
            long.text = at(clip.to - clip.from) + " long"
            to.text = at(clip.to)
        }
        words()
        val trim = TrimView(act, peaks, whole.ms, clip.from, clip.to, Theme.fit(Theme.accent, back), Theme.fit(Theme.dim, back), Theme.bg) { a, z ->
            ClipPlayer.stopTest()
            clip = clip.copy(from = a, to = z)
            words()
        }
        trim.since = since
        box.addView(trim, LinearLayout.LayoutParams(-1, dp(136)).also { it.topMargin = dp(6) })
        val playing = since > 0
        wideButton(if (playing) R.drawable.ic_stop else R.drawable.ic_play, if (playing) "Stop" else "Test") {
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
        }
        slider("Volume", clip.volume, 10, 300, { ClipPlayer.stopTest() }) { clip = clip.copy(volume = it) }
        pictureRow(
            Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
            Choice(R.drawable.ic_trash, "", "Delete ${old.name}") {
                confirm("Delete \"${old.name}\"? Alarms that use it will not play it any more.", "Delete") {
                    d.dismiss()
                    Alexa.delete(app, old.id)
                    changed()
                }
            },
            Choice(0, "Save", main = true) {
                val saved = try {
                    Clips.save(app, old.id, whole, clip)
                    // An empty name keeps the one it had.
                    Alexa.save(app, old.copy(name = name.trim().ifEmpty { old.name }, clip = clip))
                    true
                } catch (_: Exception) {
                    app.toast("Could not save it. Is the phone's storage full?")
                    false
                }
                if (saved) {
                    d.dismiss()
                    changed()
                }
            }, high = 56
        )
    }
    d.setOnDismissListener { ClipPlayer.stopTest() }
}

/** The sound drawn as bars, and under it a bar with a handle at each end of the part that is kept. */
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
        // The sound's trail on top, the bar with the two ends below it, joined by a line each.
        val h = height - 40 * d
        val bar = height - 18 * d
        paint.style = Paint.Style.FILL
        paint.color = inside
        c.drawRoundRect(0f, 0f, width.toFloat(), h, 12 * d, 12 * d, paint)
        val step = (width - 2 * side) / peaks.size
        for (i in peaks.indices) {
            val mid = side + step * (i + 0.5f)
            paint.color = if (mid >= x(from) && mid <= x(to)) on else (off and 0x00FFFFFF) or 0x66000000
            val tall = maxOf(2 * d, peaks[i] * (h - 16 * d) / 2)
            c.drawRoundRect(mid - step * 0.32f, h / 2 - tall, mid + step * 0.32f, h / 2 + tall, step, step, paint)
        }
        paint.color = (off and 0x00FFFFFF) or 0x66000000
        c.drawRoundRect(side, bar - 4 * d, width - side, bar + 4 * d, 4 * d, 4 * d, paint)
        paint.color = on
        c.drawRect(x(from), bar - 4 * d, x(to), bar + 4 * d, paint)
        for (at in listOf(x(from), x(to))) {
            paint.color = on
            c.drawRect(at - 1.5f * d, 3 * d, at + 1.5f * d, bar, paint)
            c.drawCircle(at, bar, 13 * d, paint)
            paint.color = Theme.ink(on)
            c.drawCircle(at, bar, 5 * d, paint)
        }
        if (since > 0) {
            val now = from + (SystemClock.uptimeMillis() - since).toInt()
            if (now < to) {
                paint.color = Theme.ink(inside)
                c.drawRect(x(now) - d, 3 * d, x(now) + d, h - 3 * d, paint)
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
