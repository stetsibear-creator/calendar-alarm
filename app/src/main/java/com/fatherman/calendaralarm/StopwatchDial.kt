package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.View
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
        val swing = if (Theme.shape == Shapes.WAVY) side * 0.045f else 0f
        Shapes.close(ring, p, Theme.soft, side * 0.62f, amp = swing)
        measure = PathMeasure(ring, false)
        // One mark on each corner, where the rounded edge comes closest to it.
        val at = FloatArray(2)
        marks = (0 until p.size / 2).map { i ->
            val best = (0..400).minByOrNull { k ->
                measure.getPosTan(measure.length * k / 400, at, null)
                kotlin.math.hypot(at[0] - p[i * 2], at[1] - p[i * 2 + 1])
            }!! / 400f
            measure.getPosTan(measure.length * best, at, null)
            floatArrayOf(at[0], at[1], if (best > 0.98f) 0f else best)
        }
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
        measure.getSegment(0f, measure.length * share, part, true)
        paint.color = accent
        canvas.drawPath(part, paint)
        paint.style = Paint.Style.FILL
        for (m in marks) {
            paint.color = if (share >= m[2] && total > 0) accent else Theme.blend(ink, back, 0.5f)
            canvas.drawCircle(m[0], m[1], 6 * density, paint)
        }
        val head = FloatArray(2)
        if (total > 0 && measure.getPosTan(measure.length * share, head, null)) {
            paint.color = ink
            canvas.drawCircle(head[0], head[1], 9 * density, paint)
        }

        val text = Counting.stopwatch(total)
        val main = text.substringBeforeLast('.')
        val small = "." + text.substringAfterLast('.')
        paint.textAlign = Paint.Align.LEFT
        paint.typeface = Fonts.light
        var size = 60f * density
        paint.textSize = size
        val room = width * 0.62f
        val needs = paint.measureText(main) + paint.measureText(small) * 0.55f
        if (needs > room) size *= room / needs
        paint.textSize = size
        val mainWide = paint.measureText(main)
        paint.textSize = size * 0.55f
        val smallWide = paint.measureText(small)
        val start = (width - mainWide - smallWide) / 2
        val base = height / 2f + size * 0.34f
        paint.textSize = size
        paint.color = ink
        canvas.drawText(main, start, base, paint)
        paint.textSize = size * 0.55f
        paint.color = accent
        canvas.drawText(small, start + mainWide, base, paint)
        if (lap >= 0) {
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 17f * density
            paint.color = Theme.blend(ink, Theme.surface, 0.66f)
            canvas.drawText("This lap  " + Counting.stopwatch(lap), width / 2f, base + 38 * density, paint)
        }
    }
}
