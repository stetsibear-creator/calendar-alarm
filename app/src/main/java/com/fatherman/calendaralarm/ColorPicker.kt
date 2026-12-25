package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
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

/** The color choices, straight under the "Color schematics" title. */
fun Ui.colorPanel(app: MainActivity) {
    val key = app.colorKey
    // Everything is painted again with the new colors.
    val redraw: () -> Unit = { app.reskin() }
    val swatches = HashMap<String, View>()
    fun option(k: String, words: String, picture: android.graphics.drawable.Drawable) {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(dp(10), dp(8), dp(10), dp(8))
        val on = k == key
        r.background = rounded(Theme.surface, 14).also {
            it.setStroke(dp(if (on) 3 else 2), if (on) Theme.fit(Theme.accent, Theme.surface) else Theme.line)
        }
        val sw = View(act)
        sw.background = picture
        swatches[k] = sw
        r.addView(sw, LinearLayout.LayoutParams(dp(40), dp(40)).also { it.marginEnd = dp(12) })
        val t = TextView(act)
        t.text = words
        t.textSize = 15f
        t.setTextColor(Theme.fit(Theme.text, Theme.surface))
        r.addView(t)
        r.setOnClickListener {
            // A second tap closes it, and the sample goes back to plain greys.
            app.colorKey = if (on) "" else k
            redraw()
        }
        box.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
    }
    val shades = Theme.gradientOf(app)
    val run = rounded(shades[0], 10, Hex.REGULAR).also {
        if (shades.size > 1) it.gradient(*shades.toIntArray())
        it.setStroke(dp(2), Theme.dim)
    }
    option("gradient", "Background\nColors, movement, fill", run)
    if (key == "gradient") gradientControls(app, redraw)
    option("font", "Font\nLetters and boldness", Letters(this))
    if (key == "font") fontControls(app)
    // Its color wheel opens right under its own row.
    fun wheelHere() {
        val hsv = FloatArray(3)
        Color.colorToHSV(Theme.colorOf(act, key), hsv)
        picker(key, hsv, redraw) { swatches[key]?.background = swatch(this, it) }
    }
    option("cell", "Shape borders\nColor of the background shapes' lines", swatch(this, Theme.colorOf(act, "cell")))
    if (key == "cell") wheelHere()
    for (part in Theme.parts) option(part.key, part.name + "\n" + part.use, swatch(this, Theme.colorOf(act, part.key)))

    val editing = Theme.parts.any { it.key == key }
    val hsv = FloatArray(3)
    if (editing) Color.colorToHSV(Theme.colorOf(act, key), hsv)
    // Plain greys, except the one kind of thing being edited.
    val demo = LinearLayout(act)
    demo.orientation = LinearLayout.VERTICAL
    demo.setPadding(dp(14), dp(8), dp(14), dp(14))
    fun paintDemo() {
        demo.removeAllViews()
        fun shade(k: String, grey: String) = if (editing && k == key) Color.HSVToColor(hsv) else Color.parseColor(grey)
        val panel = shade("surface", "#262626")
        val fill = shade("raised", "#4A4A4A")
        val line = shade("line", "#8A8A8A")
        val mark = shade("accent", "#D0D0D0")
        demo.background = rounded(panel, 18).apply { setStroke(dp(3), shade("line2", "#6A6A6A")) }
        fun sample(words: String, color: Int, words2: Int = Theme.ink(color)) {
            val t = TextView(act)
            t.text = words
            t.textSize = 15f
            t.gravity = Gravity.CENTER
            t.setTextColor(words2)
            t.background = rounded(color, 14).apply { setStroke(dp(2), line) }
            demo.addView(t, LinearLayout.LayoutParams(-1, dp(44)).also { it.topMargin = dp(6) })
        }
        val time = TextView(act)
        time.text = "7:00"
        time.textSize = 30f
        time.gravity = Gravity.CENTER
        time.setTextColor(mark)
        demo.addView(time, LinearLayout.LayoutParams(-1, -2))
        sample("Button", fill)
        sample("Selected", mark)
        val bar = android.widget.SeekBar(act)
        bar.progress = 60
        seekLook(bar, mark, fill, line)
        bar.setOnTouchListener { _, _ -> true }
        demo.addView(bar, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        Fonts.dress(demo)
    }
    paintDemo()
    box.addView(demo, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })

    fun reset() {
        val r = hrow(8)
        fun half(words: String, run: () -> Unit) {
            val b = plainButton(words, false)
            twice(b, "$words?", run)
            r.addView(b, LinearLayout.LayoutParams(0, -1, 1f).also { if (r.childCount > 0) it.marginStart = dp(8) })
        }
        half("Save as default") {
            Prefs(act).saveDefaultLook()
            app.toast("Saved as default")
            redraw()
        }
        if (Prefs(act).hasDefaultLook) half("Load default") {
            Prefs(act).loadDefaultLook()
            app.resize()
        }
        twice(button("Reset all colors") {}, "Reset all colors?") {
            val p = Prefs(act)
            p.scheme = ""
            p.setColorOverride("bg", "")
            p.setColorOverride("cell", "")
            for (part in Theme.parts) p.setColorOverride(part.key, "")
            Theme.load(act)
            redraw()
        }
    }
    if (!editing) {
        reset()
        return
    }
    picker(key, hsv, redraw) {
        swatches[key]?.background = swatch(this, it)
        paintDemo()
    }
    reset()
}

