package com.fatherman.calendaralarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One line he can attach to any alarm, to be read before the alarm turns off. */
data class Reminder(val id: String, val text: String, val category: String) {
    companion object {
        const val TODO = "todo"
        const val MIND = "mind"
        val categories = listOf(TODO to "To do", MIND to "Keep in mind")
    }
}

/** The saved list of reminders, and the words that prove one set was read. No screens here. */
object Reminders {
    fun all(ctx: Context): List<Reminder> {
        val out = ArrayList<Reminder>()
        try {
            val arr = JSONArray(Prefs(ctx).remindersJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Reminder(o.getString("id"), o.getString("text"), o.optString("category", Reminder.TODO)))
            }
        } catch (_: Throwable) {
        }
        return out
    }

    fun save(ctx: Context, list: List<Reminder>) {
        val arr = JSONArray()
        for (r in list) arr.put(JSONObject().put("id", r.id).put("text", r.text).put("category", r.category))
        Prefs(ctx).remindersJson = arr.toString()
    }

    /** The chosen reminders that still exist, To do first, in the saved order. */
    fun pick(all: List<Reminder>, ids: Collection<String>): List<Reminder> {
        val wanted = ids.toHashSet()
        return Reminder.categories.flatMap { (key, _) -> all.filter { it.category == key && it.id in wanted } }
    }

    fun forAlarms(ctx: Context, alarms: List<Alarm>): List<Reminder> {
        val ids = alarms.flatMap { it.read }
        return if (ids.isEmpty()) emptyList() else pick(all(ctx), ids)
    }

    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { Puzzles.normalize(it).isNotEmpty() }

    /** The first word of the first bullet and the last word of the last one. */
    fun keyWords(list: List<Reminder>): Pair<String, String> =
        (list.firstOrNull()?.let { words(it.text).firstOrNull() } ?: "") to
            (list.lastOrNull()?.let { words(it.text).lastOrNull() } ?: "")

    fun matches(typed: String, word: String): Boolean = Puzzles.normalize(typed) == Puzzles.normalize(word)
}
