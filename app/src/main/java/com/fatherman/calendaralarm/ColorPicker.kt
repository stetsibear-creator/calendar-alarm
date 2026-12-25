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

/** The widths of the thinner, the thin, the thick and the background's borders while they are being moved. */
private class Widths(val prefs: Prefs) {
    val now = intArrayOf(prefs.fineBorder, prefs.borderWidth, prefs.thickBorder, prefs.cellBorder)

    /** All of them, so none moves another. */
    fun save() {
        prefs.fineBorder = now[0]
        prefs.borderWidth = now[1]
        prefs.thickBorder = now[2]
        prefs.cellBorder = now[3]
    }
}

/**
 * One color as a dropdown: the width of the border it is for, a sample, its wheel. Only one is open at a time.
 * [slot] says which of the [widths] is its own.
 */
private fun Ui.colorCard(app: MainActivity, key: String, title: String, under: String, widths: Widths? = null, slot: Int = 0) = innerCard {
    val isOpen = app.colorKey == key
    // Everything is painted again with the new colors.
    fun toggle() {
        app.colorKey = if (isOpen) "" else key
        app.reskin()
    }
    val dot = foldHead(title, under, isOpen, picture = swatch(this, Theme.colorOf(act, key))) { toggle() }
    if (isOpen) {
        var paint: () -> Unit = {}
        val hsv = FloatArray(3)
        Color.colorToHSV(Theme.colorOf(act, key), hsv)
        if (widths != null) slider("Width", widths.now[slot], 1, if (slot == 3) 10 else 15, {
            widths.save()
            app.reskin()
        }, "") {
            widths.now[slot] = it
            paint()
        }
        // The lines of the background are seen around the page itself.
        if (key != "cell") paint = if (widths != null) borderSample(key, hsv, widths) else sample(key, hsv)
        picker(key, hsv, { app.reskin() }) {
            dot?.background = swatch(this, it)
            paint()
        }
    }
    closeTab(box, "color:$key", title, isOpen) { toggle() }
}

/** One of each kind of border side by side, as they will look. Gives back what paints them again. */
private fun Ui.borderSample(key: String, hsv: FloatArray, widths: Widths): () -> Unit {
    val r = hrow(10)
    val boxes = listOf("Button", "Card", "Pinned").map { words ->
        label2(words, 14f).also {
            it.gravity = Gravity.CENTER
            it.maxLines = 1
            it.setTextColor(Theme.ink(Theme.raised))
            r.addView(it, LinearLayout.LayoutParams(0, dp(80), 1f).also { p -> if (r.childCount > 0) p.marginStart = dp(8) })
        }
    }
    fun paint() {
        // The widths being moved are only borrowed for these.
        val before = listOf(Theme.fineBorder, Theme.border, Theme.thickBorder)
        Theme.fineBorder = widths.now[0] / 4f
        Theme.border = widths.now[1] / 4f
        Theme.thickBorder = widths.now[2] / 4f
        val kinds = listOf("line3" to Hex.FINE, "line" to Hex.THIN, "line2" to Hex.THICK)
        for ((box, kind) in boxes.zip(kinds)) box.background = rounded(Theme.raised, 18).apply {
            setStroke(dp(2), if (kind.first == key) Color.HSVToColor(hsv) else Theme.colorOf(act, kind.first), kind.second)
        }
        Theme.fineBorder = before[0]
        Theme.border = before[1]
        Theme.thickBorder = before[2]
    }
    paint()
    return ::paint
}

