package com.fatherman.calendaralarm

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.view.View
import android.view.Window

/**
 * The app's own quiet look, used while "Custom appearance" is off. What he set under Appearance stays stored
 * beside it, untouched; [Prefs] hands out these values instead.
 */
object Plain {
    val colors = mapOf(
        "surface" to "#292739", "raised" to "#373550", "field" to "#1C1A27", "line" to "#6A6885", "line2" to "#7C799C",
        "line3" to "#605E7B", "accent" to "#8F8BC9", "bg" to "#1A1821", "cell" to "#24212E", "alarmTop" to "#251B27",
        "alarmBottom" to "#17161C"
    )
    val gradient = listOf("#17161C", "#251B27", "#1C182C").joinToString(",") { Color.parseColor(it).toString() }
    const val SPEED = 1
    const val SHAPE = Shapes.SQUARE
    const val SOFTNESS = 3
    /** 4 is one of the old normal widths, so these are half as wide. */
    const val BORDER = 2
    const val CELL_BORDER = 1
    const val SOLID = 92
}

/** The app's colors. He can change them under Color schematics; they are read once per screen. */
object Theme {
    private class Scheme(val name: String, val bg: String, val surface: String, val raised: String, val accent: String)

    /** The old ready-made themes, kept only so a theme he had picked stays until he changes a color. */
    private val schemes = listOf(
        Scheme("Midnight", "#0A0D18", "#151A2E", "#252D4D", "#8E97FF"),
        Scheme("Black", "#000000", "#121212", "#262626", "#9DB4FF"),
        Scheme("Forest", "#08140F", "#10231B", "#1D3A2D", "#6FD6A0"),
        Scheme("Ember", "#160C0A", "#261412", "#42221D", "#FF9466"),
        Scheme("Plum", "#130B1C", "#21142F", "#38224D", "#C79BFF"),
        Scheme("Daylight", "#F2F4FA", "#FFFFFF", "#DFE4F5", "#3D4BC7")
    )

    class Part(val key: String, val name: String, val use: String)

    val parts = listOf(
        Part("surface", "Cards", "Cards and pop-ups"),
        Part("inside", "Inside open cards", "Behind the cards of an open drop-down, empty checkboxes"),
        Part("raised", "Buttons", "Buttons and rows"),
        Part("field", "Typing boxes", "What you type in"),
        Part("line", "Card borders", "Cards"),
        Part("line3", "Button borders", "Buttons, rows, switches, typing boxes"),
        Part("line2", "Pinned card borders", "Pinned cards, tabs and pop-ups"),
        Part("accent", "Highlights", "Selected things, sliders, times")
    )

    /** The borders round boxes and buttons. */
    var line = 0
    /** The finest ones, round rows and switches inside a card. */
    var fineLine = 0
    /** The thicker borders, round what matters more. */
    var thickLine = 0
    /** Inside open cards. */
    var bg = 0
    /** A darker shade of the cards, for the bars that never lie inside one. */
    var under = 0
    var surface = 0
    var raised = 0
    /** Behind what he types. */
    var field = 0
    var accent = 0
    /** The ringing alarm's background runs from one to the other. */
    var alarmTop = 0
    var alarmBottom = 0
    /** The names below stand for "readable text of this kind"; [fit] turns them into the real color. */
    var text = 0
    var dim = 0
    var good = 0
    var warn = 0
    var bad = 0
    /** Text drawn on top of the accent color. */
    var onAccent = 0
    /** Whether his own appearance is in use. */
    var custom = false
        private set
    /** Buttons that say yes: Save, Done, Set, Start. Green whatever colors he picks. */
    var go = Color.parseColor("#1F8A4C")
        private set
    val onGo = Color.WHITE
    val alert = Color.parseColor("#8E1524")
    val alertText = Color.parseColor("#FFD6DA")

    private fun scheme(p: Prefs) = schemes.firstOrNull { it.name == p.scheme } ?: schemes[0]

