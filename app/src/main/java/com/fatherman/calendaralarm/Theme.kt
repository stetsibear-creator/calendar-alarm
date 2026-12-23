package com.fatherman.calendaralarm

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color

/** The app's colors. He can change them under Color schematics; they are read once per screen. */
object Theme {
    class Scheme(val name: String, val bg: String, val surface: String, val raised: String, val accent: String, val text: String)

    val schemes = listOf(
        Scheme("Midnight", "#0B1020", "#141B33", "#222C50", "#7F8CFF", "#E8ECFF"),
        Scheme("Black", "#000000", "#121212", "#262626", "#9DB4FF", "#F2F2F2"),
        Scheme("Forest", "#08140F", "#10231B", "#1D3A2D", "#6FD6A0", "#E6F5EC"),
        Scheme("Ember", "#160C0A", "#261412", "#42221D", "#FF9466", "#FFEDE6"),
        Scheme("Plum", "#130B1C", "#21142F", "#38224D", "#C79BFF", "#F3EAFF"),
        Scheme("Daylight", "#F2F4FA", "#FFFFFF", "#DFE4F5", "#3D4BC7", "#151A2E")
    )

    val parts = listOf("bg" to "Background", "surface" to "Cards", "raised" to "Buttons", "accent" to "Accent", "text" to "Text")

    val swatches = listOf(
        "#000000", "#0B1020", "#141B33", "#222C50", "#08140F", "#10231B", "#160C0A", "#261412", "#130B1C", "#38224D",
        "#3A3A3A", "#808080", "#FFFFFF", "#F2F4FA", "#7F8CFF", "#3D4BC7", "#4FC3F7", "#6FD6A0", "#C5E17A",
        "#FFD166", "#FF9466", "#FF6B6B", "#FF7FB6", "#C79BFF"
    )

    var bg = 0
    var surface = 0
    var raised = 0
    var accent = 0
    var text = 0
    var dim = 0
    var good = 0
    var warn = 0
    var bad = 0
    /** Text drawn on top of the accent color. */
    var onAccent = 0
    val alert = Color.parseColor("#8E1524")
    val alertText = Color.parseColor("#FFD6DA")

    fun load(ctx: Context) {
        val p = Prefs(ctx)
        val s = schemes.firstOrNull { it.name == p.scheme } ?: schemes[0]
        fun pick(part: String, fallback: String) = try {
            Color.parseColor(p.colorOverride(part).ifEmpty { fallback })
        } catch (_: Throwable) {
            Color.parseColor(fallback)
        }
        bg = pick("bg", s.bg)
        surface = pick("surface", s.surface)
        raised = pick("raised", s.raised)
        accent = pick("accent", s.accent)
        text = pick("text", s.text)
        dim = mix(text, surface, 0.62f)
        val light = bright(surface)
        good = Color.parseColor(if (light) "#1B7A45" else "#8FE3B0")
        warn = Color.parseColor(if (light) "#9A5B00" else "#FFC98A")
        bad = Color.parseColor(if (light) "#B3261E" else "#FF9E94")
        onAccent = if (bright(accent)) Color.parseColor("#0B1020") else Color.WHITE
    }

    private fun bright(c: Int) = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000 > 140

    private fun mix(a: Int, b: Int, share: Float) = Color.rgb(
        (Color.red(a) * share + Color.red(b) * (1 - share)).toInt(),
        (Color.green(a) * share + Color.green(b) * (1 - share)).toInt(),
        (Color.blue(a) * share + Color.blue(b) * (1 - share)).toInt()
    )
}

/** The home screen icon. Android only allows ready-made icons, so each color is its own entry point. */
object AppIcon {
    val names = listOf("Indigo", "Black", "Forest", "Ember", "Plum")

    fun set(ctx: Context, index: Int) {
        val pm = ctx.packageManager
        fun component(i: Int) = ComponentName(ctx.packageName, "com.fatherman.calendaralarm.Icon$i")
        // The new one is switched on first, so there is never a moment with no icon at all.
        pm.setComponentEnabledSetting(component(index), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        for (i in names.indices) {
            if (i == index) continue
            pm.setComponentEnabledSetting(component(i), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
