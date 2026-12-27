package com.fatherman.calendaralarm

import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val now = 1_800_000_000_000L
    private fun alarm(id: String, folder: String = "f", on: Boolean = true, at: Long = now + AlarmLogic.HOUR) =
        Alarm(id, Alarm.SOURCE_REMINDER, id, "", at, at, folder = folder, enabled = on)
    private fun plan(id: String, at: Long, on: Boolean = true) =
        Alarm(id, Alarm.SOURCE_PLAN, id, "", at, at, group = "plan:x", enabled = on)
    private fun List<Alarm>.on() = filter { it.enabled }.map { it.title }.toSet()
    private fun List<Alarm>.flip(on: Boolean) = AlarmLogic.switchFolder(this, "f", on, now, utc)

    @Test fun offAndOnBringsBackOnlyWhatWasOn() {
        val list = listOf(alarm("a@1"), alarm("b@1", on = false), alarm("c@1", folder = "other"))
        val off = list.flip(false)
        assertEquals(setOf("c@1"), off.on())
        assertEquals(setOf("a@1", "c@1"), off.flip(true).on())
        assertTrue(off.flip(true).none { it.held })
    }

    @Test fun onWithNothingRememberedTurnsAllOn() {
        val list = listOf(alarm("a@1", on = false), alarm("b@1", on = false))
        assertEquals(setOf("a@1", "b@1"), list.flip(true).on())
    }

    @Test fun ownSwitchForgetsTheFolder() {
        val off = listOf(alarm("a@1"), alarm("b@1")).flip(false)
        val mine = AlarmLogic.switchAlarm(AlarmLogic.switchAlarm(off, "a@1", true, now, utc), "a@1", false, now, utc)
        assertEquals(setOf("b@1"), mine.flip(true).on())
    }

    @Test fun ringingAlarmKeepsRinging() {
        val list = listOf(alarm("a@1").copy(ringing = true), alarm("b@1"))
        val off = list.flip(false)
        assertTrue(off.first { it.id == "a@1" }.let { it.ringing && it.enabled && !it.held })
        assertFalse(off.first { it.id == "b@1" }.enabled)
    }

    @Test fun repeatingAlarmStaysInFolderAndMovesOn() {
        val a = alarm("a@1", at = now - AlarmLogic.HOUR).copy(repeatDays = 1, repeatAt = 420, enabled = false, held = true)
        val on = listOf(a).flip(true).single()
        assertTrue(on.enabled && on.fireAt > now && on.folder == "f" && !on.held)
        assertEquals("f", AlarmLogic.nextRepeat(on, on.fireAt, utc)!!.folder)
    }

    @Test fun nothingOutsideAnyFolderIsTouched() {
        val list = listOf(alarm("a@1", folder = ""))
        assertEquals(list, AlarmLogic.switchFolder(list, "", false, now, utc))
    }

    @Test fun wakeUpsNeverMoveToAnotherDay() {
        val list = listOf(plan("early", now + 1000), plan("late", now + AlarmLogic.HOUR), alarm("a@1"))
        val off = AlarmLogic.switchPlan(list, "plan:x", false, now)
        assertEquals(setOf("a@1"), off.on())
        val on = AlarmLogic.switchPlan(off, "plan:x", true, now + 5000)
        assertEquals(setOf("late", "a@1"), on.on())
        assertEquals(3, on.size)
        assertEquals(now + 1000, on.first { it.id == "early" }.fireAt)
        assertEquals(now + AlarmLogic.HOUR, on.first { it.id == "late" }.fireAt)
    }

    @Test fun wakeUpsComeBackAsTheyWere() {
        val list = listOf(plan("x", now + 1000), plan("y", now + 2000, on = false))
        val off = AlarmLogic.switchPlan(list, "plan:x", false, now)
        assertEquals(setOf("x"), AlarmLogic.switchPlan(off, "plan:x", true, now).on())
        val none = list.map { it.copy(enabled = false) }
        assertEquals(setOf("x", "y"), AlarmLogic.switchPlan(none, "plan:x", true, now).on())
    }

    @Test fun onlyWakeUpsBeforeTheLastOneAreDroppedWithIt() {
        val last = plan("last", now).copy(role = Planner.WAKE_FINAL)
        val before = plan("before", now - 1000).copy(role = Planner.WAKE, fireAt = now + 5000, snoozeCount = 1)
        val moved = plan("moved", now + 9000).copy(role = Planner.WAKE)
        assertEquals(setOf("before"), AlarmLogic.leftoverWakes(listOf(before, moved), listOf(last)))
        assertTrue(AlarmLogic.staysWhenDone(last))
    }

    @Test fun draggedOrderKeepsTheRest() {
        val order = ListOrder.moved(listOf("a", "gone", "b", "c"), listOf("c", "new", "a"), setOf("a", "b", "c", "new"))
        assertEquals(listOf("b", "c", "new", "a"), order)
        assertEquals(listOf("b", "c", "a", "x", "y"), ListOrder.sorted(listOf("x", "a", "y", "b", "c"), order) { it })
        assertEquals(listOf("b", "z"), ListOrder.renamed(listOf("b", "c"), "c", "z"))
        assertEquals(listOf("y", "x"), ListOrder.sorted(listOf("y", "x"), emptyList()) { it })
    }

    @Test fun oneDayCanHaveSeveralGroups() {
        assertEquals("plan:2027-1-1", Planner.freeGroup("plan:2027-1-1", setOf("", "plan:2027-1-12")))
        assertEquals("plan:2027-1-1#3", Planner.freeGroup("plan:2027-1-1", setOf("plan:2027-1-1", "plan:2027-1-1#2")))
        assertTrue(Planner.sameDay("plan:2027-1-1#2", "plan:2027-1-1"))
        assertFalse(Planner.sameDay("plan:2027-1-12", "plan:2027-1-1"))
    }

    @Test fun aNightGoesOnlyWhenAllOfItIsOver() {
        fun gone(vararg a: Alarm) = AlarmLogic.finishedNights(a.toList(), now)
        assertEquals(setOf("plan:x"), gone(plan("a", now - 1, on = false), plan("b", now - 9, on = false)))
        assertEquals(emptySet<String>(), gone(plan("a", now - 1, on = false), plan("b", now + 9)))
        // One he switched off may still be switched on before its time.
        assertEquals(emptySet<String>(), gone(plan("a", now - 1, on = false), plan("b", now + 9, on = false)))
        assertEquals(emptySet<String>(), gone(plan("a", now - 1, on = false).copy(ringing = true)))
        assertEquals(emptySet<String>(), gone(alarm("a@1", on = false, at = now - 1)))
        val rung = AlarmLogic.spent(plan("a", now + 300_000).copy(eventStart = now - 1, snoozeCount = 1, label = "Get up"))
        assertEquals(setOf("plan:x"), gone(rung))
        assertEquals("Get up", rung.label)
    }

    @Test fun aFinishedNightStaysOneHour() {
        val hour = AlarmLogic.NIGHT_STAYS
        val night = listOf(plan("a", now - 2 * hour, on = false), plan("b", now - hour, on = false))
        // Turned off ten minutes after its time: the hour counts from then.
        val done = mapOf(night[1].id to now - hour + 600_000)
        assertEquals(emptySet<String>(), AlarmLogic.goneNights(night, done, now))
        assertEquals(now + 600_000, AlarmLogic.nextGone(night, done, now))
        assertEquals(setOf("plan:x"), AlarmLogic.goneNights(night, done, now + 600_000))
        assertEquals(setOf("plan:x"), AlarmLogic.goneNights(night, emptyMap(), now))
        assertEquals(null, AlarmLogic.nextGone(night + plan("c", now + 9), done, now))
    }

    private val folders = listOf(Folder("f", "F"), Folder("g", "G"))

    @Test fun alarmPickedAloneAndThroughItsFolderCountsOnce() {
        val mine = listOf(alarm("a@1"), alarm("a@2"), alarm("b@1", folder = ""))
        val c = Picking.chosen(mine, folders, setOf("a@1", "b@1"), setOf("f"))
        assertEquals(listOf("a@1", "a@2"), c.inside.map { it.id })
        assertEquals(listOf("b@1"), c.loose.map { it.id })
        assertEquals(3, c.alarms.size)
    }

    @Test fun everythingMeansAllFoldersAndTheAlarmsOutsideThem() {
        val mine = listOf(alarm("a@1"), alarm("b@1", folder = ""))
        assertTrue(Picking.everything(mine, folders, setOf("b@1"), setOf("f", "g")))
        assertFalse(Picking.everything(mine, folders, setOf("a@1", "b@1"), setOf("g")))
        assertFalse(Picking.everything(emptyList(), emptyList(), emptySet(), emptySet()))
    }

    @Test fun undoPutsFoldersBackInPlace() {
        val h = Folder("h", "H")
        val renamed = Folder("g", "New name")
        assertEquals(listOf(folders[0], renamed, h), Picking.putBack(folders, listOf(renamed, h), setOf("f")))
    }
}
