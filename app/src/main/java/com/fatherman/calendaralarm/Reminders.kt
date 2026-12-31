package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A saved line he can drop into an alarm's typing puzzle. Starred ones are listed first. */
data class Reminder(val id: String, val text: String, val star: Boolean = false)

/** The saved reminders, and the lines an alarm carries. No screens here. */
object Reminders {
    fun all(ctx: Context): List<Reminder> {
        val out = ArrayList<Reminder>()
        val prefs = Prefs(ctx)
        try {
            val arr = JSONArray(prefs.remindersJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Reminder(o.getString("id"), o.getString("text"), o.optBoolean("star")))
            }
        } catch (_: Throwable) {
        }
        // Sentences he wrote for the old typing puzzle are saved reminders now.
        val old = prefs.oldSentences
        if (old.isNotEmpty()) {
            for (line in old) if (out.none { it.text == line }) out.add(Reminder(newId(), line))
            save(ctx, out)
            prefs.forgetOldSentences()
        }
        return out
    }

    fun newId() = UUID.randomUUID().toString().take(8)

    fun save(ctx: Context, list: List<Reminder>) {
        val arr = JSONArray()
        for (r in list) arr.put(JSONObject().put("id", r.id).put("text", r.text).put("star", r.star))
        Prefs(ctx).remindersJson = arr.toString()
    }

    private const val DOTS = "\u2022\u25E6\u25AA\u25AB\u2023\u25CF\u25CB\u25A0\u25A1\u2219\u2043\u27A4\u27A2\u2713\u2714\u2610\u2611\u00B7"
    private const val DASHES = "-*+\u2013\u2014"

    /**
     * A pasted list as single reminders: one for each line, and one for each bullet where a line has several. Bullets,
     * numbers and tick boxes before the words are left out. A dash within a line only parts it if the text is all one line.
     */
    fun fromText(text: String): List<String> {
        if (!Rich.has(text)) return split(text)
        val (words, how) = Rich.styles(text)
        return Rich.cut(words, how, split(words))
    }

    private fun split(text: String): List<String> {
        var lines = text.split(Regex("[\\r\\n\\u2028\\u2029]+")).map { it.trim() }.filter { it.isNotEmpty() }
        lines = lines.flatMap { it.split(Regex("[$DOTS]")) }.map { it.trim() }.filter { it.isNotEmpty() }
        lines.singleOrNull()?.let { one ->
            if (one[0] in DASHES) lines = one.split(Regex("(?:^|\\s+)" + Regex.escape(one[0].toString())))
            else if (Regex("^1[.)]\\s").containsMatchIn(one)) lines = one.split(Regex("(?:^|\\s+)\\d{1,2}[.)]\\s+"))
        }
        return lines.map { it.trim().trimStart(*DASHES.toCharArray(), ' ').replace(Regex("^(\\[[ xX]?]|\\d{1,2}[.)](?=\\s))\\s*"), "").trim() }
            .filter { Puzzles.normalize(it).isNotEmpty() }.distinct()
    }

    /** Builds up to 16 stored an alarm's reminders by id; now the words themselves are stored. */
    fun resolve(saved: List<Reminder>, entries: List<String>): List<String> {
        val byId = saved.associate { it.id to it.text }
        val oldId = Regex("[0-9a-f]{8}")
        return entries.mapNotNull { byId[it] ?: it.takeUnless { e -> oldId.matches(e) } }.distinct()
    }

    fun forAlarms(ctx: Context, alarms: List<Alarm>): List<String> {
        val entries = alarms.flatMap { it.read }
        return if (entries.isEmpty()) emptyList() else resolve(all(ctx), entries)
    }

    /** A list of lines as one string; lines may hold commas, so it is JSON. */
    fun encode(lines: List<String>): String = JSONArray().also { for (l in lines) it.put(l) }.toString()

    fun decode(saved: String): List<String> = if (saved.startsWith("[")) {
        try {
            val a = JSONArray(saved)
            (0 until a.length()).map { a.getString(it) }
        } catch (_: Throwable) {
            saved.split(',').filter { it.isNotEmpty() }
        }
    } else saved.split(',').filter { it.isNotEmpty() }
}
