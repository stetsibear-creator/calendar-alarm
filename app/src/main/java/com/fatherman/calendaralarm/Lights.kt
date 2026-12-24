package com.fatherman.calendaralarm

/** One bulb in a scene. [mode] is "color", "white", "off" or "" for leave it alone. No Android code. */
data class Bulb(
    val sku: String, val device: String, val name: String,
    val mode: String = "", val color: Int = 0xFF9329, val kelvin: Int = 2700, val brightness: Int = 100
)

data class LightScene(val id: String, val name: String, val fadeMinutes: Int = 0, val bulbs: List<Bulb> = emptyList())

object Fade {
    class Step(val atMs: Long, val brightness: Int)

    /** Brightness steps after the start at 1%. At least 5 s apart, at most 60, so Govee's limits are not hit. */
    fun steps(target: Int, seconds: Int): List<Step> {
        if (seconds <= 0 || target <= 1) return listOf(Step(0, target.coerceIn(1, 100)))
        val n = minOf(target - 1, seconds / 5, 60).coerceAtLeast(1)
        return (1..n).map { Step(seconds * 1000L * it / n, 1 + (target - 1) * it / n) }
    }
}
