package com.fatherman.calendaralarm

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.abs
import kotlin.random.Random
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The page background, two layers that move on their own. Below, a gradient through [colors] that
 * turns and slides; above, a honeycomb of see-through cells that spins and drifts, each shading what
 * is under it. Neither one's path is made from the other's. [speed] moves the gradient and [hexSpeed]
 * the cells, each 0 (still) to 10.
 */
class Honeycomb(private val colors: IntArray, private val speed: Int, private val hexSpeed: Int, private val density: Float) : Drawable(), Runnable {
    private val side = 30f * density
    private val back = Paint(Paint.DITHER_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Lighter at the top of a cell, darker at the bottom, so it filters the colors behind it.
        shader = LinearGradient(0f, -side, 0f, side, 0x26FFFFFF, 0x3C000000, Shader.TileMode.CLAMP)
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outer = Path()
    private val inner = Path()
    private val place = Matrix()
    private var flow: Shader? = null
    private var flowFor = 0

    private fun hexagon(path: Path, radius: Float) {
        path.reset()
        for (k in 0 until 6) {
            val a = Math.toRadians(-90.0 + 60 * k)
            val x = (radius * cos(a)).toFloat()
            val y = (radius * sin(a)).toFloat()
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width()
        val h = b.height()
        if (w <= 0 || h <= 0 || colors.isEmpty()) return
        val seconds = SystemClock.uptimeMillis() / 1000.0
        val t = seconds * speed / 3.0
        val cells = seconds * hexSpeed / 3.0

        // Bottom layer: the gradient.
        if (flow == null || flowFor != h) {
            flowFor = h
            val list = if (colors.size > 1) colors else intArrayOf(colors[0], colors[0])
            flow = LinearGradient(0f, 0f, 0f, h.toFloat(), list, null, Shader.TileMode.MIRROR)
        }
        place.reset()
        place.postTranslate(0f, (h * (1.3 * GRADIENT[1].at(t) + 0.012 * t)).toFloat() % (h * 2f))
        place.postRotate((110 * GRADIENT[0].at(t)).toFloat(), w / 2f, h / 2f)
        flow!!.setLocalMatrix(place)
        back.shader = flow
        canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), back)
        canvas.restore()

        // Top layer: the cells.
        hexagon(outer, side * 1.01f)
        hexagon(inner, side * 0.88f)
        val across = side * sqrt(3f)
        val rowHigh = side * 1.5f
        val reach = sqrt((w * w + h * h).toFloat()) / 2 + side * 5
        val rows = (reach / rowHigh).toInt() + 1
        val cols = (reach / across).toInt() + 1
        // The pattern repeats every column and every second row, so it can drift for ever.
        val driftX = (side * 5 * CELLS[1].at(cells)).toFloat() % across
        val driftY = (side * 5 * CELLS[2].at(cells)).toFloat() % (rowHigh * 2)
        canvas.save()
        canvas.translate(b.exactCenterX(), b.exactCenterY())
        canvas.rotate((75 * CELLS[0].at(cells)).toFloat())
        canvas.translate(driftX, driftY)
        for (row in -rows..rows) for (col in -cols..cols) {
            val x = col * across + if (row and 1 == 0) 0f else across / 2
            val y = row * rowHigh
            if (abs(x) > reach || abs(y) > reach || x * x + y * y > reach * reach) continue
            canvas.save()
            canvas.translate(x, y)
            if (!canvas.quickReject(-side, -side, side, side, Canvas.EdgeType.AA)) {
                canvas.drawPath(outer, fill)
                edge.strokeWidth = 2.5f * density
                edge.color = 0x70000000
                canvas.drawPath(outer, edge)
                edge.strokeWidth = density
                edge.color = 0x2EFFFFFF
                canvas.drawPath(inner, edge)
            }
            canvas.restore()
        }
        canvas.restore()
        unscheduleSelf(this)
        if ((speed > 0 || hexSpeed > 0) && isVisible) scheduleSelf(this, SystemClock.uptimeMillis() + 60)
    }

    override fun run() = invalidateSelf()

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        if (!visible) unscheduleSelf(this)
        val changed = super.setVisible(visible, restart)
        if (visible) invalidateSelf()
        return changed
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE

    /** A path that never settles into a pattern: three slow waves with random lengths and starts. */
    private class Wander(r: Random) {
        private val rate = DoubleArray(3) { 0.008 + r.nextDouble() * 0.04 }
        private val start = DoubleArray(3) { r.nextDouble() * 6.283 }

        /** Between -1 and 1. */
        fun at(t: Double) = (sin(t * rate[0] + start[0]) + sin(t * rate[1] + start[1]) + sin(t * rate[2] + start[2])) / 3
    }

    private companion object {
        /** Drawn once per start of the app, so redrawing a screen does not make the background jump. */
        val GRADIENT = Random(System.nanoTime()).let { r -> Array(2) { Wander(r) } }
        val CELLS = Random(System.nanoTime() * 31 + 7).let { r -> Array(3) { Wander(r) } }
    }
}
