package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
import kotlin.math.max
import kotlin.math.min

/** The stopwatch face: a big shape whose edge fills once a minute. */
class StopwatchDial(context: Context, private val back: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Path()
    private val part = Path()
    /** x, y and how far along the edge, from 0 to 1. */
    private var marks: List<FloatArray> = emptyList()
    private var measure = PathMeasure()
    private var corners = FloatArray(0)
    /** Where the time is written: the roomiest height of the shape. */
    private var middle = 0f

    private val ends = FloatArray(2)
    private val head = FloatArray(2)
    /** How far along the edge the minute starts, from 0 to 1. */
    private var first = 0f
    private var total = 0L
    private var lap = -1L

    /** [now] is the whole time; [sinceLap] the time of the lap being run, or -1 before the first lap. */
    fun show(now: Long, sinceLap: Long) {
        total = now
        lap = sinceLap
        contentDescription = Counting.stopwatch(now)
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, min(w, (380 * density).toInt()))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val gap = 14 * density
        val p = Shapes.regular(Theme.shape, gap, gap, w - gap, h - gap)
        val side = kotlin.math.hypot(p[2] - p[0], p[3] - p[1])
        corners = p
        middle = h / 2f + Shapes.low(Theme.shape, w - 2 * gap, h - 2 * gap)
        val swing = if (Theme.shape == Shapes.WAVY) side * 0.045f else 0f
        Shapes.close(ring, p, Theme.soft, side * 0.62f, amp = swing)
        measure = PathMeasure(ring, false)
        // One mark on each corner, where the rounded edge comes closest to it.
        val at = FloatArray(2)
        val found = (0 until p.size / 2).map { i ->
            val best = (0..400).minByOrNull { k ->
                measure.getPosTan(measure.length * k / 400, at, null)
                kotlin.math.hypot(at[0] - p[i * 2], at[1] - p[i * 2 + 1])
            }!! / 400f
            measure.getPosTan(measure.length * best, at, null)
            floatArrayOf(at[0], at[1], best)
        }
        // The minute starts at the first corner, also when that is rounded.
        first = found[0][2]
        marks = found.map { floatArrayOf(it[0], it[1], ((it[2] - first + 1f) % 1f).let { s -> if (s > 0.99f) 0f else s }) }
    }

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.fit(Theme.accent, back)
        val ink = Theme.ink(back)
        paint.style = Paint.Style.FILL
        paint.color = Theme.surface
        canvas.drawPath(ring, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 8 * density * Theme.border
        paint.color = Theme.raised
        canvas.drawPath(ring, paint)
        val share = (total % 60_000L) / 60_000f
        part.reset()
        val end = first + share
        measure.getSegment(measure.length * first, measure.length * min(1f, end), part, true)
        if (end > 1f) measure.getSegment(0f, measure.length * (end - 1f), part, first >= 1f)
        paint.color = accent
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(part, paint)
        paint.strokeCap = Paint.Cap.BUTT
        paint.style = Paint.Style.FILL
        for (m in marks) {
            paint.color = if (share >= m[2] && total > 0) accent else Theme.blend(ink, back, 0.5f)
            canvas.drawCircle(m[0], m[1], 6 * density, paint)
        }
        if (total > 0 && measure.getPosTan(measure.length * (end % 1f), head, null)) {
            paint.color = ink
            canvas.drawCircle(head[0], head[1], 9 * density, paint)
        }

        val text = Counting.stopwatch(total)
        val main = text.substringBeforeLast('.')
        val small = "." + text.substringAfterLast('.')
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = Fonts.light
        paint.fontFeatureSettings = Fonts.figures
        var size = 60f * density
        paint.textSize = size
        // Narrower shapes get smaller numbers; both ends of the line must fit.
        val room = min(width * 0.62f, min(wideAt(middle - size * 0.4f), wideAt(middle + size * 0.4f)) * 0.8f)
        val needs = paint.measureText(main) + paint.measureText(small) * 0.55f
        if (needs > room) size *= room / needs
        paint.textSize = size
        val mainWide = paint.measureText(main)
        paint.textSize = size * 0.55f
        val smallWide = paint.measureText(small)
        val x = centerAt(middle)
        val start = x - (mainWide + smallWide) / 2
        val base = middle + size * 0.34f
        paint.textSize = size
        paint.color = ink
        canvas.drawText(main, start, base, paint)
        paint.textSize = size * 0.55f
        paint.color = accent
        canvas.drawText(small, start + mainWide, base, paint)
        if (lap >= 0) {
            paint.textAlign = Paint.Align.CENTER
            val line = "This lap  " + Counting.stopwatch(lap)
            val low = base + 38 * density
            paint.textSize = 17f * density
            val fits = wideAt(low) * 0.78f
            val wide = paint.measureText(line)
            if (wide > fits) paint.textSize *= fits / wide
            paint.color = Theme.blend(ink, Theme.surface, 0.66f)
            canvas.drawText(line, centerAt(low), low, paint)
        }
    }

    /** Fills [ends] with where the shape begins and ends at height [y]. */
    private fun cross(y: Float) {
        ends[0] = width.toFloat()
        ends[1] = 0f
        val n = corners.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ay = corners[i * 2 + 1]
            val by = corners[j * 2 + 1]
            if (ay == by || y < min(ay, by) || y > max(ay, by)) continue
            val x = corners[i * 2] + (corners[j * 2] - corners[i * 2]) * (y - ay) / (by - ay)
            ends[0] = min(ends[0], x)
            ends[1] = max(ends[1], x)
        }
    }

    private fun wideAt(y: Float): Float {
        cross(y)
        return max(0f, ends[1] - ends[0])
    }

    private fun centerAt(y: Float): Float {
        cross(y)
        return (ends[0] + ends[1]) / 2
    }
}
