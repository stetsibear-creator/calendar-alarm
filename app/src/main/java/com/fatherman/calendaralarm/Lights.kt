package com.fatherman.calendaralarm

/** One bulb in a scene. [mode] is "color", "white", "off" or "" for leave it alone. No Android code. */
data class Bulb(
    val sku: String, val device: String, val name: String,
    val mode: String = "", val color: Int = 0xFF9329, val kelvin: Int = 2700, val brightness: Int = 100
)

data class LightScene(val id: String, val name: String, val fadeMinutes: Int = 0, val bulbs: List<Bulb> = emptyList())

/** What a bulb is doing now. [rgb] is null when Govee does not say. */
data class BulbState(val on: Boolean, val brightness: Int, val rgb: Int?)

/** When the lights of an alarm change. No Android code. */
object LightTimes {
    /** One change: from [start] on, done at [end]. [key] tells it from the others. */
    data class Change(val key: String, val scene: String, val start: Long, val end: Long)

    /** The change [a] makes by the clock, or null if it only follows the ringing or the dismissing. [seconds] is how long it takes. */
    fun change(a: Alarm, r: Ring, seconds: Int): Change? {
        if (a.quiet || r.scene.isEmpty()) return null
        val end = a.fireAt + when (r.lightWhen) {
            Ring.LIGHTS_END -> 0L
            Ring.LIGHTS_LATER -> r.lightEnd * AlarmLogic.MINUTE
            else -> return null
        }
        return Change(a.id + "@" + a.fireAt, r.scene, end - seconds * 1000L, end)
    }

    /** True the first time an alarm rings, not when it was snoozed, put off or asked "Are you up?". */
    fun fresh(a: Alarm) = a.snoozeCount == 0 && a.upAt == 0L && a.label !in AlarmLogic.NOT_YET && !a.id.startsWith("nag:")
}

object Fade {
    class Step(val atMs: Long, val brightness: Int, val part: Float)

    /** Govee allows 10 commands a minute for each bulb. A color change costs two commands a step. */
    const val GAP = 8
    const val COLOR_GAP = 15

    /**
     * Steps from [from] to [target], up or down, over [seconds], that look even: an eye sees the first few percent as a big change
     * and the last forty as nearly none, so equal percents look finished long before the end. None when nothing changes.
     */
    fun steps(from: Int, target: Int, seconds: Int, color: Boolean = false, gap: Int = if (color) COLOR_GAP else GAP): List<Step> {
        if (seconds <= 0) return listOf(Step(0, target, 1f))
        if (!color && from == target) return emptyList()
        val n = (seconds / gap).coerceIn(1, 60)
        var last = from
        return (1..n).mapNotNull {
            val now = level(from, target, it.toFloat() / n)
            // Nothing to send while the number stays the same.
            if (!color && now == last && it < n) null else Step(seconds * 1000L * it / n, now, it.toFloat() / n).also { last = now }
        }
    }

    /** The brightness once [part] (0 to 1) of the change is over. */
    fun level(from: Int, target: Int, part: Float): Int {
        if (part >= 1f) return target
        val a = Math.pow(from / 100.0, 1 / EYE)
        val b = Math.pow(target / 100.0, 1 / EYE)
        return Math.round(100 * Math.pow(a + (b - a) * maxOf(part, 0f), EYE)).toInt().coerceIn(1, 100)
    }

    /** Like [level] with everything in between, for bulbs that take as many commands as it needs. */
    fun fine(from: Float, target: Float, part: Float): Float {
        if (part >= 1f) return target
        val a = Math.pow(from / 100.0, 1 / EYE)
        val b = Math.pow(target / 100.0, 1 / EYE)
        return (100 * Math.pow(a + (b - a) * maxOf(part, 0f), EYE)).toFloat()
    }

    /**
     * The part of the change to show now: [due] by the clock, but after a gap no more than two and a half times the usual speed,
     * so a bulb that was lost catches up gently instead of jumping.
     */
    fun ease(shown: Float, due: Float, passMs: Long, totalMs: Long): Float =
        minOf(due, shown + 2.5f * passMs.coerceIn(0L, 1_000L) / totalMs)

    /** As dark as a colored bulb can be made, in percent. */
    const val DARKEST = 0.2f

    /**
     * From 1 to 2 percent is twice the light. So below [HOLD] a colored bulb stays at that brightness and its color gets darker
     * instead, which has far smaller steps. Gives the brightness and how much of the color is left.
     */
    fun split(level: Float): Pair<Int, Float> = if (level >= HOLD) Math.round(level) to 1f else HOLD to level / HOLD
    const val HOLD = 15

    fun darker(rgb: Int, share: Float) = mix(0, rgb, share.coerceIn(0f, 1f))
    fun strongest(rgb: Int) = maxOf(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255)

    /** Seconds between steps over the internet, so that a change of a minute or less, [used] commands included, stays under the limit. */
    fun gap(seconds: Int, color: Boolean, used: Int): Int {
        val usual = if (color) COLOR_GAP else GAP
        if (seconds > 60) return usual
        val steps = maxOf(1, (9 - used) / if (color) 2 else 1)
        return maxOf(usual, (seconds + steps - 1) / steps)
    }

    private const val EYE = 2.2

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
