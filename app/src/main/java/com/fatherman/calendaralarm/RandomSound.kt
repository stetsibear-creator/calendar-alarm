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
    fun ticked(key: String): List<String> = entries(key).map { it.key }

    /** A ticked sound of a notification, with how often it plays. A share of 0 is none given. */
    data class Entry(val key: String, val share: Int, val locked: Boolean = false)

    /** "key*share", and "!" after it when the share is locked; no file's name holds either mark. */
    fun entries(key: String): List<Entry> = if (!on(key)) emptyList() else key.removePrefix(MARK).split('/').filter { it.isNotEmpty() }.map {
        Entry(it.substringBefore('*'), it.substringAfter('*', "").removeSuffix("!").toIntOrNull() ?: 0, it.endsWith("!"))
    }

    fun shared(list: List<Entry>) = of(list.map { it.key + "*" + it.share + if (it.locked) "!" else "" })

    /** One of [list] by its share. */
    fun weighted(list: List<Pair<String, Int>>, r: Random = Random.Default): String {
        val total = list.sumOf { maxOf(1, it.second) }
        var n = if (total > 0) r.nextInt(total) else return ""
        for ((key, share) in list) {
            n -= maxOf(1, share)
            if (n < 0) return key
        }
        return ""
    }

    /** One of [ticked] that is still [there], and not [last] if there is another; "" is the usual sound. */
    fun choose(ticked: List<String>, last: String, r: Random = Random.Default, there: (String) -> Boolean): String {
        val left = ticked.distinct().filter(there)
        return left.filter { it != last }.ifEmpty { left }.randomOrNull(r) ?: ""
    }

    private fun there(ctx: Context, key: String) = (Sounds.builtins + Sounds.notices).any { it.key == key } || Sounds.fileFor(ctx, key) != null

    /** The ticked sounds that can still be played. */
    fun left(ctx: Context, key: String): List<String> = ticked(key).filter { there(ctx, it) }

    /** The sound to play now for [key], which is [key] itself unless it is random. */
    fun pick(ctx: Context, key: String): String {
        if (!on(key)) return key
        return try {
            val prefs = Prefs(ctx)
            val list = if (ticked(key) == listOf(SoundShare.DREAM)) SoundShare.dream(prefs) else entries(key).map { it.key to it.share }
            if (ticked(key) == listOf(SoundShare.DREAM) || list.any { it.second > 0 }) return weighted(list.filter { there(ctx, it.first) })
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
