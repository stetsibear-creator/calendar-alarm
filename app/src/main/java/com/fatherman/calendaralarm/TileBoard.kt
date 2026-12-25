package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

/** Shapes that fit together without gaps into one big shape of the same kind. Each is its own button. */
class TileBoard(
    context: Context, private val kind: String, private val cells: List<Shapes.Cell>, private val wave: Float,
    /** The height it may have. */
    private val most: (View) -> Int
) : ViewGroup(context) {
    private val density = resources.displayMetrics.density
    private val line = 3f * density * Theme.border
    /** The corners of every cell, in the position that makes them largest here. */
    private var spots = cells.map { it.corners }
    private var minX = 0f
    private var minY = 0f
    private var wide = 1f
    private var high = 1f
    private var unit = 1f

    /** The ones that can be tapped, from the top down. */
    val tiles: List<Tile>

    inner class Tile(private val at: Int) : View(context) {
        private val path = Path()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var corners = FloatArray(0)
        var fill = 0
            set(v) {
                field = v
                invalidate()
            }
        var label = ""
            set(v) {
                field = v
                invalidate()
            }

        fun fit() {
            val pad = line / 2 + wave * unit
            val c = spots[at]
            val x0 = (0 until c.size step 2).minOf { c[it] }
            val y0 = (1 until c.size step 2).minOf { c[it] }
            val x1 = (0 until c.size step 2).maxOf { c[it] }
            val y1 = (1 until c.size step 2).maxOf { c[it] }
            corners = FloatArray(c.size) { if (it % 2 == 0) (c[it] - x0) * unit + pad else (c[it] - y0) * unit + pad }
            val size = sqrt(Shapes.area(corners))
            // Only a little rounding, so neighbors keep touching.
            Shapes.close(path, corners, Theme.soft * 0.6f, size * 0.22f, amp = wave * unit)
            val x = ((x0 - minX) * unit).toInt()
            val y = ((y0 - minY) * unit).toInt()
            layout(x, y, x + ceil((x1 - x0) * unit + 2 * pad).toInt(), y + ceil((y1 - y0) * unit + 2 * pad).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.color = fill
            canvas.drawPath(path, paint)
            if (isPressed) {
                paint.color = (Theme.ink(fill) and 0x00FFFFFF) or 0x33000000
                canvas.drawPath(path, paint)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = line
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = Theme.line
            canvas.drawPath(path, paint)
            if (label.isEmpty()) return
            val (mx, my) = Shapes.middle(corners)
            paint.style = Paint.Style.FILL
            paint.color = Theme.ink(fill)
            paint.typeface = Fonts.bold
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = sqrt(Shapes.area(corners)) * 0.36f
            canvas.drawText(label, mx, my - (paint.ascent() + paint.descent()) / 2, paint)
        }

        /** The boxes round slanted shapes overlap, so only a touch on the shape itself counts. */
        private fun hit(x: Float, y: Float): Boolean {
            val n = corners.size / 2
            var side = 0
            for (i in 0 until n) {
                val j = (i + 1) % n
                val z = (corners[j * 2] - corners[i * 2]) * (y - corners[i * 2 + 1]) - (corners[j * 2 + 1] - corners[i * 2 + 1]) * (x - corners[i * 2])
                val s = if (z >= 0) 1 else -1
                if (side == 0) side = s else if (side != s) return false
            }
            return true
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN && !hit(event.x, event.y)) return false
            return super.onTouchEvent(event)
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }
    }

    init {
        val list = cells.indices.map { Tile(it) }
        for ((i, t) in list.withIndex()) {
            // A filler is part of the frame, so it does not pass for a button.
            t.fill = Theme.line
            if (cells[i].filler) t.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(t)
        }
        tiles = list.filterIndexed { i, _ -> !cells[i].filler }
        // A shape's border never disappears under its neighbor's fill at the edge of the drawing.
        clipChildren = false
    }

    private val outline = Path()
    private val underPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Border color under every cell, with sharp corners: no holes where round ones meet, and one outline round it all. */
    override fun dispatchDraw(canvas: Canvas) {
        val left = (width - ((wide + 2 * wave) * unit + line)) / 2 + line / 2 + wave * unit
        val top = line / 2 + wave * unit
        for (c in spots) {
            val at = FloatArray(c.size) { if (it % 2 == 0) (c[it] - minX) * unit + left else (c[it] - minY) * unit + top }
            Shapes.close(outline, at, 0f, 0f, amp = wave * unit)
            underPaint.style = Paint.Style.FILL_AND_STROKE
            underPaint.strokeWidth = line
            underPaint.strokeJoin = Paint.Join.ROUND
            underPaint.color = Theme.line
            canvas.drawPath(outline, underPaint)
        }
        super.dispatchDraw(canvas)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val room = MeasureSpec.getSize(widthSpec)
        val most = most(this)
        spots = Shapes.fitted(kind, cells.map { it.corners }, room - line, most - line)
        minX = spots.minOf { c -> (0 until c.size step 2).minOf { c[it] } }
        minY = spots.minOf { c -> (1 until c.size step 2).minOf { c[it] } }
        wide = spots.maxOf { c -> (0 until c.size step 2).maxOf { c[it] } } - minX
        high = spots.maxOf { c -> (1 until c.size step 2).maxOf { c[it] } } - minY
        unit = min((room - line) / (wide + 2 * wave), (most - line) / (high + 2 * wave)).coerceAtLeast(1f)
        val w = ceil((wide + 2 * wave) * unit + line).toInt()
        setMeasuredDimension(if (MeasureSpec.getMode(widthSpec) == MeasureSpec.EXACTLY) room else w, ceil((high + 2 * wave) * unit + line).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val shift = ((r - l) - ((wide + 2 * wave) * unit + line)) / 2
        for (i in 0 until childCount) {
            val tile = getChildAt(i) as Tile
            tile.fit()
            tile.offsetLeftAndRight(shift.toInt())
        }
    }
}
