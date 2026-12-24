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
