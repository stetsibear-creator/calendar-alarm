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

    /** Every sound in the one order used all over the app: starred first. */
    fun ordered(context: Context): List<String> {
        val stars = Prefs(context).favoriteSounds
        return (builtins.map { it.key } + imported(context)).sortedBy { it !in stars }
    }

    fun fileFor(context: Context, key: String): File? = when {
        key == "custom" -> customFile(context)
        key.startsWith("file:") -> File(dir(context), key.removePrefix("file:"))
        else -> null
    }?.takeIf { it.exists() && it.length() > 0 }

    fun builtinFor(key: String): Builtin = builtins.firstOrNull { it.key == key } ?: builtins[0]

    fun label(context: Context, prefs: Prefs, key: String): String = when {
        key == "custom" -> prefs.customSoundName ?: "my sound"
        key.startsWith("file:") -> key.substringAfter('~')
        else -> builtinFor(key).label
    }
}
