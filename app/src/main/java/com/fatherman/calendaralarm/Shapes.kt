package com.fatherman.calendaralarm

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The shapes he can pick. Each one fills a surface with no gaps, and has its own ends for wide buttons and cards. */
object Shapes {
    const val HEX = "hex"
    const val LONG = "long"
    const val SQUARE = "square"
    const val WAVY = "wavy"
    const val DIAMOND = "diamond"
    const val CAIRO = "cairo"
    const val FLORET = "floret"

    val all = listOf(
        HEX to "Hexagon", LONG to "Long hexagon", SQUARE to "Square", WAVY to "Wavy square",
        DIAMOND to "Diamond", CAIRO to "Pentagon", FLORET to "Petal"
    )

    private val R3 = sqrt(3f)

    /**
     * Closes corner points [p] (x, y, x, y..., clockwise) into [path]. [soft] is 0 for sharp to 1 for as round as
     * the sides allow, never starting a bend more than [most] before a corner; [sharp] corners stay as they are.
     * With [waves] every side but the [flat] ones swings out and back that many times, [amp] far.
     */
    fun close(path: Path, p: FloatArray, soft: Float, most: Float, sharp: Set<Int> = emptySet(), amp: Float = 0f, flat: Set<Int> = emptySet(), waves: (Float) -> Int = { 1 }) {
        val n = p.size / 2
        path.rewind()
        fun long(i: Int): Float {
            val j = (i + 1) % n
            return hypot(p[j * 2] - p[i * 2], p[j * 2 + 1] - p[i * 2 + 1]).coerceAtLeast(0.01f)
        }
        fun bend(i: Int) = if (i in sharp) 0f else min(soft * most, min(long(i), long((i + n - 1) % n)) / 2 * soft)
        /** The point [at] along side [i] and the direction the line has there. */
        fun on(i: Int, at: Float): FloatArray {
            val j = (i + 1) % n
            val long = long(i)
            val dx = (p[j * 2] - p[i * 2]) / long
            val dy = (p[j * 2 + 1] - p[i * 2 + 1]) / long
            if (amp == 0f || i in flat) return floatArrayOf(p[i * 2] + dx * at, p[i * 2 + 1] + dy * at, dx, dy)
            val turn = 2 * PI.toFloat() * waves(long) / long
            val out = amp * sin(turn * at)
            val slope = amp * turn * cos(turn * at)
            return floatArrayOf(p[i * 2] + dx * at + dy * out, p[i * 2 + 1] + dy * at - dx * out, dx + dy * slope, dy - dx * slope)
        }
        /** Bends round corner [i]: aims at where the lines before and after would meet, so there is no kink. */
        fun round(i: Int) {
            val before = (i + n - 1) % n
            val a = on(before, long(before) - bend(i))
            val b = on(i, bend(i))
            var x = p[i * 2]
            var y = p[i * 2 + 1]
            val cross = a[2] * b[3] - a[3] * b[2]
            if (amp != 0f && abs(cross) > 0.2f) {
                val far = ((b[0] - a[0]) * b[3] - (b[1] - a[1]) * b[2]) / cross
                val back = ((b[0] - a[0]) * a[3] - (b[1] - a[1]) * a[2]) / cross
                if (far > 0f && back < 0f) {
                    x = a[0] + a[2] * far
                    y = a[1] + a[3] * far
                }
            }
            path.quadTo(x, y, b[0], b[1])
        }
        for (i in 0 until n) {
            val from = bend(i)
            val to = long(i) - bend((i + 1) % n)
            if (i == 0) on(0, from).let { path.moveTo(it[0], it[1]) } else if (from > 0f) round(i)
            if (amp != 0f && i !in flat) {
                val steps = 14 * waves(long(i))
                for (k in 1 until steps) on(i, from + (to - from) * k / steps).let { path.lineTo(it[0], it[1]) }
            }
            on(i, to).let { path.lineTo(it[0], it[1]) }
        }
        if (bend(0) > 0f) round(0)
        path.close()
    }

