package com.fatherman.calendaralarm

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.min
import kotlin.math.sqrt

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
        path.reset()
        fun points(vararg p: Float) {
            path.moveTo(p[0], p[1])
            for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
            path.close()
        }
        when (style) {
            POINTED -> {
                val d = min(cut, min(h * 0.3f, w / 4))
                points(l, y, l + d, t, r - d, t, r, y, r - d, bottom, l + d, bottom)
            }
            REGULAR -> {
                val side = min(h / 2, w / sqrt(3f))
                val across = side * sqrt(3f) / 2
                points(x, y - side, x + across, y - side / 2, x + across, y + side / 2, x, y + side,
                    x - across, y + side / 2, x - across, y - side / 2)
            }
            SHEET -> {
                val c = min(cut, min(h / 2, w / 4))
                points(l + c, t, r - c, t, r, t + c, r, bottom, l, bottom, l, t + c)
            }
            else -> {
                val c = min(cut, min(h * 0.4f, w / 4))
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
        @Suppress("DEPRECATION")
        outline.setConvexPath(path)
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

/** A page background: a color or a gradient with a faint honeycomb over it, glowing a little at the top. */
class Honeycomb(
    private val top: Int, private val bottom: Int, private val line: Int, private val glow: Int, private val density: Float
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cells = Path()

    override fun onBoundsChange(b: Rect) {
        cells.reset()
        val side = 30f * density
        val across = side * sqrt(3f)
        var row = 0
        var y = b.top.toFloat()
        while (y < b.bottom + side) {
            var x = b.left + if (row % 2 == 0) 0f else across / 2
            while (x < b.right + across) {
                cells.moveTo(x, y - side)
                cells.lineTo(x + across / 2, y - side / 2)
                cells.lineTo(x + across / 2, y + side / 2)
                cells.lineTo(x, y + side)
                cells.lineTo(x - across / 2, y + side / 2)
                cells.lineTo(x - across / 2, y - side / 2)
                cells.close()
                x += across
            }
            y += side * 1.5f
            row++
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = LinearGradient(0f, b.top.toFloat(), 0f, b.bottom.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(b, paint)
        paint.shader = RadialGradient(
            b.exactCenterX(), b.top.toFloat(), b.width() * 1.1f,
            (glow and 0x00FFFFFF) or 0x38000000, glow and 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        canvas.drawRect(b, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = density
        paint.color = line
        paint.alpha = 16
        canvas.drawPath(cells, paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}
