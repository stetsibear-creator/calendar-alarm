package com.fatherman.calendaralarm

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The page background: a honeycomb of real-looking cells. Each cell takes its color from a gradient
 * through [colors] and fades within itself. The cells turn and wander together while the gradient flows
 * mostly downwards. [speed] moves the gradient and [hexSpeed] the cells, each 0 (still) to 10.
 */
class Honeycomb(private val colors: IntArray, private val speed: Int, private val hexSpeed: Int, private val density: Float) : Drawable(), Runnable {
    private val side = 30f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outer = Path()
    private val inner = Path()
    private var shaders: Array<Shader> = emptyArray()
    private var shadedFor = 0

    /** The gradient at [u]: 0 is the first color, 1 the last, then back again so it can flow for ever. */
    private fun ramp(u: Float): Int {
        var v = u % 2f
        if (v < 0) v += 2f
        if (v > 1f) v = 2f - v
        if (colors.size == 1) return colors[0]
        val at = v * (colors.size - 1)
        val i = at.toInt().coerceIn(0, colors.size - 2)
        val part = at - i
        fun mix(a: Int, b: Int) = (a + (b - a) * part).toInt()
        return Color.rgb(
            mix(Color.red(colors[i]), Color.red(colors[i + 1])),
            mix(Color.green(colors[i]), Color.green(colors[i + 1])),
            mix(Color.blue(colors[i]), Color.blue(colors[i + 1]))
        )
    }

    /** Made once per screen size, so moving costs nothing but drawing. */
    private fun makeShaders(height: Int) {
        if (shadedFor == height) return
        shadedFor = height
        val spread = side / height * 1.6f
        shaders = Array(STEPS) {
            val u = 2f * it / STEPS
            LinearGradient(0f, -side, 0f, side, ramp(u - spread), ramp(u + spread), Shader.TileMode.CLAMP)
        }
    }

    private fun hexagon(path: Path, radius: Float, turn: Double) {
        path.reset()
        for (k in 0 until 6) {
            val a = Math.toRadians(-90.0 + 60 * k) + turn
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
        makeShaders(h)
        val seconds = SystemClock.uptimeMillis() / 1000.0
        val t = seconds * speed / 3.0
        val cells = seconds * hexSpeed / 3.0
        val phase = (t * 0.022 + 0.09 * sin(t * 0.037)).toFloat()
        val lean = 0.28 * sin(t * 0.021) + 0.14 * sin(t * 0.047 + 2.0)
        val spin = cells * 0.0045 + 0.3 * sin(cells * 0.013)
        val driftX = (side * 1.4 * sin(cells * 0.031)).toFloat()
        val driftY = (side * 1.4 * cos(cells * 0.019)).toFloat()
        val turn = -lean - spin
        hexagon(outer, side * 1.01f, -turn)
        hexagon(inner, side * 0.88f, -turn)
        canvas.drawColor(ramp(phase + 0.5f))
        val across = side * sqrt(3f)
        val rowHigh = side * 1.5f
        val reach = sqrt((w * w + h * h).toFloat()) / 2 + side * 3
        val rows = (reach / rowHigh).toInt() + 1
        val cols = (reach / across).toInt() + 1
        val c = cos(spin).toFloat()
        val s = sin(spin).toFloat()
        val dx = sin(lean).toFloat()
        val dy = cos(lean).toFloat()
        for (row in -rows..rows) for (col in -cols..cols) {
            val x = col * across + if (row and 1 == 0) 0f else across / 2
            val y = row * rowHigh
            val sx = x * c - y * s + driftX
            val sy = x * s + y * c + driftY
            if (abs(sx) > w / 2f + side || abs(sy) > h / 2f + side) continue
            var u = (phase + (sx * dx + sy * dy) / h + 0.5f) % 2f
            if (u < 0) u += 2f
            canvas.save()
            canvas.translate(b.exactCenterX() + sx, b.exactCenterY() + sy)
            canvas.rotate(Math.toDegrees(spin + turn).toFloat())
            fill.shader = shaders[(u / 2f * STEPS).toInt().coerceIn(0, STEPS - 1)]
            canvas.drawPath(outer, fill)
            edge.strokeWidth = 2.5f * density
            edge.color = 0x70000000
            canvas.drawPath(outer, edge)
            edge.strokeWidth = density
            edge.color = 0x2EFFFFFF
            canvas.drawPath(inner, edge)
            canvas.restore()
        }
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

    private companion object {
        const val STEPS = 128
    }
}
