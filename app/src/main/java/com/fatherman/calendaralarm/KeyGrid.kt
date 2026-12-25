package com.fatherman.calendaralarm

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import kotlin.math.min

/** Rows of [columns] buttons, as large as the width and [most], the height it may have, allow. Never higher than wide. */
class KeyGrid(context: Context, private val columns: Int, private val gap: Int, private val square: Boolean, private val most: (View) -> Int) : ViewGroup(context) {
    private var wide = 1
    private var high = 1

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val rows = (childCount + columns - 1) / columns
        val room = MeasureSpec.getSize(widthSpec)
        wide = (room - paddingLeft - paddingRight) / columns
        high = min(wide, (most(this) - paddingTop - paddingBottom) / rows)
        if (square) wide = high
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val size = (high - 2 * gap) * 0.42f
            if (c is Button && c.textSize != size) c.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
            c.measure(MeasureSpec.makeMeasureSpec(wide - 2 * gap, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(high - 2 * gap, MeasureSpec.EXACTLY))
        }
        setMeasuredDimension(wide * columns + paddingLeft + paddingRight, high * rows + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val x = paddingLeft + i % columns * wide + gap
            val y = paddingTop + i / columns * high + gap
            getChildAt(i).layout(x, y, x + wide - 2 * gap, y + high - 2 * gap)
        }
    }
}

/**
 * Rows of true shapes (Hex.REGULAR), measured by the shape itself and not by the box round it, so that the outer
 * ones really touch the edges of this grid and all stand [gap] apart.
 */
class ShapeGrid(context: Context, private val columns: Int, private val gap: Int) : ViewGroup(context) {
    private var size = 1f
    private val x: List<Float>
    private val y: List<Float>

    init {
        // A wave swings past its corners, up to the whole box.
        val p = if (Theme.shape == Shapes.WAVY) listOf(0f, 0f, 1f, 1f) else Shapes.regular(Theme.shape, 0f, 0f, 1f, 1f).toList()
        x = p.filterIndexed { i, _ -> i % 2 == 0 }
        y = p.filterIndexed { i, _ -> i % 2 == 1 }
        clipChildren = false
    }

    private val wide get() = (x.max() - x.min()) * size
    private val high get() = (y.max() - y.min()) * size

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val room = MeasureSpec.getSize(widthSpec)
        size = (room - gap * (columns - 1)) / columns / (x.max() - x.min())
        val one = MeasureSpec.makeMeasureSpec(size.toInt(), MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(one, one)
        val rows = (childCount + columns - 1) / columns
        setMeasuredDimension(room, Math.round(rows * high + (rows - 1).coerceAtLeast(0) * gap))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val left = Math.round(i % columns * (wide + gap) - x.min() * size)
            val top = Math.round(i / columns * (high + gap) - y.min() * size)
            getChildAt(i).layout(left, top, left + size.toInt(), top + size.toInt())
        }
    }
}
