package com.fatherman.calendaralarm

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView

/** The app's font and how bold it is. All are open fonts kept inside the app, except the phone's own. */
object Fonts {
    class Face(val key: String, val name: String, val file: String, val from: Int, val to: Int)

    val all = listOf(
        Face("", "Phone's font", "", 100, 900),
        Face("oxanium", "Oxanium", "oxanium", 200, 800),
        Face("exo2", "Exo 2", "exo_2", 100, 900),
        Face("orbitron", "Orbitron", "orbitron", 400, 900),
        Face("outfit", "Outfit", "outfit", 100, 900),
        Face("montserrat", "Montserrat", "montserrat", 100, 900),
        Face("nunito", "Nunito", "nunito", 200, 1000),
        Face("quicksand", "Quicksand", "quicksand", 300, 700),
        Face("comfortaa", "Comfortaa", "comfortaa", 300, 700),
        Face("grotesk", "Space Grotesk", "space_grotesk", 300, 700),
        Face("playfair", "Playfair", "playfair_display", 400, 900),
        Face("mono", "JetBrains Mono", "jetbrains_mono", 100, 800)
    )

    private val made = HashMap<String, Typeface>()
    /** Every typeface handed out here, so [dress] leaves words alone that already have the right one. */
    private val ours = HashSet<Typeface>()

    var regular: Typeface = Typeface.DEFAULT
        private set
    var light: Typeface = Typeface.DEFAULT
        private set
    var medium: Typeface = Typeface.DEFAULT
        private set
    var bold: Typeface = Typeface.DEFAULT_BOLD
        private set

    /** Playfair's own numbers go up and down like letters; clock times need them level. */
    var figures: String? = null
        private set

    fun load(ctx: Context, prefs: Prefs) {
        val face = all.firstOrNull { it.key == prefs.font } ?: all[0]
        figures = if (face.key == "playfair") "lnum" else null
        val base = prefs.boldness.coerceIn(1, 9) * 100
        regular = of(ctx, face, base)
        light = of(ctx, face, base - 100)
        medium = of(ctx, face, base + 100)
        bold = of(ctx, face, base + 300)
    }

    fun of(ctx: Context, face: Face, weight: Int): Typeface {
        val w = weight.coerceIn(face.from, face.to)
        val t = made.getOrPut(face.key + w) {
            val own = try {
                if (face.file.isEmpty()) null
                else Typeface.Builder(ctx.applicationContext.assets, "fonts/${face.file}.ttf")
                    .setFontVariationSettings("'wght' $w").build()
            } catch (_: Throwable) {
                null
            }
            own ?: when {
                Build.VERSION.SDK_INT >= 28 -> Typeface.create(Typeface.SANS_SERIF, w, false)
                w < 400 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
                w < 600 -> Typeface.create("sans-serif", Typeface.NORMAL)
                else -> Typeface.create("sans-serif", Typeface.BOLD)
            }
        }
        ours.add(t)
        return t
    }

    /** Gives every word in [v] that has no font of ours yet the regular one, and centers what lies on a true shape. */
    fun dress(v: View) {
        Hex.settle(v)
        if (v is TextView) {
            if (v.fontFeatureSettings != figures) v.fontFeatureSettings = figures
            if (v.typeface !in ours) v.typeface = if (v is Button) medium else regular
        } else if (v is ViewGroup) for (i in 0 until v.childCount) dress(v.getChildAt(i))
    }

    /** Dresses [v] now, and anything added to it later as soon as it is laid out. */
    fun keep(v: View) {
        dress(v)
        v.viewTreeObserver.addOnGlobalLayoutListener { dress(v) }
    }
}
