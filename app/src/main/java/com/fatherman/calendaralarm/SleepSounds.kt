package com.fatherman.calendaralarm

import android.content.Context
import com.fatherman.lucidalarms.Store

/** Whether Sleep sounds is switched on. The setting itself lives in the page of the Lucid tab, which says so here. */
object SleepSounds {
    private const val KEY = "sleepSounds"

    fun on(ctx: Context) = Store.prefs(ctx).getBoolean(KEY, false)

    /** The tab was used, but by a version that did not say it yet. */
    fun unknown(ctx: Context) = Store.prefs(ctx).let { it.all.isNotEmpty() && !it.contains(KEY) }

    fun set(ctx: Context, on: Boolean) {
        Store.prefs(ctx).edit().putBoolean(KEY, on).apply()
    }
}
