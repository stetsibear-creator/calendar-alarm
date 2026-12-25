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

    /** Where the sound imported with builds 1-6 lives. Still works as key "custom". */
    fun customFile(context: Context): File = File(Storage.ctx(context).filesDir, "custom_sound")

    fun hasCustom(context: Context): Boolean = customFile(context).let { it.exists() && it.length() > 0 }

    /** Imported sounds. Files are named "<time>~<original name>". */
    fun dir(context: Context): File = File(Storage.ctx(context).filesDir, "sounds").apply { mkdirs() }

    fun imported(context: Context): List<String> =
        (if (hasCustom(context)) listOf("custom") else emptyList()) +
            (dir(context).listFiles()?.filter { it.length() > 0 }?.map { "file:" + it.name }?.sorted() ?: emptyList())

    /** Every sound in the one order used all over the app: starred first, each part in the order he dragged it to. */
    fun ordered(context: Context): List<String> {
        val prefs = Prefs(context)
        val stars = prefs.favoriteSounds
        val order = prefs.soundOrder
        fun place(key: String) = order.indexOf(key).let { if (it < 0) Int.MAX_VALUE else it }
        return (builtins.map { it.key } + imported(context)).sortedWith(compareBy({ it !in stars }, { place(it) }))
    }

    fun fileFor(context: Context, key: String): File? = when {
        key == "custom" -> customFile(context)
        key.startsWith("file:") -> File(dir(context), key.removePrefix("file:"))
        else -> null
    }?.takeIf { it.exists() && it.length() > 0 }

    /** The sound that really plays for [key]: the usual one for "" and for a file that was deleted since. */
    fun played(context: Context, prefs: Prefs, key: String): String =
        listOf(key, prefs.soundKey).firstOrNull { k -> builtins.any { it.key == k } || fileFor(context, k) != null } ?: builtins[0].key

    fun builtinFor(key: String): Builtin = builtins.firstOrNull { it.key == key } ?: builtins[0]

    /** A file's name without its ending, like ".mp3". */
    fun plain(file: String): String =
        file.replace(Regex("\\.(mp3|mp4|m4a|m4v|wav|ogg|oga|opus|aac|flac|amr|3gp|webm|mkv|mov)$", RegexOption.IGNORE_CASE), "").ifBlank { file }

    fun label(context: Context, prefs: Prefs, key: String): String = when {
        prefs.soundName(key).isNotEmpty() -> prefs.soundName(key)
        key == "custom" -> plain(prefs.customSoundName ?: "my sound")
        key.startsWith("file:") -> plain(key.substringAfter('~'))
        else -> builtinFor(key).label
    }
}
