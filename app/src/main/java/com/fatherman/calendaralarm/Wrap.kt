package com.fatherman.calendaralarm

import android.content.Context
import android.view.View
import android.view.ViewGroup

/** Lays its buttons side by side and starts a new line when the next one would be cut off. */
class Wrap(context: Context, private val gap: Int) : ViewGroup(context) {
    private fun lines(width: Int): List<List<View>> {
        val out = ArrayList<ArrayList<View>>()
        var used = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            if (out.isEmpty() || used + gap + v.measuredWidth > width) {
                out.add(arrayListOf(v))
                used = v.measuredWidth
            } else {
                out.last().add(v)
                used += gap + v.measuredWidth
            }
        }
        return out
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        for (i in 0 until childCount) getChildAt(i).measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val all = lines(width)
        val height = all.sumOf { line -> line.maxOf { it.measuredHeight } } + gap * maxOf(0, all.size - 1)
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = 0
        for (line in lines(r - l)) {
            val high = line.maxOf { it.measuredHeight }
            var x = (r - l - line.sumOf { it.measuredWidth } - gap * (line.size - 1)) / 2
            for (v in line) {
                v.layout(x, y, x + v.measuredWidth, y + high)
                x += v.measuredWidth + gap
            }
            y += high + gap
        }
    }
}
