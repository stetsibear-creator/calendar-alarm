package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.Scroller
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** A number wheel like the ones in other clock apps: slide a finger up or down, or tap a number. */
class WheelView(
    context: Context,
    private val count: Int,
    initial: Int,
    private val wraps: Boolean,
    private val textColor: Int,
    private val bandColor: Int,
    private val label: (Int) -> String,
    private val onTapMiddle: (() -> Unit)? = null,
    private val onChange: (Int) -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val rowHeight = 48f * density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val scroller = Scroller(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var tracker: VelocityTracker? = null

    /** Where the wheel stands, in rows; a whole number when at rest. */
    private var position = initial.toFloat()
    private var reported = initial
    private var downY = 0f
    private var lastY = 0f
    private var dragged = false

    /** Told how many times the wheel has just passed between its last number and its first: + going up, - going down. */
    var onAround: ((Int) -> Unit)? = null
    private var turns = Math.floorDiv(initial, count)

    /** A number marked as the best one: in [markColor], with [markWord] small to its left. Only the wheel shows it. */
    var mark: Int? = null
    var markWord = ""
    var markColor = 0

    /** When the passing highlight began; 0 while there is none. */
    private var lit = 0L

    /** How strong the highlight is now, from 0 to 1: in and out once, [LIT] long. */
    internal fun glow(at: Long = SystemClock.uptimeMillis()): Float {
        if (lit == 0L) return 0f
        val part = (at - lit).toFloat() / LIT
        return if (part in 0f..1f) sin(PI.toFloat() * part) else 0f
    }

    /** Lights up the chosen number. One that is already lit goes on from as strong as it is, without a blink. */
    fun flash() {
        val now = SystemClock.uptimeMillis()
        lit = now - (asin(glow(now).coerceIn(0f, 1f)) / PI.toFloat() * LIT).toLong()
        invalidate()
    }

    /** Turns to [v] as if slid there. */
    fun turnTo(v: Int) = glide(v)

    var value: Int
        get() = reported
        set(v) {
            scroller.forceFinished(true)
            position = v.toFloat()
            reported = v
            turns = Math.floorDiv(v, count)
            invalidate()
        }

    private fun index(row: Int): Int? = if (wraps) Math.floorMod(row, count) else row.takeIf { it in 0 until count }

    private fun move(to: Float) {
        position = if (wraps) to else to.coerceIn(0f, (count - 1).toFloat())
        val row = position.roundToInt()
        val now = index(row) ?: return
        if (wraps && Math.floorDiv(row, count) != turns) {
            val passed = Math.floorDiv(row, count) - turns
            turns += passed
            onAround?.invoke(passed)
        }
        if (now != reported) {
            reported = now
            contentDescription = label(now)
            onChange(now)
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (rowHeight * 3.6f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val middle = height / 2f
        val band = Hex(bandColor, 14f * density, Hex.POINTED)
        band.setStroke((2.5f * density).toInt(), (textColor and 0x00FFFFFF) or 0x77000000)
        band.setBounds(0, (middle - rowHeight / 2).toInt(), width, (middle + rowHeight / 2).toInt())
        band.draw(canvas)
        val glow = glow()
        if (glow > 0f) {
            val mark = Hex((Theme.accent and 0x00FFFFFF) or ((80 * glow).toInt() shl 24), 14f * density, Hex.POINTED)
            mark.setStroke((3f * density).toInt(), (Theme.accent and 0x00FFFFFF) or ((230 * glow).toInt() shl 24))
            mark.bounds = band.bounds
            mark.draw(canvas)
        }
        if (lit != 0L) {
            if (SystemClock.uptimeMillis() - lit < LIT) postInvalidateOnAnimation() else lit = 0L
        }
        paint.style = Paint.Style.FILL
        val first = floor(position).toInt() - 2
        for (row in first..first + 5) {
            val i = index(row) ?: continue
            val away = abs(row - position)
            val near = (1f - away).coerceIn(0f, 1f)
            paint.textSize = (22f + 14f * near) * density
            paint.typeface = Fonts.light
            paint.fontFeatureSettings = Fonts.figures
            paint.color = if (i == mark) markColor else when (label(i)) {
                "AM" -> Theme.amColor(Theme.surface)
                "PM" -> Theme.pmColor(Theme.surface)
                else -> textColor
            }
            // Words are made to fit, numbers always do.
            val wide = paint.measureText(label(i))
            if (wide > width - 28 * density) paint.textSize *= (width - 28 * density) / wide
            paint.alpha = if (i == mark) 255 else (255 * (1f - 0.42f * away).coerceIn(0.08f, 1f)).toInt()
            val y = middle + (row - position) * rowHeight
            canvas.drawText(label(i), width / 2f, y - (paint.ascent() + paint.descent()) / 2, paint)
            if (i == mark) {
                val half = paint.measureText(label(i)) / 2
                paint.textSize = 14f * density
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText(markWord, width / 2f - half - 14 * density, y - (paint.ascent() + paint.descent()) / 2, paint)
                paint.textAlign = Paint.Align.CENTER
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val t = tracker ?: VelocityTracker.obtain().also { tracker = it }
        t.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // The page under the wheel must not scroll while the wheel is being turned.
                parent?.requestDisallowInterceptTouchEvent(true)
                dragged = !scroller.isFinished
                scroller.forceFinished(true)
                downY = event.y
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.y - downY) > slop) dragged = true
                if (dragged) move(position + (lastY - event.y) / rowHeight)
                lastY = event.y
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                t.computeCurrentVelocity(1000)
                if (!dragged && event.actionMasked == MotionEvent.ACTION_UP) tap(event.y) else settle(-t.yVelocity)
                t.recycle()
                tracker = null
            }
        }
        return true
    }

    private fun tap(y: Float) {
        val rows = ((y - height / 2f) / rowHeight).roundToInt()
        if (rows == 0) {
            performClick()
            onTapMiddle?.invoke()
        } else glide(position.roundToInt() + rows)
    }

    override fun performClick(): Boolean = super.performClick()

    private fun settle(velocity: Float) {
        val from = (position * rowHeight).toInt()
        scroller.fling(0, from, 0, velocity.toInt(), 0, 0, Int.MIN_VALUE / 2, Int.MAX_VALUE / 2)
        var row = (scroller.finalY / rowHeight).roundToInt()
        if (!wraps) row = row.coerceIn(0, count - 1)
        // It always comes to rest exactly on a number.
        if (abs(velocity) < 200 * density) glide((position).roundToInt())
        else {
            scroller.finalY = (row * rowHeight).toInt()
            postInvalidateOnAnimation()
        }
    }

    private fun glide(row: Int) {
        val to = if (wraps) row else row.coerceIn(0, count - 1)
        val from = (position * rowHeight).toInt()
        scroller.startScroll(0, from, 0, (to * rowHeight).toInt() - from, 250)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            move(scroller.currY / rowHeight)
            if (scroller.isFinished) move(position.roundToInt().toFloat())
            postInvalidateOnAnimation()
        }
    }

    companion object {
        const val LIT = 2000L
    }
}