    /** The corners of a true [kind] shape, as large as fits the box. */
    fun regular(kind: String, l: Float, t: Float, r: Float, b: Float): FloatArray {
        val w = r - l
        val h = b - t
        val x = (l + r) / 2
        val y = (t + b) / 2
        return when (kind) {
            SQUARE, WAVY -> {
                val s = min(w, h) / 2 * if (kind == WAVY) 0.91f else 0.96f
                floatArrayOf(x - s, y - s, x + s, y - s, x + s, y + s, x - s, y + s)
            }
            LONG -> {
                val a = w / 2
                val c = min(h, w * 0.88f) / 2
                val d = min(a * 0.5f, c * 0.6f)
                floatArrayOf(x - a + d, y - c, x + a - d, y - c, x + a, y, x + a - d, y + c, x - a + d, y + c, x - a, y)
            }
            DIAMOND -> {
                // The leaning square the cubes are made of, leaning a little less so there is room inside.
                val s = min(w, h) / 2
                val d = s * 0.44f
                val c = s * 0.94f
                floatArrayOf(x - s + d, y - c, x + s, y - c, x + s - d, y + c, x - s, y + c)
            }
            CAIRO -> {
                val k = min(w / R3, h / (R3 / 2 + 0.5f))
                val top = y - k * (R3 / 2 + 0.5f) / 2
                val side = (R3 - 1) / 2
                floatArrayOf(x, top, x + k * R3 / 2, top + k / 2, x + k * side, top + k * (R3 / 2 + 0.5f),
                    x - k * side, top + k * (R3 / 2 + 0.5f), x - k * R3 / 2, top + k / 2)
            }
            FLORET -> {
                val k = min(w / 2, h / (1.5f * R3))
                val top = y - k * 0.75f * R3
                floatArrayOf(x - k / 2, top, x + k / 2, top, x + k, top + k * R3 / 2, x, top + k * 1.5f * R3, x - k, top + k * R3 / 2)
            }
            else -> {
                val side = min(h / 2, w / R3)
                val across = side * R3 / 2
                floatArrayOf(x, y - side, x + across, y - side / 2, x + across, y + side / 2, x, y + side,
                    x - across, y + side / 2, x - across, y - side / 2)
            }
        }
    }

    /** How far below the middle of its box the roomiest spot of a true [kind] shape is: where a picture or word belongs. */
    fun low(kind: String, w: Float, h: Float): Float = when (kind) {
        CAIRO -> 0.049f * min(w / R3, h / (R3 / 2 + 0.5f))
        FLORET -> -0.433f * min(w / 2, h / (1.5f * R3))
        else -> 0f
    }

    /** How far the sides of a true shape are from that spot. */
    fun inside(kind: String, w: Float, h: Float): Float = when (kind) {
        SQUARE, WAVY -> min(w, h) / 2 * 0.95f
        LONG -> min(h, w * 0.88f) / 2
        DIAMOND -> min(w, h) / 2 * 0.8f
        CAIRO -> 0.634f * min(w / R3, h / (R3 / 2 + 0.5f))
        FLORET -> 0.866f * min(w / 2, h / (1.5f * R3))
        else -> min(h / 2, w / R3) * R3 / 2
    }

    /** How much further in the middle of a border must lie at a long box's slanted end than on a straight side. */
    fun slant(kind: String, right: Boolean): Float = when (kind) {
        SQUARE -> 1f
        WAVY -> 1.1f
        LONG -> 1.36f
        DIAMOND -> 1.34f
        CAIRO -> if (right) 1.28f else 1.04f
        FLORET -> if (right) 1.06f else 1.33f
        else -> 1.17f
    }