    fun defaultOf(ctx: Context, key: String): Int {
        // Until he picks one, a darker shade of the cards.
        if (key == "inside") return colorOf(ctx, "surface").let { mix(if (ink(it) == Color.WHITE) Color.BLACK else Color.WHITE, it, 0.35f) }
        if (!Prefs(ctx).customLook) Plain.colors[key]?.let { return Color.parseColor(it) }
        // Until he picks his own, the alarm screen follows the app's colors.
        if (key == "alarmTop") return mix(colorOf(ctx, "accent"), colorOf(ctx, "bg"), 0.45f)
        if (key == "alarmBottom") return colorOf(ctx, "bg")
        if (key == "cell") {
            // A dark shade of the gradient's own middle color.
            val g = gradientOf(ctx)
            return Color.rgb(
                (g.map { Color.red(it) }.average() * 0.25).toInt(),
                (g.map { Color.green(it) }.average() * 0.25).toInt(),
                (g.map { Color.blue(it) }.average() * 0.25).toInt()
            )
        }
        if (key == "line2") return Color.BLACK
        if (key == "field") return colorOf(ctx, "raised")
        if (key == "line3") return colorOf(ctx, "line")
        if (key == "line") {
            val panel = colorOf(ctx, "surface")
            return mix(ink(panel), panel, 0.4f)
        }
        val s = scheme(Prefs(ctx))
        return Color.parseColor(
            when (key) {
                "bg" -> s.bg
                "surface" -> s.surface
                "raised" -> s.raised
                else -> s.accent
            }
        )
    }

    fun colorOf(ctx: Context, key: String): Int = try {
        val own = Prefs(ctx).colorOverride(key)
        if (own.isEmpty()) defaultOf(ctx, key) else Color.parseColor(own)
    } catch (_: Throwable) {
        defaultOf(ctx, key)
    }

    fun load(ctx: Context) {
        custom = Prefs(ctx).customLook
        go = Color.parseColor(if (custom) "#1F8A4C" else "#3F7F62")
        surface = colorOf(ctx, "surface")
        bg = colorOf(ctx, "inside")
        under = defaultOf(ctx, "inside")
        line = colorOf(ctx, "line")
        thickLine = colorOf(ctx, "line2")
        fineLine = colorOf(ctx, "line3")
        raised = colorOf(ctx, "raised")
        field = colorOf(ctx, "field")
        accent = colorOf(ctx, "accent")
        val prefs = Prefs(ctx)
        gradient = lit(gradientOf(ctx), prefs.gradientLight)
        Hours.zero = prefs.zeroHour
        Planner.turn = prefs.dayTurn
        speed = prefs.gradientSpeed
        hexSpeed = prefs.hexSpeed
        shape = prefs.shape
        soft = prefs.softness.coerceIn(0, 10) / 10f
        border = prefs.borderWidth.coerceIn(1, 15) / 4f
        fineBorder = prefs.fineBorder.coerceIn(1, 15) / 4f
        thickBorder = prefs.thickBorder.coerceIn(1, 15) / 4f
        cellBorder = prefs.cellBorder.coerceIn(1, 10) / 4f
        cellSize = prefs.cellSize
        gradientSize = prefs.gradientSize
        gradientSwirl = prefs.gradientSwirl
        ownFill = prefs.ownFill
        depth = prefs.depth
        folderSolid = prefs.folderSolid.coerceIn(0, 100)
        Fonts.load(ctx, prefs)
        alarmTop = gradient.first()
        alarmBottom = gradient.last()
        page = Color.rgb(
            gradient.map { Color.red(it) }.average().toInt(),
            gradient.map { Color.green(it) }.average().toInt(),
            gradient.map { Color.blue(it) }.average().toInt()
        )
        cell = colorOf(ctx, "cell")
        text = ink(surface)
        dim = mix(text, surface, 0.66f)
        good = goodOn(surface)
        warn = warnOn(surface)
        bad = badOn(surface)
        onAccent = ink(accent)
    }

    /** The colors the moving background runs through, in his order. */
    var gradient = intArrayOf()
        private set
    /** The middle of the gradient: what words lying straight on the background are chosen against. */
    var page = 0
        private set
    /** The lines of the background's shapes. */
    private var cell = 0
    private var speed = 3
    private var hexSpeed = 3
    private var ownFill = true
    private var depth = true

