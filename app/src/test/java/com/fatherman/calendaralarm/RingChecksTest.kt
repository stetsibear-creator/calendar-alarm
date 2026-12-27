package com.fatherman.calendaralarm

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.media.AudioManager
import android.os.BatteryManager
import android.os.PowerManager
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer

/** "Are you up?", the battery at bedtime, and the screen after the power button. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RingChecksTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()
    private val min = AlarmLogic.MINUTE
    private val hour = AlarmLogic.HOUR
    private val night = "plan:2027-1-12"

    @Before fun start() = ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }

    /** Off, so nothing of one test is left for the next. */
    @After fun end() = BatteryCheck.clear(app)

    private fun plan(role: String, at: Long, group: String = night, on: Boolean = true, id: String = "$group:$role:$at") =
        Alarm(id, Alarm.SOURCE_PLAN, if (role == Planner.WAKE_FINAL) "WAKE UP NOW" else role, "", at, at, group = group, role = role, enabled = on, snoozeMax = 0)

    private fun rung(a: Alarm) = a.copy(ringing = true, ringingSince = now)
    private val wake = plan(Planner.WAKE_FINAL, now - min, id = "$night:w").copy(puzzle = "math", ring = Ring("sunrise_bells", 80))
    private val leave = plan(Planner.LEAVE, now + hour, id = "$night:l")

    private fun save(vararg a: Alarm) = AlarmStore(app).save(a.toList())
    private fun list() = AlarmStore(app).load()
    private fun one(id: String = wake.id) = list().single { it.id == id }
    /** As if [ms] had gone by. */
    private fun pass(ms: Long) = AlarmStore(app).save(list().map {
        it.copy(fireAt = it.fireAt - ms, eventStart = it.eventStart - ms, upAt = if (it.upAt > 1L) it.upAt - ms else it.upAt)
    })
    private fun note(id: Int): Notification? = shadowOf(app.getSystemService(NotificationManager::class.java)).getNotification(id)
    private fun question() = note(51)
    private fun battery() = note(50)
    private fun off(vararg a: Alarm) {
        save(*a)
        assertTrue(AlarmEngine.dismissRinging(app, true))
        AlarmEngine.sync(app)
    }

    // ---------- are you up? ----------

    @Test fun itAsksAndRingsAgainUntilAnswered() {
        off(rung(wake), leave)
        val w = one()
        assertTrue(UpCheck.waits(w))
        assertEquals(8.0, (w.fireAt - now) / 60_000.0, 0.2)
        assertEquals("Its time in the plan stays", wake.eventStart, w.eventStart)
        assertNull(question())
        // The countdown and Android's next alarm.
        assertNull(Countdown.next(list(), now) { setOf(Planner.WAKE_FINAL) })
        pass(5 * min)
        AlarmEngine.sync(app)
        assertEquals("Are you up?", question()!!.extras.getString(Notification.EXTRA_TITLE))
        assertNotNull(question()!!.fullScreenIntent)
        assertEquals("I'm up", question()!!.actions.single().title)
        assertEquals(3.0, (one().fireAt - System.currentTimeMillis()) / 60_000.0, 0.1)
        // Asked once only, and not lost by looking again.
        AlarmEngine.sync(app)
        assertNotNull(question())
        assertFalse("Not before its time", AlarmEngine.startRinging(app, wake.id))
        pass(3 * min)
        assertTrue(AlarmEngine.startRinging(app, wake.id))
        val again = one()
        assertEquals(listOf(wake.ring, wake.puzzle, wake.title, 0, 0L), listOf(again.ring, again.puzzle, again.title, again.snoozeCount, again.upAt))
        assertFalse("The puzzle has to be solved again", AlarmEngine.dismissRinging(app, false))
        AlarmEngine.sync(app)
        assertNull(question())
        // Turned off again, it asks again.
        assertTrue(AlarmEngine.dismissRinging(app, true))
        assertTrue(UpCheck.waits(one()))
        pass(5 * min)
        AlarmEngine.sync(app)
        assertNotNull(question())
        CheckReceiver().onReceive(app, Intent(CheckReceiver.UP))
        assertNull(question())
        assertFalse(one().enabled || UpCheck.waits(one()))
        assertEquals(one().eventStart, one().fireAt)
        assertEquals("Nothing twice", 2, list().size)
        assertTrue(one(leave.id).enabled)
        // The night goes once its last alarm is over.
        pass(2 * hour)
        AlarmStore(app).save(list().map { if (it.id == leave.id) AlarmLogic.spent(it) else it })
        AlarmEngine.sync(app)
        assertNightGoesInAnHour(2)
    }

    /** Over, so all off, still listed, and deleted an hour on. */
    private fun assertNightGoesInAnHour(count: Int) {
        assertEquals(List(count) { false }, list().map { it.enabled })
        val later = System.currentTimeMillis() + AlarmLogic.NIGHT_STAYS
        assertEquals(setOf(night), AlarmLogic.goneNights(list(), AlarmStore(app).doneTimes(), later))
    }

    @Test fun theOnlyAlarmOfANightStaysUntilHeIsUp() {
        off(rung(wake))
        assertEquals(1, list().size)
        pass(5 * min)
        AlarmEngine.sync(app)
        AlarmEngine.imUp(app)
        assertNightGoesInAnHour(1)
    }

    @Test fun anAnswerTooEarlyOrTooLateChangesNothing() {
        off(rung(wake), leave)
        AlarmEngine.imUp(app)
        assertTrue("Not asked yet", UpCheck.waits(one()))
        save(rung(wake), leave)
        AlarmEngine.imUp(app)
        assertTrue("It rings already", one().ringing)
    }

    @Test fun itSurvivesTheDisk() {
        off(rung(wake), leave)
        assertEquals(list(), AlarmStore(app).also { it.save(list()) }.load())
        pass(5 * min)
        AlarmEngine.sync(app)
        assertEquals(UpCheck.ASKED, one().upAt)
        // A restart takes the notification away.
        app.getSystemService(NotificationManager::class.java).cancelAll()
        UpCheck.afterRestart(app)
        assertNotNull(question())
    }

    @Test fun afterTimeWithThePhoneOffHeIsAskedFirst() {
        off(rung(wake), leave)
        pass(30 * min)
        AlarmEngine.sync(app)
        assertNotNull(question())
        assertEquals(3.0, (one().fireAt - System.currentTimeMillis()) / 60_000.0, 0.1)
        // After hours it is no use any more, and nothing was missed.
        save(rung(wake), leave.copy(fireAt = now + 9 * hour, eventStart = now + 9 * hour))
        AlarmEngine.dismissRinging(app, true)
        pass(4 * hour)
        AlarmEngine.sync(app)
        assertFalse(one().enabled)
        assertNull(note(43))
    }

    @Test fun theQuestionNotShownStillRings() {
        off(rung(wake), leave)
        pass(8 * min)
        assertTrue(AlarmEngine.startRinging(app, wake.id))
    }

    @Test fun deletedOffOrSkippedItIsSilent() {
        fun asked() {
            off(rung(wake), leave)
            pass(5 * min)
            AlarmEngine.sync(app)
            assertNotNull(question())
        }
        asked()
        AlarmEngine.remove(app, setOf(wake.id))
        assertNull(question())
        assertEquals(listOf(leave.id), list().map { it.id })
        asked()
        AlarmEngine.switchPlan(app, night, false)
        assertNull(question())
        assertTrue(list().none { it.enabled })
        asked()
        AlarmEngine.setEnabled(app, wake.id, false)
        assertNull(question())
        AlarmEngine.setEnabled(app, wake.id, true)
        assertFalse("Its time is over", one().enabled)
        asked()
        AlarmEngine.imUp(app, all = true)
        assertNull(question())
        // "No wake-up alarm" for that day.
        val list = listOf(AlarmLogic.spent(wake), leave)
        assertEquals(list, UpCheck.begin(list, listOf(rung(wake)), now, night) { 5 })
        assertTrue(UpCheck.waits(UpCheck.begin(list, listOf(rung(wake)), now, "plan:2027-1-13") { 5 }[0]))
        // The group was switched off while it rang.
        val none = listOf(AlarmLogic.spent(wake), leave.copy(enabled = false, held = true))
        assertEquals(none, UpCheck.begin(none, listOf(rung(wake)), now) { 5 })
        Prefs(app).upCheck = false
        off(rung(wake), leave)
        assertFalse(one().enabled)
    }

    @Test fun noWakeUpAlarmEndsItToo() {
        val today = Planner.comingMorning(now)
        val w = wake.copy(group = today)
        off(rung(w), leave.copy(group = today))
        AlarmEngine.noAlarmTomorrow(app)
        assertTrue(list().none { it.enabled })
    }

    @Test fun onlyTheLastWakeUpAsks() {
        val early = plan(Planner.WAKE, now - min, id = "$night:e")
        val snoozed = plan(Planner.WAKE, now - 2 * min, id = "$night:s").copy(fireAt = now + min, snoozeCount = 1)
        val own = Alarm("rem:1@5", Alarm.SOURCE_REMINDER, "Own", "Reminder", now - min, now - min)
        off(rung(early), rung(own), wake.copy(fireAt = now + min, eventStart = now + min))
        assertTrue(list().none { it.upAt != 0L })
        assertEquals(listOf(true), list().filter { it.enabled }.map { it.id == wake.id })
        // The snoozed earlier one is dropped and does not come back with the check.
        off(rung(wake), snoozed, leave)
        assertFalse(one(snoozed.id).enabled)
        AlarmEngine.imUp(app, all = true)
        assertFalse(one(snoozed.id).enabled || one().enabled)
    }

    @Test fun everyAlarmCanAskButNoCalendarAlarm() {
        val asks = Ring(up = 7)
        val once = Alarm("rem:1@5", Alarm.SOURCE_REMINDER, "Once", "Reminder", now - min, now - min, ring = asks)
        off(rung(once))
        assertEquals(10.0, (one(once.id).fireAt - now) / 60_000.0, 0.2)
        pass(7 * min)
        AlarmEngine.sync(app)
        assertNotNull(question())
        AlarmEngine.imUp(app)
        assertEquals("It stays, switched off", listOf(false), list().map { it.enabled })
        // One that repeats has its next time in the list as well.
        val clock = AlarmLogic.clockMinutes(once)
        val daily = Alarm("rem:2@5", Alarm.SOURCE_REMINDER, "Daily", "Every day", now - min, now - min, ring = asks, repeatDays = 1, repeatAt = clock)
        save(daily)
        assertTrue(AlarmEngine.startRinging(app, daily.id))
        assertTrue(AlarmEngine.dismissRinging(app, true))
        assertEquals(listOf(true, false), list().sortedBy { it.fireAt }.map { UpCheck.waits(it) })
        pass(7 * min)
        AlarmEngine.sync(app)
        pass(3 * min)
        assertTrue(AlarmEngine.startRinging(app, daily.id))
        assertEquals("No second series", 2, list().size)
        assertTrue(AlarmEngine.dismissRinging(app, true))
        AlarmEngine.imUp(app, all = true)
        assertEquals(listOf(1), list().map { it.repeatDays })
        // Deleted while it rang: nothing more to ask.
        save(daily)
        assertTrue(AlarmEngine.startRinging(app, daily.id))
        AlarmEngine.remove(app, list().filter { !it.ringing }.map { it.id }.toSet())
        assertTrue(AlarmEngine.dismissRinging(app, true))
        assertTrue(list().isEmpty())
        // An early wake-up too, and WAKE UP NOW can have it off.
        val early = plan(Planner.WAKE, now - min, id = "$night:e").copy(ring = asks)
        off(rung(early), leave)
        assertTrue(UpCheck.waits(one(early.id)))
        off(rung(wake.copy(ring = Ring(up = 0))), leave)
        assertFalse(one().enabled)
        val event = Alarm("5_1_2", Alarm.SOURCE_CALENDAR, "Event", "", now - min, now - min, ring = asks)
        off(rung(event))
        assertTrue(list().isEmpty())
    }

    // ---------- battery ----------

    private fun charge(level: Int, plugged: Boolean = false) {
        @Suppress("DEPRECATION")
        app.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).putExtra(BatteryManager.EXTRA_LEVEL, level).putExtra(BatteryManager.EXTRA_SCALE, 100)
                .putExtra(BatteryManager.EXTRA_PLUGGED, if (plugged) BatteryManager.BATTERY_PLUGGED_AC else 0)
        )
        ShadowLooper.idleMainLooper()
    }

    /** Get ready, get in bed, sleep time [ago] minutes ago, then 8.5 hours to the wake-ups. */
    private fun whole(ago: Long, bedOn: Boolean = true): List<Alarm> {
        val bed = now - ago * min
        val up = bed + 510 * min
        return listOf(
            plan(Planner.BED_WARN, bed - 60 * min, on = bed - 60 * min > now), plan(Planner.BED_WIND, bed - 45 * min, on = bed - 45 * min > now),
            plan(Planner.BEDTIME, bed, on = bedOn && bed > now), plan(Planner.WAKE, up), plan(Planner.WAKE_FINAL, up + 30 * min), plan(Planner.LEAVE, up + 60 * min)
        )
    }

    @Test fun bedtimeIsBeforeTheLongestGap() {
        val l = whole(-60)
        assertEquals(l[2].eventStart, BatteryCheck.checkAt(l.shuffled()))
        // Deleted: the one before it counts.
        assertEquals(l[1].eventStart, BatteryCheck.checkAt(l.filter { it.role != Planner.BEDTIME }))
        // Renamed or of another kind, the times alone decide.
        assertEquals(l[2].eventStart, BatteryCheck.checkAt(l.map { it.copy(role = Planner.ADDED) }))
        // A snooze does not move it.
        assertEquals(l[2].eventStart, BatteryCheck.checkAt(l.map { if (it.role == Planner.BEDTIME) it.copy(fireAt = it.fireAt + 10 * min) else it }))
        val morning = l.drop(3)
        assertEquals(morning[0].eventStart - 8 * hour, BatteryCheck.checkAt(morning))
        assertEquals(l[4].fireAt, BatteryCheck.until(l, now))
        assertEquals("The last one is off", l[3].fireAt, BatteryCheck.until(l.map { if (it.role == Planner.WAKE_FINAL) it.copy(enabled = false) else it }, now))
        assertNull(BatteryCheck.until(l.map { it.copy(enabled = false) }, now))
    }

    @Test fun howMuchBatteryIsEnough() {
        assertEquals(28, BatteryCheck.needed(9.0, BatteryCheck.USUAL))
        assertEquals(10, BatteryCheck.needed(0.0, 2.0))
        assertEquals("No reading", 2.0, BatteryCheck.drain(-1, 50, 5.0), 0.0)
        assertEquals("Too short", 2.0, BatteryCheck.drain(90, 50, 0.5), 0.0)
        assertEquals("Charged since", 2.0, BatteryCheck.drain(40, 90, 5.0), 0.0)
        assertEquals("Half of the evening's 6 an hour", 3.0, BatteryCheck.drain(80, 50, 5.0), 0.001)
        assertEquals("Never more than this", 5.0, BatteryCheck.drain(100, 20, 2.0), 0.0)
    }

    @Test fun aLowBatteryAtBedtimeWarnsUntilItCharges() {
        charge(24)
        AlarmEngine.addGroup(app, emptySet()) { whole(1) }
        val n = battery()!!
        assertEquals("Battery 24%", n.extras.getString(Notification.EXTRA_TITLE))
        val at = ClockFormat("h:mm a").format(java.util.Date(whole(1)[4].fireAt))
        assertEquals("Plug in your phone, or it may die before $at.", n.extras.getString(Notification.EXTRA_TEXT))
        assertTrue(n.timeoutAfter > 0)
        // Once a night.
        app.getSystemService(NotificationManager::class.java).cancel(50)
        AlarmEngine.sync(app)
        assertNull(battery())
        // The next night, taken away by the charger.
        AlarmEngine.addGroup(app, setOf(night)) { whole(1).map { it.copy(group = "$night#2") } }
        assertNotNull(battery())
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        ShadowLooper.idleMainLooper()
        assertNull(battery())
    }

    @Test fun itGoesWithItsAlarms() {
        charge(24)
        AlarmEngine.addGroup(app, emptySet()) { whole(1) }
        assertNotNull(battery())
        AlarmEngine.switchPlan(app, night, false)
        assertNull(battery())
    }

    @Test fun noWarningWhenItIsNotNeeded() {
        charge(60)
        AlarmEngine.addGroup(app, emptySet()) { whole(1) }
        assertNull(battery())
        charge(5, plugged = true)
        AlarmEngine.addGroup(app, setOf(night)) { whole(1) }
        assertNull(battery())
        charge(5)
        // Bedtime is still to come: it waits for it, with the bedtime alarm on or off.
        for (on in listOf(true, false)) {
            Prefs(app).batteryChecked = emptyMap()
            AlarmEngine.addGroup(app, setOf(night)) { whole(-60, on) }
            assertNull(battery())
            val plans = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms.map { it.triggerAtTime }
            assertTrue((whole(-60)[2].eventStart + 5_000L) in plans)
        }
        Prefs(app).batteryWarn = false
        AlarmEngine.addGroup(app, setOf(night)) { whole(1) }
        assertNull(battery())
    }

    // ---------- the power button ----------

    private fun idle(s: Long) = ShadowLooper.idleMainLooper(s, TimeUnit.SECONDS)

    private fun press(on: Boolean) {
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(on)
        app.sendBroadcast(Intent(if (on) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF))
        ShadowLooper.idleMainLooper()
    }

    @Test fun thePowerButtonDarkensItForTenSeconds() {
        val a = Alarm("rem:1@5", Alarm.SOURCE_REMINDER, "A", "Reminder", now, now)
        save(a)
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(true)
        val s = Robolectric.buildService(AlarmService::class.java,
            Intent(app, AlarmService::class.java).setAction(AlarmService.ACTION_RING).putExtra(AlarmService.EXTRA_ID, a.id)).create()
        s.startCommand(0, 1)
        fun shown() = shadowOf(s.get()).lastForegroundNotificationId
        AlarmService.screenShown()
        assertEquals(42, shown())
        press(false)
        idle(9)
        assertEquals("Not yet", 42, shown())
        idle(2)
        assertEquals("A new notice", 52, shown())
        assertNotNull(shadowOf(s.get()).lastForegroundNotification.fullScreenIntent)
        assertTrue("And it still rings", AlarmService.running)
        press(true)
        AlarmService.screenShown()
        idle(30)
        assertEquals("Left alone while lit", 52, shown())
        // Every time.
        press(false)
        idle(11)
        assertEquals(42, shown())
        press(true)
        // Lit again by himself before that.
        press(false)
        idle(5)
        press(true)
        idle(10)
        assertEquals(42, shown())
        // Not during a call, but after it.
        val audio = app.getSystemService(AudioManager::class.java)
        audio.mode = AudioManager.MODE_IN_CALL
        press(false)
        idle(25)
        assertEquals(42, shown())
        audio.mode = AudioManager.MODE_NORMAL
        idle(10)
        assertEquals(52, shown())
        press(true)
        Prefs(app).relight = false
        press(false)
        idle(25)
        assertEquals("Switched off", 52, shown())
        press(true)
        Prefs(app).relight = true
        press(false)
        idle(5)
        s.withIntent(Intent(app, AlarmService::class.java).setAction(AlarmService.ACTION_DISMISS).putExtra(AlarmService.EXTRA_SOLVED, true)).startCommand(0, 2)
        idle(30)
        assertFalse(AlarmService.running)
        assertEquals("Nothing new after it is off", 52, shown())
        assertTrue(shadowOf(s.get()).isForegroundStopped)
        s.destroy()
    }
}