    /**
     * Puts the middle line of the border of one of the app's boxes into [path], so that a border reaching [edge] to
     * both sides of it stays inside the box. [cut] is how much of a corner is taken off; [dp] is one dp.
     */
    fun outline(path: Path, kind: String, style: Int, left: Float, top: Float, right: Float, bottom: Float, edge: Float, cut: Float, soft: Float, dp: Float, deep: Float = 0.3f) {
        val ended = style == Hex.POINTED || style == Hex.KNOB
        val l0 = left + edge * if (ended) slant(kind, false) else 1f
        val r0 = right - edge * if (ended) slant(kind, true) else 1f
        val t0 = top + edge
        val b0 = bottom - edge
        // A wave swings outwards, so it starts that much further in.
        val swing = if (kind == WAVY) min((b0 - t0) * 0.045f, 3.2f * dp) else 0f
        val waves = { long: Float -> maxOf(1, (long / (if (ended) 46 * dp else 64 * dp)).toInt()) }
        if (style == Hex.REGULAR) {
            val p = regular(kind, left, top, right, bottom)
            val room = inside(kind, right - left, bottom - top)
            val less = ((room - edge) / room).coerceIn(0.2f, 1f)
            val x = (left + right) / 2
            val y = (top + bottom) / 2 + low(kind, right - left, bottom - top)
            for (i in p.indices) p[i] = if (i % 2 == 0) x + (p[i] - x) * less else y + (p[i] - y) * less
            val side = (0 until p.size / 2).minOf { i ->
                val j = (i + 1) % (p.size / 2)
                hypot(p[j * 2] - p[i * 2], p[j * 2 + 1] - p[i * 2 + 1])
            }
            return close(path, p, soft, side * 0.62f, amp = if (kind == WAVY) side * 0.045f else 0f)
        }
        val l = l0 + swing
        val r = r0 - swing
        val t = t0 + swing
        val b = b0 - swing
        val w = r - l
        val h = b - t
        val y = (t + b) / 2
        fun put(most: Float, sharp: Set<Int>, vararg p: Float) = close(path, p, soft, most, sharp, swing, waves = waves)
        when (style) {
            Hex.POINTED, Hex.KNOB -> {
                val none = emptySet<Int>()
                val room = w * if (style == Hex.KNOB) 0.47f else 0.25f
                when (kind) {
                    SQUARE, WAVY -> put(h * 0.5f, none, l, t, r, t, r, b, l, b)
                    LONG -> min(h * 0.46f, room).let { d ->
                        put(h * 0.4f, none, l, y, l + d, t, r - d, t, r, y, r - d, b, l + d, b)
                    }
                    DIAMOND -> min(h * 0.3f, room).let { d -> put(h * 0.42f, none, l + d, t, r, t, r - d, b, l, b) }
                    CAIRO -> {
                        val d = min(h * 0.4f, room)
                        val e = min(h * 0.15f, room / 2)
                        put(h * 0.36f, none, l + e, t, r - d, t, r, y, r - d, b, l + e, b, l, y + h * 0.22f, l, y - h * 0.22f)
                    }
                    FLORET -> {
                        val d = min(h * 0.44f, room)
                        val e = min(h * 0.17f, room / 2)
                        put(h * 0.36f, none, l, y, l + d, t, r - e, t, r, t + h * 0.29f, r, b - h * 0.29f, r - e, b, l + d, b)
                    }
                    else -> min(cut, min(h * 0.3f, room)).let { d ->
                        put(h * 0.36f, none, l, y, l + d, t, r - d, t, r, y, r - d, b, l + d, b)
                    }
                }
            }
            Hex.PLATE -> {
                val c = min(cut * 0.8f, min(h * deep, w / 4))
                fun eight(a: Float, b1: Float, c1: Float, d: Float) = put(c, emptySet(), l + a * 1.2f, t, r - b1 * 1.2f, t, r, t + b1, r, b - c1,
                    r - c1 * 1.2f, b, l + d * 1.2f, b, l, b - d, l, t + a)
                when (kind) {
                    SQUARE, WAVY -> put(c * 1.4f, emptySet(), l, t, r, t, r, b, l, b)
                    LONG -> put(c, emptySet(), l + c * 1.7f, t, r - c * 1.7f, t, r, t + c, r, b - c, r - c * 1.7f, b, l + c * 1.7f, b, l, b - c, l, t + c)
                    DIAMOND -> (c * 0.6f).let { d -> put(c, emptySet(), l + d, t, r - d, t, r, t + d, r - d, b, l + d, b, l, b - d) }
                    CAIRO -> eight(c * 0.45f, c, c, c * 0.45f)
                    FLORET -> eight(c, c * 0.45f, c * 0.45f, c)
                    else -> put(c, emptySet(), l + c, t, r - c, t, r, t + c, r, b - c, r - c, b, l + c, b, l, b - c, l, t + c)
                }
            }
            Hex.SHEET -> {
                val c = min(cut, min(h / 2, w / 4))
                when (kind) {
                    // The bottom runs off the screen, so it stays square.
                    SQUARE, WAVY -> close(path, floatArrayOf(l0, t, r0, t, r0, b0, l0, b0), soft, c, setOf(2, 3), swing, setOf(1, 2, 3), waves)
                    DIAMOND -> put(c, setOf(2, 3), l + c * 0.8f, t, r, t, r, b, l, b, l, t + c * 1.3f)
                    LONG -> put(c, setOf(3, 4), l + c * 1.7f, t, r - c * 1.7f, t, r, t + c, r, b, l, b, l, t + c)
                    CAIRO -> put(c, setOf(3, 4), l + c, t, r - c * 1.7f, t, r, t + c, r, b, l, b, l, t + c * 0.6f)
                    else -> put(c, setOf(3, 4), l + c, t, r - c, t, r, t + c, r, b, l, b, l, t + c)
                }
            }
            else -> {
                val c = min(cut, min(h * deep, w / 4))
                when (kind) {
                    SQUARE, WAVY -> put(c * 1.25f, emptySet(), l, t, r, t, r, b, l, b)
                    LONG -> put(c, emptySet(), l + c * 1.5f, t, r, t, r, b - c * 0.7f, r - c * 1.5f, b, l, b, l, t + c * 0.7f)
                    DIAMOND -> min(c * 0.6f, 8 * dp).let { d -> put(c, emptySet(), l + d, t, r, t, r - d, b, l, b) }
                    CAIRO -> put(c, emptySet(), l, t, r - c * 1.2f, t, r, t + c * 0.7f, r, b, l + c * 1.2f, b, l, b - c * 0.7f)
                    FLORET -> (c * 0.8f).let { d ->
                        put(c, emptySet(), l, t, r - d, t, r, t + d, r, b - d, r - d, b, l + d, b, l, b - d)
                    }
                    else -> put(c, emptySet(), l + c, t, r, t, r, b - c, r - c, b, l, b, l, t + c)
                }
            }
        }
    }

