package com.fatherman.calendaralarm

import android.content.Context
import android.provider.Settings
import android.telephony.TelephonyManager
import java.util.TimeZone

/**
 * Alarms always go by the phone's own clock and follow it into another time zone (AlarmEngine.followTimeZone).
 * This only notices when the phone's clock itself may be wrong, so the app can ask.
 */
object ZoneCheck {
    /** The phone sets both its time and its time zone by itself. */
    private fun automatic(ctx: Context) = Settings.Global.getInt(ctx.contentResolver, Settings.Global.AUTO_TIME, 1) != 0 &&
        Settings.Global.getInt(ctx.contentResolver, Settings.Global.AUTO_TIME_ZONE, 1) != 0

    /** The country of the cell towers around, like "us", or "" without any. */
    private fun country(ctx: Context) = ctx.getSystemService(TelephonyManager::class.java)?.networkCountryIso.orEmpty().lowercase()

    /** What he said yes to. Another zone, country or setting is a new question. */
    private fun now(ctx: Context) = listOf(TimeZone.getDefault().id, country(ctx), automatic(ctx)).joinToString("|")

    /** Whether it is the time of [zone] anywhere in [country]. */
    fun fits(zone: TimeZone, country: String, at: Long): Boolean {
        if (country.length != 2) return true
        val there = android.icu.util.TimeZone.getAvailableIDs(android.icu.util.TimeZone.SystemTimeZoneType.ANY, country.uppercase(), null)
        return there.isEmpty() || there.any { TimeZone.getTimeZone(it).getOffset(at) == zone.getOffset(at) }
    }

    fun ok(ctx: Context): Boolean = try {
        automatic(ctx) && fits(TimeZone.getDefault(), country(ctx), System.currentTimeMillis()) || Prefs(ctx).zoneRight == now(ctx)
    } catch (_: Throwable) {
        true
    }

    fun confirm(ctx: Context) {
        Prefs(ctx).zoneRight = now(ctx)
    }
}
