package com.fatherman.calendaralarm

import org.json.JSONObject

/**
 * Regular alarm settings he added to calendar alarms, for a whole event or one reminder of it.
 * Kept by event and distance from its start, so they survive the event being moved.
 */
object CalendarExtras {
    data class Extra(val ring: Ring? = null, val puzzle: String = "", val read: List<String> = emptyList())

    /** An alarm id starts with the event's own id. */
    fun eventKey(a: Alarm): String = a.id.substringBefore('_')

    /** The id ends with the first ring time, which "remind me later" does not change. */
    fun reminderKey(a: Alarm): String =
        eventKey(a) + "|" + (a.eventStart - (a.id.substringAfterLast('_').toLongOrNull() ?: a.fireAt)) / AlarmLogic.MINUTE

    private fun load(prefs: Prefs): JSONObject = try {
        JSONObject(prefs.calendarExtras.ifEmpty { "{}" })
    } catch (_: Throwable) {
        JSONObject()
    }

    private fun parse(o: JSONObject?): Extra? = if (o == null) null else Extra(
        RingJson.read(o.optJSONObject("ring")), o.optString("puzzle"),
        o.optString("read").split(',').filter { it.isNotEmpty() }
    )

    fun get(prefs: Prefs, key: String): Extra? = parse(load(prefs).optJSONObject(key))

    /** Saves [e], or removes it if null. Settings for a whole event replace those of its single reminders. */
    fun put(prefs: Prefs, key: String, e: Extra?) {
        val all = load(prefs)
        if ('|' !in key) for (k in all.keys().asSequence().toList()) if (k.startsWith("$key|")) all.remove(k)
        if (e == null) all.remove(key) else {
            val o = JSONObject().put("puzzle", e.puzzle).put("read", e.read.joinToString(","))
            if (e.ring != null) o.put("ring", RingJson.write(e.ring))
            all.put(key, o)
        }
        prefs.calendarExtras = all.toString()
    }

    fun apply(prefs: Prefs, list: List<Alarm>): List<Alarm> {
        val all = load(prefs)
        if (all.length() == 0) return list
        return list.map { a ->
            val e = parse(all.optJSONObject(reminderKey(a)) ?: all.optJSONObject(eventKey(a)))
            if (e == null) a else a.copy(ring = e.ring, puzzle = e.puzzle, read = e.read)
        }
    }
}
