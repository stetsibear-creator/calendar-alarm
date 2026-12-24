package com.fatherman.calendaralarm

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.min
import kotlin.math.sqrt

/** Closes [p] (x, y, x, y...) into [path] with every corner rounded; [round] is how far before a corner the bend starts. */
fun smooth(path: Path, p: FloatArray, round: (Int) -> Float) {
    val n = p.size / 2
    path.reset()
    for (i in 0 until n) {
        val x = p[i * 2]
        val y = p[i * 2 + 1]
        fun toward(j: Int): Pair<Float, Float> {
            val dx = p[j * 2] - x
            val dy = p[j * 2 + 1] - y
            val long = kotlin.math.hypot(dx, dy).coerceAtLeast(0.01f)
            val go = min(round(i), long / 2) / long
            return x + dx * go to y + dy * go
        }
        val (ax, ay) = toward((i + n - 1) % n)
        val (bx, by) = toward((i + 1) % n)
        if (i == 0) path.moveTo(ax, ay) else path.lineTo(ax, ay)
        path.quadTo(x, y, bx, by)
    }
    path.close()
}

/** The six-sided shapes everything in the app is drawn with. */
class Hex(private val fill: Int, private val cut: Float, private val style: Int) : Drawable() {
    companion object {
        /** Long, with a point at each end: buttons and chips. */
        const val POINTED = 0
        /** A panel with two opposite corners cut off. */
        const val CUT = 1
        /** A true hexagon with a point on top: squares, days, small picture buttons. */
        const val REGULAR = 2
        /** A panel that sits on the bottom edge: both top corners cut. */
        const val SHEET = 3
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var edgeWidth = 0f
    private var edgeColor = 0
    private var gradient: IntArray? = null
    private var wide = -1
    private var high = -1
    private var opacity = 255

    fun setStroke(width: Int, color: Int) {
        edgeWidth = width.toFloat()
        edgeColor = color
        invalidateSelf()
    }

    fun gradient(vararg colors: Int) = apply { gradient = colors }

    fun setSize(w: Int, h: Int) {
        wide = w
        high = h
    }

    /** The same shape in solid white, for where a tap's ripple may show. */
    fun mask() = Hex(-1, cut, style)

    private fun shape(b: Rect) {
        val half = edgeWidth / 2
        val l = b.left + half
        val t = b.top + half
        val r = b.right - half
        val bottom = b.bottom - half
        val w = r - l
        val h = bottom - t
        val x = (l + r) / 2
        val y = (t + bottom) / 2
        var soft = 0f
        fun points(vararg p: Float) = smooth(path, p) {
            // The bottom of a sheet runs off the screen, so it stays square.
            if (style == SHEET && (it == 3 || it == 4)) 0f else soft
        }
        when (style) {
            POINTED -> {
                val d = min(cut, min(h * 0.3f, w / 4))
                soft = h * 0.17f
                points(l, y, l + d, t, r - d, t, r, y, r - d, bottom, l + d, bottom)
            }
            REGULAR -> {
                val side = min(h / 2, w / sqrt(3f))
                val across = side * sqrt(3f) / 2
                soft = side * 0.26f
                points(x, y - side, x + across, y - side / 2, x + across, y + side / 2, x, y + side,
                    x - across, y + side / 2, x - across, y - side / 2)
            }
            SHEET -> {
                val c = min(cut, min(h / 2, w / 4))
                soft = c * 0.48f
                points(l + c, t, r - c, t, r, t + c, r, bottom, l, bottom, l, t + c)
            }
            else -> {
                val c = min(cut, min(h * 0.3f, w / 4))
                soft = c * 0.48f
                points(l + c, t, r, t, r, bottom - c, r - c, bottom, l, bottom, l, t + c)
            }
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        shape(b)
        paint.style = Paint.Style.FILL
        paint.color = fill
        paint.shader = gradient?.let {
            LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), it, null, Shader.TileMode.CLAMP)
        }
        if (opacity < 255) paint.alpha = opacity
        canvas.drawPath(path, paint)
        paint.shader = null
        if (edgeWidth > 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = edgeWidth
            paint.color = edgeColor
            if (opacity < 255) paint.alpha = opacity
            canvas.drawPath(path, paint)
        }
    }

    override fun getOutline(outline: Outline) {
        shape(bounds)
        // Older Androids refuse a shape they do not take for convex; it then just has no shadow.
        try {
            @Suppress("DEPRECATION")
            outline.setConvexPath(path)
        } catch (_: IllegalArgumentException) {
        }
    }

    override fun getIntrinsicWidth() = wide
    override fun getIntrinsicHeight() = high

    override fun setAlpha(alpha: Int) {
        opacity = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
