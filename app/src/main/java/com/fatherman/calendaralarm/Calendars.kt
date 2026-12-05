package com.fatherman.calendaralarm

import android.content.Context
import android.provider.CalendarContract

class CalInfo(
    val id: String,
    val rawName: String,
    val account: String,
    val accountType: String
) {
    val isGoogle: Boolean get() = accountType == "com.google"

    /** Holidays, birthdays, contacts and similar auto-made calendars. */
    val isNoise: Boolean
        get() {
            val n = rawName.lowercase()
            return n.contains("holiday") || n.contains("birthday") || n.contains("contacts") ||
                n.contains("important day")
        }

    /** A Google account's own main calendar is named after the account's email. */
    val isMain: Boolean get() = rawName.equals(account, ignoreCase = true)

    /** On by default: real Google calendars, not holidays or birthdays. */
    val defaultOn: Boolean get() = isGoogle && !isNoise

    val displayName: String get() = if (isMain) "Main calendar" else rawName
}

object CalendarList {
    fun load(ctx: Context): List<CalInfo> {
        val out = ArrayList<CalInfo>()
        if (!Scheduler.hasCalendarPermission(ctx)) return out
        val c = ctx.contentResolver.query(
            CalendarContract.Calendars.CONTENT_URI,
            arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.ACCOUNT_TYPE
            ),
            null, null,
            CalendarContract.Calendars.ACCOUNT_NAME + ", " + CalendarContract.Calendars.CALENDAR_DISPLAY_NAME
        )
        c?.use {
            while (it.moveToNext()) {
                out.add(
                    CalInfo(
                        it.getLong(0).toString(),
                        it.getString(1) ?: "Calendar",
                        it.getString(2) ?: "",
                        it.getString(3) ?: ""
                    )
                )
            }
        }
        return out
    }

    /** The calendars that ring: your saved choice, or the defaults if you never chose. */
    fun selectedIds(ctx: Context, prefs: Prefs): Set<String> {
        val saved = prefs.calendarIds
        if (saved != null) return saved
        return load(ctx).filter { it.defaultOn }.map { it.id }.toSet()
    }
}
