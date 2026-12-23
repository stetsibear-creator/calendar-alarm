package com.fatherman.calendaralarm

import android.content.Context
import android.content.SharedPreferences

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

    var rampUp: Boolean
        get() = sp.getBoolean("rampUp", true)
        set(v) { sp.edit().putBoolean("rampUp", v).apply() }

    /** Percent of the phone's highest alarm volume. The phone is set to this while an alarm rings. */
    var loudness: Int
        get() = sp.getInt("loudness", 100)
        set(v) { sp.edit().putInt("loudness", v).apply() }

    /** Boosts the sound past the phone's normal highest volume. */
    var extraLoud: Boolean
        get() = sp.getBoolean("extraLoud", true)
        set(v) { sp.edit().putBoolean("extraLoud", v).apply() }

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) { sp.edit().putBoolean("vibrate", v).apply() }

    var lookaheadDays: Int
        get() = sp.getInt("lookaheadDays", 30)
        set(v) { sp.edit().putInt("lookaheadDays", v).apply() }

    /** Key of a built-in sound, or "custom". */
    var soundKey: String
        get() = sp.getString("soundKey", "soft_chimes") ?: "soft_chimes"
        set(v) { sp.edit().putString("soundKey", v).apply() }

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

    var askedCalendar: Boolean
        get() = sp.getBoolean("askedCalendar", false)
        set(v) { sp.edit().putBoolean("askedCalendar", v).apply() }

    var lastRefresh: Long
        get() = sp.getLong("lastRefresh", 0L)
        set(v) { sp.edit().putLong("lastRefresh", v).apply() }

    var lastError: String
        get() = sp.getString("lastError", "") ?: ""
        set(v) { sp.edit().putString("lastError", v).apply() }

    var favoriteSounds: Set<String>
        get() = sp.getStringSet("favoriteSounds", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("favoriteSounds", HashSet(v)).apply() }

    /** Puzzle for calendar alarms, "" for none. */
    var calendarPuzzle: String
        get() = sp.getString("calendarPuzzle", "") ?: ""
        set(v) { sp.edit().putString("calendarPuzzle", v).apply() }

    /** The sentences the typing puzzle picks from, one per line. */
    var sentences: List<String>
        get() = (sp.getString("sentences", null) ?: "").split('\n').filter { Puzzles.normalize(it).isNotEmpty() }
            .ifEmpty { Puzzles.DEFAULT_SENTENCES }
        set(v) { sp.edit().putString("sentences", v.joinToString("\n")).apply() }

    /** Saved choices for "minutes from first alarm to out of bed". */
    var outOfBedOptions: List<Int>
        get() = (sp.getString("outOfBedOptions", "15,30,45,60") ?: "").split(',')
            .mapNotNull { it.trim().toIntOrNull() }.sorted()
        set(v) { sp.edit().putString("outOfBedOptions", v.distinct().joinToString(",")).apply() }

    var loadoutsJson: String
        get() = sp.getString("loadouts", "") ?: ""
        set(v) { sp.edit().putString("loadouts", v).apply() }

    var lastLoadout: String
        get() = sp.getString("lastLoadout", "") ?: ""
        set(v) { sp.edit().putString("lastLoadout", v).apply() }

    /** Last "awake by" time, minutes after midnight. */
    var awakeMinutes: Int
        get() = sp.getInt("awakeMinutes", 6 * 60 + 30)
        set(v) { sp.edit().putInt("awakeMinutes", v).apply() }

    /** Last "be there at" time, or -1 when not going anywhere. */
    var arriveMinutes: Int
        get() = sp.getInt("arriveMinutes", -1)
        set(v) { sp.edit().putInt("arriveMinutes", v).apply() }
}
