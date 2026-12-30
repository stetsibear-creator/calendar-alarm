package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.view.Gravity
import android.widget.CompoundButton

/** An on/off switch whose knob is the same six-sided shape as its track, so both ends fit. Words, if any, go on its left. */
class HexSwitch(context: Context, private val ui: Ui, private val big: Boolean) : CompoundButton(context) {
    private val wide = ui.dp(if (big) 80 else 58)
    private val high = ui.dp(if (big) 43 else 32)
    private val gap = ui.dp(if (big) 4 else 3)
    private val rim = ui.dp(2)
    private var endPad = 0
    /** Grey while off, not red. */
    var calm = false

    init {
        isClickable = true
        isFocusable = true
        gravity = Gravity.CENTER_VERTICAL
        setMinimumWidth(wide)
        setMinimumHeight(high)
        setPadding(0, 0, 0, 0)
    }

    private var base = 0f

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (base == 0f) base = textSize
        if (text.isNotEmpty()) shrinkToLine(base, widthSpec)
        super.onMeasure(widthSpec, heightSpec)
    }

    /** The words stop where the switch begins. */
    override fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {
        endPad = right
        super.setPadding(left, top, right + wide, bottom)
    }

    override fun getAccessibilityClassName(): CharSequence = "android.widget.Switch"

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!Theme.custom) return pill(canvas)
        // A calm green when on, a calm red when off.
        val color = Theme.blend(android.graphics.Color.parseColor(if (isChecked) "#28B854" else if (calm) "#8A8A94" else "#D63E3A"), Theme.surface, 0.6f)
        val left = width - endPad - wide
        val top = (height - high) / 2
        val track = ui.rounded(color, 40, Hex.POINTED)
        // The big ones stand on a card and go with its border, the others are part of a row.
        if (big) track.setStroke(rim, Theme.line, Hex.THIN) else track.setStroke(rim, Theme.fineLine, Hex.FINE)
        track.setBounds(left, top, left + wide, top + high)
        track.draw(canvas)
        val inset = (rim * (if (big) Theme.border else Theme.fineBorder)).toInt() + gap
        val tall = high - 2 * inset
        val across = (tall * 1.15f).toInt()
        // The space beside a slanted end is as wide as the space above and below.
        val beside = (inset * Shapes.slant(Theme.shape, isChecked)).toInt()
        val x = if (isChecked) left + wide - beside - across else left + beside
        val knob = ui.rounded(Theme.blend(Theme.ink(Theme.surface), Theme.surface, 0.88f), 40, Hex.KNOB)
        knob.setBounds(x, top + inset, x + across, top + inset + tall)
        knob.draw(canvas)
    }

    /** The app's own look: a plain rounded switch with a round knob. */
    private fun pill(canvas: Canvas) {
        val left = (width - endPad - wide).toFloat()
        val top = (height - high) / 2f
        val line = ui.dp(1).toFloat()
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        fun track(color: String, style: android.graphics.Paint.Style) {
            paint.color = android.graphics.Color.parseColor(color)
            paint.style = style
            canvas.drawRoundRect(left + line / 2, top + line / 2, left + wide - line / 2, top + high - line / 2, high / 2f, high / 2f, paint)
        }
        paint.strokeWidth = line
        track(if (isChecked) "#3F7F62" else if (calm) "#55555F" else "#7F4B54", android.graphics.Paint.Style.FILL)
        track(if (isChecked) "#5C957C" else if (calm) "#777783" else "#9C6A72", android.graphics.Paint.Style.STROKE)
        val round = high / 2f - gap - line
        paint.style = android.graphics.Paint.Style.FILL
        paint.color = android.graphics.Color.parseColor("#DAD8E4")
        canvas.drawCircle(if (isChecked) left + wide - high / 2f else left + high / 2f, top + high / 2f, round, paint)
    }
}
