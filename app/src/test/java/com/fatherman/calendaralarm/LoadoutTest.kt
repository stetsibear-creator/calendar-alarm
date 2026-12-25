package com.fatherman.calendaralarm

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

/** The alarms of a loadout: their times, changing them, and loadouts saved by older builds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LoadoutTest {
    private val zone = TimeZone.getTimeZone("America/Chicago")

    private fun at(day: Int, hour: Int, minute: Int) = Calendar.getInstance(zone).run {
        clear()
        set(2027, 0, day, hour, minute, 0)
        timeInMillis
    }

    private val load = Loadout("a", "Work", readyAt = 6 * 60 + 55)
    private val ready = at(12, 6, 55)

    private fun Loadout.time(id: String) = Planner.times(this, ready).getValue(id)

    @Test fun timesRunBackFromTheLastAlarm() {
        assertEquals(at(12, 6, 50), load.time(Planner.LEAVE))
        assertEquals(at(12, 6, 45), load.time(Planner.LEAVE_SOON))
        assertEquals(at(12, 6, 30), load.time(Planner.WAKE_FINAL))
        assertEquals(at(12, 6, 0), load.time(Planner.warning(0)))
        assertEquals(at(11, 21, 30), load.time(Planner.BEDTIME))
        assertEquals(at(11, 20, 45), load.time(Planner.BED_WIND))
        assertEquals(at(11, 20, 30), load.time(Planner.BED_WARN))
        // Without being early, everything is that much later.
        assertEquals(at(12, 6, 55), load.copy(beEarly = false).time(Planner.LEAVE))
    }

    @Test fun theNextMorningIsChosenByItself() {
        assertEquals(ready, Planner.nextReady(at(11, 20, 0), load, zone))
        assertEquals(at(13, 6, 55), Planner.nextReady(at(12, 6, 31), load, zone))
    }

    @Test fun startingNowKeepsEveryLength() {
        val l = load.copy(from = Planner.BEDTIME)
        val now = at(11, 23, 10) + 25_000L
        val top = Planner.readyFrom(now, l)
        val times = Planner.times(l, top)
        assertEquals(at(11, 23, 10), times[Planner.BEDTIME])
        assertEquals(at(12, 8, 10), times[Planner.WAKE_FINAL])
        // The one it starts from is right now, so it is off like those before it.
        val alarms = Planner.toAlarms(Planner.build(l, top), now, zone)
        assertEquals(listOf(Planner.BED_WARN, Planner.BED_WIND, Planner.BEDTIME), alarms.filter { !it.enabled }.map { it.role })
        assertEquals(load.steps.size, alarms.size)
    }

    @Test fun aDeletedAlarmLeavesOneNormalGap() {
        val l = load.without(Planner.BED_WIND)
        assertEquals(10, l.step(Planner.BED_WARN)!!.gap)
        assertEquals(at(11, 21, 20), l.time(Planner.BED_WARN))
        assertEquals(at(11, 21, 30), l.time(Planner.BEDTIME))
        // The sleep gap too, and then it says so.
        val awake = load.without(Planner.BEDTIME)
        assertEquals(listOf(45, 510), load.gapsAround(Planner.BEDTIME))
        assertEquals(10, awake.step(Planner.BED_WIND)!!.gap)
        assertTrue(load.longestGap() >= Planner.SLEEP)
        assertTrue(awake.longestGap() < Planner.SLEEP)
    }

    @Test fun theLastGapGoesWithTheLastAlarm() {
        val l = load.without(Planner.LEAVE).without(Planner.LEAVE_SOON)
        assertEquals(Planner.WAKE_FINAL, l.steps.last().id)
        assertEquals(0, l.toEnd(Planner.WAKE_FINAL))
        assertEquals(at(12, 6, 50), l.time(Planner.WAKE_FINAL))
        var one = load
        for (s in load.steps) one = one.without(s.id)
        assertEquals(1, one.steps.size)
    }

    @Test fun anAddedAlarmLeavesTheOthersWhereTheyAre() {
        val s = Step("added#1", "Brush teeth")
        val l = load.with(s, 2)
        assertEquals(at(11, 20, 55), l.time("added#1"))
        for (old in load.steps) assertEquals(old.id, load.time(old.id), l.time(old.id))
        // No room: the gap is shared.
        val tight = load.with(s, 4)
        assertEquals(3, tight.step(Planner.warning(0))!!.gap)
        assertEquals(load.time(Planner.warning(0)), tight.time(Planner.warning(0)))
        assertEquals("added#1", load.with(s, load.steps.size).steps.last().id)
        assertEquals("added#1", load.with(s, 0).steps.first().id)
    }

    @Test fun warningsAreNumberedAndNamesCanChange() {
        fun Loadout.name(id: String) = nameOf(step(id)!!)
        assertEquals("Wake-up warning 1/5", load.name(Planner.warning(0)))
        assertEquals("Wake-up warning 1/4", load.without(Planner.warning(0)).name(Planner.warning(1)))
        assertEquals("Go", load.change(Planner.LEAVE) { it.copy(name = "Go") }.name(Planner.LEAVE))
    }

    @Test fun notificationsAreNoAlarms() {
        val alarms = Planner.toAlarms(Planner.build(load, ready), at(11, 12, 0), zone)
        assertEquals(listOf(Planner.LEAVE_SOON), alarms.filter { it.quiet }.map { it.role })
        assertEquals(listOf(Planner.WAKE_FINAL), alarms.filter { it.puzzle.isNotEmpty() }.map { it.role })
        assertEquals(alarms.size, alarms.map { it.id }.toSet().size)
        assertEquals(setOf("plan:2027-1-12"), alarms.map { it.group }.toSet())
        assertFalse(AlarmLogic.canSnooze(listOf(alarms.first { it.role == Planner.WAKE_FINAL }), Ring(snoozes = 3)))
        assertEquals(Planner.WAKE_FINAL, Planner.mainOf(alarms)?.role)
        val off = load.change(Planner.LEAVE_SOON) { it.copy(on = false) }
        assertTrue(Planner.build(off, ready).none { it.quiet })
        // A notification does not split the night.
        val chime = load.with(Step("added#1", "Water", notify = true), 3)
        assertEquals(510, chime.longestGap())
    }

    private fun old(change: JSONObject.() -> Unit = {}) = JSONObject()
        .put("id", "a").put("name", "Work").put("readyAt", 6 * 60 + 55).put("early", 5).put("getReady", 20).put("extra", 15)
        .put("warnGaps", "6,7").put("sleep", 500).put("wind", 35).put("windWarn", 40).put("leaveWarn", 5)
        .put("countTo", JSONArray(listOf("bed_wind", "wake_final"))).put("puzzles", JSONObject().put("wake_final", "tiles"))
        .put("names", JSONObject().put("bed_wind", "Bed!")).put("removed", JSONArray()).put("added", JSONArray()).apply(change)

    @Test fun anOldLoadoutKeepsEveryTimeAndSetting() {
        val l = Loadouts.read(old {
            put("added", JSONArray().put(JSONObject().put("id", "x").put("name", "Eat").put("near", "wake_final").put("minutes", 5)))
        }, 390)
        assertEquals(
            listOf("bed_warn", "bed_wind", "bedtime", "wake#0", "wake#1", "wake_final", "added#x", "leave_soon", "leave"), l.steps.map { it.id }
        )
        assertEquals(6 * 60 + 55, l.readyAt)
        assertEquals(at(12, 6, 30), l.time("wake_final"))
        assertEquals(at(12, 6, 35), l.time("added#x"))
        assertEquals(at(12, 6, 23), l.time("wake#1"))
        assertEquals(at(12, 6, 17), l.time("wake#0"))
        assertEquals(at(11, 21, 57), l.time("bedtime"))
        assertEquals(at(11, 21, 22), l.time("bed_wind"))
        assertEquals(at(11, 20, 42), l.time("bed_warn"))
        assertEquals("tiles", l.step("wake_final")!!.puzzle)
        assertEquals("Bed!", l.nameOf(l.step("bed_wind")!!))
        assertEquals(setOf("bed_wind", "wake_final"), l.steps.filter { it.count }.map { it.id }.toSet())
        assertEquals("Eat", l.step("added#x")!!.name)
    }

    @Test fun anOldLoadoutWithoutLeavingEndsInWakeUpNow() {
        // As his: the picked time was for leaving, so the last alarm keeps the time it had.
        val l = Loadouts.read(old { put("removed", JSONArray(listOf("leave", "leave_soon", "bed_warn"))) }, 390)
        assertEquals("wake_final", l.steps.last().id)
        assertEquals("bed_wind", l.steps.first().id)
        assertEquals(6 * 60 + 35, l.readyAt)
        assertEquals(5, l.lead)
        assertEquals(at(12, 6, 30), Planner.times(l, at(12, 6, 35)).getValue("wake_final"))
        val never = Loadouts.read(old { put("early", 0) }, 390)
        assertEquals(0, never.lead)
        assertEquals(5, never.early)
        assertEquals(6 * 60 + 55, never.readyAt)
    }

    @Test fun savedAndReadBack() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = Prefs(app)
        prefs.loadoutsJson = JSONArray().put(old()).toString()
        val l = Loadouts.all(app).single()
        assertTrue(prefs.loadoutsBefore.contains("warnGaps"))
        val new = l.change("bedtime") { it.copy(notify = true, on = false, count = true, ring = Ring(loudness = 40)) }.copy(from = "bedtime", early = 7, beEarly = false)
        Loadouts.save(app, new)
        assertEquals(new, Loadouts.all(app).single())
        Loadouts.delete(app, "a")
        assertEquals(listOf("default"), Loadouts.all(app).map { it.id })
        assertNull(l.step("nothing"))
    }
}