    // ---------- patterns without gaps ----------

    /**
     * [cells] repeat for ever along [ux], [uy] and [vx], [vy]. [shade] makes some a little lighter or darker,
     * which is what turns the diamonds into cubes. Every cell of a pattern has the same area.
     */
    class Tiling(val cells: List<FloatArray>, val ux: Float, val uy: Float, val vx: Float, val vy: Float, val shade: FloatArray, val wave: Float = 0f)

    private fun hexagon() = FloatArray(12) {
        val a = Math.toRadians(-90.0 + 60 * (it / 2))
        (if (it % 2 == 0) cos(a) else sin(a)).toFloat()
    }

    fun turned(p: FloatArray, angle: Double, x: Float = 0f, y: Float = 0f): FloatArray {
        val s = sin(angle).toFloat()
        val c = cos(angle).toFloat()
        return FloatArray(p.size) { if (it % 2 == 0) c * p[it] - s * p[it + 1] + x else s * p[it - 1] + c * p[it] + y }
    }

    fun tiling(kind: String): Tiling = when (kind) {
        SQUARE -> Tiling(listOf(floatArrayOf(-.5f, -.5f, .5f, -.5f, .5f, .5f, -.5f, .5f)), 1f, 0f, 0f, 1f, floatArrayOf(0f))
        WAVY -> Tiling(listOf(floatArrayOf(-.5f, -.5f, .5f, -.5f, .5f, .5f, -.5f, .5f)), 1f, 0f, 0f, 1f, floatArrayOf(0f), 0.085f)
        LONG -> Tiling(listOf(floatArrayOf(-.8f, -.8f, .8f, -.8f, 1.4f, 0f, .8f, .8f, -.8f, .8f, -1.4f, 0f)), 2.2f, .8f, 0f, 1.6f, floatArrayOf(0f))
        DIAMOND -> {
            val h = hexagon()
            fun part(a: Int, b: Int, c: Int) = floatArrayOf(0f, 0f, h[a * 2], h[a * 2 + 1], h[b * 2], h[b * 2 + 1], h[c * 2], h[c * 2 + 1])
            Tiling(listOf(part(0, 1, 2), part(2, 3, 4), part(4, 5, 0)), R3, 0f, R3 / 2, 1.5f, floatArrayOf(0f, -0.16f, 0.16f))
        }
        CAIRO -> {
            val s = (R3 - 1) / 2
            // Clockwise on a screen, where y points down.
            val p = floatArrayOf(-s, 0f, s, 0f, R3 / 2, R3 / 2, 0f, R3 / 2 + .5f, -R3 / 2, R3 / 2)
            Tiling(listOf(p, turned(p, PI), turned(p, PI / 2, R3), turned(p, -PI / 2, R3)), R3, R3, R3, -R3, FloatArray(4))
        }
        FLORET -> {
            val p = floatArrayOf(0f, 0f, 1f, R3, .5f, 1.5f * R3, -.5f, 1.5f * R3, -1f, R3)
            Tiling(List(6) { turned(p, PI / 3 * it) }, 4.5f, R3 / 2, 1.5f, 2.5f * R3, FloatArray(6))
        }
        else -> Tiling(listOf(hexagon()), R3, 0f, R3 / 2, 1.5f, floatArrayOf(0f))
    }

