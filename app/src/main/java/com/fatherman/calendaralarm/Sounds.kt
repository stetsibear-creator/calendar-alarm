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

    fun customFile(context: Context): File = File(Storage.ctx(context).filesDir, "custom_sound")

    fun hasCustom(context: Context): Boolean = customFile(context).let { it.exists() && it.length() > 0 }

    fun builtinFor(key: String): Builtin = builtins.firstOrNull { it.key == key } ?: builtins[0]

    fun labelFor(context: Context, prefs: Prefs): String {
        return if (prefs.soundKey == "custom" && hasCustom(context)) {
            "Imported: " + (prefs.customSoundName ?: "my sound")
        } else {
            builtinFor(prefs.soundKey).label
        }
    }
}
