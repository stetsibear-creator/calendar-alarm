package com.fatherman.calendaralarm

import android.content.Context
import android.content.pm.PackageInfo
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Asks GitHub which Clock is the newest, so the version at the top can tell when this one is behind. */
object Update {
    private const val LATEST = "https://api.github.com/repos/stetsibear-creator/calendar-alarm/releases/latest"
    /** The newest app file itself, its version in its name, so the phone's browser downloads it. */
    fun download(build: Int) = "https://github.com/stetsibear-creator/calendar-alarm/releases/download/latest/Clock-v${build / 10}.${build % 10}.apk"
    private const val APART = 60_000L
    private var asked = 0L

    /** The build number in a release called "Clock - build 111", or 0. */
    fun build(title: String) = Regex("build (\\d+)").find(title)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** A build as its version: build 20 is 2.0. */
    fun version(build: Int) = "${build / 10}.${build % 10}"

    fun label(installed: Int, latest: Int) =
        if (latest > installed) "v ${version(installed)} / v ${version(latest)} (Old version)" else "v ${version(installed)}"

    @Suppress("DEPRECATION")
    private fun info(ctx: Context): PackageInfo = ctx.packageManager.getPackageInfo(ctx.packageName, 0)

    // Its own file, which no backup holds: it says nothing about him.
    private fun prefs(ctx: Context) = Storage.ctx(ctx).getSharedPreferences("updates", Context.MODE_PRIVATE)

    fun newest(ctx: Context) = prefs(ctx).getInt("latest", 0)

    @Suppress("DEPRECATION")
    fun text(ctx: Context) = label(info(ctx).versionCode, prefs(ctx).getInt("latest", 0))

    /** Looks it up away from the screen; [changed] runs only when there is something else to show. */
    @Suppress("DEPRECATION")
    fun check(ctx: Context, changed: () -> Unit) {
        val now = System.currentTimeMillis()
        // Build 1 is one that was never released, like in the tests.
        if (info(ctx).versionCode <= 1 || now - asked in 0 until APART) return
        asked = now
        val app = ctx.applicationContext
        Thread {
            try {
                val c = URL(LATEST).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                val found = try {
                    build(JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optString("name"))
                } finally {
                    c.disconnect()
                }
                if (found > 0 && found != prefs(app).getInt("latest", 0)) {
                    prefs(app).edit().putInt("latest", found).apply()
                    changed()
                }
            } catch (_: Exception) {
                // No internet: what was found last still counts.
            }
        }.start()
    }
}
