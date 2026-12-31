package com.fatherman.calendaralarm

import org.json.JSONObject

/**
 * Regular alarm settings he added to calendar alarms, for a whole event or one reminder of it. Others follow [Prefs.calendarDefault].
 *
 * "7" is event 7 and "7|10" its reminder 10 minutes before; for an event that repeats these count for every date.
 * "7@1700000000000" and "7@1700000000000|10" are the same for the one date that starts then, and come first.
 * A single date he moved in Google Calendar is an event of its own there; [Prefs.calendarRepeats] knows what it belongs to.
 */
object CalendarExtras {
    data class Extra(val ring: Ring? = null, val puzzle: String = "", val read: List<String> = emptyList(), val off: Boolean = false, val quiet: Boolean = false) {
        /** The same settings, on or off and ringing or not as [old] is. */
        fun like(old: Extra?) = copy(off = old?.off == true, quiet = old?.quiet == true)
    }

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

    private fun parse(o: JSONObject?, calendar: Boolean = true): Extra? = if (o == null) null else Extra(
        RingJson.read(o.optJSONObject("ring"), calendar), o.optString("puzzle"),
        Reminders.decode(o.optString("read")), o.optBoolean("off"), o.optBoolean("quiet")
    )

    private fun write(e: Extra) = JSONObject().put("puzzle", e.puzzle).put("read", Reminders.encode(e.read))
        .also {
            if (e.ring != null) it.put("ring", RingJson.write(e.ring))
            if (e.off) it.put("off", true)
            if (e.quiet) it.put("quiet", true)
        }

    fun encode(e: Extra): String = write(e).toString()
    fun decode(s: String, calendar: Boolean): Extra? = if (s.isEmpty()) null else parse(read(s), calendar)?.takeIf { it.ring != null }

    private fun JSONObject.set(key: String, e: Extra?) {
        if (e == null) remove(key) else put(key, write(e))
    }

    /** The event [a] belongs to, the same for every date of one that repeats. */
    fun main(prefs: Prefs, a: Alarm): String = series(prefs)[event(a)] ?: event(a)

    /** [e] with the default settings for all it does not say itself. */
    fun full(prefs: Prefs, e: Extra?): Extra {
        val usual = prefs.calendarDefault
        return if (e == null || e == Extra()) usual else if (e.ring == null) e.copy(ring = usual.ring) else e
    }

    /** True if [a] does not follow the default settings. Being off or only a notification is told apart from that. */
    fun has(prefs: Prefs, a: Alarm): Boolean = load(prefs).first(places(series(prefs), a)).let { it != null && full(prefs, it).like(null) != full(prefs, null) }

    /** Switches the one alarm [a] on or off, for this date or for [all]. With nothing else of its own it follows the others again. */
    fun switch(prefs: Prefs, a: Alarm, on: Boolean, all: Boolean) {
        val above = full(prefs, whole(prefs, a))
        val new = (own(prefs, a, true)?.let { full(prefs, it) } ?: above).copy(off = !on)
        save(prefs, a, true, all, if (new == above) null else new)
    }

    // One date comes before all dates, and there a reminder before the whole event.
    private fun places(series: Map<String, String>, a: Alarm) = wholes(series, a).flatMap { listOf(it + before(a), it) }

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
        val series = series(prefs)
        return list.map { a -> full(prefs, o.first(places(series, a))).let { a.copy(ring = it.ring, puzzle = if (it.quiet) "" else it.puzzle, read = if (it.quiet) emptyList() else it.read, enabled = !it.off, quiet = it.quiet) } }
    }
}
