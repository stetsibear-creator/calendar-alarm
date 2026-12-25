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
