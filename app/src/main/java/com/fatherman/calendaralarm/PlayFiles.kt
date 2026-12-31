package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One of his files for "Play after dismiss": a recording for the Echo to hear, or any sound. */
data class Music(val id: String, val name: String, val clip: Clip, val star: Boolean = false)

/** His files for "Play after dismiss". */
object PlayFiles {
    /** It could not be played, and why. */
    class Refused(words: String) : IllegalStateException(words)

    // The name from when this was only for the Echo; his files are kept under it.
    private fun sp(ctx: Context) = Storage.ctx(ctx).getSharedPreferences("alexa", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Music> = try {
        val a = JSONArray(sp(ctx).getString("music", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.filter { it.has("to") }
            .map { o -> Music(o.getString("id"), o.getString("name"), Clip(o.getInt("from"), o.getInt("to"), o.getInt("volume")), o.optBoolean("star")) }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun store(ctx: Context, list: List<Music>) {
        val a = JSONArray()
        for (m in list) a.put(JSONObject().put("id", m.id).put("name", m.name).put("from", m.clip.from).put("to", m.clip.to).put("volume", m.clip.volume).put("star", m.star))
        sp(ctx).edit().putString("music", a.toString()).apply()
    }

    /** Starred ones first, each part in the order he dragged it to. */
    fun files(ctx: Context) = all(ctx).sortedBy { !it.star }

    /** Keeps a new order of all files. */
    fun arrange(ctx: Context, files: List<Music>) = store(ctx, files + all(ctx).filter { m -> files.none { it.id == m.id } })

    /** Adds it, or replaces the one with the same id. */
    fun save(ctx: Context, m: Music) {
        val list = all(ctx)
        store(ctx, if (list.any { it.id == m.id }) list.map { if (it.id == m.id) m else it } else list + m)
    }

    fun delete(ctx: Context, id: String) {
        store(ctx, all(ctx).filter { it.id != id })
        Clips.delete(ctx, id)
    }

    fun why(t: Throwable): String = (t as? Refused)?.message ?: t.javaClass.simpleName
}
