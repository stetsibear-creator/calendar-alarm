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

/** Every box, button and card of the app, in the shape, softness and border width he picked. */
class Hex(
    private val fill: Int, private val cut: Float, private val style: Int,
    private val kind: String = Theme.shape, private val soft: Float = Theme.soft
) : Drawable() {
    companion object {
        /** Long, with the shape's own ends: buttons and chips. */
        const val POINTED = 0
        /** A panel with the shape's own corners. */
        const val CUT = 1
        /** The true shape: squares, days, small picture buttons. */
        const val REGULAR = 2
        /** A panel that sits on the bottom edge: both top corners cut. */
        const val SHEET = 3
        /** All four corners cut: Tonight and the reminder. */
        const val PLATE = 4
    }

    private val DP = android.content.res.Resources.getSystem().displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var edgeWidth = 0f
    private var edgeColor = 0
    private var gradient: IntArray? = null
    private var wide = -1
    private var high = -1
    private var opacity = 255

    fun setStroke(width: Int, color: Int) {
        edgeWidth = if (width <= 0) 0f else (width * Theme.border).coerceAtLeast(1f)
        edgeColor = color
        invalidateSelf()
    }

    fun gradient(vararg colors: Int) = apply { gradient = colors }

    fun setSize(w: Int, h: Int) {
        wide = w
        high = h
    }

    /** The same shape in solid white, for where a tap's ripple may show. */
    fun mask() = Hex(-1, cut, style, kind, soft)

    private fun shape(b: Rect) {
        val half = edgeWidth / 2
        Shapes.outline(path, kind, style, b.left + half, b.top + half, b.right - half, b.bottom - half, cut, soft, DP)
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
            outline.setEmpty()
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

/** A closed folder: a card with the edge of another one showing under it. */
class Stacked(private val front: Hex, private val behind: Hex, private val step: Int) : Drawable() {
    override fun onBoundsChange(b: Rect) {
        behind.setBounds(b.left + step, b.top + step, b.right - step, b.bottom)
        front.setBounds(b.left, b.top, b.right, b.bottom - step)
    }

    override fun draw(canvas: Canvas) {
        behind.draw(canvas)
        front.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** The box of a check mark, in the same shape as everything else. */
class Tick(private val on: Boolean, private val fill: Int, line: Int, private val mark: Int, private val size: Int) : Drawable() {
    private val shape = Hex(fill, size / 4f, Hex.REGULAR).apply { setStroke(size / 11, line) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(b: Rect) {
        shape.bounds = b
    }

    override fun draw(canvas: Canvas) {
        shape.draw(canvas)
        if (!on) return
        val b = bounds
        val s = size.toFloat()
        val x = b.exactCenterX()
        val y = b.exactCenterY()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = s * 0.11f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = mark
        val p = Path()
        p.moveTo(x - s * 0.19f, y)
        p.lineTo(x - s * 0.05f, y + s * 0.15f)
        p.lineTo(x + s * 0.2f, y - s * 0.15f)
        canvas.drawPath(p, paint)
    }

    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
