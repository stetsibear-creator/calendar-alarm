package com.fatherman.lucidalarms

import android.content.Context
import android.media.AudioManager
import com.fatherman.calendaralarm.AlarmStore
import com.fatherman.calendaralarm.MainActivity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import java.util.TimeZone

/** The Lucid tab and the rest of Clock share one phone: volume, files, notices and one open app. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class TogetherTest {
    private val c: Context get() = RuntimeEnvironment.getApplication()
    private val zone = TimeZone.getDefault()

    @After fun back() = TimeZone.setDefault(zone)

    /** A new list of alarms in the middle of the night must not take the cue sounds away. */
    @Test fun nightKeepsItsCues() {
        val stay = listOf("cue", "cue2", "cf0", "cf11", "dc3", "catch", "remind", "timer")
        val old = System.currentTimeMillis() - 3 * 3_600_000L
        for (n in stay + listOf("n5_0", "n5_1")) Store.fileOf(c, n).let { it.writeText("x"); it.setLastModified(old) }
        Store.setNight(c, JSONArray().put(JSONObject().put("id", "n5_1").put("at", System.currentTimeMillis() + 3_600_000L).put("kind", "deild")))
        for (n in stay + "n5_1") assertTrue(n, Store.fileOf(c, n).exists())
        assertFalse(Store.fileOf(c, "n5_0").exists())
    }

    /** Whichever half raised the volume first remembers how it was; the other one must not remember "all the way up". */
    @Test fun volumeFromBeforeBoth() {
        val clock = AlarmStore(c)
        assertEquals(7, AlarmVolume.before(c, 7))
        clock.savedVolume = 3
        assertEquals(3, AlarmVolume.before(c, 15))
        assertTrue(AlarmVolume.clockHolds(c))
        clock.savedVolume = -1
        Store.prefs(c).edit().putInt("savedVol", 4).apply()
        assertEquals(4, AlarmVolume.before(c, 15))
    }

    @Test fun volumeComesBackAfterTheAppWasClosed() {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
        Store.prefs(c).edit().putInt("savedVol", 2).apply()
        AlarmVolume.afterCutOff(c)
        assertEquals(2, am.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals(-1, Store.prefs(c).getInt("savedVol", -1))
    }

    /** Two hours west, the checks still end when the clock there says so. */
    @Test fun checksFollowTheClock() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val now = System.currentTimeMillis()
        val k = java.util.Calendar.getInstance().also { it.timeInMillis = now + 4 * 3_600_000L }
        val end = k.get(java.util.Calendar.HOUR_OF_DAY) * 60 + k.get(java.util.Calendar.MINUTE)
        val s = (end + 1) % 1440
        assertEquals("ok", DayCue.set(c, JSONObject().put("on", true).put("day", now).put("start", s).put("end", end).put("lo", 5).put("hi", 9).put("quiet", JSONArray()).toString()))
        val before = DayCue.until(c)
        val n = DayCue.checks(c).size
        TimeZone.setDefault(TimeZone.getTimeZone("America/Denver"))
        DayCue.moved(c)
        assertEquals(before + 2 * 3_600_000L, DayCue.until(c))
        assertTrue(DayCue.checks(c).size > n)
        assertTrue(DayCue.checks(c).all { it.at < DayCue.until(c) })
        // Far enough east, the day is over.
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        DayCue.moved(c)
        assertEquals(0L, DayCue.until(c))
    }

    /** A tap on a notice goes to its place in the app that is open. */
    @Test fun noticeUsesTheOpenApp() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup()
        a.newIntent(MainActivity.open(c, MainActivity.TIMER))
        val out = android.os.Bundle().also { a.saveInstanceState(it) }
        assertEquals(MainActivity.TIMER, out.getString(MainActivity.EXTRA_TAB))
    }

    /** One on its way out must not say that the app is closed. */
    @Test fun leavingOneDoesNotCloseTheOther() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup()
        val b = Robolectric.buildActivity(MainActivity::class.java).setup()
        a.pause().stop()
        assertTrue(MainActivity.showing)
        assertTrue(LucidTab.visible)
        b.pause().stop()
        assertFalse(MainActivity.showing)
    }
}
