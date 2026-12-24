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
            if (part.key == "bg") subfold("gradient", "Background gradient", app.open, redraw) { gradientControls(app, redraw) }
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
        // A sample of what the chosen color paints, redrawn while he drags.
        val demo = LinearLayout(act)
        demo.orientation = LinearLayout.VERTICAL
        demo.setPadding(dp(12), dp(6), dp(12), dp(12))
        fun paintDemo() {
            demo.removeAllViews()
            val c = Theme.colorOf(act, key)
            val panel = Theme.colorOf(act, "surface")
            demo.background = rounded(panel, 18).apply { setStroke(dp(1), Theme.blend(Theme.ink(panel), panel, 0.4f)) }
            fun sample(words: String, fill: Int, line: Int, width: Int = 1) {
                val t = TextView(act)
                t.text = words
                t.textSize = 15f
                t.gravity = Gravity.CENTER
                t.setTextColor(Theme.ink(fill))
                t.background = rounded(fill, 14).apply { setStroke(dp(width), line) }
                demo.addView(t, LinearLayout.LayoutParams(-1, dp(44)).also { it.topMargin = dp(6) })
            }
            fun bar() {
                val s = android.widget.SeekBar(act)
                s.progress = 60
                s.progressTintList = android.content.res.ColorStateList.valueOf(c)
                s.thumbTintList = android.content.res.ColorStateList.valueOf(c)
                s.setOnTouchListener { _, _ -> true }
                demo.addView(s, LinearLayout.LayoutParams(-1, dp(36)).also { it.topMargin = dp(6) })
            }
            val edge = Theme.blend(Theme.ink(c), c, 0.45f)
            when (key) {
                "bg" -> sample("Inner box", c, edge)
                "surface" -> sample("Panel", c, edge)
                "raised" -> {
                    sample("Button", c, edge)
                    sample("Border", panel, c, 3)
                    bar()
                }
                else -> {
                    sample("Selected", c, edge)
                    sample("Highlight", panel, c, 3)
                    bar()
                }
            }
        }
        paintDemo()
        fun changed(done: Boolean) {
            val c = Color.HSVToColor(hsv)
            Prefs(act).setColorOverride(key, hexOf(c))
            swatches[key]?.background = swatch(this, c)
            hex.text = hexOf(c)
            paintDemo()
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
        box.addView(demo, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
        box.addView(wheel, LinearLayout.LayoutParams(dp(230), dp(230)).also {
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(14)
        })
        label("DARKNESS")
        box.addView(bar, LinearLayout.LayoutParams(dp(230), dp(34)).also {
            it.gravity = Gravity.CENTER_HORIZONTAL
            it.topMargin = dp(10)
        })
        box.addView(hex, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })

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

/** The moving page background: its colors and speeds. */
private fun Ui.gradientControls(app: MainActivity, redraw: () -> Unit) {
    val prefs = Prefs(act)
    label("BACKGROUND GRADIENT")
    val shades = Theme.gradientOf(app)
    fun keep(list: List<Int>) {
        prefs.gradient = list.joinToString(",")
        app.reskin()
        redraw()
    }
    shades.withIndex().chunked(4).forEach { some ->
        val r = hrow(8)
        for ((i, color) in some) {
            val dot = android.view.View(act)
            dot.background = pressable(rounded(color, 20, Hex.REGULAR).apply { setStroke(dp(2), Theme.ink(Theme.surface)) }, Theme.ink(color))
            dot.contentDescription = "Background color ${i + 1}"
            dot.setOnClickListener {
                sheet("Color ${i + 1}") { d, _ ->
                    button("Change", true) {
                        d.dismiss()
                        pickColor("Color ${i + 1}", color) { new -> keep(shades.mapIndexed { j, x -> if (i == j) new or -0x1000000 else x }) }
                    }
                    if (shades.size > 2) button("Remove") {
                        d.dismiss()
                        keep(shades.filterIndexed { j, _ -> j != i })
                    }
                    button("Cancel") { d.dismiss() }
                }
            }
            r.addView(dot, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        repeat(4 - some.size) { r.addView(android.view.View(act), LinearLayout.LayoutParams(0, 1, 1f)) }
    }
    if (shades.size < 8) button("+ Add a color") {
        pickColor("New color", shades.last()) { keep(shades + (it or -0x1000000)) }
    }
    if (prefs.gradient.isNotEmpty()) button("Reset gradient") {
        prefs.gradient = ""
        app.reskin()
        redraw()
    }
    var pace = prefs.gradientSpeed
    var cells = prefs.hexSpeed
    slider("Gradient speed", pace, 0, 10, { prefs.hexSpeed = cells; prefs.gradientSpeed = pace; app.reskin() }, "") { pace = it }
    slider("Hexagon speed", cells, 0, 10, { prefs.hexSpeed = cells; app.reskin() }, "") { cells = it }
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
internal class ValueBar(ctx: Context, private val hsv: FloatArray) : View(ctx) {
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
