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
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The page background. Below, a gradient through [colors] that folds and swirls differently in every part; above, a
 * pattern of [kind] shapes that drifts, turns, leans and breathes. Both wander at random and neither follows
 * the other. With [own] every shape takes the one color behind its middle, with a slight fade inside.
 * With [depth] each shape gets the shade its pattern has for it, which makes it look solid (see Shapes.sides).
 * [speed] and [cellSpeed] are 0 (still) to 10.
 */
class Honeycomb(
    private var colors: IntArray, private val speed: Int, private val cellSpeed: Int, private val border: Int,
    private val kind: String, private val soft: Float, private val own: Boolean, private val depth: Boolean, lineScale: Float, density: Float,
    /** How large the shapes and the gradient are; 1 is normal. Both grow around the middle of the screen. */
    private val size: Float = 1f, private val spread: Float = 1f, swirl: Int = 6
) : Drawable(), Runnable {
    private val tiling = Shapes.ground(kind, depth)
    private val cubes = depth && kind == Shapes.HEX
    private val sides = Shapes.sides(kind)
    private val span = Shapes.span(kind)
    /** Pixels for one unit of the pattern, so that every kind of shape covers about the same area. */
    private val unit = sqrt((if (kind == Shapes.FLORET || kind == Shapes.DIAMOND) 1900f else 2340f) / (abs(tiling.ux * tiling.vy - tiling.uy * tiling.vx) / tiling.cells.size)) * density * size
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
    private val aim = Matrix()
    private val at = FloatArray(2)
    private val dense = density
    private var small: Bitmap? = null
    private var dots = IntArray(0)
    private val field = Field(swirl)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width()
        val h = b.height()
        if (w <= 0 || h <= 0 || colors.isEmpty()) return
        Drift.step(speed, cellSpeed, size, spread)
        // With one color a shape, swirls no wider than a shape would look like loose tiles.
        field.freeze(if (own) spread * (1f + size).coerceIn(1.4f, 2.6f) else spread)

        if (own) {
            // Only the tiny spots where rounded corners meet are left to see.
            fill.color = border
            canvas.drawRect(b, fill)
        } else gradient(canvas, b)

        val zoom = Drift.zoom
        val tilt = max(abs(Drift.leanX), abs(Drift.leanY))
        // How far the screen's corners can lie from the middle, measured in the pattern.
        val reach = (hypot(w.toFloat(), h.toFloat()) / 2) / (zoom * (1f - tilt)) + reachOfRepeat
        val ux = tiling.ux * unit
        val uy = tiling.uy * unit
        val vx = tiling.vx * unit
        val vy = tiling.vy * unit
        val whole = abs(ux * vy - uy * vx)
        place.reset()
        // The pattern repeats, so only the part of the drift within one repeat matters.
        val dx = Drift.cellX * size * dense
        val dy = Drift.cellY * size * dense
        val turned = (ux * vy - uy * vx).toDouble()
        val farU = (dx * vy - dy * vx) / turned
        val farV = (dy * ux - dx * uy) / turned
        val u = Drift.part(farU)
        val v = Drift.part(farV)
        // Which shape of the endless pattern stands at 0, 0, so each keeps its shade while they drift.
        val firstI = floor(farU).toLong()
        val firstJ = floor(farV).toLong()
        place.postTranslate(u * ux + v * vx, u * uy + v * vy)
        place.postSkew(Drift.leanX, Drift.leanY)
        place.postScale(zoom, zoom)
        place.postRotate(Math.toDegrees(Drift.cellTurn).toFloat())
        place.postTranslate(b.exactCenterX(), b.exactCenterY())
        // They move and turn under a light that stands still.
        val turn = Math.toDegrees(Drift.cellTurn)
        val spotX = b.left + w * Shapes.SPOT_X
        val spotY = b.top + h * Shapes.SPOT_Y
        val furthest = hypot(spotX - b.left, b.bottom - spotY)
        val clear = reachOfCell * zoom * (1f + tilt) + edge.strokeWidth
        val rows = (reach * hypot(ux, uy) / whole).toInt() + 2
        val cols = (reach * hypot(vx, vy) / whole).toInt() + 2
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
                if (cubes) {
                    cube(canvas, k, i, j, x, y, ux, uy, vx, vy, turn, spotX, spotY, furthest)
                    continue
                }
                canvas.save()
                canvas.translate(x, y)
                // Each shape is lit from where it is now: its sides facing the spot are bright, and all of it dims further off.
                val toLight = if (depth) Math.toDegrees(atan2(spotY - at[1], spotX - at[0]).toDouble()) else 0.0
                val side = if (depth) sides[k][Math.floorMod(i - firstI, span) * span + Math.floorMod(j - firstJ, span)].shade(turn, toLight) +
                    Shapes.SPOT_FALL * (0.5f - hypot(spotX - at[0], spotY - at[1]) / furthest) else 0f
                val here = if (own || depth) palette(field.at((at[0] - b.exactCenterX()) / h, (at[1] - b.exactCenterY()) / h)) else 0
                val glow = if (depth) Theme.glow(here) else 0
                if (own) {
                    fill.color = if (side == 0f) here else Theme.blend(if (side > 0) glow else Color.BLACK, here, abs(side))
                    canvas.drawPath(paths[k], fill)
                    if (depth) {
                        // The fade inside a shape runs away from the light too, however the pattern is turned.
                        aim.setRotate((toLight - turn + 127.0).toFloat(), mx, my)
                        fades[k].shader.setLocalMatrix(aim)
                    }
                    canvas.drawPath(paths[k], fades[k])
                } else if (side != 0f) {
                    // The gradient shows through, only lighter or darker.
                    fill.color = over(glow, side)
                    canvas.drawPath(paths[k], fill)
                }
                canvas.drawPath(paths[k], edge)
                canvas.restore()
            }
        }
        canvas.restore()
        unscheduleSelf(this)
        if ((speed > 0 || cellSpeed > 0) && isVisible) scheduleSelf(this, SystemClock.uptimeMillis() + 40)
    }

    /**
     * One shape of the hexagon cubes. The three sides of a cube all have the color behind the cube's middle and differ
     * only in how the light falls on them, so they read as one solid block; the small hexagons between are dents.
     */
    private fun cube(
        canvas: Canvas, k: Int, i: Int, j: Int, x: Float, y: Float, ux: Float, uy: Float, vx: Float, vy: Float,
        turn: Double, spotX: Float, spotY: Float, furthest: Float
    ) {
        val side = k < 3
        val (mx, my) = middles[k]
        if (side) {
            // The third side belongs to the cube one step back.
            val ci = if (k == 2) i - 1 else i
            at[0] = ci * ux + j * vx + ux / 2
            at[1] = ci * uy + j * vy + ux / 3.4641016f
        } else {
            at[0] = x + mx
            at[1] = y + my
        }
        place.mapPoints(at)
        val b = bounds
        val color = palette(field.at((at[0] - b.exactCenterX()) / b.height(), (at[1] - b.exactCenterY()) / b.height()))
        // A whole cube is a little brighter near the light, never one side of it alone.
        val near = 1f + Shapes.SPOT_FALL * (0.5f - hypot(spotX - at[0], spotY - at[1]) / furthest)
        val light = (if (side) Shapes.cubeLight(Shapes.cubeFacing[k], turn) else Shapes.CUBE_GAP) * near - 1f
        canvas.save()
        canvas.translate(x, y)
        val glow = if (light > 0) Theme.glow(color) else Color.BLACK
        if (own) {
            fill.color = Theme.blend(glow, color, minOf(1f, abs(light)))
            canvas.drawPath(paths[k], fill)
            if (side) {
                // Lightest at the cube's near corner and falling off outwards, which brings that corner forward.
                aim.setRotate((Shapes.cubeFacing[k] - 53).toFloat(), mx, my)
                fades[k].shader.setLocalMatrix(aim)
                canvas.drawPath(paths[k], fades[k])
            }
        } else {
            fill.color = over(glow, if (light > 0) light else light.coerceAtLeast(-0.85f))
            canvas.drawPath(paths[k], fill)
        }
        canvas.drawPath(paths[k], edge)
        canvas.restore()
    }

    /** The smooth version, worked out on a small picture and stretched. */
    private fun gradient(canvas: Canvas, b: Rect) {
        val across = 56
        val down = (across * b.height() / b.width()).coerceIn(8, 140)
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

    /** See-through [glow] for a lit side, black for a shaded one. */
    private fun over(glow: Int, light: Float): Int =
        (if (light > 0) glow and 0x00FFFFFF else 0) or ((abs(light) * 255).toInt() shl 24)

    /**
     * The gradient's shape right now: smooth noise that is itself pushed out of place by smooth noise, twice, so its colors
     * fold, curl, close into eyes and open again, and no part follows another. Coordinates are in screen heights from the
     * middle of the screen.
     */
    private class Field(swirl: Int) {
        private val first = 0.21f * swirl
        private val second = 0.135f * swirl
        private val steep = 1.2f + 0.12f * swirl
        private var c0 = 1f
        private var s0 = 0f
        private var ox = 0.0
        private var oy = 0.0
        private var slide = 0f

        fun freeze(spread: Float) {
            val z = Drift.fieldZoom * WIDE
            c0 = (z / spread * cos(Drift.turn)).toFloat()
            s0 = (z / spread * sin(Drift.turn)).toFloat()
            ox = Drift.fieldX * WIDE
            oy = Drift.fieldY * WIDE
            slide = Drift.shift
            Flow.freeze()
        }

        fun at(x: Float, y: Float): Float {
            val px = ox + c0 * x - s0 * y
            val py = oy + s0 * x + c0 * y
            val ax = Flow.at(0, px * 0.9, py * 0.9)
            val ay = Flow.at(1, px * 0.9 + 7.3, py * 0.9 + 3.1)
            val qx = px + first * ax
            val qy = py + first * ay
            val bx = Flow.at(2, qx * 1.3, qy * 1.3)
            val by = Flow.at(3, qx * 1.3 + 5.7, qy * 1.3 + 9.2)
            return steep * Flow.at(4, qx + second * bx, qy + second * by) + 0.35f * ax + slide
        }

        private companion object {
            const val WIDE = 1.4
        }
    }

    /** Other colors from now on; the movement goes on as it was. */
    fun recolor(new: IntArray) {
        colors = new
        invalidateSelf()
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
 * Where the background stands. Both layers wander: each has a heading of its own that keeps bending at random,
 * and it turns, grows and leans around a point that itself roams on and off the screen, so there is no middle
 * it comes back to. New at each start of the app and never repeating. Shared, so redrawing a screen does not
 * make the background jump.
 */
internal object Drift {
    private val seed = Random(System.nanoTime()).nextLong()
    private var last = 0L
    /** Their own clocks, so each speed only changes its own layer. */
    private var time = 0.0
    private var cellTime = 0.0

    /** The gradient: how far it is turned and enlarged, and where it is, in screen heights. */
    var turn = 0.0
        private set
    var fieldZoom = 1.0
        private set
    var fieldX = 0.0
        private set
    var fieldY = 0.0
        private set
    private var heading = 0.0

    /** The shapes: the same, with their place in the pattern in dp at normal size, so that another size keeps the middle of the screen where it is. */
    var cellTurn = 0.0
        private set
    var cellX = 0.0
        private set
    var cellY = 0.0
        private set
    var zoom = 1f
        private set
    var leanX = 0f
        private set
    var leanY = 0f
        private set
    private var cellHeading = 0.0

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

    /** How far the colors have moved on through the gradient, 0 to 2; they run there and back over 2. */
    val shift: Float get() = (time * 0.05).let { it - 2 * floor(it / 2) }.toFloat()

    /** The gradient's clock and seed, for [Flow]. */
    val clock get() = time
    val start get() = seed

    fun part(v: Double) = (v - floor(v)).toFloat()

    fun step(speed: Int, cellSpeed: Int, size: Float = 1f, spread: Float = 1f) {
        val now = SystemClock.uptimeMillis()
        // After a pause it goes on from where it was.
        val dt = if (last == 0L) 0.0 else (now - last).coerceIn(0L, 100L) / 1000.0
        last = now
        // His choice: 10 is as fast as 10.2 was at first for the gradient, and as 6.5 was for the shapes.
        moveField(dt * speed * 1.02 / 3.0, spread)
        moveCells(dt * cellSpeed * 0.65 / 3.0, size)
    }

    /** [a] is how much time passes for the gradient. */
    private fun moveField(a: Double, spread: Float = 1f) {
        time += a
        val z0 = fieldZoom
        val t0 = turn
        turn += a * 0.12 * curve(1, time * 0.05)
        fieldZoom = 1.15 + 0.4 * curve(10, time * 0.05)
        heading += a * 0.4 * curve(2, time * 0.08)
        // What lies under this point stays there while the rest turns and grows around it.
        val px = 0.6 * curve(21, time * 0.06)
        val py = 1.0 * curve(22, time * 0.05)
        fieldX += z0 * (cos(t0) * px - sin(t0) * py) - fieldZoom * (cos(turn) * px - sin(turn) * py)
        fieldY += z0 * (sin(t0) * px + cos(t0) * py) - fieldZoom * (sin(turn) * px + cos(turn) * py)
        val far = a * (0.04 + 0.03 * curve(23, time * 0.1)) / spread
        fieldX += far * cos(heading)
        fieldY += far * sin(heading)
    }

    /** [c] is how much time passes for the shapes. */
    private fun moveCells(c: Double, size: Float = 1f) {
        val before = back()
        cellTime += c
        cellTurn += c * 0.09 * curve(3, cellTime * 0.05)
        zoom = (1 + 0.2 * curve(6, cellTime * 0.045)).toFloat()
        leanX = (0.14 * curve(7, cellTime * 0.04)).toFloat()
        leanY = (0.14 * curve(8, cellTime * 0.05)).toFloat()
        cellHeading += c * 0.35 * curve(4, cellTime * 0.08)
        val after = back()
        // The same fixed point idea, in dp from the middle of the screen.
        val px = 420 * curve(9, cellTime * 0.06)
        val py = 760 * curve(5, cellTime * 0.05)
        val far = c * (6 + 5 * curve(24, cellTime * 0.1))
        val gx = far * cos(cellHeading)
        val gy = far * sin(cellHeading)
        cellX += (after[0] * (px + gx) + after[1] * (py + gy) - before[0] * px - before[1] * py) / size
        cellY += (after[2] * (px + gx) + after[3] * (py + gy) - before[2] * px - before[3] * py) / size
    }

    /** From a place on the screen back to the pattern: undoes the turn, the zoom and the lean, in that order. */
    private fun back(): DoubleArray {
        val c = cos(cellTurn) / zoom
        val s = sin(cellTurn) / zoom
        val d = 1.0 - leanX * leanY
        return doubleArrayOf((c + leanX * s) / d, (s - leanX * c) / d, (-s - leanY * c) / d, (c - leanY * s) / d)
    }

    init {
        // Not every start looks the same.
        val r = Random(seed)
        time = r.nextDouble() * 1000
        cellTime = r.nextDouble() * 1000
        turn = r.nextDouble() * 6.283
        cellTurn = r.nextDouble() * 6.283
        heading = r.nextDouble() * 6.283
        cellHeading = r.nextDouble() * 6.283
        // The first step must not start with a jump.
        moveField(0.0)
        moveCells(0.0)
    }
}

/**
 * Smooth noise that churns in place: every point of an endless grid has a slope of its own, which keeps turning at its own
 * pace and in its own direction. Worked out for each picture of the background, so it is kept light.
 */
internal object Flow {
    private const val N = 32
    private const val LAYERS = 5
    private val from = FloatArray(LAYERS * N * N)
    private val pace = FloatArray(LAYERS * N * N)
    private val gx = FloatArray(LAYERS * N * N)
    private val gy = FloatArray(LAYERS * N * N)
    private var done = Double.NaN

    init {
        val r = Random(Drift.start)
        for (i in from.indices) {
            from[i] = r.nextFloat() * 6.2831855f
            // Never quite still, never two neighbors alike.
            pace[i] = (0.35f + 0.65f * r.nextFloat()) * if (r.nextBoolean()) 1 else -1
        }
    }

    /** Turns all slopes to where they are now. */
    fun freeze() {
        if (Drift.clock == done) return
        done = Drift.clock
        for (i in from.indices) {
            val a = from[i] + done * pace[i] * PACE
            gx[i] = cos(a).toFloat()
            gy[i] = sin(a).toFloat()
        }
    }

    /** About -1 to 1. */
    fun at(layer: Int, x: Double, y: Double): Float {
        val fx = floor(x)
        val fy = floor(y)
        val u = (x - fx).toFloat()
        val v = (y - fy).toFloat()
        val i = fx.toLong().toInt()
        val j = fy.toLong().toInt()
        val base = layer * N * N
        fun slope(di: Int, dj: Int): Float {
            val k = base + ((j + dj) and (N - 1)) * N + ((i + di) and (N - 1))
            return gx[k] * (u - di) + gy[k] * (v - dj)
        }
        val a = u * u * u * (u * (u * 6 - 15) + 10)
        val b = v * v * v * (v * (v * 6 - 15) + 10)
        val top = slope(0, 0).let { it + (slope(1, 0) - it) * a }
        val low = slope(0, 1).let { it + (slope(1, 1) - it) * a }
        return (top + (low - top) * b) * 1.5f
    }

    private const val PACE = 0.3
}
