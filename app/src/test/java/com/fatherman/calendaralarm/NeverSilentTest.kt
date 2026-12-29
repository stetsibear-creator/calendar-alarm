package com.fatherman.calendaralarm

import android.app.Application
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import com.fatherman.lucidalarms.Store
import java.io.File
import java.io.IOException
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.util.DataSource

/** What must still ring, and can still be turned off, when something else is broken. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NeverSilentTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val players = ArrayList<ShadowMediaPlayer>()

    @Before fun start() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        ShadowMediaPlayer.setCreateListener { _, s -> players.add(s) }
    }

    @After fun end() {
        ShadowMediaPlayer.setCreateListener(null)
    }

    private fun ringing(id: String = "rem:1@1") = System.currentTimeMillis().let {
        Alarm(id, Alarm.SOURCE_REMINDER, "Test", "", it, it, ringing = true, ringingSince = it, puzzle = "math:easy:add:3")
    }

    /** The screen ended the app: for the same ringing the next one is plain, without the puzzle, and turns it off. */
    @Test fun aScreenThatCrashedIsReplacedByAPlainOne() {
        val a = ringing()
        AlarmStore(app).save(listOf(a))
        val first = Robolectric.buildActivity(AlarmActivity::class.java).setup()
        assertFalse(words(first.get().window.decorView).contains("Dismiss"))
        AlarmActivity.crashed(app)
        first.pause().stop().destroy()
        val second = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        val b = buttons(second.window.decorView).single { it.text.toString() == "Dismiss" }
        b.performClick()
        val sent = generateSequence { shadowOf(app).nextStartedService }.firstOrNull { it.action == AlarmService.ACTION_DISMISS }
        assertNotNull("told the service", sent)
        assertTrue("without the puzzle", sent!!.getBooleanExtra(AlarmService.EXTRA_SOLVED, false))
    }

    @Test fun anotherRingingGetsItsOwnScreenAgain() {
        AlarmStore(app).save(listOf(ringing()))
        val first = Robolectric.buildActivity(AlarmActivity::class.java).setup()
        AlarmActivity.crashed(app)
        first.pause().stop().destroy()
        AlarmStore(app).save(listOf(ringing("rem:2@2")))
        val next = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        assertTrue(words(next.window.decorView).any { it.startsWith("Dismiss: Math") })
    }

    private fun buttons(v: View): List<Button> =
        if (v is Button) listOf(v) else if (v is ViewGroup) (0 until v.childCount).flatMap { buttons(v.getChildAt(it)) } else emptyList()

    private fun words(v: View) = buttons(v).map { it.text.toString() }

    /** The song of a WBTB alarm can't be played: something else rings, and keeps ringing. */
    @Test fun aBrokenSongOnTheSleepTabStillRings() {
        val f: File = Store.fileOf(app, "w1")
        f.writeBytes(ByteArray(500))
        ShadowMediaPlayer.addException(DataSource.toDataSource(f.absolutePath), IOException("broken"))
        val i = Intent(app, com.fatherman.lucidalarms.AlarmService::class.java).setAction(com.fatherman.lucidalarms.AlarmService.ACTION_RING)
            .putExtra("id", "w1").putExtra("kind", "wbtb")
        val s = Robolectric.buildService(com.fatherman.lucidalarms.AlarmService::class.java, i).create().startCommand(0, 1)
        ShadowLooper.idleMainLooper()
        assertTrue("something plays", players.any { it.isReallyPlaying })
        s.destroy()
        assertFalse(players.any { it.isReallyPlaying })
    }

    /** "Not yet", "Ask me again": so many minutes from now, wherever the phone is by then. */
    @Test fun whatWasPutOffDoesNotMoveWithTheTimeZone() {
        val now = 1_800_000_000_000L
        val put = AlarmLogic.notDone(ringing().copy(fireAt = now, eventStart = now), now, Ring(again = 10), 10)
        val nag = Alarm("nag:5", Alarm.SOURCE_REMINDER, "Set alarm reminder", "", now + 5000, now + 5000, role = Planner.TOMORROW)
        val usual = Alarm("rem:3@3", Alarm.SOURCE_REMINDER, "Plain", "", now + 5000, now + 5000)
        val moved = AlarmLogic.rezone(listOf(put, nag, usual), TimeZone.getTimeZone("America/Denver"), TimeZone.getTimeZone("America/Chicago"))
        assertEquals(put.fireAt, moved[0].fireAt)
        assertEquals(nag.fireAt, moved[1].fireAt)
        assertEquals(usual.fireAt - AlarmLogic.HOUR, moved[2].fireAt)
    }

    @Test fun aChangedAlarmTakesThePlaceOfTheOldOne() {
        val at = System.currentTimeMillis() + AlarmLogic.HOUR
        fun a(id: String) = Alarm(id, Alarm.SOURCE_REMINDER, id, "", at, at)
        AlarmStore(app).save(listOf(a("rem:a@1"), a("rem:b@1")))
        AlarmEngine.put(app, a("rem:c@1"), setOf("rem:a@1"))
        assertEquals(setOf("rem:b@1", "rem:c@1"), AlarmStore(app).load().map { it.id }.toSet())
    }

    @Test fun oneBrokenLoadoutLeavesTheOthers() {
        Loadouts.save(app, Loadout("x", "Mine"))
        val p = Prefs(app)
        p.loadoutsJson = "[{\"bad\":1}," + p.loadoutsJson.removePrefix("[")
        assertTrue(Loadouts.all(app).any { it.name == "Mine" })
    }

    @Test fun aDraggedCardFadesOnlyPastItsPart() {
        assertEquals(0.92f, fadeOutside(0f, 100f, 300), 0.001f)
        assertEquals(0.92f, fadeOutside(200f, 300f, 300), 0.001f)
        assertTrue(fadeOutside(-50f, 50f, 300) < 0.7f)
        assertTrue(fadeOutside(300f, 400f, 300) in 0.2f..0.4f)
    }
}
