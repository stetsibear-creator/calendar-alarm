package com.fatherman.lucidalarms

import android.content.Context
import android.media.AudioManager
import com.fatherman.calendaralarm.Alarm
import com.fatherman.calendaralarm.AlarmEngine
import com.fatherman.calendaralarm.AlarmStore
import com.fatherman.calendaralarm.MainActivity
import com.fatherman.calendaralarm.Planner
import com.fatherman.calendaralarm.Prefs
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import java.util.Calendar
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

    // ---------- the reality check generator ----------

    private fun at(plus: Int, hour: Int, minute: Int = 0) = Calendar.getInstance().also {
        it.clear(Calendar.MILLISECOND)
        it.add(Calendar.DAY_OF_MONTH, plus)
        it.set(Calendar.HOUR_OF_DAY, hour)
        it.set(Calendar.MINUTE, minute)
        it.set(Calendar.SECOND, 0)
    }.timeInMillis

    private fun clock(t: Long) = Calendar.getInstance().let { it.timeInMillis = t; it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    private fun quiet(vararg hours: Int) = JSONArray().also { a -> for (i in hours.indices step 2) a.put(JSONObject().put("from", hours[i] * 60).put("to", hours[i + 1] * 60)) }

    private fun cfg(from: Int, to: Int, quiet: JSONArray = JSONArray(), lo: Int = 5, hi: Int = 9) =
        JSONObject().put("start", from * 60).put("end", to * 60).put("lo", lo).put("hi", hi).put("quiet", quiet)

    private fun make(now: Long, o: JSONObject) = DayCue.make(c, o.put("slot", DayCue.state(c, now).getInt("slot")).toString(), now)

    /** 10 AM to 2 AM with a quiet time over midnight; the next day is made while it still runs, and each goes without the other. */
    @Test fun checksPastMidnight() {
        val evening = at(1, 20)
        assertEquals("hours", make(evening, JSONObject()).getString("err"))
        val n = make(evening, cfg(10, 2, quiet(23, 1, 13, 14))).getInt("n")
        val first = DayCue.days(c, evening).single()
        assertEquals(n, first.list.size)
        assertEquals(DayCue.coming(evening), first.day)
        assertTrue(first.list.first().at in at(2, 10, 5)..at(2, 10, 9))
        assertTrue(first.list.last().at in at(3, 1, 5)..at(3, 2))
        assertTrue(first.list.none { clock(it.at) >= 23 * 60 || clock(it.at) < 60 || clock(it.at) in 13 * 60 until 14 * 60 })
        // Up late, at 1 AM: that day is still running, and the one to set is the day he wakes up into.
        val late = at(3, 1)
        assertFalse(DayCue.handled(c, late))
        make(late, cfg(10, 2))
        val both = DayCue.days(c, late)
        assertEquals(2, both.size)
        assertEquals(first.day, both[0].day)
        assertTrue(both[0].slot != both[1].slot)
        assertTrue(DayCue.handled(c, late))
        assertTrue(both[1].list.first().at > at(3, 10))
        // Made again, it takes the place of its own day only.
        make(late, cfg(12, 13))
        assertEquals(listOf(first.day, both[1].day), DayCue.days(c, late).map { it.day })
        assertTrue(DayCue.days(c, late)[1].list.last().at < at(3, 13))
        // One off, the other stays; after the last one of a folder it is gone.
        DayCue.delete(c, both[1].day)
        assertEquals(first.day, DayCue.days(c, late).single().day)
        assertFalse(DayCue.handled(c, late))
        make(late, cfg(10, 2))
        DayCue.delete(c, first.day)
        assertEquals(both[1].day, DayCue.days(c, late).single().day)
        // Finished, it stays for an hour, like the folder of the alarms.
        assertTrue(DayCue.days(c, at(4, 2)).single().over(at(4, 2)))
        assertTrue(DayCue.days(c, at(4, 3)).isEmpty())
        // Hours that are over, and quiet times that leave nothing.
        assertEquals("over", make(at(4, 9), cfg(7, 8)).getString("err"))
        assertEquals("none", make(late, cfg(10, 12, quiet(9, 13))).getString("err"))
    }

    /** Set in the middle of its hours, the times before are in the folder too, switched off; those that pass stay. */
    @Test fun whatHasPassedStaysSwitchedOff() {
        val now = at(2, 11)
        val n = make(now, cfg(8, 20)).getInt("n")
        val d = DayCue.days(c, now).single()
        val (past, ahead) = d.list.partition { it.at <= now }
        assertTrue(past.size in 19..36)
        assertTrue(past.none { it.on })
        assertTrue(past.first().at in at(2, 8, 5)..at(2, 8, 9))
        assertTrue(ahead.all { it.on })
        assertEquals(n, ahead.size)
        assertEquals(d.list.size, d.made)
        // One generated as past is never played late.
        assertEquals(null, DayCue.due(c, now))
        val later = at(2, 15)
        assertEquals(d.list.size, DayCue.days(c, later).single().list.size)
        assertEquals(ahead.count { it.at > later }, DayCue.days(c, later).single().ahead(later).size)
        // Nothing left to come: no folder at all.
        assertEquals("over", make(now, cfg(8, 10)).getString("err"))
    }

    /** Each time belongs to its own folder, with that folder's sounds; switched off ones stay silent. */
    @Test fun eachFolderPlaysItsOwn() {
        val evening = at(1, 20)
        make(evening, cfg(10, 2))
        val late = at(3, 1)
        make(late, cfg(10, 2))
        val (a, b) = DayCue.days(c, late)
        assertEquals(a.day, DayCue.due(c, a.list.last().at)?.day)
        assertEquals(b.day, DayCue.due(c, b.list.first().at + 20_000L)?.day)
        assertEquals(null, DayCue.due(c, b.list.first().at - 60_000L))
        DayCue.setCheck(c, b.day, b.list.first().at, false)
        assertEquals(null, DayCue.due(c, b.list.first().at))
        DayCue.pause(c, a.day, true)
        assertEquals(null, DayCue.due(c, a.list.last().at))
        // A restart changes nothing.
        DayCue.restore(c)
        assertEquals(2, DayCue.days(c, late).size)
        // In a backup and back.
        val kept = JSONArray(DayCue.keep(c))
        DayCue.replaced(c)
        assertTrue(DayCue.days(c, late).isEmpty())
        assertTrue(DayCue.takeBack(c))
        assertFalse(DayCue.takeBack(c))
        for (i in 0 until kept.length()) DayCue.put(c, kept.getJSONObject(i).toString())
        assertEquals(listOf(true, false), DayCue.days(c, late).map { it.paused })
        assertFalse(DayCue.days(c, late)[1].list.first().on)
    }

    /** The night the clocks change, active hours still begin and end when the clock says so. */
    @Test fun checksWhenTheClocksChange() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/Chicago"))
        fun hours(day: String, from: Int, to: Int) = DayCue.window(day, cfg(from, to)).let { (a, b) -> (b - a) / 3_600_000L }
        assertEquals(16L, hours("2027-3-13", 10, 3))
        assertEquals(16L, hours("2027-3-12", 10, 2))
        assertEquals(17L, hours("2027-11-6", 10, 2))
        assertEquals(23L, hours("2027-3-14", 0, 0))
        val o = cfg(22, 6, quiet(23, 1))
        val (from, until) = DayCue.window("2027-11-6", o)
        val all = DayCue.times(o, from, until)
        assertTrue(all.none { clock(it) >= 23 * 60 || clock(it) < 60 })
        assertTrue(all.last() > until - 10 * 60_000L)
    }

    /** Two hours west, everything goes by the clock there. */
    @Test fun checksFollowTheClock() {
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        val evening = at(1, 20)
        make(evening, cfg(10, 2))
        val late = at(3, 0, 30)
        make(late, cfg(10, 20))
        val b = DayCue.days(c, late)[1]
        DayCue.setCheck(c, b.day, b.list[3].at, false)
        val clocks = b.list.map { clock(it.at) }
        TimeZone.setDefault(TimeZone.getTimeZone("America/Denver"))
        DayCue.moved(c, late)
        val (one, two) = DayCue.days(c, late)
        // 10:30 PM there: the day that runs goes on until 2 AM there.
        assertTrue(one.list.last().at > late + 3 * 3_600_000L)
        assertTrue(one.list.last().at < late + 3 * 3_600_000L + 30 * 60_000L)
        // The day to come only moves, one by one.
        assertEquals(clocks, two.list.map { clock(it.at) })
        assertEquals(listOf(3), two.list.indices.filter { !two.list[it].on })
        // Far enough east, the first day is over.
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        DayCue.moved(c, late)
        assertEquals(b.day, DayCue.days(c, late).single { !it.over(late) }.day)
    }

    /** A day that was switched on in the version before goes on as a folder, days of the week in its quiet times included. */
    @Test fun oldDayGoesOn() {
        val now = System.currentTimeMillis()
        val list = JSONArray().put(JSONObject().put("at", now - 60_000L).put("on", true)).put(JSONObject().put("at", now + 60_000L).put("on", false)).put(JSONObject().put("at", now + 120_000L).put("on", true))
        val end = Calendar.getInstance().also { it.timeInMillis = now + 3_600_000L }
        val e = end.get(Calendar.HOUR_OF_DAY) * 60 + end.get(Calendar.MINUTE)
        val old = cfg(0, 0).put("start", (e + 60) % 1440).put("end", e).put("quiet", JSONArray().put(JSONObject().put("days", JSONArray().put(end.get(Calendar.DAY_OF_WEEK) - 1)).put("from", 0).put("to", 0)))
        Store.prefs(c).edit().putString("dayList", list.toString()).putLong("dayUntil", end.timeInMillis).putLong("dayStamp", now).putString("dayCfg", old.toString()).putBoolean("dayPaused", false).apply()
        val d = DayCue.days(c, now).single()
        assertEquals(listOf(true, false, true), d.list.map { it.on })
        assertEquals(0, d.slot)
        assertTrue(DayCue.window(d.day, d.cfg).let { (a, b) -> now in a..b })
        assertFalse(Store.prefs(c).contains("dayList"))
        assertEquals(1, DayCue.state(c, now).getInt("slot"))
        // Its quiet time counts on its weekday only.
        assertFalse(DayCue.allowed(d.cfg, end.timeInMillis))
        assertTrue(DayCue.allowed(d.cfg, end.timeInMillis + 24 * 3_600_000L))
        DayCue.setCheck(c, d.day, now + 60_000L, true)
        assertTrue(DayCue.days(c, now).single().list.all { it.on })
    }

    /** The reminder comes back until both halves are set or marked as none, and then no more. */
    @Test fun reminderAsksForBoth() {
        val p = Prefs(c)
        val now = System.currentTimeMillis()
        AlarmEngine.ensureTomorrow(c)
        fun nags() = AlarmEngine.all(c).count { it.role == Planner.TOMORROW && it.repeatDays == 0 }
        fun ring() {
            AlarmStore(c).save(AlarmStore(c).load().filter { it.repeatDays > 0 } + Alarm("nag:1", Alarm.SOURCE_REMINDER, "Set", "", now, now, role = Planner.TOMORROW, ringing = true, ringingSince = now))
            p.askedFor = Planner.comingMorning(now)
            assertTrue(AlarmEngine.dismissRinging(c, true, askAgain = true))
        }
        ring()
        assertEquals(1, nags())
        // Only the alarms: it keeps asking, for the reality checks.
        AlarmEngine.noAlarmTomorrow(c)
        assertEquals(1, nags())
        assertFalse(AlarmEngine.open(c).alarms)
        assertTrue(AlarmEngine.open(c).checks)
        ring()
        assertEquals(1, nags())
        AlarmEngine.noChecksTomorrow(c, true)
        assertEquals(0, nags())
        ring()
        assertEquals("Nothing left to ask", 0, nags())
        // Taken back, it asks again; once, not twice.
        AlarmEngine.noChecksTomorrow(c, false)
        AlarmEngine.askStill(c)
        assertEquals(1, nags())
        // Generated instead: done.
        assertTrue(make(now, cfg(0, 0)).has("n"))
        AlarmEngine.answeredTomorrow(c)
        assertEquals(0, nags())
        // "No reality checks" switches the folder off, and back on.
        AlarmEngine.noChecksTomorrow(c, true)
        assertFalse(DayCue.state(c).getBoolean("set"))
        assertEquals(0, nags())
        AlarmEngine.noChecksTomorrow(c, false)
        assertTrue(DayCue.state(c).getBoolean("set"))
        assertEquals(0, nags())
        // Every one of them off by its own switch is the same as none set.
        val d = DayCue.days(c).first { it.day == DayCue.coming() }
        for (k in d.list) DayCue.setCheck(c, d.day, k.at, false)
        assertTrue(AlarmEngine.open(c).checks)
        AlarmEngine.askStill(c)
        assertEquals(1, nags())
        DayCue.setCheck(c, d.day, d.list.last().at, true)
        AlarmEngine.answeredTomorrow(c)
        assertEquals(0, nags())
        // Only the reality checks: it asks for the alarms.
        AlarmEngine.alarmTomorrowAfterAll(c)
        assertEquals(1, nags())
        // A morning whose main alarm has rung is not asked for again.
        p.nightOver = Planner.comingMorning(now)
        assertFalse(AlarmEngine.open(c).alarms)
        p.nightOver = ""
        // The folder's fraction: what is left, of what was set at first.
        val f = DayCue.days(c).first { it.day == DayCue.coming() }
        DayCue.removeCheck(c, f.day, f.ahead(now).last().at)
        val g = DayCue.days(c).first { it.day == DayCue.coming() }
        assertEquals(f.list.size, g.made)
        assertEquals(f.ahead(now).size - 1, g.ahead(now).size)
        // Switched off, it asks for nothing any more.
        p.tomorrowAt = -1
        AlarmEngine.ensureTomorrow(c)
        assertEquals(0, nags())
    }

    @Test fun namesOfTheGenerator() {
        val p = Prefs(c)
        assertEquals("Alarm sequence generator", p.tonightName)
        p.tonightName = "Nights"
        assertEquals("Nights", p.tonightName)
        p.tonightName = ""
        assertEquals("Alarm sequence generator", p.tonightName)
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
