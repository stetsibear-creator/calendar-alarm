package com.fatherman.calendaralarm

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** A line that names the days, and says "Custom" for them only where the names would not fit. */
class DayRow(context: Context, private val day: TextView, private val words: String) : LinearLayout(context) {
    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val room = View.MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight
        if (View.MeasureSpec.getMode(widthSpec) != View.MeasureSpec.UNSPECIFIED) {
            val free = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            day.text = words
            var need = 0
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                c.measure(free, free)
                val m = c.layoutParams as LayoutParams
                need += c.measuredWidth + m.marginStart + m.marginEnd
            }
            if (need > room) day.text = AlarmLogic.brief(words, words)
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}

/** A text with a list of [days] in it, which gives them up for "Custom" rather than take one more line. */
class BriefText(context: Context) : TextView(context) {
    var full: CharSequence = ""
    var short: CharSequence = ""

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (short.isNotEmpty()) {
            text = short
            super.onMeasure(widthSpec, heightSpec)
            val lines = lineCount
            text = full
            super.onMeasure(widthSpec, heightSpec)
            val cut = layout?.let { l -> (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } } ?: false
            if (lineCount <= lines && !cut) return
            text = short
        }
        super.onMeasure(widthSpec, heightSpec)
    }
}