/** Plain greys, except the one kind of thing being edited. Gives back what paints it again. */
private fun Ui.sample(key: String, hsv: FloatArray): () -> Unit {
    val demo = LinearLayout(act)
    demo.orientation = LinearLayout.VERTICAL
    demo.setPadding(dp(14), dp(8), dp(14), dp(14))
    fun paint() {
        demo.removeAllViews()
        fun shade(k: String, grey: String) = if (k == key) Color.HSVToColor(hsv) else Color.parseColor(grey)
        val panel = shade("surface", "#262626")
        val fill = shade("raised", "#4A4A4A")
        val line = shade("line", "#8A8A8A")
        val mark = shade("accent", "#D0D0D0")
        demo.background = rounded(panel, 18).apply { setStroke(dp(3), shade("line2", "#6A6A6A")) }
        fun piece(words: String, color: Int) {
            val t = TextView(act)
            t.text = words
            t.textSize = 15f
            t.gravity = Gravity.CENTER
            t.setTextColor(Theme.ink(color))
            t.background = rounded(color, 14).apply { setStroke(dp(2), line) }
            demo.addView(t, LinearLayout.LayoutParams(-1, dp(44)).also { it.topMargin = dp(6) })
        }
        val time = TextView(act)
        time.text = "7:00"
        time.textSize = 30f
        time.gravity = Gravity.CENTER
        time.setTextColor(mark)
        demo.addView(time, LinearLayout.LayoutParams(-1, -2))
        piece("Button", fill)
        piece("Selected", mark)
        piece("Typing box", shade("field", "#3A3A3A"))
        if (key == "inside") piece("Inside an open card", shade("inside", "#1A1A1A"))
        val bar = android.widget.SeekBar(act)
        bar.progress = 60
        seekLook(bar, mark, fill, line)
        bar.setOnTouchListener { _, _ -> true }
        demo.addView(bar, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        Fonts.dress(demo)
    }
    paint()
    box.addView(demo, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
    return ::paint
}

/** How everything looks. Each part is a dropdown of its own that holds all that belongs to it. */
fun Ui.appearance(app: MainActivity, icons: Ui.() -> Unit) {
    fun part(key: String, title: String, under: String, build: Ui.() -> Unit) = subfold("look:$key", title, app.open, app::render, under, build)
    val prefs = Prefs(act)
    val own = prefs.customLook
    // Off hides his settings without changing any of them.
    check("Custom appearance", own) {
        val size = prefs.fontSize
        prefs.customLook = it
        app.colorKey = ""
        // Another size of words needs the screen made anew.
        if (prefs.fontSize != size) app.resize() else app.reskin()
    }
    if (own) part("colors", "Color schematics", "Cards, inside open cards, buttons, typing boxes, highlights") {
        for (p in Theme.parts) if (!p.key.startsWith("line")) colorCard(app, p.key, p.name, p.use)
        twice(button("Reset all colors") {}, "Reset all colors?") {
            val p = Prefs(act)
            p.scheme = ""
            p.setColorOverride("bg", "")
            p.setColorOverride("cell", "")
            for (one in Theme.parts) p.setColorOverride(one.key, "")
            Theme.load(act)
            app.reskin()
        }
    }
    if (own) part("background", "Moving background", "Colors, movement, how shapes are filled") { gradientControls(app) }
    if (own) part("shapes", "Shapes", if (Shapes.solid(Theme.shape)) "Which shape, corner softness, 3D" else "Which shape, corner softness") { shapeControls(app) }
    if (own) part("borders", "Borders", "Width and color of each kind") { borderControls(app) }
    if (own) part("glass", "See-through cards", "How solid they are") { glassControls(app) }
    if (own) part("font", "Font", "Boldness, size, every font") { fontControls(app) }
    part("icon", "App icon", "Picture and colors") { icons() }
    switch("Show the 12 in clock times as 00", Hours.zero) {
        Prefs(act).zeroHour = it
        Hours.zero = it
        Countdown.update(app)
        app.render()
    }
    if (own) panel("Everything in Appearance") {
        defaultBar(Prefs(act).isDefaultLook(), Prefs(act).hasDefaultLook, {
            Prefs(act).saveDefaultLook()
            app.toast("Saved as default")
            app.reskin()
        }) {
            Prefs(act).loadDefaultLook()
            app.resize()
        }
    }
}

/** A color wheel and a darkness slider for one of the app's colors; [shown] hears every change while dragging. */
private fun Ui.picker(key: String, hsv: FloatArray, redraw: () -> Unit, shown: (Int) -> Unit) {
    val wheel = HueWheel(act, hsv)
    val bar = ValueBar(act, hsv)
    val hex = TextView(act)
    hex.text = hexOf(Theme.colorOf(act, key))
    hex.gravity = Gravity.CENTER
    hex.textSize = 15f
    hex.setTextColor(Theme.fit(Theme.text, back))
    fun show(c: Int) {
        hex.text = hexOf(c)
        shown(c)
        wheel.invalidate()
        bar.invalidate()
    }
    // A saved color was tapped and the screen still has to follow.
    var waiting = false
    var before = ""
    savedColors({
        if (!waiting) before = Prefs(act).colorOverride(key)
        waiting = true
        Color.colorToHSV(it, hsv)
        Prefs(act).setColorOverride(key, hexOf(it))
        show(it)
    }, {
        waiting = false
        Prefs(act).setColorOverride(key, before)
        val c = Theme.colorOf(act, key)
        Color.colorToHSV(c, hsv)
        show(c)
    }) {
        if (waiting) {
            waiting = false
            Theme.load(act)
            redraw()
        }
    }
    fun changed(done: Boolean) {
        waiting = false
        val c = Color.HSVToColor(hsv)
        Prefs(act).setColorOverride(key, hexOf(c))
        show(c)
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
        Prefs(act).resetColor("color_$key")
        Theme.load(act)
        redraw()
    }
}

/** Which shape, and how round its corners are. */
private fun Ui.shapeControls(app: MainActivity) {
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
    var soft = prefs.softness
    slider("Corner softness", soft, 0, 10, { prefs.softness = soft; app.reskin() }, "") { soft = it }
    var size = prefs.cellSize
    slider("Background shape size", size, 50, 250, { prefs.cellSize = size; app.reskin() }) {
        size = it
        app.shapeSize(it)
    }
    if (Shapes.solid(prefs.shape)) switch(if (prefs.shape == Shapes.DIAMOND) "3D cubes in the background" else "3D look in the background", prefs.depth) {
        prefs.depth = it
        app.reskin()
    }
}

/** Each kind of border with its own width and color. */
private fun Ui.borderControls(app: MainActivity) {
    val widths = Widths(Prefs(act))
    colorCard(app, "line3", "Button borders", "Buttons, rows, switches, typing boxes", widths, 0)
    colorCard(app, "line", "Card borders", "Cards", widths, 1)
    colorCard(app, "line2", "Pinned card borders", "Pinned cards, tabs and pop-ups", widths, 2)
    colorCard(app, "cell", "Background lines", "Lines between the moving shapes", widths, 3)
}

/** How much of the background shows through the cards that let it through. */
private fun Ui.glassControls(app: MainActivity) {
    val prefs = Prefs(act)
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
    slider("How solid", solid, 0, 100, { prefs.folderSolid = solid; app.reskin() }) {
        solid = it
        paint()
    }
    piece.addView(sample, android.widget.FrameLayout.LayoutParams(-1, -1).also { it.setMargins(dp(26), dp(16), dp(26), dp(16)) })
    box.addView(piece, LinearLayout.LayoutParams(-1, dp(108)).also { it.topMargin = dp(6) })
}

/** How bold and how large, and every font by its own name, sorted by kind. */
private fun Ui.fontControls(app: MainActivity) {
    val prefs = Prefs(act)
    panel("Letters") {
        var bold = prefs.boldness
        slider("Boldness", bold, 1, 9, { prefs.boldness = bold; app.reskin() }, "") { bold = it }
        var size = prefs.fontSize
        slider("Size", size, 70, 130, { prefs.fontSize = size; app.resize() }) { size = it }
    }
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

/** All of the background's colors lighter or darker together, seen at once while sliding. The middle is as he picked them. */
private fun Ui.lightBar(app: MainActivity) = panel("All background colors") {
    val prefs = Prefs(act)
    val ends = hrow(4)
    ends.addView(label2("Lighter", 14f, Theme.dim), LinearLayout.LayoutParams(0, -2, 1f))
    ends.addView(label2("Darker", 14f, Theme.dim))
    val bar = android.widget.SeekBar(act)
    bar.max = 200
    bar.progress = prefs.gradientLight
    bar.contentDescription = "All background colors, lighter or darker"
    tint(bar)
    bar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(b: android.widget.SeekBar, p: Int, byUser: Boolean) {
            if (!byUser) return
            // The middle is easy to find again.
            if (p != 100 && p in 95..105) b.progress = 100
            app.light(b.progress)
        }
        override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
        override fun onStopTrackingTouch(b: android.widget.SeekBar) {
            prefs.gradientLight = b.progress
            app.reskin()
        }
    })
    box.addView(bar, LinearLayout.LayoutParams(-1, -2))
}

/** The moving page background: its colors, its speeds and how the shapes are filled. */
private fun Ui.gradientControls(app: MainActivity) {
    val prefs = Prefs(act)
    val shades = Theme.gradientOf(app)
    fun keep(list: List<Int>) {
        prefs.gradient = list.joinToString(",")
        app.reskin()
    }
    lightBar(app)
    panel("Colors") {
        shades.withIndex().chunked(4).forEach { some ->
            val r = hrow(8)
            for ((i, color) in some) {
                val dot = android.view.View(act)
                dot.background = pressable(rounded(color, 20, Hex.REGULAR).apply { setStroke(dp(3), Theme.ink(back)) }, Theme.ink(color))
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
            prefs.resetColor("gradient")
            app.reskin()
        }
    }
    panel("Gradient size") {
        var size = prefs.gradientSize
        slider("Size", size, 25, 300, { prefs.gradientSize = size; app.reskin() }) {
            size = it
            app.gradientSize(it)
        }
    }
    panel("Movement") {
        var pace = prefs.gradientSpeed
        var cells = prefs.hexSpeed
        slider("Gradient speed", pace, 0, 10, { prefs.hexSpeed = cells; prefs.gradientSpeed = pace; app.reskin() }, "") { pace = it }
        slider("Shape speed", cells, 0, 10, { prefs.hexSpeed = cells; app.reskin() }, "") { cells = it }
    }
    panel("Fill of the shapes") {
        switch("Each shape has its own color", prefs.ownFill) {
            prefs.ownFill = it
            app.reskin()
        }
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
