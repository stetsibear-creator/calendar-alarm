package com.fatherman.calendaralarm

/** One bulb in a scene. [mode] is "color", "white", "off" or "" for leave it alone. No Android code. */
data class Bulb(
    val sku: String, val device: String, val name: String,
    val mode: String = "", val color: Int = 0xFF9329, val kelvin: Int = 2700, val brightness: Int = 100
)

data class LightScene(val id: String, val name: String, val fadeMinutes: Int = 0, val bulbs: List<Bulb> = emptyList())

/** What a bulb is doing now. [rgb] is null when Govee does not say. */
data class BulbState(val on: Boolean, val brightness: Int, val rgb: Int?)

object Fade {
    class Step(val atMs: Long, val brightness: Int, val part: Float)

    /** Govee allows 10 commands a minute for each bulb. A color change costs two commands a step. */
    const val GAP = 8
    const val COLOR_GAP = 15

    /** Even steps from [from] to [target], up or down, over [seconds]. None when nothing changes. */
    fun steps(from: Int, target: Int, seconds: Int, color: Boolean = false): List<Step> {
        if (seconds <= 0) return listOf(Step(0, target, 1f))
        var n = (seconds / if (color) COLOR_GAP else GAP).coerceIn(1, 60)
        if (!color) n = minOf(n, kotlin.math.abs(target - from))
        return (1..n).map { Step(seconds * 1000L * it / n, from + (target - from) * it / n, it.toFloat() / n) }
    }

    fun mix(a: Int, b: Int, part: Float): Int {
        var out = 0
        for (shift in intArrayOf(16, 8, 0)) {
            val x = a shr shift and 255
            val y = b shr shift and 255
            out = out or ((x + (y - x) * part).toInt() shl shift)
        }
        return out
    }

    /** Far enough apart to be seen. */
    fun differs(a: Int, b: Int) = intArrayOf(16, 8, 0).sumOf { kotlin.math.abs((a shr it and 255) - (b shr it and 255)) } > 24

    /** Roughly the color of white light at [kelvin], so white and color can blend. */
    fun white(kelvin: Int): Int {
        val t = kelvin.coerceIn(1000, 12000) / 100.0
        val r = if (t <= 66) 255.0 else 329.7 * Math.pow(t - 60, -0.1332)
        val g = if (t <= 66) 99.47 * kotlin.math.ln(t) - 161.12 else 288.12 * Math.pow(t - 60, -0.0755)
        val b = if (t >= 66) 255.0 else if (t <= 19) 0.0 else 138.52 * kotlin.math.ln(t - 10) - 305.04
        fun c(v: Double) = v.toInt().coerceIn(0, 255)
        return (c(r) shl 16) or (c(g) shl 8) or c(b)
    }
}
