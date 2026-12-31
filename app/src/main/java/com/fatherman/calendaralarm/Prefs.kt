package com.fatherman.calendaralarm

import android.content.Context
import android.content.SharedPreferences

/** The normal names of the two generators. */
const val GENERATOR = "Alarm sequence generator"
const val CHECK_GENERATOR = "Reality check generator"

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        Storage.ctx(context).getSharedPreferences("settings", Context.MODE_PRIVATE)

    var alarmAtStart: Boolean
        get() = sp.getBoolean("alarmAtStart", true)
        set(v) { sp.edit().putBoolean("alarmAtStart", v).apply() }

    var useReminders: Boolean
        get() = sp.getBoolean("useReminders", true)
        set(v) { sp.edit().putBoolean("useReminders", v).apply() }

    var allDayEnabled: Boolean
        get() = sp.getBoolean("allDayEnabled", true)
        set(v) { sp.edit().putBoolean("allDayEnabled", v).apply() }

    /** Minutes after midnight, local time. */
    var allDayMinutes: Int
        get() = sp.getInt("allDayMinutes", 8 * 60)
        set(v) { sp.edit().putInt("allDayMinutes", v).apply() }

    var allDayUseReminders: Boolean
        get() = sp.getBoolean("allDayUseReminders", false)
        set(v) { sp.edit().putBoolean("allDayUseReminders", v).apply() }

    var snoozeMinutes: Int
        get() = sp.getInt("snoozeMinutes", 5)
        set(v) { sp.edit().putInt("snoozeMinutes", v).apply() }

    /** 0 means snooze is turned off. */
    var maxSnoozes: Int
        get() = sp.getInt("maxSnoozes", 3)
        set(v) { sp.edit().putInt("maxSnoozes", v).apply() }

    /** Percent of the phone's highest alarm volume. The phone is set to this while an alarm rings. */
    var loudness: Int
        get() = sp.getInt("loudness", 100)
        set(v) { sp.edit().putInt("loudness", v).apply() }

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) { sp.edit().putBoolean("vibrate", v).apply() }

    /** Seconds until a ringing alarm's screen is back after he left it or made the phone dark. */
    var backSeconds: Int
        get() = sp.getInt("backSeconds", 10)
        set(v) { sp.edit().putInt("backSeconds", v).apply() }

    /** Minutes to answer "Are you up?". */
    var answerMinutes: Int
        get() = sp.getInt("answerMinutes", 3)
        set(v) { sp.edit().putInt("answerMinutes", v).apply() }

    /** An alarm that could not ring, because the phone was off, still does up to so many hours later. */
    var lateHours: Int
        get() = sp.getInt("lateHours", 2)
        set(v) { sp.edit().putInt("lateHours", v).apply() }

    /** Minutes of ringing after which a code no longer has to be scanned. */
    var placeMinutes: Int
        get() = sp.getInt("placeMinutes", AlarmLogic.PLACE_MINUTES)
        set(v) { sp.edit().putInt("placeMinutes", v).apply() }

    /** The minute of the day from which on the next day's alarms and reality checks are set; noon at first. */
    var dayTurn: Int
        get() = sp.getInt("dayTurn", Planner.NOON)
        set(v) {
            sp.edit().putInt("dayTurn", v).apply()
            Planner.turn = v
        }

    /** The problems in the red banner he has put away until they are fixed. */
    var hiddenProblems: Set<String>
        get() = sp.getStringSet("hiddenProblems", null)?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("hiddenProblems", v).apply() }

    var lookaheadDays: Int
        get() = sp.getInt("lookaheadDays", 30)
        set(v) { sp.edit().putInt("lookaheadDays", v).apply() }

    /** Key of a built-in sound, or "custom". */
    var soundKey: String
        get() = sp.getString("soundKey", "soft_chimes") ?: "soft_chimes"
        set(v) { sp.edit().putString("soundKey", v).apply() }

    /** What each set of random sounds played last (see RandomSound). */
    /** For [SoundShare]: a sound's title, the dream cues' shares, the page's own ids, and a change not yet taken over. */
    var soundTitles: String
        get() = sp.getString("soundTitles", "{}") ?: "{}"
        set(v) { sp.edit().putString("soundTitles", v).apply() }
    var cueMix: String
        get() = sp.getString("cueMix", "[]") ?: "[]"
        set(v) { sp.edit().putString("cueMix", v).apply() }
    var cueOwnIds: String
        get() = sp.getString("cueOwnIds", "{}") ?: "{}"
        set(v) { sp.edit().putString("cueOwnIds", v).apply() }
    var shareChanged: Boolean
        get() = sp.getBoolean("shareChanged", false)
        set(v) { sp.edit().putBoolean("shareChanged", v).apply() }

    var randomLast: String
        get() = sp.getString("randomLast", "") ?: ""
        set(v) { sp.edit().putString("randomLast", v).apply() }

    var customSoundName: String?
        get() = sp.getString("customSoundName", null)
        set(v) { sp.edit().putString("customSoundName", v).apply() }

    /** null means "all calendars". */
    var calendarIds: Set<String>?
        get() = if (sp.getBoolean("calendarsChosen", false))
            sp.getStringSet("calendarIds", emptySet())?.toSet() ?: emptySet()
        else null
        set(v) {
            val e = sp.edit()
            if (v == null) {
                e.putBoolean("calendarsChosen", false)
            } else {
                e.putBoolean("calendarsChosen", true)
                e.putStringSet("calendarIds", HashSet(v))
            }
            e.apply()
        }

    var askedNotifications: Boolean
        get() = sp.getBoolean("askedNotifications", false)
        set(v) { sp.edit().putBoolean("askedNotifications", v).apply() }

    var askedOverlay: Boolean
        get() = sp.getBoolean("askedOverlay", false)
        set(v) { sp.edit().putBoolean("askedOverlay", v).apply() }

    var askedCalendar: Boolean
        get() = sp.getBoolean("askedCalendar", false)
        set(v) { sp.edit().putBoolean("askedCalendar", v).apply() }

    var askedMic: Boolean
        get() = sp.getBoolean("askedMic", false)
        set(v) { sp.edit().putBoolean("askedMic", v).apply() }

    var askedListen: Boolean
        get() = sp.getBoolean("askedListen", false)
        set(v) { sp.edit().putBoolean("askedListen", v).apply() }

    var askedCamera: Boolean
        get() = sp.getBoolean("askedCamera", false)
        set(v) { sp.edit().putBoolean("askedCamera", v).apply() }

    /** Barcodes and QR codes for the scanning puzzle (see Codes). */
    var codesJson: String
        get() = sp.getString("scanCodes", "") ?: ""
        set(v) { sp.edit().putString("scanCodes", v).apply() }

    var askedNearby: Boolean
        get() = sp.getBoolean("askedNearby", false)
        set(v) { sp.edit().putBoolean("askedNearby", v).apply() }

    var lastRefresh: Long
        get() = sp.getLong("lastRefresh", 0L)
        set(v) { sp.edit().putLong("lastRefresh", v).apply() }

    var lastError: String
        get() = sp.getString("lastError", "") ?: ""
        set(v) { sp.edit().putString("lastError", v).apply() }

    var favoriteSounds: Set<String>
        get() = sp.getStringSet("favoriteSounds", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("favoriteSounds", HashSet(v)).apply() }

    private fun soundNames() = try {
        org.json.JSONObject(sp.getString("soundNames", "{}") ?: "{}")
    } catch (_: Throwable) {
        org.json.JSONObject()
    }

    /** The name he gave an imported sound, or "" while it has its file's name. */
    fun soundName(key: String): String = soundNames().optString(key)

    /** An empty [name] brings the file's name back. */
    fun nameSound(key: String, name: String) {
        val all = soundNames()
        if (name.isEmpty()) all.remove(key) else all.put(key, name)
        sp.edit().putString("soundNames", all.toString()).apply()
    }

    /** The name he gave one night's wake-up alarms, or "". Only that night's own, so old ones never pile up. */
    fun planName(group: String): String = plans().optString(group)

    private fun plans() = try {
        org.json.JSONObject(sp.getString("planNames", "{}") ?: "{}")
    } catch (_: Throwable) {
        org.json.JSONObject()
    }

    /** [alive] are the nights that still have alarms. */
    fun namePlan(group: String, name: String, alive: Set<String>) {
        val all = plans()
        for (k in all.keys().asSequence().toList()) if (k !in alive) all.remove(k)
        if (name.isEmpty()) all.remove(group) else all.put(group, name)
        sp.edit().putString("planNames", all.toString()).apply()
    }

    /** The nights whose lights may change while he is away from home. */
    val awayGroups: Set<String> get() = sp.getStringSet("awayGroups", null)?.toSet() ?: emptySet()

    /** [alive] are the nights that still have alarms. */
    fun allowAway(group: String, on: Boolean, alive: Set<String>) {
        val all = awayGroups.filter { it in alive && it != group }.toSet()
        sp.edit().putStringSet("awayGroups", if (on) all + group else all).apply()
    }

    /** The order he dragged the sounds into. */
    var soundOrder: List<String>
        get() = ids("soundOrder")
        set(v) { sp.edit().putString("soundOrder", v.joinToString(",")).apply() }

    /** What an alarm without settings of its own uses. The values are the old app-wide settings. */
    fun usualRing() = Ring(
        loudness = loudness, snoozeMinutes = snoozeMinutes, snoozes = maxSnoozes,
        vibrate = if (vibrate) Ring.PULSE else ""
    )

    /** What every new alarm starts with. Alarms that exist are not touched by a change here. */
    /** What a new notification starts with; until he saves one, what a new alarm does. */
    var noticeDefault: Ring
        get() = CalendarExtras.decode(sp.getString("noticeDefault", "") ?: "", false)?.ring ?: alarmDefault.ring!!
        set(v) { sp.edit().putString("noticeDefault", CalendarExtras.encode(CalendarExtras.Extra(v))).apply() }
    var alarmDefault: CalendarExtras.Extra
        get() = CalendarExtras.decode(sp.getString("alarmDefault", "") ?: "", false) ?: CalendarExtras.Extra(usualRing().copy(vibrate = "", up = 0))
        set(v) { sp.edit().putString("alarmDefault", CalendarExtras.encode(v)).apply() }

    /** What calendar alarms without settings of their own use. */
    var calendarDefault: CalendarExtras.Extra
        get() = CalendarExtras.decode(sp.getString("calendarDefault", "") ?: "", true) ?: CalendarExtras.Extra(usualRing().copy(vibrate = "", up = 0).choosing())
        set(v) { sp.edit().putString("calendarDefault", CalendarExtras.encode(v)).apply() }

    // The times "Snooze" offered before each alarm had its own; alarms from then still go by them.
    private fun oldTimes(key: String, first: List<Int>) = ids(key).mapNotNull { it.toIntOrNull() }.takeIf { it.size == 6 } ?: first

    /** The buttons "Snooze" opens for an alarm with the settings [r]; [Ring.ASK] is "Custom". */
    fun snoozeTimes(r: Ring, calendar: Boolean): List<Int> = r.times.ifEmpty {
        Ring.ordered((if (calendar) oldTimes("laterMinutes", listOf(5, 15, 30, 60, 300)) else oldTimes("notYetMinutes", listOf(5, 10, 15, 30, 60))).take(5) + Ring.ASK)
    }

    /** His own Govee key; it stays on the phone and goes only to Govee. */
    var goveeKey: String
        get() = sp.getString("goveeKey", "") ?: ""
        set(v) { sp.edit().putString("goveeKey", v).apply() }

    var goveeBulbs: String
        get() = sp.getString("goveeBulbs", "") ?: ""
        set(v) { sp.edit().putString("goveeBulbs", v).apply() }

    var lightScenes: String
        get() = sp.getString("lightScenes", "") ?: ""
        set(v) { sp.edit().putString("lightScenes", v).apply() }

    /** See LightsAhead. */
    var lightsAhead: String
        get() = sp.getString("lightsAhead", "") ?: ""
        set(v) { sp.edit().putString("lightsAhead", v).apply() }

    /** See NoticeAhead. */
    var noticesAhead: String
        get() = sp.getString("noticesAhead", "") ?: ""
        set(v) { sp.edit().putString("noticesAhead", v).commit() }

    /** How each bulb was reached over Bluetooth the last time; see BulbLink. */
    var bulbLinks: Map<String, String>
        get() = (sp.getString("bulbLinks", "") ?: "").split('\n').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        set(v) { sp.edit().putString("bulbLinks", v.entries.joinToString("\n") { it.key + "=" + it.value }).apply() }

    /** Bulbs seen over Bluetooth, address to name, so they can be looked for while the screen is off. */
    var bulbSeen: Map<String, String>
        get() = (sp.getString("bulbSeen", "") ?: "").split('\n').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
        set(v) { sp.edit().putString("bulbSeen", v.entries.joinToString("\n") { it.key + "=" + it.value }).apply() }

    /** The last scene set and when, as "id|time". */
    var lightsLast: String
        get() = sp.getString("lightsLast", "") ?: ""
        set(v) { sp.edit().putString("lightsLast", v).apply() }

    /** See CalendarExtras. */
    var calendarExtras: String
        get() = sp.getString("calendarExtras", "") ?: ""
        set(v) { sp.edit().putString("calendarExtras", v).apply() }

    /** Which calendar events repeat; see CalendarExtras. */
    var calendarRepeats: String
        get() = sp.getString("calendarRepeats", "") ?: ""
        set(v) { sp.edit().putString("calendarRepeats", v).apply() }

    /** Weekdays of "Set alarm reminder", bit 0 = Sunday; 0 is every day. */
    var tomorrowDays: Int
        get() = sp.getInt("tomorrowDays", 0)
        set(v) { sp.edit().putInt("tomorrowDays", v).apply() }

    var tomorrowRing: Ring?
        get() = RingJson.parse(sp.getString("tomorrowRing", "") ?: "")
        set(v) { sp.edit().putString("tomorrowRing", if (v == null) "" else RingJson.write(v).toString()).apply() }

    /** Sentences of the old typing puzzle, until they are moved into the saved reminders. */
    val oldSentences: List<String>
        get() = (sp.getString("sentences", null) ?: "").split('\n').map { it.trim() }.filter { Puzzles.normalize(it).isNotEmpty() }

    fun forgetOldSentences() = sp.edit().remove("sentences").apply()

    var loadoutsJson: String
        get() = sp.getString("loadouts", "") ?: ""
        set(v) { sp.edit().putString("loadouts", v).apply() }

    var pinnedLoadouts: String
        get() = sp.getString("pinnedLoadouts", "") ?: ""
        set(v) { sp.edit().putString("pinnedLoadouts", v).apply() }

    var lastLoadout: String
        get() = sp.getString("lastLoadout", "") ?: ""
        set(v) { sp.edit().putString("lastLoadout", v).apply() }

    /** Last "awake by" time, minutes after midnight. */
    var awakeMinutes: Int
        get() = sp.getInt("awakeMinutes", 6 * 60 + 30)
        set(v) { sp.edit().putInt("awakeMinutes", v).apply() }

    /** How long a touch, or the quiet button, keeps a ringing alarm quiet. */
    var quietSeconds: Int
        get() = sp.getInt("quietSeconds", 15)
        set(v) { sp.edit().putInt("quietSeconds", v).apply() }

    /** "Are you up?" after the last wake-up alarm, and after how many minutes (see UpCheck). */
    /** From when only WAKE UP NOW asked, for the whole app at once: still counts for one whose own settings say nothing. */
    var upCheck: Boolean
        get() = sp.getBoolean("upCheck", true)
        set(v) { sp.edit().putBoolean("upCheck", v).apply() }

    var upMinutes: Int
        get() = sp.getInt("upMinutes", 5).coerceIn(1, 60)
        set(v) { sp.edit().putInt("upMinutes", v).apply() }

    /** The power button darkens a ringing alarm's screen for 10 seconds only. */
    var relight: Boolean
        get() = sp.getBoolean("relight", true)
        set(v) { sp.edit().putBoolean("relight", v).apply() }

    /** Low battery warning at bedtime (see BatteryCheck). */
    var batteryWarn: Boolean
        get() = sp.getBoolean("batteryWarn", true)
        set(v) { sp.edit().putBoolean("batteryWarn", v).apply() }

    /** The battery's level and the time when a night was last set, as "level|time". */
    var batterySet: String
        get() = sp.getString("batterySet", "") ?: ""
        set(v) { sp.edit().putString("batterySet", v).apply() }

    /** The night whose warning is showing, or "". */
    var batteryWarned: String
        get() = sp.getString("batteryWarned", "") ?: ""
        set(v) { sp.edit().putString("batteryWarned", v).apply() }

    /** When each night's battery was looked at. */
    var batteryChecked: Map<String, Long>
        get() = (sp.getString("batteryChecked", "") ?: "").split(';').map { it.split('|') }.filter { it.size == 2 }
            .associate { it[0] to (it[1].toLongOrNull() ?: 0L) }
        set(v) { sp.edit().putString("batteryChecked", v.entries.joinToString(";") { it.key + "|" + it.value }).apply() }

    var quietButtons: List<Int>
        get() = ids("quietButtons").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 5 } ?: listOf(5, 10, 15, 30, 60)
        set(v) { sp.edit().putString("quietButtons", v.joinToString(",")).apply() }

    var remindersJson: String
        get() = sp.getString("reminders", "") ?: ""
        set(v) { sp.edit().putString("reminders", v).apply() }

    /** The quick times for the gaps of all loadouts. */
    var quickTimes: List<Int>
        get() = ids("quickGaps").mapNotNull { it.toIntOrNull() }.takeIf { it.size == Planner.quickTimes.size } ?: Planner.quickTimes
        set(v) = sp.edit().putString("quickGaps", v.joinToString(",")).apply()

    /** The loadouts as they were before build 69 wrote them in a new way, in case something is missing. */
    /** The loadout "New" starts from, or "" for the generic one. */
    var defaultLoadout: String
        get() = sp.getString("defaultLoadout", "") ?: ""
        set(v) { sp.edit().putString("defaultLoadout", v).apply() }

    var loadoutsBefore: String
        get() = sp.getString("loadoutsBefore", "") ?: ""
        set(v) { sp.edit().putString("loadoutsBefore", v).apply() }


    private fun ids(key: String) = (sp.getString(key, "") ?: "").split(',').filter { it.isNotEmpty() }

    /** The night whose main alarm rang last: that morning needs no alarms any more. */
    var nightOver: String
        get() = sp.getString("nightOver", "") ?: ""
        set(v) { sp.edit().putString("nightOver", v).apply() }

    /** When "Set alarm reminder" rings, or -1 while it is off or hidden. */
    val reminderAt: Int get() = if (showReminder) tomorrowAt else -1

    /** Minutes after midnight for "Set alarm reminder", or -1 for off. */
    var tomorrowAt: Int
        get() = sp.getInt("tomorrowAt", 20 * 60)
        set(v) { sp.edit().putInt("tomorrowAt", v).apply() }

    /** The time it had when it was switched off. */
    var tomorrowLast: Int
        get() = sp.getInt("tomorrowLast", 20 * 60)
        set(v) { sp.edit().putInt("tomorrowLast", v).apply() }

    /** Minutes until it asks again; 0 means it asks once. */
    var nagMinutes: Int
        get() = sp.getInt("nagMinutes", 30)
        set(v) { sp.edit().putInt("nagMinutes", v).apply() }

    /** His names for the fixed entries at the top of the alarm list. */
    var reminderName: String
        get() = (sp.getString("reminderName", "") ?: "").ifEmpty { "Set alarm reminder" }
        set(v) { sp.edit().putString("reminderName", v).apply() }

    /** Until build 157 its normal name was "Tonight", which saving it unchanged stored like a name of his own. */
    var tonightName: String
        get() = (sp.getString("tonightName", "") ?: "").let { if (it == "Tonight" && !sp.getBoolean("tonightNamed", false)) "" else it }.ifEmpty { GENERATOR }
        set(v) { sp.edit().putString("tonightName", if (v == GENERATOR) "" else v).putBoolean("tonightNamed", true).apply() }

    var checkName: String
        get() = (sp.getString("checkName", "") ?: "").ifEmpty { CHECK_GENERATOR }
        set(v) { sp.edit().putString("checkName", if (v == CHECK_GENERATOR) "" else v).apply() }

    var showChecks: Boolean
        get() = sp.getBoolean("showChecks", true)
        set(v) { sp.edit().putBoolean("showChecks", v).apply() }

    var showReminder: Boolean
        get() = sp.getBoolean("showReminder", true)
        set(v) { sp.edit().putBoolean("showReminder", v).apply() }

    var showTonight: Boolean
        get() = sp.getBoolean("showTonight", true)
        set(v) { sp.edit().putBoolean("showTonight", v).apply() }

    /** The alarm list's folders (see Folders). */
    var foldersJson: String
        get() = sp.getString("folders", "") ?: ""
        set(v) { sp.edit().putString("folders", v).apply() }

    /** The night last set: its group, its sleep time and its loadout. */
    fun nightLoadout(group: String): String? = nights().firstOrNull { it[0] == group }?.get(2)

    private fun nights() = (sp.getString("countNight", "") ?: "").split(';').map { it.split('|') }.filter { it.size == 3 }

    /** [alive] are the nights that still have alarms. */
    fun noteNight(group: String, bedtime: Long, loadout: String, alive: Set<String>) {
        val all = nights().filter { it[0] in alive && it[0] != group } + listOf(listOf(group, bedtime.toString(), loadout))
        sp.edit().putString("countNight", all.joinToString(";") { it.joinToString("|") }).apply()
    }

    /** The groups of alarms that "No wake-up alarm" turned off, to be turned on again with it. */
    var skipped: Set<String>
        get() = sp.getStringSet("skipped", emptySet()) ?: emptySet()
        set(v) { sp.edit().putStringSet("skipped", HashSet(v)).apply() }

    /** The morning he chose to have no alarms (see Planner.comingMorning). */
    /** The loadout whose next set of alarms starts ticked "Away from home"; empty for none. */
    var awayNext: String
        // Ticked for another day, it no longer counts.
        get() = if (sp.getString("awayDay", "") == Planner.comingMorning(System.currentTimeMillis())) sp.getString("awayNext", "") ?: "" else ""
        set(v) { sp.edit().putString("awayNext", v).putString("awayDay", Planner.comingMorning(System.currentTimeMillis())).apply() }
    var skipMorning: String
        get() = sp.getString("skipMorning", "") ?: ""
        set(v) { sp.edit().putString("skipMorning", v).apply() }

    /** The day he chose to have no reality checks (see DayCue.coming). */
    var skipChecks: String
        get() = sp.getString("skipChecks", "") ?: ""
        set(v) { sp.edit().putString("skipChecks", v).apply() }

    /** The coming morning that "Set alarm reminder" last came up for. */
    var askedFor: String
        get() = sp.getString("askedFor", "") ?: ""
        set(v) { sp.edit().putString("askedFor", v).apply() }

    /** The coming morning that the card with the two generators is up for, since "Set alarm" on the reminder. */
    var askCard: String
        get() = sp.getString("askCard", "") ?: ""
        set(v) { sp.edit().putString("askCard", v).apply() }

    var scheme: String
        get() = sp.getString("scheme", "") ?: ""
        set(v) { sp.edit().putString("scheme", v).apply() }

    /**
     * "Custom appearance". While off, everything below about looks reads as [Plain]; what he stored is not touched.
     * The app icon and the hour 12 as 00 are not looks in this sense and always count.
     */
    var customLook: Boolean
        get() = sp.getBoolean("customLook", false)
        set(v) = sp.edit().putBoolean("customLook", v).apply()

    fun colorOverride(part: String): String = if (!customLook) "" else sp.getString("color_$part", "") ?: ""

    fun setColorOverride(part: String, hex: String) = sp.edit().putString("color_$part", hex).apply()

    /** His ten saved colors as numbers (see SavedColors). */
    var savedColors: String
        get() = sp.getString("savedColors", "") ?: ""
        set(v) = sp.edit().putString("savedColors", v).apply()

    /** The colors he has picked himself so far, also while his own look is off. */
    fun ownColors(): List<Int> = listOf("surface", "raised", "accent", "field").mapNotNull {
        try {
            android.graphics.Color.parseColor(sp.getString("color_$it", ""))
        } catch (_: Throwable) {
            null
        }
    } + (sp.getString("gradient", "") ?: "").split(',').mapNotNull { it.toIntOrNull() }

    /** The background's colors as numbers, or "" for the two that follow the app's colors. */
    var gradient: String
        get() = if (!customLook) Plain.gradient else sp.getString("gradient", "") ?: ""
        set(v) = sp.edit().putString("gradient", v).apply()

    /** All of the background's colors together, 0 (white) to 200 (black); 100 leaves them as picked. */
    var gradientLight: Int
        get() = if (!customLook) 100 else sp.getInt("gradientLight", 100).coerceIn(0, 200)
        set(v) = sp.edit().putInt("gradientLight", v).apply()

    /** How fast the background moves, 0 (still) to 10. */
    var gradientSpeed: Int
        get() = if (!customLook) Plain.SPEED else sp.getInt("gradientSpeed", 3)
        set(v) = sp.edit().putInt("gradientSpeed", v).apply()

    /** Until he sets it, the hexagons keep the gradient's speed, as they did when there was one slider. */
    var hexSpeed: Int
        get() = if (!customLook) Plain.SPEED else sp.getInt("hexSpeed", gradientSpeed)
        set(v) = sp.edit().putInt("hexSpeed", v).apply()

    /** Which of [Shapes.all] everything is drawn with. */
    var shape: String
        get() = if (!customLook) Plain.SHAPE else sp.getString("shape", Shapes.HEX) ?: Shapes.HEX
        set(v) = sp.edit().putString("shape", v).apply()

    /** 0 is sharp corners, 10 as round as they go. */
    var softness: Int
        get() = if (!customLook) Plain.SOFTNESS else sp.getInt("softness", 5)
        set(v) = sp.edit().putInt("softness", v).apply()

    /** 4 is the normal width. */
    var borderWidth: Int
        get() = if (!customLook) Plain.BORDER else sp.getInt("borderWidth", 4)
        set(v) = sp.edit().putInt("borderWidth", v).apply()

    /** The borders of rows, switches and text boxes inside cards. */
    var fineBorder: Int
        get() = if (!customLook) Plain.BORDER else sp.getInt("fineBorder", minOf(borderWidth, 3))
        set(v) = sp.edit().putInt("fineBorder", v).apply()

    /** The same for the thicker borders of pinned cards, tabs, pop-ups and what is selected. */
    var thickBorder: Int
        get() = if (!customLook) Plain.BORDER else sp.getInt("thickBorder", borderWidth)
        set(v) = sp.edit().putInt("thickBorder", v).apply()

    /** The lines between the shapes of the background; as wide as the other borders until he sets it. */
    var cellBorder: Int
        get() = if (!customLook) Plain.CELL_BORDER else sp.getInt("cellBorder", minOf(borderWidth, 10))
        set(v) = sp.edit().putInt("cellBorder", v).apply()

    /** How large the background's shapes are, in percent of normal. */
    var cellSize: Int
        get() = if (!customLook) 100 else sp.getInt("cellSize", 100).coerceIn(50, 250)
        set(v) = sp.edit().putInt("cellSize", v).apply()

    /** How large the background's gradient is, in percent of normal: how far its colors lie apart. */
    /** How strongly the gradient folds and swirls, 0 to 10. */
    var gradientSwirl: Int
        get() = if (!customLook) 6 else sp.getInt("gradientSwirl", 6).coerceIn(0, 10)
        set(v) = sp.edit().putInt("gradientSwirl", v).apply()

    var gradientSize: Int
        get() = if (!customLook) 100 else sp.getInt("gradientSize", 100).coerceIn(25, 300)
        set(v) = sp.edit().putInt("gradientSize", v).apply()

    /** The shapes of the background look like the sides of something solid (see Shapes.sides). */
    var depth: Boolean
        get() = customLook && Shapes.solid(shape) && sp.getBoolean(depthOf(shape), true)
        set(v) = sp.edit().putBoolean(depthOf(shape), v).apply()

    /** Every shape remembers its own; the one of the diamonds is older. */
    private fun depthOf(kind: String) = if (kind == Shapes.DIAMOND) "depth" else "depth_$kind"

    /** Every background shape has a color of its own instead of showing the gradient through it. */
    var ownFill: Boolean
        get() = customLook && sp.getBoolean("ownFill", true)
        set(v) = sp.edit().putBoolean("ownFill", v).apply()

    /** How solid see-through cards are, in percent: open folders, the tabs, titles. */
    var folderSolid: Int
        get() = if (!customLook) Plain.SOLID else sp.getInt("folderSolid", 80)
        set(v) = sp.edit().putInt("folderSolid", v).apply()

    var font: String
        get() = if (!customLook) "" else sp.getString("font", "") ?: ""
        set(v) = sp.edit().putString("font", v).apply()

    /** Percent of the normal size of all words. */
    var fontSize: Int
        get() = if (!customLook) 100 else sp.getInt("fontSize", 100).coerceIn(70, 130)
        set(v) = sp.edit().putInt("fontSize", v).apply()

    /** Everything set under "Appearance", but not the app icon. */
    private val look = listOf("surface", "raised", "field", "line", "line2", "line3", "accent", "bg", "cell", "alarmTop", "alarmBottom", "inside").map { "color_$it" } +
        listOf("scheme", "gradient", "gradientLight", "gradientSize", "gradientSwirl", "gradientSpeed", "hexSpeed", "ownFill", "font", "boldness", "fontSize")
    private val forms = listOf("shape", "softness", "borderWidth", "fineBorder", "thickBorder", "cellBorder", "cellSize", "folderSolid", "depth", "zeroHour") +
        Shapes.all.map { "depth_" + it.first }

    val hasDefaultLook get() = sp.contains("defaultLook")

    private fun defaultLook() = try {
        org.json.JSONObject(sp.getString("defaultLook", "") ?: "")
    } catch (_: Throwable) {
        null
    }

    /** Whether everything in "Appearance" is as in his saved default. */
    fun isDefaultLook() = defaultLook()?.let { isLook(it) } ?: false

    fun saveDefaultLook() = sp.edit().putString("defaultLook", currentLook().toString()).apply()

    fun loadDefaultLook() {
        loadLook(defaultLook() ?: return)
    }

    /** His own loadouts of it (see Looks). */
    var looks: String
        get() = sp.getString("looks", "") ?: ""
        set(v) = sp.edit().putString("looks", v).apply()

    fun isLook(o: org.json.JSONObject): Boolean {
        val now = sp.all
        return (if (o.has("forms")) look + forms else look).all { (now[it] ?: "").toString() == (o.opt(it) ?: "").toString() }
    }

    fun currentLook(): org.json.JSONObject {
        val o = org.json.JSONObject()
        val now = sp.all
        for (k in look + forms) now[k]?.let { o.put(k, it) }
        return o.put("forms", true)
    }

    fun loadLook(o: org.json.JSONObject) {
        val e = sp.edit()
        // One saved before build 57 knows nothing of shapes and borders, so those stay as they are.
        for (k in if (o.has("forms")) look + forms else look) when (val v = o.opt(k)) {
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
            is String -> e.putString(k, v)
            // It was not set when this was saved.
            else -> e.remove(k)
        }
        e.apply()
    }

    /** One color setting back to what it is in his saved default; without one, to the app's own. */
    fun resetColor(key: String) {
        val saved = try {
            org.json.JSONObject(sp.getString("defaultLook", "{}") ?: "{}").opt(key) as? String
        } catch (_: Throwable) {
            null
        }
        if (saved == null) sp.edit().remove(key).apply() else sp.edit().putString(key, saved).apply()
    }

    /** 1 to 9; 4 is the normal weight. */
    /** The time zone he said is right (see ZoneCheck). */
    var zoneRight: String
        get() = sp.getString("zoneRight", "") ?: ""
        set(v) = sp.edit().putString("zoneRight", v).apply()

    var boldness: Int
        get() = if (!customLook) 4 else sp.getInt("boldness", 4)
        set(v) = sp.edit().putInt("boldness", v).apply()

    /** The keys of alarms and folders in the order he dragged them into. */
    var listOrder: List<String>
        get() = (sp.getString("listOrder", "") ?: "").split('\n').filter { it.isNotEmpty() }
        set(v) { sp.edit().putString("listOrder", v.joinToString("\n")).apply() }

    /** "00:30 AM" instead of "12:30 AM". */
    var zeroHour: Boolean
        get() = sp.getBoolean("zeroHour", false)
        set(v) { sp.edit().putBoolean("zeroHour", v).apply() }

    var iconIndex: Int
        get() = IconList.today(sp.getInt("iconIndex", IconList.DEFAULT), sp.getInt("iconSet", 1))
        set(v) { sp.edit().putInt("iconIndex", v).putInt("iconSet", IconList.SET).apply() }
}
