package com.fatherman.calendaralarm

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** "Notify before". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoticeAheadTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val min = AlarmLogic.MINUTE
    private val at = 1_800_000_000_000L
    private val on = Ring().withAhead(true)
    private fun alarm(ring: Ring? = on, id: String = "rem:a@1") = Alarm(id, Alarm.SOURCE_REMINDER, "Stonks", "", at, at, ring = ring)
    private fun plan(a: Alarm, now: Long = at - 60 * min) = NoticeAhead.plan(a, Ring(), now)

    @Test fun onlyWhatRingsForTheFirstTime() {
        assertEquals(at - 5 * min, plan(alarm())!!.at)
        assertNull("off", plan(alarm(Ring())))
        assertNull("no settings of its own", plan(alarm(null)))
        assertNull("switched off", plan(alarm().copy(enabled = false)))
        assertNull("snoozed", plan(alarm().copy(snoozeCount = 1)))
        assertNull("ringing", plan(alarm().copy(ringing = true)))
        assertNull("only notifies", plan(alarm().copy(quiet = true)))
        assertNull("over", plan(alarm(), at))
    }

    @Test fun sentOnceAndOnlyIfThereWasTime() {
        val p = listOf(plan(alarm())!!)
        val before = NoticeAhead.step(p, emptySet(), at - 60 * min)
        assertTrue(before.due.isEmpty())
        assertEquals(at - 5 * min, before.next)
        val then = NoticeAhead.step(p, before.keep, at - 5 * min)
        assertEquals(1, then.due.size)
        assertNull(then.next)
        assertTrue("not twice", NoticeAhead.step(p, then.keep, at - 4 * min).due.isEmpty())
        assertTrue("set 3 minutes ahead", NoticeAhead.step(p, emptySet(), at - 3 * min).due.isEmpty())
    }

    @Test fun startsAsTheDefaultSays() {
        val d = Ring(ahead = false, aheadMin = 20, aheadRing = Ring(sound = "n_harp", loudness = 30))
        val r = Ring(sound = "x").withAhead(true, Ring(), d)
        assertEquals(20, r.aheadMin)
        assertEquals("n_harp", r.aheadRing!!.sound)
        // Off and on again, it keeps what he set.
        val own = r.copy(aheadMin = 7).withAhead(false).withAhead(true, d)
        assertEquals(7, own.aheadMin)
        assertEquals(own, RingJson.parse(RingJson.write(own).toString()))
        assertEquals("never set, nothing changes", Ring(lightFade = 0), RingJson.parse(RingJson.write(Ring()).toString()))
    }

    @Test fun theNotificationComesAndGoes() {
        val list = listOf(alarm())
        NoticeAhead.sync(app, list, at - 60 * min)
        assertNull(shadowOf(app).nextStartedService)
        NoticeAhead.sync(app, list, at - 5 * min)
        val started = shadowOf(app).nextStartedService
        assertNotNull(started)
        assertEquals("Stonks", started.getStringExtra("title"))
        assertTrue(started.getStringExtra("text")!!.startsWith("Goes off at "))
        NoticeAhead.sync(app, list, at - 4 * min)
        assertNull(shadowOf(app).nextStartedService)
        assertTrue(Prefs(app).noticesAhead.startsWith("s"))
        // It rings now.
        NoticeAhead.sync(app, list.map { it.copy(ringing = true) }, at)
        ShadowLooper.idleMainLooper()
        assertEquals("", Prefs(app).noticesAhead)
    }
}
