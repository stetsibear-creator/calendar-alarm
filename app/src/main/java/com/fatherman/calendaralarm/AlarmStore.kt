package com.fatherman.calendaralarm

import android.annotation.SuppressLint
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The saved list of alarms. Every change is on disk before the call returns. */
@SuppressLint("ApplySharedPref")
class AlarmStore(context: Context) {
    private val ctx = context
    private val sp = Storage.ctx(context).getSharedPreferences("alarms", Context.MODE_PRIVATE)

    fun load(): List<Alarm> = parse(sp.getString("list", "[]"))

    /** The alarms that [text] wrote. */
    internal fun parse(list: String?): List<Alarm> {
        val out = ArrayList<Alarm>()
        val arr = try {
            JSONArray(list)
        } catch (_: Throwable) {
            JSONArray()
        }
        for (i in 0 until arr.length()) {
            // One unreadable alarm must not take the others down with it.
            try {
                out.add(fromJson(arr.getJSONObject(i)))
            } catch (_: Throwable) {
            }
        }
        return out
    }

    internal fun text(alarms: List<Alarm>): String {
        val arr = JSONArray()
        for (a in alarms) arr.put(toJson(a))
        return arr.toString()
    }

    fun save(alarms: List<Alarm>, zone: String? = null) {
        val e = sp.edit().putString("list", text(alarms))
        // Same write as the alarms, so a crash in between cannot shift them twice.
        if (zone != null) e.putString("zone", zone)
        if (!e.commit()) AlarmLog.add(ctx, "Could not save alarms: phone storage may be full")
    }

    fun doneIds(): Set<String> = done().keys

    /** When each of them was turned off or missed. */
    fun doneTimes(): Map<String, Long> = done()

    fun addDone(ids: Collection<String>, now: Long) {
        if (ids.isEmpty()) return
        val all = HashMap(done().filterValues { now - it < AlarmLogic.DONE_KEEP })
        for (id in ids) all[id] = now
        sp.edit().putStringSet("done", all.mapTo(HashSet()) { it.value.toString() + "|" + it.key }).commit()
    }

    private fun done(): Map<String, Long> {
        val out = HashMap<String, Long>()
        for (s in sp.getStringSet("done", emptySet()) ?: emptySet()) {
            val at = s.substringBefore('|').toLongOrNull() ?: continue
            out[s.substringAfter('|')] = at
        }
        return out
    }

    /** Ids currently handed to Android. */
    var registered: Set<String>
        get() = sp.getStringSet("registered", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("registered", HashSet(v)).commit() }

    /** The time zone the saved alarms were set in, or "". */
    val zone: String get() = sp.getString("zone", "") ?: ""

    /** The phone's alarm volume before we raised it, or -1. */
    var savedVolume: Int
        get() = sp.getInt("savedVolume", -1)
        set(v) { sp.edit().putInt("savedVolume", v).commit() }

    private fun toJson(a: Alarm) = JSONObject()
        .put("id", a.id).put("source", a.source).put("title", a.title).put("label", a.label)
        .put("fireAt", a.fireAt).put("eventStart", a.eventStart).put("allDay", a.allDay)
        .put("snoozeCount", a.snoozeCount).put("ringing", a.ringing).put("ringingSince", a.ringingSince)
        .put("puzzle", a.puzzle).put("snoozeMax", a.snoozeMax).put("group", a.group)
        .put("role", a.role).put("quiet", a.quiet).put("repeatDays", a.repeatDays).put("repeatAt", a.repeatAt)
        .put("read", Reminders.encode(a.read)).put("days", a.days)
        .put("enabled", a.enabled).put("pinned", a.pinned).put("folder", a.folder).put("held", a.held).put("count", a.count).put("upAt", a.upAt).put("part", a.part).put("parts", a.parts).put("onFolder", a.onFolder)
        .also { o -> a.ring?.let { o.put("ring", RingJson.write(it)) } }

    private fun fromJson(o: JSONObject) = Alarm(
        o.getString("id"), o.getString("source"), o.getString("title"), o.optString("label"),
        o.getLong("fireAt"), o.optLong("eventStart"), o.optBoolean("allDay"),
        o.optInt("snoozeCount"), o.optBoolean("ringing"), o.optLong("ringingSince"),
        o.optString("puzzle"), o.optInt("snoozeMax", -1), o.optString("group"),
        o.optString("role"), o.optBoolean("quiet"), o.optInt("repeatDays"), o.optInt("repeatAt", -1),
        Reminders.decode(o.optString("read")), o.optInt("days"),
        RingJson.read(o.optJSONObject("ring"), o.optString("source") == Alarm.SOURCE_CALENDAR), o.optBoolean("enabled", true), o.optBoolean("pinned"),
        o.optString("folder"), o.optBoolean("held"), o.optBoolean("count"), o.optLong("upAt"), o.optInt("part"), o.optInt("parts"),
        if (o.has("onFolder")) o.getBoolean("onFolder") else null
    )
}
