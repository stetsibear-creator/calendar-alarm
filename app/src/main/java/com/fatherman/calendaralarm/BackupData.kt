package com.fatherman.calendaralarm

import org.json.JSONArray
import org.json.JSONObject
import java.util.TimeZone

/** What goes into a backup file and what of it counts later. No Android code, so it can be tested. */
object BackupData {
    const val FORMAT = 1
    const val MANIFEST = "manifest.json"
    const val ALARMS = "alarms"
    /** The app's settings files. */
    val files = listOf("settings", ALARMS, "alexa", "timers", "stopwatch")
    val folders = listOf("sounds", "clips", "notice_sounds")
    /** The sound imported with builds 1-6. */
    const val OLD_SOUND = "custom_sound"
    /** All of the Lucid tab, a file of its own kind. */
    const val LUCID = "lucid.zip"
    private val texts = files.map { textOf(it) } + MANIFEST

    fun textOf(file: String) = "prefs/$file.json"
    fun isText(entry: String) = entry in texts

    /** Only what a backup really holds, and nothing that could land outside its folder. */
    fun known(entry: String): Boolean {
        if (isText(entry) || entry == OLD_SOUND || entry == LUCID) return true
        val name = entry.substringAfter('/', "")
        return entry.substringBefore('/') in folders && name.isNotBlank() && name != "." && name != ".." && name.length <= 200 &&
            name.none { it == '/' || it == '\\' || it < ' ' }
    }

    /**
     * Never saved, and never changed by a restore: the Govee key, which is a secret, what was asked and allowed on this
     * phone, and everything that only describes this moment.
     */
    fun here(file: String): Set<String> = when (file) {
        "settings" -> setOf(
            "goveeKey", "askedNotifications", "askedOverlay", "askedCalendar", "askedNearby", "askedCamera", "askedMic", "askedListen", "lastRefresh", "lastError", "lightsAhead", "noticesAhead",
            "lightsLast", "batterySet", "batteryWarned", "batteryChecked", "tomorrowForce", "askedFor", "askCard", "nightOver", "randomLast", "zoneRight"
        )
        ALARMS -> setOf("done", "registered", "savedVolume")
        "timers" -> setOf("running")
        else -> emptySet()
    }

    // ---------- settings as text ----------

    /** Every value with its type, which plain JSON would lose. */
    fun write(values: Map<String, Any?>): String {
        val o = JSONObject()
        for ((k, v) in values) {
            val (type, value) = when (v) {
                is Boolean -> "b" to v
                is Int -> "i" to v
                is Long -> "l" to v
                is Float -> "f" to v.toString()
                is String -> "s" to v
                is Set<*> -> "set" to JSONArray().also { a -> for (x in v) a.put(x.toString()) }
                else -> continue
            }
            o.put(k, JSONObject().put("t", type).put("v", value))
        }
        return o.toString()
    }

    /** Throws if anything in it is not as [write] made it. */
    fun read(text: String): Map<String, Any> {
        val o = JSONObject(text)
        return o.keys().asSequence().associateWith { k ->
            val x = o.getJSONObject(k)
            when (val type = x.getString("t")) {
                "b" -> x.getBoolean("v")
                "i" -> x.getInt("v")
                "l" -> x.getLong("v")
                "f" -> x.getString("v").toFloat()
                "s" -> x.getString("v")
                "set" -> x.getJSONArray("v").let { a -> (0 until a.length()).mapTo(HashSet<String>()) { a.getString(it) } }
                else -> throw IllegalArgumentException("Unknown type $type")
            }
        }
    }

    // ---------- alarms ----------

    private fun passing(a: Alarm) = a.source == Alarm.SOURCE_TIMER || a.source == Alarm.SOURCE_TEST

    /** The alarms as they are when nothing rings, is snoozed or was put off. */
    fun settled(list: List<Alarm>): List<Alarm> = list.filter { !passing(it) }.mapNotNull { a ->
        when {
            a.role == Planner.TOMORROW && a.repeatDays == 0 -> null
            // A calendar alarm mostly rings before its event, so its two times say nothing.
            !a.ringing && a.snoozeCount == 0 && a.upAt == 0L && (a.source == Alarm.SOURCE_CALENDAR || !AlarmLogic.again(a)) -> a
            AlarmLogic.staysWhenDone(a) -> AlarmLogic.spent(a)
            // The calendar gives it again, and one that repeats has its next time in the list already.
            else -> null
        }
    }

    /** The [saved] alarms as they go into the list [now]: none whose time is over rings. The timers of the [current] list go on. */
    fun restored(saved: List<Alarm>, current: List<Alarm>, now: Long, from: TimeZone, to: TimeZone): List<Alarm> {
        val kept = saved.filter { !passing(it) }.map { it.copy(ringing = false, ringingSince = 0L) }
        val here = if (from.id == to.id) kept else AlarmLogic.rezone(kept, from, to)
        return (here.mapNotNull { a ->
            when {
                a.fireAt > now -> a
                a.repeatDays > 0 -> if (a.enabled) AlarmLogic.nextRepeat(a, now, to) else a
                AlarmLogic.staysWhenDone(a) -> if (a.enabled) AlarmLogic.spent(a) else a
                else -> null
            }
        } + current.filter { it.source == Alarm.SOURCE_TIMER }).distinctBy { it.id }
    }

    // ---------- other parts ----------

    /** A stopwatch that runs is saved as stopped at the time it shows. */
    fun stopped(values: Map<String, Any?>, now: Long): Map<String, Any?> {
        val running = values["running"] == true
        val ran = if (running) maxOf(0L, now - (values["startWall"] as? Long ?: now)) else 0L
        return values - "startUp" - "startWall" + ("running" to false) + ("before" to ((values["before"] as? Long ?: 0L) + ran))
    }

    /** The web addresses of Alexa routines work like a key, so entries that have one stay out of the file... */
    fun withoutAddresses(music: String): String = filter(music) { it.optString("url").isEmpty() }.toString()

    /** ...and the ones on the phone stay on it. */
    fun withAddresses(saved: String, current: String): String {
        val all = filter(saved) { true }
        val ids = (0 until all.length()).map { all.getJSONObject(it).optString("id") }.toSet()
        val more = filter(current) { it.optString("url").isNotEmpty() && it.optString("id") !in ids }
        for (i in 0 until more.length()) all.put(more.getJSONObject(i))
        return all.toString()
    }

    private fun filter(list: String, which: (JSONObject) -> Boolean): JSONArray {
        val a = JSONArray(list.ifEmpty { "[]" })
        val out = JSONArray()
        for (i in 0 until a.length()) a.getJSONObject(i).let { if (which(it)) out.put(it) }
        return out
    }
}