/** A color wheel and a darkness slider for one of the app's colors; [shown] hears every change while dragging. */
private fun Ui.picker(key: String, hsv: FloatArray, redraw: () -> Unit, shown: (Int) -> Unit) {
    val wheel = HueWheel(act, hsv)
    val bar = ValueBar(act, hsv)
    val hex = TextView(act)
    hex.text = hexOf(Theme.colorOf(act, key))
    hex.gravity = Gravity.CENTER
    hex.textSize = 15f
    hex.setTextColor(Theme.fit(Theme.text, Theme.surface))
    fun changed(done: Boolean) {
        val c = Color.HSVToColor(hsv)
        Prefs(act).setColorOverride(key, hexOf(c))
        hex.text = hexOf(c)
        shown(c)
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
    label("DARKNESS")
    box.addView(bar, LinearLayout.LayoutParams(dp(230), dp(34)).also {
        it.gravity = Gravity.CENTER_HORIZONTAL
        it.topMargin = dp(10)
    })
    box.addView(hex, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })

    twice(button("Reset this color") {}, "Reset this color?") {
        Prefs(act).setColorOverride(key, "")
        Theme.load(act)
        redraw()
    }
}

/** The letters "Aa" in the font in use, as a small picture. */
private class Letters(ui: Ui) : android.graphics.drawable.Drawable() {
    private val box = ui.rounded(Theme.raised, 10, Hex.REGULAR).also { it.setStroke(ui.dp(2), Theme.dim) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Theme.ink(Theme.raised)
        textAlign = Paint.Align.CENTER
        typeface = Fonts.bold
    }
    private val full = ui.dp(15).toFloat()
    override fun draw(canvas: Canvas) {
        box.bounds = bounds
        box.draw(canvas)
        paint.textSize = minOf(full, Shapes.inside(Theme.shape, bounds.width().toFloat(), bounds.height().toFloat()) * 0.95f)
        canvas.drawText("Aa", bounds.exactCenterX(), bounds.exactCenterY() + Shapes.low(Theme.shape, bounds.width().toFloat(), bounds.height().toFloat()) - (paint.ascent() + paint.descent()) / 2, paint)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** Which shape, how round its corners are, how wide borders are. */
fun Ui.shapeControls(app: MainActivity) {
    val prefs = Prefs(act)
    for (some in Shapes.all.chunked(4)) {
        val r = hrow(8)
        r.gravity = Gravity.TOP
        for ((kind, name) in some) {
            val on = kind == Theme.shape
            val cell = LinearLayout(act)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER_HORIZONTAL
            cell.contentDescription = name + if (on) ", selected" else ""
            val color = if (on) Theme.accent else Theme.raised
            val picture = View(act)
            val shape = Hex(color, dp(14).toFloat(), Hex.REGULAR, kind)
            shape.setStroke(dp(if (on) 4 else 2), if (on) Theme.onAccent else Theme.line)
            picture.background = shape
            cell.addView(picture, LinearLayout.LayoutParams(dp(56), dp(56)))
            val words = label2(name, 12f, if (on) Theme.accent else Theme.text)
            words.gravity = Gravity.CENTER
            cell.addView(words)
            cell.setOnClickListener {
                prefs.shape = kind
                app.reskin()
            }
            r.addView(cell, LinearLayout.LayoutParams(0, -2, 1f))
        }
        // A shorter line is centered.
        val free = (4 - some.size) / 2f
        if (free > 0f) {
            r.addView(View(act), 0, LinearLayout.LayoutParams(0, 1, free))
            r.addView(View(act), LinearLayout.LayoutParams(0, 1, free))
        }
    }
    space(8)
    // The only pattern that can look like something solid.
    if (Shapes.tiling(Theme.shape).shade.any { it != 0f }) switch("3D cubes in the background", prefs.depth) {
        prefs.depth = it
        app.reskin()
    }
    var soft = prefs.softness
    slider("Corner softness", soft, 0, 10, { prefs.softness = soft; app.reskin() }, "") { soft = it }
    var wide = prefs.borderWidth
    var lines = prefs.cellBorder
    var thick = prefs.thickBorder
    // None of them moves another: the others keep the width they have now.
    slider("Thin borders (buttons, rows, cards)", wide, 1, 15, {
        prefs.cellBorder = lines
        prefs.thickBorder = thick
        prefs.borderWidth = wide
        app.reskin()
    }, "") { wide = it }
    slider("Thick borders (pinned cards, tabs, pop-ups)", thick, 1, 15, { prefs.thickBorder = thick; app.reskin() }, "") { thick = it }
    slider("Background shape borders", lines, 1, 10, { prefs.cellBorder = lines; app.reskin() }, "") { lines = it }
    var solid = prefs.folderSolid
    // A piece of the real background with a see-through card on it, which follows the slider at once.
    val piece = android.widget.FrameLayout(act)
    piece.background = Theme.background(act.resources.displayMetrics.density)
    val sample = label2("Example", 17f)
    sample.gravity = Gravity.CENTER
    fun paint() {
        sample.background = rounded(Theme.glass(Theme.surface, solid), 24).apply { setStroke(dp(3), Theme.thickLine) }
    }
    paint()
    slider("See-through cards, how solid", solid, 0, 100, { prefs.folderSolid = solid; app.reskin() }) {
        solid = it
        paint()
    }
    piece.addView(sample, android.widget.FrameLayout.LayoutParams(-1, -1).also { it.setMargins(dp(26), dp(16), dp(26), dp(16)) })
    box.addView(piece, LinearLayout.LayoutParams(-1, dp(108)).also { it.topMargin = dp(6) })
}

/** How bold and how large, and every font by its own name, sorted by kind. */
private fun Ui.fontControls(app: MainActivity) {
    val prefs = Prefs(act)
    var bold = prefs.boldness
    slider("Boldness", bold, 1, 9, { prefs.boldness = bold; app.reskin() }, "") { bold = it }
    var size = prefs.fontSize
    slider("Size", size, 70, 130, { prefs.fontSize = size; app.resize() }) { size = it }
    for ((kind, faces) in Fonts.kinds) {
        val mine = faces.firstOrNull { it.key == prefs.font }
        subfold("font:$kind", kind + if (mine == null) " (${faces.size})" else ": ${mine.name}", app.open, app::render) {
            for (two in faces.chunked(2)) {
                val r = hrow(8)
                two.forEachIndexed { i, face ->
                    val on = face === mine
                    val b = plainButton(face.name, false)
                    b.typeface = Fonts.of(act, face, prefs.boldness * 100 + 100)
                    if (on) {
                        b.background = pressable(outlined(Theme.accent, 16, style = Hex.POINTED), Theme.onAccent)
                        b.setTextColor(Theme.onAccent)
                    }
                    twice(b, "Use ${face.name}?") {
                        prefs.font = face.key
                        app.reskin()
                    }
                    r.addView(b, LinearLayout.LayoutParams(0, -1, 1f).also { if (i > 0) it.marginStart = dp(8) })
                }
                if (two.size == 1) r.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f).also { it.marginStart = dp(8) })
            }
        }
    }
}

