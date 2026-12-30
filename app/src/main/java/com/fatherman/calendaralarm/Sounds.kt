package com.fatherman.calendaralarm

import android.content.Context
import java.io.File

object Sounds {
    class Builtin(val key: String, val label: String, val resId: Int)

    val builtins: List<Builtin> = listOf(
        Builtin("soft_chimes", "Soft Chimes", R.raw.soft_chimes),
        Builtin("morning_marimba", "Morning Marimba", R.raw.morning_marimba),
        Builtin("gentle_pulse", "Gentle Pulse", R.raw.gentle_pulse),
        Builtin("sunrise_bells", "Sunrise Bells", R.raw.sunrise_bells),
        Builtin("calm_kalimba", "Calm Kalimba", R.raw.calm_kalimba)
    )

    /** The short sounds of notifications, none longer than [NOTICE_MS]. */
    val notices: List<Builtin> = listOf(
        Builtin("n_chime", "Chime", R.raw.n_chime),
        Builtin("n_ding", "Ding", R.raw.n_ding),
        Builtin("n_double_ding", "Double Ding", R.raw.n_double_ding),
        Builtin("n_marimba", "Marimba", R.raw.n_marimba),
        Builtin("n_kalimba", "Kalimba", R.raw.n_kalimba),
        Builtin("n_drop", "Water Drop", R.raw.n_drop),
        Builtin("n_pop", "Pop", R.raw.n_pop),
        Builtin("n_glass", "Glass", R.raw.n_glass),
        Builtin("n_harp", "Harp", R.raw.n_harp),
        Builtin("n_wood", "Wood Block", R.raw.n_wood),
        Builtin("n_rise", "Rising", R.raw.n_rise),
        Builtin("n_fall", "Falling", R.raw.n_fall),
        Builtin("n_cue_a", "Harp tune, up and down", R.raw.n_cue_a),
        Builtin("n_cue_b", "Harp tune, falling", R.raw.n_cue_b),
        Builtin("n_bowl_low", "Singing Bowl, big low", R.raw.n_bowl_low),
        Builtin("n_bowl_mid", "Singing Bowl, Nepalese", R.raw.n_bowl_mid),
        Builtin("n_bowl_high", "Singing Bowl, small high", R.raw.n_bowl_high),
        Builtin("n_bowl_crystal", "Crystal Bowl", R.raw.n_bowl_crystal),
        Builtin("n_bowl_stick", "Singing Bowl, stick tap", R.raw.n_bowl_stick),
        Builtin("n_bowl_deep", "Singing Bowl, deep", R.raw.n_bowl_deep),
        Builtin("n_bowl_deeper", "Singing Bowl, deepest", R.raw.n_bowl_deeper),
        Builtin("n_bowl_ring", "Singing Bowl, clear ring", R.raw.n_bowl_ring),
        Builtin("n_bowl_ring2", "Singing Bowl, side strike", R.raw.n_bowl_ring2),
        Builtin("n_rc1", "Bright chime", R.raw.n_rc1),
        Builtin("n_rc2", "Glass ping", R.raw.n_rc2),
        Builtin("n_rc3", "Soft double tap", R.raw.n_rc3),
        Builtin("n_rc4", "Sparkle", R.raw.n_rc4),
        Builtin("n_rc5", "Coming closer", R.raw.n_rc5),
        Builtin("n_rc6", "Rising hum", R.raw.n_rc6),
        Builtin("n_rc7", "Uneven taps", R.raw.n_rc7),
        Builtin("n_rc8", "Question", R.raw.n_rc8),
        Builtin("n_rc9", "Far bird", R.raw.n_rc9),
        Builtin("n_rc10", "Uneven drops", R.raw.n_rc10),
        Builtin("n_rc11", "Bending bell", R.raw.n_rc11),
        Builtin("n_rc12", "Unfinished tune", R.raw.n_rc12),
        Builtin("n_rc13", "Whoosh and ping", R.raw.n_rc13),
        Builtin("n_rc14", "Slow wobble", R.raw.n_rc14)
    )

