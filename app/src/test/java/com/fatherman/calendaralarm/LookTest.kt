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
}