    /** The pattern of the background: with [depth] the hexagons are bent a little, so that four of them make a cube. */
    fun ground(kind: String, depth: Boolean) = if (depth && kind == HEX) cubes() else tiling(kind)

    /** How long a side of the small hexagon where cubes meet is, of a cube's edge. At 0.5 all are regular, at 0 only diamonds are left. */
    private const val TIP = 0.35f

    /** The diamonds of the cubes with their sharp ends cut off, which makes hexagons of them, and a small regular hexagon in each gap. */
    private fun cubes(): Tiling {
        fun on(angle: Int, r: Float) = floatArrayOf((r * cos(Math.toRadians(angle.toDouble()))).toFloat(), (r * sin(Math.toRadians(angle.toDouble()))).toFloat())
        fun side(a: Int): FloatArray {
            val far = on(a, R3)
            fun there(angle: Int) = on(angle, TIP).let { floatArrayOf(it[0] + far[0], it[1] + far[1]) }
            return on(a - 30, TIP) + on(a - 30, 1f) + there(a + 210) + there(a + 150) + on(a + 30, 1f) + on(a + 30, TIP)
        }
        val gap = (0..5).map { on(30 + 60 * it, TIP) }.reduce { a, b -> a + b }
        return Tiling(listOf(side(0), side(60), side(120), gap), R3, 0f, R3 / 2, 1.5f, FloatArray(4))
    }

    /** How many shapes lie along one edge of a cube made of whole shapes (see [sides]). */
    private const val EDGE = 2

