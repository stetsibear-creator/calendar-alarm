package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.View
import android.widget.FrameLayout

private const val EDGE = 36

/** What scrolls out of [this] fades away gently instead of being cut off at a line. */
fun View.softEdges() {
    isVerticalFadingEdgeEnabled = true
    setFadingEdgeLength((EDGE * resources.displayMetrics.density).toInt())
}

/**
 * The same fade around [inside], for a web page: Android's own fading edge does nothing on one.
 * An edge fades only while there is more to scroll to on that side. Call invalidate() when [inside] scrolls.
 */
class SoftFrame(context: Context, private val inside: View) : FrameLayout(context) {
    private val long = EDGE * resources.displayMetrics.density
    private val wipe = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    init {
        addView(inside, LayoutParams(-1, -1))
    }

    override fun dispatchDraw(canvas: Canvas) {
        val shown = inside.visibility == View.VISIBLE
        val top = shown && inside.canScrollVertically(-1)
        val bottom = shown && inside.canScrollVertically(1)
        if (!top && !bottom) return super.dispatchDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val saved = canvas.saveLayer(0f, 0f, w, h, null)
        super.dispatchDraw(canvas)
        if (top) {
            wipe.shader = LinearGradient(0f, 0f, 0f, long, -0x1000000, 0, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, long, wipe)
        }
        if (bottom) {
            wipe.shader = LinearGradient(0f, h - long, 0f, h, 0, -0x1000000, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, h - long, w, h, wipe)
        }
        canvas.restoreToCount(saved)
    }
}
