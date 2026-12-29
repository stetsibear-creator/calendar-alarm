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
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
        /** Like [POINTED] but short: what slides in a switch. */
        const val KNOB = 5

        // The kinds of border.
        const val THIN = 0
        const val THICK = 1
        const val FINE = 2
        /** The single buttons on the page itself (gear, back, +): 65% of the thick ones, in their color. */
        const val ROUND = 3

        /** Moves the picture or word of [v] to the roomiest spot of its shape, if it lies on a true one. */
        fun settle(v: View) {
            val back = v.background
            val hex = back as? Hex ?: (back as? LayerDrawable)?.takeIf { it.numberOfLayers > 0 }?.getDrawable(0) as? Hex ?: return
            if (hex.style != REGULAR || v.width == 0) return
            val down = Shapes.low(hex.kind, v.width.toFloat(), v.height.toFloat()).roundToInt()
            if (v is ImageView) {
                // The background stays where it is when the inside scrolls.
                if (v.scrollY != -down) v.scrollY = -down
            } else if (v is TextView && v.paddingTop - v.paddingBottom != 2 * down) {
                val least = min(v.paddingTop, v.paddingBottom)
                v.setPadding(v.paddingLeft, least + max(0, 2 * down), v.paddingRight, least + max(0, -2 * down))
            }
        }
    }

    private val DP = android.content.res.Resources.getSystem().displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var edgeWidth = 0f
    /** The border as really drawn. */
    private var edge = 0f
    private var edgeColor = 0
    private var gradient: IntArray? = null

    /** Whether a border shows at all; the pictures check that none touches another. */
    val bordered get() = edgeWidth > 0 && android.graphics.Color.alpha(edgeColor) > 0

    /** A second, thinner border inside the first: something that also takes a double tap (see TwoTaps). */
    var twice = false
        set(v) {
            field = v
            invalidateSelf()
        }
    /** The most of its height that a corner of a panel takes. */
    var deep = 0.3f
    private var wide = -1
    private var high = -1
    private var opacity = 255

    /** Each kind of border has its own width: [FINE] inside cards, [THIN], [THICK] for what matters more, [ROUND]. */
    fun setStroke(width: Int, color: Int, kind: Int = if (width >= 2.75f * DP) THICK else THIN) {
        edgeWidth = if (width <= 0) 0f else when (kind) {
            THICK -> 3 * DP * Theme.thickBorder
            ROUND -> 3 * DP * Theme.thickBorder * 0.65f
            FINE -> width * Theme.fineBorder
            else -> width * Theme.border
        }.coerceAtLeast(1f)
        // The app's own look has no black borders anywhere.
        edgeColor = if (!Theme.custom && color == android.graphics.Color.BLACK) Theme.fineLine else color
        invalidateSelf()
    }

    fun gradient(vararg colors: Int) = apply { gradient = colors }

    fun setSize(w: Int, h: Int) {
        wide = w
        high = h
    }

    /** The same shape in solid white, for where a tap's ripple may show. */
    fun mask() = Hex(-1, cut, style, kind, soft).also { it.deep = deep }

    private fun shape(b: Rect) {
        // On something small a wide border would leave nothing inside.
        edge = min(edgeWidth, min(b.width(), b.height()) * 0.15f)
        Shapes.outline(path, kind, style, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), edge / 2, cut, soft, DP, deep)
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
        if (edge > 0 && twice) {
            // 35% as wide as the border and 17.5% of it away, in a color of its own. Drawn from the outside in, so it runs exactly along it.
            val thin = maxOf(edge * 0.35f, 1f)
            val gap = maxOf(edge * 0.175f, 1f)
            canvas.save()
            canvas.clipPath(path)
            paint.style = Paint.Style.STROKE
            val shine = paint.shader
            paint.shader = null
            paint.color = Theme.inner(fill)
            if (opacity < 255) paint.alpha = opacity
            paint.strokeWidth = edge + 2 * (gap + thin)
            canvas.drawPath(path, paint)
            paint.shader = shine
            paint.color = fill
            if (opacity < 255) paint.alpha = opacity
            paint.strokeWidth = edge + 2 * gap
            canvas.drawPath(path, paint)
            canvas.restore()
        }
        paint.shader = null
        if (edge > 0) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = edge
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
    private val DP = android.content.res.Resources.getSystem().displayMetrics.density
    private val shape = Hex(fill, size / 4f, Hex.REGULAR).apply { setStroke(size / 13, line, Hex.FINE) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(b: Rect) {
        shape.bounds = b
    }

    override fun draw(canvas: Canvas) {
        shape.draw(canvas)
        if (!on) return
        val b = bounds
        // Smaller where the shape leaves less room.
        val s = size * ((Shapes.inside(Theme.shape, b.width().toFloat(), b.height().toFloat()) - 2.2f * Theme.fineBorder * DP) / (size * 0.36f)).coerceIn(0.7f, 1f)
        val x = b.exactCenterX()
        val y = b.exactCenterY() + Shapes.low(Theme.shape, b.width().toFloat(), b.height().toFloat())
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
