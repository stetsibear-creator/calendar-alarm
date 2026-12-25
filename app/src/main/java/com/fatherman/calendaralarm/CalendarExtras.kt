package com.fatherman.calendaralarm

import org.json.JSONObject

/**
 * Regular alarm settings he added to calendar alarms, for a whole event or one reminder of it.
 *
 * "7" is event 7 and "7|10" its reminder 10 minutes before; for an event that repeats these count for every date.
 * "7@1700000000000" and "7@1700000000000|10" are the same for the one date that starts then, and come first.
 * A single date he moved in Google Calendar is an event of its own there; [Prefs.calendarRepeats] knows what it belongs to.
 */
object CalendarExtras {
    data class Extra(val ring: Ring? = null, val puzzle: String = "", val read: List<String> = emptyList())

    /** An alarm id is event, start and first ring time, which "remind me later" does not change. */
    private fun event(a: Alarm) = a.id.substringBefore('_')
    private fun date(a: Alarm) = event(a) + "@" + a.id.substringAfter('_').substringBefore('_')
    private fun before(a: Alarm) = "|" + (a.eventStart - (a.id.substringAfterLast('_').toLongOrNull() ?: a.fireAt)) / AlarmLogic.MINUTE

    private fun read(s: String): JSONObject = try {
        JSONObject(s.ifEmpty { "{}" })
    } catch (_: Throwable) {
        JSONObject()
    }

    private fun load(prefs: Prefs) = read(prefs.calendarExtras)

    /** Every event that repeats, or is one changed date of such an event, with the event all its dates belong to. */
    private fun series(prefs: Prefs): Map<String, String> = read(prefs.calendarRepeats).let { o -> o.keys().asSequence().associateWith { o.optString(it) } }

    fun keepSeries(prefs: Prefs, all: Map<String, String>) {
        prefs.calendarRepeats = JSONObject(all).toString()
    }

    fun repeats(prefs: Prefs, a: Alarm) = event(a) in series(prefs)

    private fun parse(o: JSONObject?): Extra? = if (o == null) null else Extra(
        RingJson.read(o.optJSONObject("ring")), o.optString("puzzle"),
        Reminders.decode(o.optString("read"))
    )

    private fun JSONObject.set(key: String, e: Extra?) {
        if (e == null) remove(key) else {
            val o = JSONObject().put("puzzle", e.puzzle).put("read", Reminders.encode(e.read))
            if (e.ring != null) o.put("ring", RingJson.write(e.ring))
            put(key, o)
        }
    }

    /** Where settings for the whole event of [a] can stand, the most particular first. */
    private fun wholes(all: Map<String, String>, a: Alarm) = listOf(date(a), event(a), all[event(a)] ?: event(a)).distinct()

    private fun JSONObject.first(keys: List<String>) = parse(keys.firstNotNullOfOrNull { optJSONObject(it) })

    /** The settings the whole event of [a] has, or only this [reminder] of it; null if it follows what is above it. */
    fun own(prefs: Prefs, a: Alarm, reminder: Boolean): Extra? =
        load(prefs).first(wholes(series(prefs), a).map { if (reminder) it + before(a) else it })

    /** What counts for a single reminder without settings of its own. */
    fun whole(prefs: Prefs, a: Alarm): Extra? = own(prefs, a, false)

    /**
     * Saves [e], or takes the settings away if null, for the whole event or only this [reminder].
     * [all] is for every date of an event that repeats, otherwise it is this date alone.
     */
    fun save(prefs: Prefs, a: Alarm, reminder: Boolean, all: Boolean, e: Extra?) {
        val o = load(prefs)
        val series = series(prefs)
        val mark = if (reminder) before(a) else ""
        fun keys() = o.keys().asSequence().toList()
        // Dates long gone need nothing any more.
        for (k in keys()) if ((k.substringAfter('@', "").substringBefore('|').toLongOrNull() ?: Long.MAX_VALUE) < System.currentTimeMillis() - 168 * AlarmLogic.HOUR) o.remove(k)
        if (event(a) in series && !all) {
            val key = date(a)
            if (!reminder) for (k in keys()) if (k.startsWith("$key|")) o.remove(k)
            o.remove(key + mark)
            if (e != null) o.set(key + mark, e)
            // Without its own it would follow all the other dates, so it is told what it goes back to.
            else if (o.first(wholes(series, a).map { it + mark }) != null)
                o.set(key + mark, if (reminder) o.first(wholes(series, a)) ?: Extra() else Extra())
        } else {
            val main = series[event(a)] ?: event(a)
            val events = series.filterValues { it == main }.keys + main
            fun belongs(k: String) = k.substringBefore('|').substringBefore('@') in events
            // What single dates or reminders had gives way to this.
            for (k in keys()) if (belongs(k) && (!reminder || k.endsWith(mark))) o.remove(k)
            if (reminder && e != null) for (k in keys()) if (belongs(k) && '|' !in k) o.set(k + mark, e)
            o.set(main + mark, e)
        }
        prefs.calendarExtras = o.toString()
    }

    fun apply(prefs: Prefs, list: List<Alarm>): List<Alarm> {
        val o = load(prefs)
        if (o.length() == 0) return list
        val series = series(prefs)
        return list.map { a ->
            // One date comes before all dates, and there a reminder before the whole event.
            val e = o.first(wholes(series, a).flatMap { listOf(it + before(a), it) })
            if (e == null) a else a.copy(ring = e.ring, puzzle = e.puzzle, read = e.read)
        }
    }
}
