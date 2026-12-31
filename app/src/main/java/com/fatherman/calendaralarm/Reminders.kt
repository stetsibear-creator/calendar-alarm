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
     * numbers and tick boxes before the words are left out, and so are headings. "-Name" at the end stays with its words.
     */
    fun fromText(text: String): List<String> {
        val (words, how) = Rich.styles(text)
        val lines = if (Rich.has(text)) Rich.cut(words, how, split(words)) else split(text)
        // The same words twice are one reminder, with its styles if either has them.
        return merge(emptyList(), lines, { it }) { _, new -> new }
    }

    /** How many lines of [text] are no reminders. */
    fun leftOut(text: String): Int = plain(Rich.clean(text)).let { it.size - kept(it).size }

    private val outline = Regex("^\\d{1,3}(?:\\.\\d{1,3})+\\.?(?=\\s)")
    private val bullet = Regex("^[-*+$DOTS\u2013\u2014]\\s")
    private val heading = Regex("^#{1,6}\\s")

    /** "6.1.3.7", but not "1.5 cups": two numbers are only a place in an outline before a capital or among many. */
    private fun place(line: String, many: Boolean): String? {
        val m = outline.find(line) ?: return null
        val rest = line.substring(m.range.last + 1)
        return m.value.takeIf { many || m.value.count { it == '.' } > 1 || rest.firstOrNull { it.isLetterOrDigit() }?.isUpperCase() == true }?.trimEnd('.')
    }

    private fun bare(line: String) = line.replace(bullet, "").trim()

    private fun plain(text: String) = text.split(Regex("[\\r\\n\\u2028\\u2029]+")).map { it.trim() }.filter { Puzzles.normalize(it).isNotEmpty() }

    /** Without headings. In a numbered outline only bullets are reminders; without bullets, what has parts of its own is a heading. */
    private fun kept(all: List<String>): List<String> {
        val lines = all.filter { !heading.containsMatchIn(it) }
        val many = lines.count { outline.containsMatchIn(bare(it)) } >= 5
        val places = lines.map { place(bare(it), many) }
        if (places.count { it != null } < 3) return lines
        if (lines.count { bullet.containsMatchIn(it) } >= 3) return lines.filter { bullet.containsMatchIn(it) }
        return lines.filterIndexed { i, _ ->
            val here = places[i] ?: return@filterIndexed false
            val next = places.drop(i + 1).firstOrNull { it != null }
            !here.endsWith(".0") && next?.startsWith("$here.") != true
        }
    }

    private fun split(text: String): List<String> {
        var lines = kept(plain(text))
        lines = lines.flatMap { it.split(Regex("[$DOTS]")) }.map { it.trim() }.filter { it.isNotEmpty() }
        lines.singleOrNull()?.let { one ->
            val sign = Regex.escape(one[0].toString())
            if (one[0] in DASHES) lines = one.split(Regex(if (bullet.containsMatchIn(one)) "(?:^|\\s+)$sign\\s" else "^$sign|(?<![.!?\"'\u201D\u2019])\\s+$sign"))
            else if (Regex("^1[.)]\\s").containsMatchIn(one)) lines = one.split(Regex("(?:^|\\s+)\\d{1,2}[.)]\\s+"))
        }
        val many = lines.count { outline.containsMatchIn(bare(it)) } >= 5
        return lines.map { l ->
            val words = l.trim().trimStart(*DASHES.toCharArray(), ' ')
            words.drop(place(words, many)?.let { p -> p.length + if (words.startsWith("$p.")) 1 else 0 } ?: 0).trim()
                .replace(Regex("^(#{1,6}(?=\\s)|\\[[ xX]?]|\\d{1,2}[.)](?=\\s))\\s*"), "").trim()
        }.filter { Puzzles.normalize(it).isNotEmpty() }
    }

    /** [old] with the lines of [new] it does not have yet, going by the words. One that brings styles gives them to the one that is there. */
    private fun <T> merge(old: List<T>, new: List<String>, words: (T) -> String, make: (T?, String) -> T): List<T> {
        val out = ArrayList(old)
        val at = HashMap<String, Int>()
        out.forEachIndexed { i, x -> at.putIfAbsent(Puzzles.normalize(words(x)), i) }
        for (line in new) {
            val key = Puzzles.normalize(line)
            if (key.isEmpty()) continue
            val i = at[key]
            if (i == null) {
                at[key] = out.size
                out.add(make(null, line))
            } else if (Rich.has(line) && line != words(out[i]) && (old.isNotEmpty() || !Rich.has(words(out[i])))) out[i] = make(out[i], line)
        }
        return out
    }

    fun mergeLines(old: List<String>, new: List<String>) = merge(old, new, { it }) { _, line -> line }

    fun mergeSaved(old: List<Reminder>, new: List<String>) = merge(old, new, { it.text }) { was, line -> was?.copy(text = line) ?: Reminder(newId(), line) }

    /** A list as the paste box shows it: a bullet before each one and an empty line between them. */
    fun spaced(lines: List<String>) = lines.joinToString("\n\n") { "\u2022 $it" }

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