    /** One shape as a side of something solid: which way it faces, in degrees clockwise from the right, how much the light does to it, and a shade it always has. */
    class Side(private val facing: Double, private val deep: Double, private val always: Double = 0.0) {
        /** Lighter (above 0) or darker than its color once the pattern is turned by [turn] degrees, with the light lying towards [light]. */
        fun shade(turn: Double, light: Double = LIGHT) = (DEEP * (always + deep * cos(Math.toRadians(facing + turn - light)))).toFloat()
    }

    /** How strong the 3D look of every shape is; 1 is what the cubes of diamonds had at first. */
    private const val DEEP = 1.17
    /** Towards the light when no place on the screen is given: up and to the right. */
    private const val LIGHT = -45.0

    /** Where the light stands, in screen widths and heights: just past the top right corner, the same for every shape. */
    const val SPOT_X = 1.15f
    const val SPOT_Y = -0.1f
    /** How much lighter the shapes by the light are than the ones furthest from it. */
    const val SPOT_FALL = 0.18f

    /**
     * The whole shapes as sides, so that the ones meeting at a corner stand out towards him. Nothing is drawn inside a shape. The first
     * index is the shape's place in [Tiling.cells], the second its place in the pattern, which repeats every [span] shapes both ways:
     * i * span + j.
     *
     * Hexagons, diamonds, pentagons and petals face the way they point. Long hexagons can't, all being alike: there
     * [EDGE] by [EDGE] of them make one side of a cube, a little darker the further from its front corner.
     */
    fun sides(kind: String): Array<Array<Side>> = when (kind) {
        // The last one is the small hexagon between the cubes: it faces him, a bit in the shade.
        HEX -> arrayOf(arrayOf(Side(-90.0, 0.32)), arrayOf(Side(150.0, 0.32)), arrayOf(Side(30.0, 0.32)), arrayOf(Side(0.0, 0.0, -0.13)))
        DIAMOND -> arrayOf(arrayOf(Side(-30.0, 0.18)), arrayOf(Side(90.0, 0.18)), arrayOf(Side(210.0, 0.18)))
        CAIRO -> arrayOf(arrayOf(Side(90.0, 0.21)), arrayOf(Side(270.0, 0.21)), arrayOf(Side(180.0, 0.21)), arrayOf(Side(0.0, 0.21)))
        FLORET -> Array(6) { arrayOf(Side(90.0 + 60 * it, 0.2)) }
        else -> {
            val n = span(kind)
            arrayOf(Array(n * n) { cube(kind, it / n, it % n) })
        }
    }

    /**
     * How bright one side of the hexagon cubes is, as a part of the cube's own color: the side that faces [facing]
     * degrees once the pattern is turned by [turn]. The light stands high, a little right of the top, so of the
     * three sides one is bright, one in half shade and one dark, the way a real block is lit.
     */
    fun cubeLight(facing: Double, turn: Double): Float {
        // A side of a cube seen corner on leans this much away from him.
        val flat = sqrt(2.0 / 3)
        val towards = sqrt(1.0 / 3)
        val lit = flat * 0.75 * cos(Math.toRadians(facing + turn - CUBE_LIGHT)) + towards * 0.66
        return (0.44 + 0.86 * lit.coerceAtLeast(0.0)).toFloat()
    }

    private const val CUBE_LIGHT = -68.0
    /** The dent where cubes meet, as a part of its color: darker than any side, so the corners around it stand out. */
    const val CUBE_GAP = 0.3f

    /** Which way each of the three sides of [cubes] points. */
    val cubeFacing = doubleArrayOf(-90.0, 150.0, 30.0)

    /** Squares can't be made to look solid by their shades: they stay flat and have no switch for it. */
    fun solid(kind: String) = kind != SQUARE && kind != WAVY

    fun span(kind: String) = if (kind == HEX || kind == DIAMOND || kind == CAIRO || kind == FLORET) 1 else 3 * EDGE