    /** A notification is never heard for longer than this. */
    const val NOTICE_MS = 6_000L

    /** What a notification set to [key] plays: one of [notices] or a file imported for notifications, never an alarm's sound. */
    fun notice(context: Context, key: String): String =
        if (notices.any { it.key == key } || key.startsWith(NOTE) && fileFor(context, key) != null || key == DRAFT) key else notices[0].key

    /** Where the sound imported with builds 1-6 lives. Still works as key "custom". */
    fun customFile(context: Context): File = File(Storage.ctx(context).filesDir, "custom_sound")

    fun hasCustom(context: Context): Boolean = customFile(context).let { it.exists() && it.length() > 0 }

    /** Imported sounds. Files are named "<time>~<original name>". */
    fun dir(context: Context): File = File(Storage.ctx(context).filesDir, "sounds").apply { mkdirs() }

    /** Sounds imported for notifications, kept apart from the alarm ones. */
    const val NOTE = "note:"
    /** A cut that is only tried out so far. */
    const val DRAFT = "draft"
    fun noticeDir(context: Context): File = File(Storage.ctx(context).filesDir, "notice_sounds").apply { mkdirs() }

    fun noticeImports(context: Context): List<String> =
        noticeDir(context).listFiles()?.filter { it.length() > 0 }?.map { NOTE + it.name }?.sorted() ?: emptyList()

    fun imported(context: Context): List<String> =
        (if (hasCustom(context)) listOf("custom") else emptyList()) +
            (dir(context).listFiles()?.filter { it.length() > 0 }?.map { "file:" + it.name }?.sorted() ?: emptyList())

    /** Every sound in the one order used all over the app: starred first, each part in the order he dragged it to. */
    fun ordered(context: Context, chime: Boolean = false): List<String> {
        val prefs = Prefs(context)
        val stars = prefs.favoriteSounds
        val order = prefs.soundOrder
        fun place(key: String) = order.indexOf(key).let { if (it < 0) Int.MAX_VALUE else it }
        return (if (chime) notices.map { it.key } + noticeImports(context) else builtins.map { it.key } + imported(context)).sortedWith(compareBy({ it !in stars }, { place(it) }))
    }

    fun fileFor(context: Context, key: String): File? = when {
        key == "custom" -> customFile(context)
        key == DRAFT -> Clips.draft(context)
        key.startsWith("file:") -> File(dir(context), key.removePrefix("file:"))
        key.startsWith(NOTE) -> File(noticeDir(context), key.removePrefix(NOTE))
        else -> null
    }?.takeIf { it.exists() && it.length() > 0 }

    /** The sound of an alarm that has none. */
    const val OFF = "off"

    /** The sound that really plays for [key]: the usual one for "" and for a file that was deleted since. */
    fun played(context: Context, prefs: Prefs, key: String): String =
        if (key == OFF) OFF else listOf(key, prefs.soundKey).firstOrNull { k -> builtins.any { it.key == k } || fileFor(context, k) != null } ?: builtins[0].key

    fun builtinFor(key: String): Builtin = (builtins + notices).firstOrNull { it.key == key } ?: builtins[0]

    /** A file's name without its ending, like ".mp3". */
    fun plain(file: String): String =
        file.replace(Regex("\\.(mp3|mp4|m4a|m4v|wav|ogg|oga|opus|aac|flac|amr|3gp|webm|mkv|mov)$", RegexOption.IGNORE_CASE), "").ifBlank { file }

    fun label(context: Context, prefs: Prefs, key: String): String = when {
        key == OFF -> "Off"
        prefs.soundName(key).isNotEmpty() -> prefs.soundName(key)
        key == "custom" -> plain(prefs.customSoundName ?: "my sound")
        key.startsWith("file:") || key.startsWith(NOTE) -> plain(key.substringAfter('~'))
        else -> builtinFor(key).label
    }
}
