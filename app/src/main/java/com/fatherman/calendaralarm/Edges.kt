package com.fatherman.calendaralarm

import android.view.View

/** What scrolls out of [this] fades away gently instead of being cut off at a line. */
fun View.softEdges() {
    isVerticalFadingEdgeEnabled = true
    setFadingEdgeLength((36 * resources.displayMetrics.density).toInt())
}