    /** Shape [i], [j] in the cubes. Worked out on hexagons; every pattern of like shapes has the same neighbors. */
    private fun cube(kind: String, i: Int, j: Int): Side {
        // A little off, so that no shape lies on an edge between two sides.
        val x = i * R3 + j * R3 / 2 + 0.07f
        val y = j * 1.5f + 0.11f
        val r = R3 * EDGE
        var dx = 0f
        var dy = 0f
        var best = Float.MAX_VALUE
        for (a in -9..9) for (b in -9..9) {
            val ex = x - 1.5f * r * a
            val ey = y - R3 * r * (b + a / 2f)
            if (ex * ex + ey * ey < best) {
                best = ex * ex + ey * ey
                dx = ex
                dy = ey
            }
        }
        val turn = (Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()) + 360) % 360
        val side = (turn / 120).toInt()
        val mid = Math.toRadians(side * 120.0 + 60)
        val far = ((dx * cos(mid) + dy * sin(mid)) / (R3 * EDGE)).toFloat().coerceIn(0f, 1f)
        // The same direction in the pattern itself, which is a leaning version of the hexagons.
        val t = tiling(kind)
        val b = sin(mid) / 1.5
        val a = (cos(mid) - b * R3 / 2) / R3
        val facing = Math.toDegrees(kotlin.math.atan2(a * t.uy + b * t.vy, a * t.ux + b * t.vx))
        return Side(facing, 0.19, 0.06 - 0.12 * far)
    }

    fun area(p: FloatArray): Float {
        var sum = 0f
        val n = p.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1]
        }
        return abs(sum) / 2
    }

    fun middle(p: FloatArray): Pair<Float, Float> {
        val n = p.size / 2
        var x = 0f
        var y = 0f
        for (i in 0 until n) {
            x += p[i * 2]
            y += p[i * 2 + 1]
        }
        return x / n to y / n
    }

    /** What is left of [p] inside [frame]; both have no inward corners. */
    fun clip(p: FloatArray, frame: FloatArray): FloatArray {
        val (cx, cy) = middle(frame)
        var now = p.toList().chunked(2).map { it[0] to it[1] }
        val n = frame.size / 2
        for (i in 0 until n) {
            val j = (i + 1) % n
            val ax = frame[i * 2]
            val ay = frame[i * 2 + 1]
            val dx = frame[j * 2] - ax
            val dy = frame[j * 2 + 1] - ay
            fun side(x: Float, y: Float) = dx * (y - ay) - dy * (x - ax)
            val sign = if (side(cx, cy) > 0) 1 else -1
            val next = ArrayList<Pair<Float, Float>>()
            for (k in now.indices) {
                val a = now[k]
                val b = now[(k + 1) % now.size]
                val sa = side(a.first, a.second) * sign
                val sb = side(b.first, b.second) * sign
                if (sa >= -1e-4f) next.add(a)
                if ((sa > 1e-4f && sb < -1e-4f) || (sa < -1e-4f && sb > 1e-4f)) {
                    val part = sa / (sa - sb)
                    next.add(a.first + part * (b.first - a.first) to a.second + part * (b.second - a.second))
                }
            }
            now = next
            if (now.size < 3) return FloatArray(0)
        }
        return now.flatMap { listOf(it.first, it.second) }.toFloatArray()
    }

    /** One cell of a puzzle board; a [filler] only completes the outline and cannot be tapped. */
    class Cell(val corners: FloatArray, val filler: Boolean)

    /** Cells that together make one big [kind] shape. [size] is 0 for few, 1 or 2 for more. */
    fun board(kind: String, size: Int): List<Cell> {
        val t = tiling(kind)
        fun at(k: Int, i: Int, j: Int) = FloatArray(t.cells[k].size) {
            t.cells[k][it] + if (it % 2 == 0) i * t.ux + j * t.vx else i * t.uy + j * t.vy
        }
        return when (kind) {
            SQUARE, WAVY, DIAMOND -> {
                val n = 3 + size
                val cells = ArrayList<Cell>()
                for (row in 0 until n) for (col in 0 until n) cells.add(
                    Cell(
                        if (kind != DIAMOND) at(0, col, row) else {
                            // One diamond standing on its corner, made of the same: the first at the top, the last at the bottom.
                            val x = (col - row) / 2f
                            val y = (col + row) / 2f
                            floatArrayOf(x, y, x + .5f, y + .5f, x, y + 1f, x - .5f, y + .5f)
                        }, false
                    )
                )
                cells
            }
            CAIRO, FLORET -> {
                // Found by trying every size and place: the ones that leave the fewest cut-off pieces.
                val (turn, scale, ox, oy) = when (kind to size) {
                    CAIRO to 0 -> listOf(0f, 2.9155f, 0f, -1.35f)
                    CAIRO to 1 -> listOf(1.5708f, 3.873f, 0f, -1.5f)
                    CAIRO to 2 -> listOf(1.5708f, 4.7958f, 0f, 0.3f)
                    FLORET to 0 -> listOf(0.5236f, 3f, 0.5f, 0.75f)
                    FLORET to 1 -> listOf(0.5236f, 3.937f, -0.75f, 1.5f)
                    else -> listOf(0.5236f, 5f, -1.5f, 1.65f)
                }
                val base = if (kind == CAIRO) regular(CAIRO, -R3 / 2, 0f, R3 / 2, R3 / 2 + 0.5f) else regular(FLORET, -1f, 0f, 1f, 1.5f * R3)
                val (cx, cy) = middle(base)
                val frame = FloatArray(base.size) { if (it % 2 == 0) (base[it] - cx) * scale + ox else (base[it] - cy) * scale + oy }
                val whole = area(t.cells[0])
                val out = ArrayList<Cell>()
                for (k in t.cells.indices) for (i in -5..5) for (j in -5..5) {
                    val part = clip(turned(at(k, i, j), turn.toDouble()), frame)
                    if (part.isEmpty()) continue
                    val share = area(part) / whole
                    if (share > 0.004f) out.add(Cell(part, share < 0.62f))
                }
                out.sortedBy { middle(it.corners).second }
            }
            else -> {
                val rings = if (size == 0) 1 else 2
                val out = ArrayList<Cell>()
                for (i in -rings..rings) for (j in -rings..rings) if (abs(i + j) <= rings) out.add(Cell(at(0, i, j), false))
                out.sortedBy { middle(it.corners).second }
            }
        }
    }

    /**
     * [cells] turned, and diamonds stretched, so that they come out as large as they can in [w] by [h]. A turn that gains
     * next to nothing is not worth a crooked board.
     */
    fun fitted(kind: String, cells: List<FloatArray>, w: Float, h: Float): List<FloatArray> {
        if (kind == SQUARE || kind == WAVY) return cells
        if (kind == DIAMOND) {
            // From nearly square up to the long diamonds of the background.
            val tall = (h / w).coerceIn(1.1f, R3)
            return cells.map { c -> FloatArray(c.size) { if (it % 2 == 0) c[it] else c[it] * tall } }
        }
        fun span(l: List<FloatArray>, k: Int) = l.maxOf { c -> (k until c.size step 2).maxOf { c[it] } } - l.minOf { c -> (k until c.size step 2).minOf { c[it] } }
        fun unit(l: List<FloatArray>) = min(w / span(l, 0), h / span(l, 1))
        var best = cells
        // The straight ones first, so they win from a leaning one that is no larger.
        for (step in listOf(6, 12, 18) + (1 until 24)) {
            val now = cells.map { turned(it, Math.toRadians(step * 15.0)) }
            if (unit(now) > unit(best) * 1.02f) best = now
        }
        return best
    }

    /** How far the sides of a board's cells swing, in the board's own units. */
    fun wave(kind: String) = tiling(kind).wave
}
