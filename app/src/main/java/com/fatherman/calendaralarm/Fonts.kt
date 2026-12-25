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

    /** By kind, so that only the open kind has to be drawn. A font with one weight (from = to) is made bold by Android. */
    val kinds: List<Pair<String, List<Face>>> = listOf(
        "Clean" to listOf(
            Face("", "Phone's font", "", 100, 900),
            Face("outfit", "Outfit", "outfit", 100, 900),
            Face("montserrat", "Montserrat", "montserrat", 100, 900),
            Face("grotesk", "Space Grotesk", "space_grotesk", 300, 700),
            Face("archivo", "Archivo", "archivo", 100, 900),
            Face("barlow", "Barlow", "barlow", 400, 400),
            Face("cabin", "Cabin", "cabin", 400, 700),
            Face("dmsans", "DM Sans", "dmsans", 100, 1000),
            Face("epilogue", "Epilogue", "epilogue", 100, 900),
            Face("figtree", "Figtree", "figtree", 300, 900),
            Face("hankengrotesk", "Hanken Grotesk", "hankengrotesk", 100, 900),
            Face("inter", "Inter", "inter", 100, 900),
            Face("karla", "Karla", "karla", 200, 800),
            Face("lato", "Lato", "lato", 400, 400),
            Face("lexend", "Lexend", "lexend", 100, 900),
            Face("librefranklin", "Libre Franklin", "librefranklin", 100, 900),
            Face("manrope", "Manrope", "manrope", 200, 800),
            Face("mulish", "Mulish", "mulish", 200, 1000),
            Face("onest", "Onest", "onest", 100, 900),
            Face("opensans", "Open Sans", "opensans", 300, 800),
            Face("plusjakartasans", "Plus Jakarta Sans", "plusjakartasans", 200, 800),
            Face("poppins", "Poppins", "poppins", 400, 400),
            Face("raleway", "Raleway", "raleway", 100, 900),
            Face("redhatdisplay", "Red Hat Display", "redhatdisplay", 300, 900),
            Face("roboto", "Roboto", "roboto", 100, 900),
            Face("rubik", "Rubik", "rubik", 300, 900),
            Face("sora", "Sora", "sora", 100, 800),
            Face("titilliumweb", "Titillium Web", "titilliumweb", 400, 400),
            Face("ubuntu", "Ubuntu", "ubuntu", 400, 400),
            Face("urbanist", "Urbanist", "urbanist", 100, 900),
            Face("worksans", "Work Sans", "worksans", 100, 900)
        ),
        "Round" to listOf(
            Face("nunito", "Nunito", "nunito", 200, 1000),
            Face("quicksand", "Quicksand", "quicksand", 300, 700),
            Face("comfortaa", "Comfortaa", "comfortaa", 300, 700),
            Face("baloo2", "Baloo 2", "baloo2", 400, 800),
            Face("balsamiqsans", "Balsamiq Sans", "balsamiqsans", 400, 400),
            Face("chewy", "Chewy", "chewy", 400, 400),
            Face("dosis", "Dosis", "dosis", 200, 800),
            Face("fredoka", "Fredoka", "fredoka", 300, 700),
            Face("grandstander", "Grandstander", "grandstander", 100, 900),
            Face("itim", "Itim", "itim", 400, 400),
            Face("signikanegative", "Signika Negative", "signikanegative", 300, 700),
            Face("sniglet", "Sniglet", "sniglet", 400, 400),
            Face("varelaround", "Varela Round", "varelaround", 400, 400)
        ),
        "Future" to listOf(
            Face("oxanium", "Oxanium", "oxanium", 200, 800),
            Face("exo2", "Exo 2", "exo_2", 100, 900),
            Face("orbitron", "Orbitron", "orbitron", 400, 900),
            Face("aldrich", "Aldrich", "aldrich", 400, 400),
            Face("audiowide", "Audiowide", "audiowide", 400, 400),
            Face("chakrapetch", "Chakra Petch", "chakrapetch", 400, 400),
            Face("electrolize", "Electrolize", "electrolize", 400, 400),
            Face("iceland", "Iceland", "iceland", 400, 400),
            Face("megrim", "Megrim", "megrim", 400, 400),
            Face("michroma", "Michroma", "michroma", 400, 400),
            Face("quantico", "Quantico", "quantico", 400, 400),
            Face("rajdhani", "Rajdhani", "rajdhani", 400, 400),
            Face("saira", "Saira", "saira", 100, 900),
            Face("syncopate", "Syncopate", "syncopate", 400, 400),
            Face("tektur", "Tektur", "tektur", 400, 900),
            Face("tomorrow", "Tomorrow", "tomorrow", 400, 400),
            Face("unbounded", "Unbounded", "unbounded", 200, 900),
            Face("zendots", "Zen Dots", "zendots", 400, 400)
        ),
        "Classic" to listOf(
            Face("playfair", "Playfair", "playfair_display", 400, 900),
            Face("abrilfatface", "Abril Fatface", "abrilfatface", 400, 400),
            Face("bitter", "Bitter", "bitter", 100, 900),
            Face("bodonimoda", "Bodoni Moda", "bodonimoda", 400, 900),
            Face("cinzel", "Cinzel", "cinzel", 400, 900),
            Face("cinzeldecorative", "Cinzel Decorative", "cinzeldecorative", 400, 400),
            Face("cormorantgaramond", "Cormorant Garamond", "cormorantgaramond", 300, 700),
            Face("crimsonpro", "Crimson Pro", "crimsonpro", 200, 900),
            Face("dmserifdisplay", "DM Serif Display", "dmserifdisplay", 400, 400),
            Face("ebgaramond", "EB Garamond", "ebgaramond", 400, 800),
            Face("fraunces", "Fraunces", "fraunces", 100, 900),
            Face("josefinslab", "Josefin Slab", "josefinslab", 100, 700),
            Face("librebaskerville", "Libre Baskerville", "librebaskerville", 400, 700),
            Face("lora", "Lora", "lora", 400, 700),
            Face("merriweather", "Merriweather", "merriweather", 300, 900),
            Face("robotoslab", "Roboto Slab", "robotoslab", 100, 900),
            Face("spectral", "Spectral", "spectral", 400, 400),
            Face("zillaslab", "Zilla Slab", "zillaslab", 400, 400)
        ),
        "Narrow" to listOf(
            Face("anton", "Anton", "anton", 400, 400),
            Face("antonio", "Antonio", "antonio", 100, 700),
            Face("bebasneue", "Bebas Neue", "bebasneue", 400, 400),
            Face("bigshouldersdisplay", "Big Shoulders Display", "bigshouldersdisplay", 100, 900),
            Face("fjallaone", "Fjalla One", "fjallaone", 400, 400),
            Face("leaguegothic", "League Gothic", "leaguegothic", 400, 400),
            Face("oswald", "Oswald", "oswald", 200, 700),
            Face("pathwayextreme", "Pathway Extreme", "pathwayextreme", 100, 900),
            Face("sairaextracondensed", "Saira Extra Condensed", "sairaextracondensed", 400, 400),
            Face("teko", "Teko", "teko", 300, 700)
        ),
        "Handwriting" to listOf(
            Face("amaticsc", "Amatic SC", "amaticsc", 400, 400),
            Face("architectsdaughter", "Architects Daughter", "architectsdaughter", 400, 400),
            Face("caveat", "Caveat", "caveat", 400, 700),
            Face("comicneue", "Comic Neue", "comicneue", 400, 400),
            Face("courgette", "Courgette", "courgette", 400, 400),
            Face("dancingscript", "Dancing Script", "dancingscript", 400, 700),
            Face("gochihand", "Gochi Hand", "gochihand", 400, 400),
            Face("greatvibes", "Great Vibes", "greatvibes", 400, 400),
            Face("indieflower", "Indie Flower", "indieflower", 400, 400),
            Face("kalam", "Kalam", "kalam", 400, 400),
            Face("pacifico", "Pacifico", "pacifico", 400, 400),
            Face("patrickhand", "Patrick Hand", "patrickhand", 400, 400),
            Face("permanentmarker", "Permanent Marker", "permanentmarker", 400, 400),
            Face("rocksalt", "Rock Salt", "rocksalt", 400, 400),
            Face("sacramento", "Sacramento", "sacramento", 400, 400),
            Face("satisfy", "Satisfy", "satisfy", 400, 400),
            Face("shadowsintolight", "Shadows Into Light", "shadowsintolight", 400, 400)
        ),
        "Typewriter" to listOf(
            Face("mono", "JetBrains Mono", "jetbrains_mono", 100, 800),
            Face("courierprime", "Courier Prime", "courierprime", 400, 400),
            Face("cutivemono", "Cutive Mono", "cutivemono", 400, 400),
            Face("firacode", "Fira Code", "firacode", 300, 700),
            Face("ibmplexmono", "IBM Plex Mono", "ibmplexmono", 400, 400),
            Face("inconsolata", "Inconsolata", "inconsolata", 200, 900),
            Face("robotomono", "Roboto Mono", "robotomono", 100, 700),
            Face("sharetechmono", "Share Tech Mono", "sharetechmono", 400, 400),
            Face("sourcecodepro", "Source Code Pro", "sourcecodepro", 200, 900),
            Face("spacemono", "Space Mono", "spacemono", 400, 400),
            Face("specialelite", "Special Elite", "specialelite", 400, 400)
        ),
        "Fun" to listOf(
            Face("alfaslabone", "Alfa Slab One", "alfaslabone", 400, 400),
            Face("bangers", "Bangers", "bangers", 400, 400),
            Face("blackopsone", "Black Ops One", "blackopsone", 400, 400),
            Face("bungee", "Bungee", "bungee", 400, 400),
            Face("bungeeshade", "Bungee Shade", "bungeeshade", 400, 400),
            Face("concertone", "Concert One", "concertone", 400, 400),
            Face("creepster", "Creepster", "creepster", 400, 400),
            Face("eater", "Eater", "eater", 400, 400),
            Face("ewert", "Ewert", "ewert", 400, 400),
            Face("fascinate", "Fascinate", "fascinate", 400, 400),
            Face("frijole", "Frijole", "frijole", 400, 400),
            Face("lobster", "Lobster", "lobster", 400, 400),
            Face("luckiestguy", "Luckiest Guy", "luckiestguy", 400, 400),
            Face("medievalsharp", "MedievalSharp", "medievalsharp", 400, 400),
            Face("metalmania", "Metal Mania", "metalmania", 400, 400),
            Face("monoton", "Monoton", "monoton", 400, 400),
            Face("newrocker", "New Rocker", "newrocker", 400, 400),
            Face("nosifer", "Nosifer", "nosifer", 400, 400),
            Face("orbit", "Orbit", "orbit", 400, 400),
            Face("passionone", "Passion One", "passionone", 400, 400),
            Face("pirataone", "Pirata One", "pirataone", 400, 400),
            Face("pixelifysans", "Pixelify Sans", "pixelifysans", 400, 700),
            Face("pressstart2p", "Press Start 2P", "pressstart2p", 400, 400),
            Face("righteous", "Righteous", "righteous", 400, 400),
            Face("rubikglitch", "Rubik Glitch", "rubikglitch", 400, 400),
            Face("rubikwetpaint", "Rubik Wet Paint", "rubikwetpaint", 400, 400),
            Face("russoone", "Russo One", "russoone", 400, 400),
            Face("rye", "Rye", "rye", 400, 400),
            Face("silkscreen", "Silkscreen", "silkscreen", 400, 400),
            Face("specialgothicexpandedone", "Special Gothic Expanded One", "specialgothicexpandedone", 400, 400),
            Face("uncialantiqua", "Uncial Antiqua", "uncialantiqua", 400, 400),
            Face("vt323", "VT323", "vt323", 400, 400)
        )
    )
    val all = kinds.flatMap { it.second }

    private val made = HashMap<String, Typeface>()
    /** Every typeface handed out here, so [dress] leaves words alone that already have the right one. */
    private val ours = HashSet<Typeface>()

    var regular: Typeface = Typeface.DEFAULT
        private set
    var light: Typeface = Typeface.DEFAULT
        private set
    var medium: Typeface = Typeface.DEFAULT
        private set
    /** The time of an alarm in the list: bold, but 85% of the boldest it would be. */
    var clock: Typeface = Typeface.DEFAULT
        private set
    var bold: Typeface = Typeface.DEFAULT_BOLD
        private set

    /** Some fonts' own numbers go up and down like letters; clock times need them level. */
    var figures: String? = null
        private set

    fun load(ctx: Context, prefs: Prefs) {
        val face = all.firstOrNull { it.key == prefs.font } ?: all[0]
        figures = if (face.file.isEmpty()) null else "lnum"
        val base = prefs.boldness.coerceIn(1, 9) * 100
        regular = of(ctx, face, base)
        light = of(ctx, face, base - 100)
        medium = of(ctx, face, base + 100)
        clock = of(ctx, face, ((base - 100) * 14 / 10).coerceIn(face.from, face.to) * 85 / 100)
        bold = of(ctx, face, base + 300)
        if (!prefs.customLook) {
            // The app's own look: halfway between regular and heavy.
            light = of(ctx, face, 400)
            regular = of(ctx, face, 500)
            medium = of(ctx, face, 550)
            clock = of(ctx, face, 500)
            bold = of(ctx, face, 600)
        }
    }

    fun of(ctx: Context, face: Face, weight: Int): Typeface {
        if (face.from == face.to && face.file.isNotEmpty()) return single(ctx, face, weight)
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

    /** A font that comes in one weight only: as it is, or thickened. */
    private fun single(ctx: Context, face: Face, weight: Int): Typeface {
        val thick = weight >= 600
        val t = made.getOrPut(face.key + if (thick) "+" else "") {
            val plain = try {
                Typeface.createFromAsset(ctx.applicationContext.assets, "fonts/${face.file}.ttf")
            } catch (_: Throwable) {
                Typeface.DEFAULT
            }
            if (thick) Typeface.create(plain, Typeface.BOLD) else plain
        }
        ours.add(t)
        return t
    }

    /** The size he picked, on top of the phone's own. Called before a screen is made. */
    fun size(act: android.app.Activity, base: Context) {
        val percent = Prefs(base).fontSize
        if (percent == 100) return
        // Only this one value is replaced; everything left empty keeps following the phone.
        val c = android.content.res.Configuration()
        c.fontScale = base.resources.configuration.fontScale * percent / 100f
        act.applyOverrideConfiguration(c)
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
