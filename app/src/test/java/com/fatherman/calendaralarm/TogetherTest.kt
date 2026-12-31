package com.fatherman.calendaralarm

import android.app.Application
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Vibrator
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer

/** Alarms that ring together, during a call, without a sound, and what they ask for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TogetherTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val players = ArrayList<MediaPlayer>()

    @Before fun start() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        ShadowMediaPlayer.setCreateListener { p, _ -> players.add(p) }
    }

    @After fun end() = ShadowMediaPlayer.setCreateListener(null)

    private fun one(at: Long, r: Ring) = Together.One(at * 1000, r)
    private fun s(n: Long) = n * 1000

    @Test fun theNewestLeadsThenTheStrongerComesIn() {
        val old = Ring(sound = "a", loudness = 60, vibrate = "rapid", power = 90, strobe = "fast", flash = 70)
        val new = Ring(sound = "b", loudness = 20, fade = 40, vibrate = "long", power = 30, strobe = "", flash = 100)
        val m = Together.mix(listOf(one(0, old), one(100, new)), s(100))!!
        assertEquals(20, m.loudness(s(100)))
        assertEquals("its own fade first", 20, m.loudness(s(140)))
        assertEquals(40, m.loudness(s(160)))
        assertEquals(60, m.loudness(s(180)))
        assertEquals("two more minutes", 60, m.loudness(s(300)))
        assertEquals(75, m.loudness(s(320)))
        assertEquals("one and a half times", 90, m.loudness(s(340)))
        assertEquals("long", m.target.vibrate)
        assertEquals(90, m.target.power)
        assertEquals("it has no light of its own", "fast", m.target.strobe)
        assertEquals(70, m.target.flash)
        assertEquals("the light goes on as it was", "fast", m.begins.strobe)
        assertEquals(70, m.begins.flash)
        assertEquals(30, m.begins.power)
    }

    @Test fun allFadesOfTheNewestEndFirst() {
        val list = listOf(one(0, Ring(loudness = 90)), one(60, Ring(loudness = 40, vibrate = "heartbeat", buzzFade = 120)))
        assertEquals(40, Together.mix(list, s(175))!!.loudness(s(175)))
        assertEquals(90, Together.mix(list, s(260))!!.loudness(s(260)))
    }

    @Test fun aThirdGoesByTheFirstTwoMerged() {
        val a = one(0, Ring(loudness = 50, power = 60))
        val b = one(10, Ring(loudness = 20, power = 80))
        val soon = Together.mix(listOf(a, b, one(60, Ring(loudness = 10, power = 10))), s(60))!!
        assertEquals(50, soon.target.loudness)
        assertEquals(80, soon.target.power)
        val late = Together.mix(listOf(a, b, one(400, Ring(loudness = 10))), s(400))!!
        assertEquals("already half as loud again", 75, late.target.loudness)
        assertEquals("never past the phone's highest", 100, late.loudness(s(2000)))
        assertNull(Together.mix(listOf(a), 0))
    }

    @Test fun oneWithoutSoundTakesTheOthers() {
        val m = Together.mix(listOf(one(0, Ring(sound = "a", loudness = 80)), one(10, Ring(sound = Sounds.OFF))), s(10))!!
        assertEquals("the other one's just goes on", 80, m.loudness(s(10)))
        assertTrue(m.own.silent)
        assertEquals("a", m.target.sound)
        assertEquals(80, m.loudness(s(40)))
    }

    // ---------- rung for real ----------

    private fun alarm(id: String, r: Ring, puzzle: String = "", group: String = "", since: Long = 0) = System.currentTimeMillis().let {
        Alarm(id, if (group.isEmpty()) Alarm.SOURCE_REMINDER else Alarm.SOURCE_PLAN, id, "", it - 500, it - 500, ring = r, puzzle = puzzle, group = group,
            ringing = since > 0, ringingSince = since)
    }

    private fun service() = Robolectric.buildService(AlarmService::class.java, Intent(app, AlarmService::class.java)).create()

    private fun send(s: ServiceController<AlarmService>, action: String, vararg ids: String) {
        s.withIntent(Intent(app, AlarmService::class.java).setAction(action).putExtra(AlarmService.EXTRA_ID, ids.first()).putExtra(AlarmService.EXTRA_SOLVED, true)
            .putExtra(AlarmService.EXTRA_SHOWN, arrayOf(*ids))).startCommand(0, 1)
    }

    private fun pass(seconds: Long) = ShadowLooper.idleMainLooper(seconds, TimeUnit.SECONDS)
    private fun volume() = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    private fun step(percent: Int) = AlarmLogic.volumeStep(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), percent)
    private fun plays() = players.count { shadowOf(it).isReallyPlaying }

    @Test fun aQuieterOneTakesOverAndGetsLouder() {
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(loudness = 60))))
        val s = service()
        send(s, AlarmService.ACTION_RING, "rem:1@1")
        assertEquals(step(60), volume())
        pass(20)
        AlarmEngine.put(app, alarm("rem:2@2", Ring(loudness = 15)))
        send(s, AlarmService.ACTION_RING, "rem:2@2")
        assertEquals(step(15), volume())
        assertEquals(1, plays())
        pass(33)
        assertEquals("merged", step(60), volume())
        pass(155)
        assertEquals("louder", step(90), volume())
        assertEquals(1, plays())
        send(s, AlarmService.ACTION_DISMISS, "rem:1@1", "rem:2@2")
        assertFalse(AlarmService.running)
        assertEquals(0, plays())
    }

    @Test fun oneThatIsPutOffTakesItsVolumeAlong() {
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(loudness = 90, choose = true))))
        val s = service()
        send(s, AlarmService.ACTION_RING, "rem:1@1")
        AlarmEngine.put(app, alarm("rem:2@2", Ring(loudness = 15)))
        pass(1)
        send(s, AlarmService.ACTION_RING, "rem:2@2")
        pass(35)
        assertEquals(step(90), volume())
        s.withIntent(Intent(app, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE).putExtra(AlarmService.EXTRA_SHOWN, arrayOf("rem:1@1"))
            .putExtra(AlarmService.EXTRA_MINUTES, 5)).startCommand(0, 1)
        assertEquals(step(15), volume())
        assertEquals(1, plays())
        s.destroy()
    }

    @Test fun vibrationOnly() {
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(sound = Sounds.OFF, vibrate = Ring.PULSE))))
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        val s = service()
        send(s, AlarmService.ACTION_RING, "rem:1@1")
        val buzz = shadowOf(s.get().getSystemService(Vibrator::class.java))
        pass(10)
        assertTrue(AlarmService.running)
        assertEquals(0, plays())
        assertEquals("the volume is left alone", 2, volume())
        assertTrue(buzz.isVibrating)
        AlarmService.quietNow()
        assertFalse(buzz.isVibrating)
        pass(Prefs(app).quietSeconds + 1L)
        assertTrue(buzz.isVibrating)
        // One with a sound joins it.
        AlarmEngine.put(app, alarm("rem:2@2", Ring(sound = "sunrise_bells", loudness = 40)))
        send(s, AlarmService.ACTION_RING, "rem:2@2")
        assertEquals(1, plays())
        send(s, AlarmService.ACTION_DISMISS, "rem:1@1", "rem:2@2")
        assertEquals(0, plays())
    }

    @Test fun aCallPausesItAndItGoesOnAfterwards() {
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(loudness = 80, vibrate = Ring.PULSE))))
        val s = service()
        send(s, AlarmService.ACTION_RING, "rem:1@1")
        val buzz = shadowOf(s.get().getSystemService(Vibrator::class.java))
        pass(5)
        for (mode in listOf(AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_CALL)) {
            audio.mode = mode
            pass(if (mode == AudioManager.MODE_IN_CALL) 600 else 20)
            assertEquals("quiet in mode $mode", 0, plays())
            assertFalse(buzz.isVibrating)
            assertTrue(AlarmService.running)
        }
        audio.mode = AudioManager.MODE_NORMAL
        pass(2)
        assertEquals(1, plays())
        assertEquals(step(80), volume())
        assertTrue(buzz.isVibrating)
        // A call nobody ended does not hold it forever.
        audio.mode = AudioManager.MODE_IN_CALL
        pass(5)
        assertEquals(0, plays())
        pass(Calls.LONGEST_CALL / 1000)
        assertEquals(1, plays())
        audio.mode = AudioManager.MODE_NORMAL
        pass(2)
        // An app that forgot to end its call does not silence it, and nor does a phone stuck in ringing.
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        pass(5)
        assertEquals(1, plays())
        audio.mode = AudioManager.MODE_RINGTONE
        pass(130)
        assertEquals(1, plays())
        audio.mode = AudioManager.MODE_NORMAL
        s.destroy()
    }

    @Test fun itBeginsAfterACall() {
        audio.mode = AudioManager.MODE_IN_CALL
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(loudness = 80, vibrate = Ring.PULSE, twoAfter = 10, twoStop = true, stepTwo = Ring()))))
        val s = service()
        send(s, AlarmService.ACTION_RING, "rem:1@1")
        pass(60)
        assertEquals(0, plays())
        assertTrue("it does not turn itself off unheard", AlarmService.running)
        audio.mode = AudioManager.MODE_NORMAL
        pass(2)
        assertEquals(1, plays())
        s.destroy()
    }

    // ---------- puzzles ----------

    private val scan = Puzzles.scanSpec(listOf("a"))

    @Test fun aCodeIsAskedForTenMinutesAndNotAwayFromHome() {
        val a = alarm("rem:1@1", Ring(), "math+$scan", since = 1000)
        val min = AlarmLogic.MINUTE
        assertEquals(listOf("math", scan), AlarmLogic.puzzles(a, 1000 + 9 * min))
        assertEquals(listOf("math"), AlarmLogic.puzzles(a, 1000 + 10 * min))
        assertEquals(listOf("math"), AlarmLogic.puzzles(a, 1000, away = true))
        val only = a.copy(puzzle = scan)
        assertEquals(emptyList<String>(), AlarmLogic.puzzles(only, 1000 + 10 * min))
        assertEquals(listOf("memory:hard:1"), AlarmLogic.puzzles(only, 1000, away = true))
        assertEquals(1, Puzzles.repeats(Puzzles.AWAY))
        assertEquals("hard", Puzzles.level(Puzzles.AWAY))
        assertEquals("nothing to do with it", listOf("math"), AlarmLogic.puzzles(a.copy(puzzle = "math"), 1000 + 60 * min, away = true))
    }

    private fun find(v: View, match: (TextView) -> Boolean): View? =
        if (v is TextView && match(v)) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it), match) } }

    private fun AlarmActivity.shows(words: String) = find(window.decorView) { it.text.toString() == words } != null
    private fun AlarmActivity.tap(words: String) {
        val v = find(window.decorView) { it.text.startsWith(words) && it.hasOnClickListeners() }
        assertNotNull(words, v)
        v!!.performClick()
        ShadowLooper.idleMainLooper()
    }

    private fun AlarmActivity.sum() {
        val q = (find(window.decorView) { it.text.endsWith("= ?") } as TextView).text.split(' ')
        for (c in (q[0].toInt() + q[2].toInt()).toString()) tap(c.toString())
        fun check(v: View): View? = if (v.contentDescription == "Check answer") v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { check(g.getChildAt(it)) } }
        check(window.decorView)!!.performClick()
        ShadowLooper.idleMainLooper()
    }

    private fun dismissed() = generateSequence { shadowOf(app).nextStartedService }.firstOrNull { it.action == AlarmService.ACTION_DISMISS }

    @Test fun allPuzzlesOfAllAlarmsAndWhatIsSolvedStaysSolved() {
        val now = System.currentTimeMillis()
        val sum = "math:easy:add:1"
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(), sum, since = now - 5)))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        a.tap("Dismiss: Math")
        // The second one starts while the first one's puzzle is open.
        AlarmStore(app).save(AlarmStore(app).load() + alarm("rem:2@2", Ring(), sum, since = now))
        app.sendBroadcast(Intent(AlarmService.ACTION_UPDATE).setPackage(app.packageName))
        ShadowLooper.idleMainLooper()
        assertTrue(a.shows("Puzzle 1 of 2"))
        a.sum()
        assertNull("not off yet", dismissed())
        assertTrue(a.shows("Puzzle 2 of 2"))
        a.sum()
        assertEquals(listOf("rem:1@1", "rem:2@2"), dismissed()!!.getStringArrayExtra(AlarmService.EXTRA_SHOWN)!!.sorted())
    }

    @Test fun aCodeThatIsNoLongerAskedLeavesAPlainDismiss() {
        val now = System.currentTimeMillis()
        AlarmStore(app).save(listOf(alarm("rem:1@1", Ring(), scan, since = now)))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        a.tap("Dismiss: Scan")
        AlarmStore(app).save(AlarmStore(app).load().map { it.copy(ringingSince = now - 10 * AlarmLogic.MINUTE) })
        app.sendBroadcast(Intent(AlarmService.ACTION_UPDATE).setPackage(app.packageName))
        ShadowLooper.idleMainLooper()
        assertTrue(a.shows("Dismiss"))
        a.tap("Dismiss")
        assertNotNull(dismissed())
    }

    // ---------- the rest of the review ----------

    @Test fun oneCalendarAlarmCanBeSwitchedOff() {
        val p = Prefs(app)
        val at = System.currentTimeMillis() + AlarmLogic.HOUR
        fun a(before: Int) = (at - before * AlarmLogic.MINUTE).let { Alarm("7_${at}_$it", Alarm.SOURCE_CALENDAR, "Dentist", "", it, at) }
        val all = listOf(a(10), a(0))
        CalendarExtras.switch(p, a(10), false, true)
        assertEquals(listOf(false, true), CalendarExtras.apply(p, all).map { it.enabled })
        assertFalse("nothing else is its own", CalendarExtras.has(p, a(10)))
        CalendarExtras.switch(p, a(10), true, true)
        assertEquals(listOf(true, true), CalendarExtras.apply(p, all).map { it.enabled })
        assertNull(CalendarExtras.own(p, a(10), true))
        // The whole event off, one of it on again, that one only as a notification.
        CalendarExtras.save(p, a(0), false, true, CalendarExtras.full(p, null).copy(off = true))
        CalendarExtras.save(p, a(0), true, true, CalendarExtras.full(p, null).copy(quiet = true))
        assertEquals(listOf(false to false, true to true), CalendarExtras.apply(p, all).map { it.enabled to it.quiet })
        // Off and over, it leaves the list; it is not kept as one that still has to ring.
        val off = a(0).copy(enabled = false, fireAt = 5)
        assertEquals(emptyList<Alarm>(), AlarmLogic.mergeCalendar(listOf(off), emptySet(), emptyList(), 10_000_000))
    }

    @Test fun theNextDayBeginsWhenHeSays() {
        val zone = java.util.TimeZone.getTimeZone("America/Chicago")
        val c = java.util.Calendar.getInstance(zone)
        c.set(2027, 0, 12, 14, 0, 0)
        try {
            assertEquals("plan:2027-1-13", Planner.comingMorning(c.timeInMillis, zone))
            Prefs(app).dayTurn = 15 * 60
            assertEquals("plan:2027-1-12", Planner.comingMorning(c.timeInMillis, zone))
        } finally {
            Prefs(app).dayTurn = Planner.NOON
        }
    }

    @Test fun theBannerStaysAwayUntilSomethingNewIsWrong() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun fixes() = find(a.window.decorView) { it.text.toString() == "Fix" && it.isShown } != null
        fun knob(v: View): View? = if (v.contentDescription?.contains(" to fix, ") == true && v is TextView) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { knob(g.getChildAt(it)) } }
        a.problems = listOf(Health.Item.BATTERY, Health.Item.SYNC)
        a.render()
        assertTrue(fixes())
        val k = knob(a.window.decorView)!! as TextView
        assertTrue(k.text.toString(), k.text.endsWith("2"))
        k.performClick()
        assertFalse(fixes())
        a.problems = listOf(Health.Item.BATTERY)
        a.render()
        assertFalse(fixes())
        a.problems = listOf(Health.Item.BATTERY, Health.Item.SYNC)
        a.render()
        assertTrue("it came back", fixes())
    }
}
