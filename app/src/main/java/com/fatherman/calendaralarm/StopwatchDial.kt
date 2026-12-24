package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Typeface
import android.view.View
import kotlin.math.min
import kotlin.math.sqrt

/** The stopwatch face: a big hexagon whose edge fills once a minute, one side every ten seconds. */
class StopwatchDial(context: Context, private val back: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Path()
    private val part = Path()
    private val corners = FloatArray(12)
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
        val x = w / 2f
        val y = h / 2f
        val r = min(h / 2f, w / sqrt(3f)) - 14 * density
        val across = r * sqrt(3f) / 2
        val p = floatArrayOf(x, y - r, x + across, y - r / 2, x + across, y + r / 2, x, y + r,
            x - across, y + r / 2, x - across, y - r / 2)
        // The marks sit on the rounded corners, not where the sharp ones would be.
        for (i in 0 until 6) {
            corners[i * 2] = x + (p[i * 2] - x) * 0.95f
            corners[i * 2 + 1] = y + (p[i * 2 + 1] - y) * 0.95f
        }
        smooth(ring, p) { r * 0.2f }
        measure = PathMeasure(ring, false)
    }

    override fun onDraw(canvas: Canvas) {
        val accent = Theme.fit(Theme.accent, back)
        val ink = Theme.ink(back)
        paint.style = Paint.Style.FILL
        paint.color = Theme.surface
        canvas.drawPath(ring, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 8 * density
        paint.color = Theme.raised
        canvas.drawPath(ring, paint)
        val share = (total % 60_000L) / 60_000f
        part.reset()
        measure.getSegment(0f, measure.length * share, part, true)
        paint.color = accent
        canvas.drawPath(part, paint)
        paint.style = Paint.Style.FILL
        for (i in 0 until 6) {
            paint.color = if (share * 6 >= i && total > 0) accent else Theme.blend(ink, back, 0.5f)
            canvas.drawCircle(corners[i * 2], corners[i * 2 + 1], 6 * density, paint)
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
        paint.typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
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
