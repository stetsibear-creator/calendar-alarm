package com.fatherman.calendaralarm

import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Alarms that he made notifications. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KindTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun own(id: String, every: Int = 0) = System.currentTimeMillis().let {
        Alarm("rem:$id@$it", Alarm.SOURCE_REMINDER, "Trash $id", "Every day", it, it, quiet = true, repeatDays = every, repeatAt = if (every > 0) 600 else -1, ring = Ring(loudness = 40), puzzle = "math:easy:add:3")
    }

    /** It never starts an alarm, and one that repeats is there again for the next day, still a notification. */
    @Test fun aRepeatingOneNotifiesAndStaysOne() {
        val a = own("1", 1)
        AlarmStore(app).save(listOf(a))
        assertFalse(AlarmEngine.startRinging(app, a.id))
        val next = AlarmStore(app).load().single()
        assertTrue(next.quiet && next.enabled && !next.ringing)
        assertTrue(next.fireAt > a.fireAt)
        assertEquals(ChimeService.noteId(a), ChimeService.noteId(next))
        assertEquals(ChimeService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
    }

    /** One that comes once stays in the list, switched off. */
    @Test fun aSingleOneStaysSwitchedOff() {
        val a = own("1")
        AlarmStore(app).save(listOf(a))
        assertFalse(AlarmEngine.startRinging(app, a.id))
        assertFalse(AlarmStore(app).load().single().enabled)
    }

    /** Two of them stand beside each other in the phone's notifications. */
    @Test fun twoOfThemBothStay() {
        val s = Robolectric.buildService(ChimeService::class.java).create()
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        for ((i, a) in listOf(own("1"), own("2")).withIndex()) {
            ChimeService.start(app, a)
            s.get().onStartCommand(shadowOf(app).nextStartedService, 0, i + 1)
        }
        assertEquals(setOf("Trash 1", "Trash 2"), nm.allNotifications.map { it.extras.getString("android.title") }.toSet())
    }

    /** A night whose wake-up only notifies has no alarm to wake him, so it does not count as set. */
    @Test fun aNotificationIsNoWakeUp() {
        val a = own("1").copy(source = Alarm.SOURCE_PLAN, role = Planner.WAKE_FINAL, group = "plan:x")
        assertNull(Planner.mainOf(listOf(a)))
        assertEquals("b", Planner.mainOf(listOf(a, a.copy(id = "b", role = Planner.WAKE, quiet = false)))!!.id)
    }
}