    /** The shape everything is drawn with, how round its corners are (0 to 1) and how wide borders are (1 is normal). */
    var shape = Shapes.HEX
        private set
    var soft = 0.5f
        private set
    var border = 1f
    var fineBorder = 1f
    var thickBorder = 1f
    private var cellBorder = 1f
    private var cellSize = 100
    private var gradientSize = 100
    private var gradientSwirl = 6
    var folderSolid = 80
        private set

    /** [color] as see-through as he set it. */
    fun glass(color: Int, solid: Int = folderSolid) = (color and 0x00FFFFFF) or ((solid * 255 / 100) shl 24)

    /** [size] is that of its shapes and [spread] that of its gradient, in percent. */
    fun background(density: Float, size: Int = cellSize, spread: Int = gradientSize, swirl: Int = gradientSwirl) =
        Honeycomb(gradient, speed, hexSpeed, cell, shape, soft, ownFill, depth, cellBorder, density, size / 100f, spread / 100f, swirl)

    fun gradientOf(ctx: Context): List<Int> {
        val own = Prefs(ctx).gradient.split(',').mapNotNull { it.toIntOrNull() }
        return if (own.isNotEmpty()) own else listOf(colorOf(ctx, "alarmTop"), colorOf(ctx, "alarmBottom"))
    }

    /** [colors] all lighter or darker by the same share: 0 is white, 100 as he picked them, 200 black. */
    fun lit(colors: List<Int>, light: Int): IntArray {
        val share = kotlin.math.abs(light - 100) / 100f
        return IntArray(colors.size) { if (share == 0f) colors[it] else mix(if (light < 100) Color.WHITE else Color.BLACK, colors[it], share) }
    }

    /**
     * What light on a shape of color [c] looks like: the same color, 2.5 times as bright, and whiter only
     * once it can't get brighter. So a dark shape gets a dim light, never a white haze.
     */
    fun glow(c: Int): Int {
        val r = Color.red(c) * 5 / 2
        val g = Color.green(c) * 5 / 2
        val b = Color.blue(c) * 5 / 2
        val extra = (maxOf(r, g, b) - 255).coerceAtLeast(0)
        return Color.rgb(minOf(255, r + extra), minOf(255, g + extra), minOf(255, b + extra))
    }

    /** His color for buttons, only made lighter or darker where it could not be told from [back]. */
    fun buttonFill(back: Int): Int =
        if (apart(raised, back) >= 36) raised else {
            // The same color, only brighter or darker: mixed with white it would turn grey.
            val c = FloatArray(3)
            Color.colorToHSV(raised, c)
            c[2] = (c[2] + if (ink(raised) == Color.WHITE) 0.17f else -0.17f).coerceIn(0f, 1f)
            Color.HSVToColor(c)
        }

    /**
     * The second border of what takes two taps: his Accent color, duller; on something in that color itself, the one of buttons.
     * A button whose color is not his to pick (green for yes, red for danger) has its own color, halfway to white.
     */
    fun inner(fill: Int): Int = if (fill == go || fill == bad) blend(Color.WHITE, fill, 0.5f)
    else blend(if (apart(accent, fill) >= 90) accent else if (apart(raised, fill) >= 60) raised else ink(fill), fill, 0.6f)

    private fun apart(a: Int, b: Int) =
        kotlin.math.abs(Color.red(a) - Color.red(b)) + kotlin.math.abs(Color.green(a) - Color.green(b)) + kotlin.math.abs(Color.blue(a) - Color.blue(b))

    /** Morning is orange, afternoon and night are blue; quieter ones in the app's own look. */
    fun amColor(back: Int) = if (custom) status(back, "#B35300", "#FFA23E") else status(back, "#7A5424", "#D9B48A")
    fun pmColor(back: Int) = if (custom) status(back, "#1257B5", "#62B0FF") else status(back, "#31588C", "#96B4D9")

    /** For the time left until [at]: always orange if that is in the AM, blue in the PM. */
    fun clockColor(at: Long, back: Int): Int {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = at
        return if (c.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM) amColor(back) else pmColor(back)
    }

