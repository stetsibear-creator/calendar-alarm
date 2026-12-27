package com.fatherman.calendaralarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZoneCheckTest {
    private fun zone(id: String) = TimeZone.getTimeZone(id)
    private val at = 1_798_400_000_000L

    @Test
    fun countryAndZone() {
        assertTrue(ZoneCheck.fits(zone("America/Chicago"), "us", at))
        assertTrue(ZoneCheck.fits(zone("America/Los_Angeles"), "us", at))
        assertFalse(ZoneCheck.fits(zone("America/Chicago"), "jp", at))
        assertFalse(ZoneCheck.fits(zone("America/Chicago"), "gb", at))
        assertTrue(ZoneCheck.fits(zone("Asia/Tokyo"), "jp", at))
        assertTrue(ZoneCheck.fits(zone("Asia/Tokyo"), "", at))
    }

    /** With the phone's automatic time off the app asks, once per place. */
    @Test
    fun asksOnce() {
        val app = RuntimeEnvironment.getApplication()
        android.provider.Settings.Global.putInt(app.contentResolver, android.provider.Settings.Global.AUTO_TIME_ZONE, 0)
        assertFalse(ZoneCheck.ok(app))
        assertTrue(Health.Item.ZONE in Health.problems(app))
        ZoneCheck.confirm(app)
        assertTrue(ZoneCheck.ok(app))
    }

    /** A 7:00 alarm is a 7:00 alarm in every time zone. */
    @Test
    fun alarmsKeepTheirClockTime() {
        val c = Calendar.getInstance(zone("America/Chicago")).apply { timeInMillis = at; set(Calendar.HOUR_OF_DAY, 7); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val a = Alarm("plan:wake@1", Alarm.SOURCE_PLAN, "WAKE UP NOW", "Wake-up", c.timeInMillis, c.timeInMillis)
        val moved = AlarmLogic.rezone(listOf(a), zone("America/Chicago"), zone("Asia/Tokyo")).single()
        val there = Calendar.getInstance(zone("Asia/Tokyo")).apply { timeInMillis = moved.fireAt }
        assertEquals(7, there.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, there.get(Calendar.MINUTE))
    }

    /** Sleep sounds asks for its two permissions in the one red banner, only while it is on, and never counts as a silent alarm. */
    @Test
    fun sleepSoundsInTheBanner() {
        val app = RuntimeEnvironment.getApplication()
        SleepSounds.set(app, false)
        assertTrue(Health.sleep.none { it in Health.problems(app) })
        SleepSounds.set(app, true)
        assertTrue(Health.problems(app).containsAll(Health.sleep))
        assertTrue(Health.extras.containsAll(Health.sleep))
        assertEquals("Sleep sounds may not work right", Health.title(Health.sleep.toList()))
        assertEquals("Alarms may not work right", Health.title(listOf(Health.Item.EXACT, Health.Item.MIC)))
    }
}
