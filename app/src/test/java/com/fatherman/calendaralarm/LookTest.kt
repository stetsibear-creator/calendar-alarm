package com.fatherman.calendaralarm

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** "Custom appearance" off gives the app's own look without touching what he set. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LookTest {
    /** The time left is orange in the morning, blue after noon, and mixed only in the 3 hours before the change. */
    @Test
    fun countdownColorFollowsTheClock() {
        val back = Theme.surface
        fun at(h: Int, m: Int = 0) = java.util.Calendar.getInstance().also { it.set(2027, 5, 1, h, m, 0) }.timeInMillis
        val am = Theme.amColor(back)
        val pm = Theme.pmColor(back)
        for (h in listOf(0, 1, 7, 9, 11)) org.junit.Assert.assertEquals(am, Theme.clockColor(at(h), back))
        for (h in listOf(12, 15, 20, 21, 23)) org.junit.Assert.assertEquals(pm, Theme.clockColor(at(h), back))
        org.junit.Assert.assertEquals(am, Theme.clockColor(at(11, 59), back))
        org.junit.Assert.assertEquals(pm, Theme.clockColor(at(23, 59), back))
    }

    /** The light on a background shape stays in proportion when the colors get darker. */
    @Test
    fun lightFollowsDarkness() {
        for (light in listOf(150, 175, 190)) {
            val c = Theme.lit(listOf(0xFF902040.toInt()), light)[0]
            val seen = Theme.blend(Theme.glow(c), c, 0.16f)
            val red = android.graphics.Color.red(seen).toFloat() / android.graphics.Color.red(c)
            assertTrue("$light: $red", red in 1.05f..1.3f)
            assertTrue(android.graphics.Color.green(seen) <= android.graphics.Color.green(c) * 1.3f + 1)
        }
        assertEquals(android.graphics.Color.WHITE, Theme.glow(android.graphics.Color.WHITE))
        assertEquals(android.graphics.Color.BLACK, Theme.glow(android.graphics.Color.BLACK))
    }

    @Test
    fun copyingLeavesWhatTheOtherKindCantShow() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val from = Ring("sunrise_bells", 40, snoozes = 7, choose = true, vibrate = "rapid", up = 9)
        val mine = Ring("soft_chimes", 90, snoozes = 2, vibrate = "", up = 5)
        fun all(e: Ring, up: Boolean = true, chime: Boolean = false, puzzle: Boolean = true) =
            Copied(CalendarExtras.Extra(e, "math"), puzzle, up, chime)
        assertEquals("One of his own gets everything", from, all(from).ring(mine, true))
        assertEquals("The reminder knows nothing of Are you up", from.copy(up = 5), all(from, up = false).ring(mine, true))
        val soft = all(from, chime = true, puzzle = false)
        assertEquals("A notification only gives its sound", mine.copy(sound = "sunrise_bells", loudness = 40), soft.ring(mine, true))
        assertEquals("tiles", soft.puzzle("tiles"))
        // Through the saved list, to one that wakes and one of his own.
        val at = System.currentTimeMillis() + AlarmLogic.HOUR
        val wake = Alarm("plan:x:w", Alarm.SOURCE_PLAN, "WAKE UP NOW", "", at, at, group = "plan:x", role = Planner.WAKE_FINAL, puzzle = "tiles", ring = mine)
        val own = Alarm("rem:1@5", Alarm.SOURCE_REMINDER, "Own", "", at, at, ring = mine)
        AlarmStore(ctx).save(listOf(wake, own))
        for (a in listOf(wake, own)) AlarmEngine.restyle(ctx, ListOrder.key(a), all(from))
        val list = AlarmStore(ctx).load()
        assertEquals(listOf(from, "math"), list.single { it.id == wake.id }.let { listOf(it.ring, it.puzzle) })
        assertEquals(from, list.single { it.id == own.id }.ring)
        AlarmStore(ctx).save(emptyList())
    }

    /** "Not yet" is a part of Snooze: nothing saved before may behave differently, or lose what it could do. */
    @Test
    fun snoozesSavedBeforeStayAsTheyWere() {
        fun old(snoozes: Int, again: Int, calendar: Boolean = false) =
            RingJson.read(org.json.JSONObject().put("snoozeMinutes", 9).put("snoozes", snoozes).put("again", again), calendar)!!.let { Triple(it.snoozes, it.snoozeMinutes, it.choose) }
        assertEquals("only a snooze", Triple(3, 9, false), old(3, 0))
        assertEquals("nothing", Triple(0, 9, false), old(0, 0))
        assertEquals("only Not yet", Triple(Ring.NO_LIMIT, 0, true), old(0, 10))
        assertEquals("both", Triple(Ring.NO_LIMIT, 9, true), old(3, 10))
        assertEquals("a calendar alarm", Triple(Ring.NO_LIMIT, 0, true), old(0, 0, true))
        // What is saved now is read as it is, for calendar alarms too.
        for (r in listOf(Ring(snoozes = 0), Ring(snoozes = 2, choose = true), Ring().choosing())) assertEquals(r, RingJson.read(RingJson.write(r), true))
    }

    @Test
    fun aColorGoesBackToTheSavedDefault() {
        val p = Prefs(RuntimeEnvironment.getApplication())
        p.customLook = true
        p.setColorOverride("surface", "#112233")
        p.resetColor("color_surface")
        assertEquals("Nothing saved: the app's own", "", p.colorOverride("surface"))
        p.setColorOverride("surface", "#112233")
        p.gradient = "-65536,-16776961"
        p.saveDefaultLook()
        p.setColorOverride("surface", "#ABCDEF")
        p.setColorOverride("raised", "#ABCDEF")
        p.gradient = "-1,-1"
        p.resetColor("color_surface")
        assertEquals("#112233", p.colorOverride("surface"))
        assertEquals("Only that one", "#ABCDEF", p.colorOverride("raised"))
        p.resetColor("color_raised")
        assertEquals("", p.colorOverride("raised"))
        p.resetColor("gradient")
        assertEquals("-65536,-16776961", p.gradient)
    }

    @Test
    fun ownSettingsAreKeptWhileOff() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val p = Prefs(ctx)
        // Unticked until he ticks it.
        assertFalse(p.customLook)
        p.setColorOverride("surface", "#123456")
        p.gradient = "-65536,-16776961"
        p.shape = Shapes.DIAMOND
        p.softness = 9
        p.borderWidth = 11
        p.fineBorder = 7
        p.thickBorder = 13
        p.cellBorder = 8
        p.cellSize = 170
        p.gradientSize = 60
        p.gradientSwirl = 9
        p.folderSolid = 33
        p.depth = true
        p.ownFill = true
        p.font = "orbitron"
        p.fontSize = 120
        p.boldness = 8
        p.gradientSpeed = 9
        p.zeroHour = true
        p.iconIndex = 3
        val sp = Storage.ctx(ctx).getSharedPreferences("settings", Context.MODE_PRIVATE)
        val stored = HashMap(sp.all)

        Theme.load(ctx)
        assertEquals(android.graphics.Color.parseColor("#292739"), Theme.surface)
        assertEquals(Shapes.SQUARE, Theme.shape)
        assertEquals(3, Theme.gradient.size)
        assertEquals(0.5f, Theme.border)
        assertEquals(100, p.fontSize)
        assertEquals("", p.font)
        assertFalse(p.depth)
        // These two always count.
        assertTrue(Hours.zero)
        assertEquals(3, p.iconIndex)
        assertEquals(stored, HashMap(sp.all))

        p.customLook = true
        Theme.load(ctx)
        assertEquals(android.graphics.Color.parseColor("#123456"), Theme.surface)
        assertEquals(Shapes.DIAMOND, Theme.shape)
        assertEquals(2, Theme.gradient.size)
        assertEquals(11 / 4f, Theme.border)
        assertEquals(9, p.softness)
        assertEquals(7, p.fineBorder)
        assertEquals(13, p.thickBorder)
        assertEquals(8, p.cellBorder)
        assertEquals(170, p.cellSize)
        assertEquals(60, p.gradientSize)
        assertEquals(9, p.gradientSwirl)
        assertEquals(33, p.folderSolid)
        assertEquals(120, p.fontSize)
        assertEquals("orbitron", p.font)
        assertEquals(8, p.boldness)
        assertEquals(9, p.gradientSpeed)
        assertTrue(p.depth)

        p.customLook = false
        Theme.load(ctx)
        assertEquals(android.graphics.Color.parseColor("#292739"), Theme.surface)
        assertEquals(stored + ("customLook" to false), HashMap(sp.all))
    }

    @Test
    fun removedSundialsBecomeTheFirstOne() {
        assertEquals("Sundial", IconList.pictures[11])
        for (picture in 12..15) for (color in listOf(0, 20, 43)) {
            val now = IconList.today(IconList.number(picture, color), 1)
            assertEquals(11, IconList.picture(now))
            assertEquals(color, IconList.color(now))
        }
        for (n in IconList.images.indices) assertEquals(n, IconList.today(n, IconList.SET))
        assertEquals(17, IconList.today(17, 1))
    }
}
