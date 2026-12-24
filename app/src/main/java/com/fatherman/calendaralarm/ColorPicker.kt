package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The color pop-up, laid out like the one in his Lucid Alarms app. */
fun Ui.colorSheet(app: MainActivity) {
    var key = Theme.parts[0].key
    val before = Theme.parts.map { Theme.colorOf(app, it.key) }
    val d = sheet("Colors") { dialog, redraw ->
        note("Pick a color to change. Text switches between white and black by itself.")
        val swatches = HashMap<String, View>()
        for (part in Theme.parts) {
            val r = LinearLayout(act)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(10), dp(8), dp(10), dp(8))
            val on = part.key == key
            r.background = rounded(Theme.surface, 14).also {
                it.setStroke(dp(if (on) 2 else 1), if (on) Theme.fit(Theme.accent, Theme.surface) else Theme.raised)
            }
            val sw = View(act)
            sw.background = swatch(this, Theme.colorOf(act, part.key))
            swatches[part.key] = sw
            r.addView(sw, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.marginEnd = dp(12) })
            val words = TextView(act)
            words.text = part.name + "\n" + part.use
            words.textSize = 15f
            words.setTextColor(Theme.fit(Theme.text, Theme.surface))
            r.addView(words)
            r.setOnClickListener {
                key = part.key
                redraw()
            }
            box.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        }

        val hsv = FloatArray(3)
        Color.colorToHSV(Theme.colorOf(act, key), hsv)
        val wheel = HueWheel(act, hsv)
        val bar = ValueBar(act, hsv)
        val hex = TextView(act)
        hex.text = hexOf(Theme.colorOf(act, key))
        hex.gravity = Gravity.CENTER
        hex.textSize = 15f
        hex.setTextColor(Theme.fit(Theme.text, Theme.surface))
        // The alarm screen's two colors are judged together.
        val blend = if (key.startsWith("alarm")) TextView(act).also {
            it.text = "6:30 AM"
            it.textSize = 34f
            it.gravity = Gravity.CENTER
        } else null
        fun paintBlend() {
            val t = blend ?: return
            val from = Theme.colorOf(act, "alarmTop")
            val to = Theme.colorOf(act, "alarmBottom")
            t.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(from, to)
            ).also {
                it.cornerRadius = dp(16).toFloat()
                it.setStroke(dp(1), Theme.dim)
            }
            t.setTextColor(Theme.ink(Theme.blend(from, to, 0.5f)))
        }
        paintBlend()
        fun changed(done: Boolean) {
            val c = Color.HSVToColor(hsv)
            Prefs(act).setColorOverride(key, hexOf(c))
            swatches[key]?.background = swatch(this, c)
            hex.text = hexOf(c)
            paintBlend()
            wheel.invalidate()
            bar.invalidate()
            if (done) {
                Theme.load(act)
                // Rebuilt after the touch is finished, not in the middle of it.
                box.post { redraw() }
            }
        }
        wheel.onChange = { changed(it) }
        bar.onChange = { changed(it) }
        box.addView(wheel, LinearLayout.LayoutParams(dp(230), dp(230)).also {
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(14)
        })
        box.addView(bar, LinearLayout.LayoutParams(dp(230), dp(34)).also {
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(10)
        })
        box.addView(hex, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })

        if (blend != null) box.addView(blend, LinearLayout.LayoutParams(-1, dp(150)).also { it.topMargin = dp(10) })

        button("Return this color to default") {
            Prefs(act).setColorOverride(key, "")
            Theme.load(act)
            redraw()
        }
        button("Reset all colors") {
            val p = Prefs(act)
            p.scheme = ""
            for (part in Theme.parts) p.setColorOverride(part.key, "")
            Theme.load(act)
            redraw()
        }
        button("Done", true) { dialog.dismiss() }
    }
    d.setOnDismissListener {
        if (before != Theme.parts.map { Theme.colorOf(app, it.key) }) app.recreate()
    }
}

private fun swatch(ui: Ui, c: Int) = ui.rounded(c, 10).also { it.setStroke(ui.dp(1), Theme.dim) }

private fun hexOf(c: Int) = String.format("#%06X", c and 0xFFFFFF)

/** Hue around the circle, strength from the middle outwards. */
internal class HueWheel(ctx: Context, private val hsv: FloatArray) : View(ctx) {
    var onChange: (Boolean) -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hues = intArrayOf(
        Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED
    )

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 10f
        paint.style = Paint.Style.FILL
        paint.shader = SweepGradient(cx, cy, hues, null)
        c.drawCircle(cx, cy, radius, paint)
        paint.shader = RadialGradient(cx, cy, radius, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, radius, paint)
        paint.shader = null
        paint.color = Color.argb(((1 - hsv[2]) * 190).toInt(), 0, 0, 0)
        c.drawCircle(cx, cy, radius, paint)
        val a = Math.toRadians(hsv[0].toDouble())
        mark(c, paint, cx + (cos(a) * hsv[1] * radius).toFloat(), cy + (sin(a) * hsv[1] * radius).toFloat())
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - 10f
        val dx = e.x - cx
        val dy = e.y - cy
        hsv[0] = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360) % 360).toFloat()
        hsv[1] = min(1f, hypot(dx, dy) / radius)
        // Picking a hue on a black color would otherwise show nothing changing.
        if (hsv[2] < 0.15f) hsv[2] = 0.6f
        onChange(e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL)
        return true
    }
}

/** Dark to light. */
private class ValueBar(ctx: Context, private val hsv: FloatArray) : View(ctx) {
    var onChange: (Boolean) -> Unit = {}
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val full = Color.HSVToColor(floatArrayOf(hsv[0], hsv[1], 1f))
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(12f, 0f, width - 12f, 0f, Color.BLACK, full, Shader.TileMode.CLAMP)
        c.drawRoundRect(2f, 4f, width - 2f, height - 4f, 20f, 20f, paint)
        paint.shader = null
        mark(c, paint, 12f + hsv[2] * (width - 24f), height / 2f)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true)
        hsv[2] = ((e.x - 12f) / (width - 24f)).coerceIn(0f, 1f)
        onChange(e.action == MotionEvent.ACTION_UP || e.action == MotionEvent.ACTION_CANCEL)
        return true
    }
}

private fun mark(c: Canvas, paint: Paint, x: Float, y: Float) {
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 6f
    paint.color = Color.WHITE
    c.drawCircle(x, y, 11f, paint)
    paint.strokeWidth = 2f
    paint.color = Color.BLACK
    c.drawCircle(x, y, 15f, paint)
    paint.style = Paint.Style.FILL
}
