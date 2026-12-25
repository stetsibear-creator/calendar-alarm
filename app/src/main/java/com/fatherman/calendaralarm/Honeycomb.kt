package com.fatherman.calendaralarm

import android.graphics.Bitmap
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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The page background. Below, a gradient through [colors] that slides, turns, bends and twists; above, a
 * pattern of [kind] shapes that drifts, turns, leans and breathes. Both wander at random and neither follows
 * the other. With [own] every shape takes the one color behind its middle, with a slight fade inside.
 * [speed] and [cellSpeed] are 0 (still) to 10.
 */
class Honeycomb(
    private val colors: IntArray, private val speed: Int, private val cellSpeed: Int, private val border: Int,
    private val kind: String, private val soft: Float, private val own: Boolean, lineScale: Float, density: Float
) : Drawable(), Runnable {
    private val tiling = Shapes.tiling(kind)
    /** Pixels for one unit of the pattern, so that every kind of shape covers about the same area. */
    private val unit = sqrt((if (kind == Shapes.FLORET || kind == Shapes.DIAMOND) 1900f else 2340f) / Shapes.area(tiling.cells[0])) * density
    private val paths = tiling.cells.map { p ->
        val big = FloatArray(p.size) { p[it] * unit }
        val side = (0 until p.size / 2).minOf { i ->
            val j = (i + 1) % (p.size / 2)
            hypot(big[j * 2] - big[i * 2], big[j * 2 + 1] - big[i * 2 + 1])
        }
        Path().also { Shapes.close(it, big, soft, side * 0.45f, amp = tiling.wave * unit) }
    }
    private val middles = tiling.cells.map { p -> Shapes.middle(p).let { it.first * unit to it.second * unit } }
    /** From a shape's middle to its furthest corner. */
    private val reachOfCell = tiling.cells.maxOf { p ->
        val (x, y) = Shapes.middle(p)
        (0 until p.size / 2).maxOf { hypot(p[it * 2] - x, p[it * 2 + 1] - y) }
    } * unit
    /** The same from the middle of one repeat of the pattern, over all its shapes. */
    private val reachOfRepeat = tiling.cells.maxOf { p -> (0 until p.size / 2).maxOf { hypot(p[it * 2], p[it * 2 + 1]) } } * unit

    private val back = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    /** Not smoothed: the lines cover its rim. */
    private val fill = Paint()
    /** Evenly a little darker towards one side, laid over every shape. */
    private val fades = middles.map { (x, y) ->
        val r = sqrt(Shapes.area(tiling.cells[0])) * unit * 0.75f
        Paint().apply {
            shader = LinearGradient(x - r * 0.6f, y - r * 0.8f, x + r * 0.6f, y + r * 0.8f, 0x00000000, 0x46000000, Shader.TileMode.CLAMP)
        }
    }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f * density * lineScale
        strokeJoin = Paint.Join.ROUND
        color = border
    }
    private val place = Matrix()
    private val at = FloatArray(2)
    /** Every pattern drifts equally far, however large its repeat is. */
    private val pace = 60f * density
    private var small: Bitmap? = null
    private var dots = IntArray(0)
    private val field = Field()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width()
        val h = b.height()
        if (w <= 0 || h <= 0 || colors.isEmpty()) return
        Drift.step(speed, cellSpeed)
        field.freeze()

        if (own) {
            // Only the tiny spots where rounded corners meet are left to see.
            fill.color = border
            canvas.drawRect(b, fill)
        } else gradient(canvas, b)

        val zoom = 1f + 0.22f * Drift.zoom
        val tilt = 0.16f * max(abs(Drift.leanX), abs(Drift.leanY))
        // How far the screen's corners can lie from the middle, measured in the pattern.
        val reach = (hypot(w.toFloat(), h.toFloat()) / 2) / (zoom * (1f - tilt)) + reachOfRepeat
        val ux = tiling.ux * unit
        val uy = tiling.uy * unit
        val vx = tiling.vx * unit
        val vy = tiling.vy * unit
        val size = abs(ux * vy - uy * vx)
        place.reset()
        // The pattern repeats, so only the part of the drift within one repeat matters.
        val u = Drift.part(Drift.cellU * pace / hypot(ux, uy))
        val v = Drift.part(Drift.cellV * pace / hypot(vx, vy))
        place.postTranslate(u * ux + v * vx, u * uy + v * vy)
        place.postSkew(0.16f * Drift.leanX, 0.16f * Drift.leanY)
        place.postScale(zoom, zoom)
        place.postRotate(Math.toDegrees(Drift.cellTurn).toFloat())
        place.postTranslate(b.exactCenterX(), b.exactCenterY())
        val clear = reachOfCell * zoom * (1f + tilt) + edge.strokeWidth
        val rows = (reach * hypot(ux, uy) / size).toInt() + 2
        val cols = (reach * hypot(vx, vy) / size).toInt() + 2
        canvas.save()
        canvas.clipRect(b)
        canvas.concat(place)
        for (j in -rows..rows) for (i in -cols..cols) {
            val x = i * ux + j * vx
            val y = i * uy + j * vy
            for (k in paths.indices) {
                val (mx, my) = middles[k]
                at[0] = x + mx
                at[1] = y + my
                place.mapPoints(at)
                if (at[0] < b.left - clear || at[0] > b.right + clear || at[1] < b.top - clear || at[1] > b.bottom + clear) continue
                canvas.save()
                canvas.translate(x, y)
                if (own) {
                    fill.color = shade(palette(field.at((at[0] - b.exactCenterX()) / h, (at[1] - b.exactCenterY()) / h)), tiling.shade[k])
                    canvas.drawPath(paths[k], fill)
                    canvas.drawPath(paths[k], fades[k])
                }
                canvas.drawPath(paths[k], edge)
                canvas.restore()
            }
        }
        canvas.restore()
        unscheduleSelf(this)
        if ((speed > 0 || cellSpeed > 0) && isVisible) scheduleSelf(this, SystemClock.uptimeMillis() + 40)
    }

    /** The smooth version, worked out on a small picture and stretched. */
    private fun gradient(canvas: Canvas, b: Rect) {
        val across = 40
        val down = (across * b.height() / b.width()).coerceIn(8, 120)
        var pic = small
        if (pic == null || pic.height != down) {
            pic = Bitmap.createBitmap(across, down, Bitmap.Config.ARGB_8888)
            dots = IntArray(across * down)
            small = pic
        }
        val ratio = b.width().toFloat() / b.height()
        for (y in 0 until down) for (x in 0 until across) {
            dots[y * across + x] = palette(field.at(((x + 0.5f) / across - 0.5f) * ratio, (y + 0.5f) / down - 0.5f))
        }
        pic!!.setPixels(dots, 0, across, 0, 0, across, down)
        canvas.drawBitmap(pic, null, b, back)
    }

    /** The color at [v], going forwards through his colors and back again. */
    private fun palette(v: Float): Int {
        if (colors.size == 1) return colors[0]
        val m = v - 2 * floor(v / 2)
        val p = (if (m > 1f) 2f - m else m) * (colors.size - 1)
        val i = p.toInt().coerceIn(0, colors.size - 2)
        val part = p - i
        val a = colors[i]
        val c = colors[i + 1]
        return Color.rgb(
            (Color.red(a) + (Color.red(c) - Color.red(a)) * part).toInt(),
            (Color.green(a) + (Color.green(c) - Color.green(a)) * part).toInt(),
            (Color.blue(a) + (Color.blue(c) - Color.blue(a)) * part).toInt()
        )
    }

    private fun shade(c: Int, by: Float): Int =
        if (by == 0f) c else Theme.blend(if (by > 0) Color.WHITE else Color.BLACK, c, kotlin.math.abs(by))

    /** The gradient's shape right now. Coordinates are in screen heights from the middle. */
    private class Field {
        private var turn = 0.0
        private var slide = 0f
        private var zoom = 1f
        private var twist = 0f
        private var cx = 0f
        private var cy = 0f
        private var bend1 = 0f
        private var bend2 = 0f
        private var wide1 = 0f
        private var wide2 = 0f
        private var phase1 = 0f
        private var phase2 = 0f
        private var bulge = 0f

        fun freeze() {
            turn = Drift.turn
            slide = Drift.slide.toFloat()
            zoom = 1.15f + 0.45f * Drift.wander(10)
            twist = 2.4f * Drift.wander(11)
            cx = 0.32f * Drift.wander(12)
            cy = 0.5f * Drift.wander(13)
            bend1 = 0.17f * Drift.wander(14)
            bend2 = 0.1f * Drift.wander(15)
            wide1 = 4.2f + 2f * Drift.wander(16)
            wide2 = 8f + 3f * Drift.wander(17)
            phase1 = 6f * Drift.wander(18)
            phase2 = 6f * Drift.wander(19)
            bulge = 0.35f * Drift.wander(20)
        }

        fun at(x: Float, y: Float): Float {
            val dx = x - cx
            val dy = y - cy
            val near = exp(-(dx * dx + dy * dy) * 3.2f)
            val a = (turn + twist * near).toFloat()
            val s = sin(a)
            val c = cos(a)
            val px = c * dx - s * dy
            val py = s * dx + c * dy
            return (py + bend1 * sin(px * wide1 + phase1) + bend2 * sin(px * wide2 + phase2) + bulge * near) * zoom + slide
        }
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
}

