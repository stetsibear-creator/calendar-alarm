package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONObject
import kotlin.random.Random

/**
 * "Random" as the sound of an alarm: "random:" and the keys of the ticked sounds with "/" between them, which no
 * file's name can hold. It takes the place of one sound's key, so everything that copies or saves a [Ring] keeps it.
 */
object RandomSound {
    private const val MARK = "random:"
    /** So many different sets of ticks are remembered with what they played last. */
    private const val MOST = 30

    fun on(key: String) = key.startsWith(MARK)
    fun of(ticked: List<String>) = MARK + ticked.joinToString("/")
    fun ticked(key: String): List<String> = if (on(key)) key.removePrefix(MARK).split('/').filter { it.isNotEmpty() } else emptyList()

    /** One of [ticked] that is still [there], and not [last] if there is another; "" is the usual sound. */
    fun choose(ticked: List<String>, last: String, r: Random = Random.Default, there: (String) -> Boolean): String {
        val left = ticked.distinct().filter(there)
        return left.filter { it != last }.ifEmpty { left }.randomOrNull(r) ?: ""
    }

    private fun there(ctx: Context, key: String) = Sounds.builtins.any { it.key == key } || Sounds.fileFor(ctx, key) != null

    /** The ticked sounds that can still be played. */
    fun left(ctx: Context, key: String): List<String> = ticked(key).filter { there(ctx, it) }

    /** The sound to play now for [key], which is [key] itself unless it is random. */
    fun pick(ctx: Context, key: String): String {
        if (!on(key)) return key
        return try {
            val prefs = Prefs(ctx)
            val played = try {
                JSONObject(prefs.randomLast)
            } catch (_: Throwable) {
                JSONObject()
            }
            val now = choose(ticked(key), played.optString(key)) { there(ctx, it) }
            // Put in anew, it is the youngest.
            played.remove(key)
            for (old in played.keys().asSequence().toList().dropLast(MOST - 1)) played.remove(old)
            prefs.randomLast = played.put(key, now).toString()
            now
        } catch (_: Throwable) {
            ""
        }
    }
}
