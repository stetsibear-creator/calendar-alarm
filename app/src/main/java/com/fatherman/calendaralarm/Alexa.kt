package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * One way to start music on the Echo. With a [clip] it is his recording, played out loud for the Echo to hear.
 * Otherwise it is an Alexa routine: opening [url] starts it; the address works like a key, so it is never logged.
 */
data class Music(val id: String, val name: String, val url: String, val clip: Clip? = null, val star: Boolean = false)

/** Starts Alexa routines through the web address that a trigger service made for each. Alexa itself plays the music. */
object Alexa {
    /** The service answered, but not with yes. */
    class Refused(val code: Int, words: String) : IllegalStateException(words)

    /** Asks for an address and gives its answer: the code and the text. A test puts its own here. */
    internal var wire: (String) -> Pair<Int, String> = ::open

    private fun sp(ctx: Context) = Storage.ctx(ctx).getSharedPreferences("alexa", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Music> = try {
        val a = JSONArray(sp(ctx).getString("music", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> 
            Music(o.getString("id"), o.getString("name"), o.getString("url"),
                if (o.has("to")) Clip(o.getInt("from"), o.getInt("to"), o.getInt("volume")) else null, o.optBoolean("star"))
        } }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun store(ctx: Context, list: List<Music>) {
        val a = JSONArray()
        for (m in list) a.put(JSONObject().put("id", m.id).put("name", m.name).put("url", m.url).also {
            if (m.clip != null) it.put("from", m.clip.from).put("to", m.clip.to).put("volume", m.clip.volume).put("star", m.star)
        })
        sp(ctx).edit().putString("music", a.toString()).apply()
    }

    /** His files, starred ones first, each part in the order he dragged it to. */
    fun files(ctx: Context) = all(ctx).filter { it.clip != null }.sortedBy { !it.star }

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

    /** The web address in what he pasted, or null. Only safe ones: the address is a key. */
    fun address(pasted: String): String? {
        // Copy buttons often put a command or quote marks around the address, like curl 'https://...'
        val s = Regex("https://[^\\s'\"<>`]+", RegexOption.IGNORE_CASE).find(pasted)?.value ?: return null
        return try {
            when {
                !URL(s).host.contains('.') -> null
                // This service offers its answer in three forms; only this one says whether it worked.
                URL(s).host.endsWith("virtualsmarthome.xyz", true) -> s.replace(Regex("response=(html|xml)", RegexOption.IGNORE_CASE), "response=json")
                else -> s
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun open(url: String): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8_000
            c.readTimeout = 15_000
            c.setRequestProperty("User-Agent", "Clock for Android")
            c.setRequestProperty("Accept", "application/json, text/html;q=0.8")
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use {
                val part = CharArray(4_000)
                val n = it.read(part)
                if (n > 0) String(part, 0, n) else ""
            } ?: ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    /** Some services answer 200 and only say in the text that it did not work. */
    internal fun saysNo(text: String): Boolean {
        val t = text.lowercase()
        return Regex("\"(success|ok)\"\\s*:\\s*false").containsMatchIn(t) ||
            Regex("\"(triggeractivationstatus|status)\"\\s*:\\s*\"(error|failed|failure)\"").containsMatchIn(t)
    }

    /** Asks once. Not on the main thread. */
    fun start(m: Music) {
        val (code, text) = try {
            wire(m.url)
        } catch (_: SocketTimeoutException) {
            throw java.io.IOException("No answer")
        }
        if (code !in 200..299) throw Refused(code, when (code) {
            401, 403, 404, 410 -> "The web address of \"${m.name}\" is not accepted"
            429 -> "Too many starts this month or in a short time"
            else -> "The trigger service has a problem ($code)"
        })
        if (saysNo(text)) throw Refused(400, "The trigger service said no to \"${m.name}\"")
    }

    fun why(t: Throwable): String = when (t) {
        is Refused -> t.message ?: "Not accepted"
        is java.io.IOException -> "No internet, or no answer"
        else -> t.javaClass.simpleName
    }
}