    private fun goodOn(back: Int) = status(back, "#1B7A45", if (custom) "#8FE3B0" else "#93C9AA")
    private fun warnOn(back: Int) = status(back, "#9A5B00", if (custom) "#FFC98A" else "#D9B48A")
    private fun badOn(back: Int) = status(back, "#B3261E", if (custom) "#FF6257" else "#E58B85")

    private val halves = Regex("(?<=\\d\\s)(AM|PM)\\b|^\\s*(AM|PM)\\s*$")

    /** Colors the AM and PM of any clock time in [s]. */
    fun ampm(s: String, back: Int): CharSequence {
        val found = halves.findAll(s).toList()
        if (found.isEmpty()) return s
        val out = android.text.SpannableString(s)
        for (m in found) {
            val color = if (m.value.trim() == "AM") amColor(back) else pmColor(back)
            out.setSpan(android.text.style.ForegroundColorSpan(color), m.range.first, m.range.last + 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    /** White or black, whichever reads better on [back]. */
    fun ink(back: Int): Int = if (bright(back)) Color.parseColor("#101014") else Color.WHITE

    /** The color to really use for text of kind [color] that sits on [back]. */
    fun fit(color: Int, back: Int): Int = when (color) {
        text -> ink(back)
        dim -> mix(ink(back), back, 0.66f)
        good -> goodOn(back)
        warn -> warnOn(back)
        bad -> badOn(back)
        accent -> if (kotlin.math.abs(luma(accent) - luma(back)) < 70) ink(back) else accent
        else -> color
    }

    /** The moving background runs up behind the phone's own time and battery, whose icons stay visible. */
    @Suppress("DEPRECATION")
    fun bars(window: Window) {
        window.statusBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced = false
        window.navigationBarColor = bg
        val top = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        val low = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        val view = window.decorView
        view.systemUiVisibility = (view.systemUiVisibility and (top or low).inv()) or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or (if (ink(page) != Color.WHITE) top else 0) or (if (bright(bg)) low else 0)
    }

    private fun status(back: Int, onLight: String, onDark: String) =
        Color.parseColor(if (bright(back)) onLight else onDark)

    private fun luma(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000

    private fun bright(c: Int) = luma(c) > 140

    fun blend(a: Int, b: Int, share: Float) = mix(a, b, share)

    private fun mix(a: Int, b: Int, share: Float) = Color.rgb(
        (Color.red(a) * share + Color.red(b) * (1 - share)).toInt(),
        (Color.green(a) * share + Color.green(b) * (1 - share)).toInt(),
        (Color.blue(a) * share + Color.blue(b) * (1 - share)).toInt()
    )
}

/** The home screen icon. Android only allows ready-made icons, so each color is its own entry point. */
object AppIcon {

    /** The phone's list of open apps shows his pick too; without this it may show the fixed icon. */
    fun inRecents(act: android.app.Activity) {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val index = Prefs(act).iconIndex.coerceIn(0, IconList.images.size - 1)
        act.setTaskDescription(android.app.ActivityManager.TaskDescription.Builder().setIcon(IconList.images[index]).build())
    }

    /**
     * Android closes the app when the entry it was opened from is switched off, so this is only
     * called once he has left the app.
     */
    fun apply(ctx: Context) {
        val index = Prefs(ctx).iconIndex.coerceIn(0, IconList.images.size - 1)
        val pm = ctx.packageManager
        fun component(i: Int) = ComponentName(ctx.packageName, "com.fatherman.calendaralarm.Icon$i")
        /** On the home screen now, whether switched on by the app or as installed. */
        fun showing(i: Int): Boolean {
            val state = pm.getComponentEnabledSetting(component(i))
            return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                (i == IconList.DEFAULT && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        }
        val others = IconList.images.indices.filter { it != index && showing(it) }
        if (others.isEmpty() && showing(index)) return
        // The new one is switched on first, so there is never a moment with no icon at all.
        pm.setComponentEnabledSetting(component(index), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (i in others) {
            pm.setComponentEnabledSetting(component(i), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