/**
 * Where the background stands. Every kind of movement has its own endless random curve, new at each start of
 * the app and never repeating. Shared, so redrawing a screen does not make the background jump.
 */
internal object Drift {
    private val seed = Random(System.nanoTime()).nextLong()
    private var last = 0L
    /** Their own clocks, so each speed only changes its own layer. */
    private var time = 0.0
    private var cellTime = 0.0

    var turn = 0.0
        private set
    var slide = 0.0
        private set
    var cellTurn = 0.0
        private set
    var cellU = 0.0
        private set
    var cellV = 0.0
        private set
    var zoom = 0f
        private set
    var leanX = 0f
        private set
    var leanY = 0f
        private set

    /** A random number between -1 and 1 that belongs to curve [n] at whole step [k]. */
    private fun dot(n: Int, k: Long): Double {
        var z = seed + n * -0x61c8864680b583ebL + k * -0x4b47d0c5a1a2b1a3L
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 11).toDouble() / (1L shl 52) - 1.0
    }

    /** Smooth between the random numbers, with a smaller, quicker wobble on top. */
    fun curve(n: Int, t: Double): Double {
        fun one(m: Int, x: Double): Double {
            val k = floor(x)
            val f = x - k
            val e = f * f * f * (f * (f * 6 - 15) + 10)
            val a = dot(m, k.toLong())
            return a + (dot(m, k.toLong() + 1) - a) * e
        }
        return (one(n, t) + 0.45 * one(n + 100, t * 2.17 + 0.37)) / 1.45
    }

    /** Curve [n] of the gradient, at its own pace. */
    fun wander(n: Int) = curve(n, time * (0.06 + 0.012 * (n % 5))).toFloat()

    fun part(v: Double) = (v - floor(v)).toFloat()

    fun step(speed: Int, cellSpeed: Int) {
        val now = SystemClock.uptimeMillis()
        // After a pause it goes on from where it was.
        val dt = if (last == 0L) 0.0 else (now - last).coerceIn(0L, 100L) / 1000.0
        last = now
        // His choice: 10 is as fast as 6 used to be for the gradient, and as 13 would have been for the shapes.
        val a = dt * speed * 0.6 / 3.0
        val c = dt * cellSpeed * 1.3 / 3.0
        time += a
        cellTime += c
        // These have no home to return to, so they can turn and travel any distance either way.
        turn += a * 0.3 * curve(1, time * 0.11)
        slide += a * 0.075 * curve(2, time * 0.13)
        cellTurn += c * 0.16 * curve(3, cellTime * 0.1)
        cellU += c * 0.2 * curve(4, cellTime * 0.12)
        cellV += c * 0.2 * curve(5, cellTime * 0.09)
        zoom = curve(6, cellTime * 0.07).toFloat()
        leanX = curve(7, cellTime * 0.06).toFloat()
        leanY = curve(8, cellTime * 0.08).toFloat()
    }

    init {
        // Not every start looks the same.
        time = Random(seed).nextDouble() * 1000
        cellTime = Random(seed + 1).nextDouble() * 1000
        turn = Random(seed + 2).nextDouble() * 6.283
        cellTurn = Random(seed + 3).nextDouble() * 6.283
    }
}