/** The moving page background: its colors, its speeds and how the shapes are filled. */
private fun Ui.gradientControls(app: MainActivity, redraw: () -> Unit) {
    val prefs = Prefs(act)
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
            dot.background = pressable(rounded(color, 20, Hex.REGULAR).apply { setStroke(dp(3), Theme.ink(Theme.surface)) }, Theme.ink(color))
            dot.contentDescription = "Background color ${i + 1}"
            dot.setOnClickListener {
                sheet("Color ${i + 1}") { d, _ ->
                    val buttons = arrayListOf(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() })
                    if (shades.size > 2) buttons.add(Choice(R.drawable.ic_trash, "", "Remove this color") {
                        d.dismiss()
                        keep(shades.filterIndexed { j, _ -> j != i })
                    })
                    buttons.add(Choice(0, "Change", main = true) {
                        d.dismiss()
                        pickColor("Color ${i + 1}", color) { new -> keep(shades.mapIndexed { j, x -> if (i == j) new or -0x1000000 else x }) }
                    })
                    pictureRow(*buttons.toTypedArray(), high = 56)
                }
            }
            r.addView(dot, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        repeat(4 - some.size) { r.addView(android.view.View(act), LinearLayout.LayoutParams(0, 1, 1f)) }
    }
    if (shades.size < 8) twice(button("+ Add a color") {}, "Add a color?") {
        pickColor("New color", shades.last()) { keep(shades + (it or -0x1000000)) }
    }
    if (prefs.gradient.isNotEmpty()) twice(button("Reset gradient") {}, "Reset gradient?") {
        prefs.gradient = ""
        app.reskin()
        redraw()
    }
    var pace = prefs.gradientSpeed
    var cells = prefs.hexSpeed
    slider("Gradient speed", pace, 0, 10, { prefs.hexSpeed = cells; prefs.gradientSpeed = pace; app.reskin() }, "") { pace = it }
    slider("Shape speed", cells, 0, 10, { prefs.hexSpeed = cells; app.reskin() }, "") { cells = it }
    switch("Each shape has its own color", prefs.ownFill) {
        prefs.ownFill = it
        app.reskin()
    }
}

private fun swatch(ui: Ui, c: Int) = ui.rounded(c, 10, Hex.REGULAR).also { it.setStroke(ui.dp(2), Theme.dim) }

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
        val bar = Hex(full, height / 3f, Hex.POINTED).gradient(Color.BLACK, full)
        bar.setStroke((2 * resources.displayMetrics.density).toInt(), Theme.line)
        bar.setBounds(0, 2, width, height - 2)
        bar.draw(c)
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
