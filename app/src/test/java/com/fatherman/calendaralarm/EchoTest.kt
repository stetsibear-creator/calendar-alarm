package com.fatherman.calendaralarm

import android.app.Application
import android.content.Context
import android.content.Intent
import java.util.Collections
import kotlin.random.Random
import org.json.JSONObject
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EchoTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val wire = Spotify.wire
    private val now = System.currentTimeMillis()
    private val list = "spotify:playlist:one"

    @Before fun start() {
        // Nothing here may ever go online.
        Spotify.wire = { _, _, _, _, _ -> 500 to "" }
    }

    @After fun back() {
        Spotify.wire = wire
    }

    // ---------- the rules ----------

    @Test fun volumeRisesToExactlyWhatHeChose() {
        for (to in listOf(5, 6, 30, 100)) for (s in listOf(0, 1, 5, 30, 61, 600, 3600)) {
            val steps = Echo.steps(5, to, s)
            if (to == 5) assertTrue(steps.isEmpty()) else {
                assertEquals(to, steps.last().second)
                assertEquals(s * 1000L, steps.last().first)
            }
            steps.zipWithNext { a, b ->
                assertTrue("$to $s", b.first - a.first >= 3_999)
                assertTrue(b.second >= a.second)
            }
            assertTrue(steps.size <= 60)
        }
    }

    @Test fun hisOwnVolumeChangeIsNoticed() {
        assertFalse(Echo.touched(5, 5, 24))
        assertFalse(Echo.touched(30, 5, 24))
        assertFalse(Echo.touched(-1, 5, 24))
        assertTrue(Echo.touched(60, 5, 24))
        assertTrue(Echo.touched(10, 40, 45))
    }

    /** Seizure limit: never more than 3 flashes begin within one second, also from one round into the next. */
    @Test fun neverMoreThanThreeFlashesASecond() {
        for ((type, _) in Ring.strobes) for (seed in 0 until if (type == "random") 300 else 1) {
            val r = Random(seed)
            var at = 0L
            var dark = true
            val flashes = ArrayList<Long>()
            repeat(6) {
                for (b in Ring.beats(type, r)) {
                    assertTrue(b.ms > 0)
                    if (dark && b.level >= 0.5f) flashes.add(at)
                    dark = b.level < 0.5f
                    at += b.ms
                }
            }
            for (i in 3 until flashes.size) assertTrue("$type seed $seed", flashes[i] - flashes[i - 3] >= 1000)
            if (type.isNotEmpty() && type != "on") assertTrue(type, flashes.size >= 6)
        }
    }

    // ---------- saved alarms ----------

    @Test fun oldAlarmsLoadUnchanged() {
        val old = """{"sound":"a","loudness":70,"fade":5,"snoozeMinutes":9,"snoozes":2,"again":0,"vibrate":"rapid","power":50,"strobe":"fast","scene":"x","lightFade":60,"quiet":false}"""
        val r = RingJson.parse(old)!!
        assertEquals(Ring("a", 70, 5, 9, 2, 0, "rapid", 50, "fast", "x", 60, false), r)
        assertEquals(100, r.flash)
        assertEquals(Echo(), r.echo)
        assertFalse(RingJson.write(r).has("echo"))
    }

    @Test fun echoSurvivesSaving() {
        val e = Echo(true, listOf("a", "b"), false, false, 77, 90, 45)
        assertEquals(e, RingJson.echo(RingJson.write(e).toString()))
        val r = Ring(flash = 40, strobe = "sos", echo = e)
        assertEquals(r, RingJson.parse(RingJson.write(r).toString()))
        AlarmStore(app).save(listOf(alarm(e)))
        assertEquals(e, AlarmStore(app).load().single().ring!!.echo)
        assertNull(RingJson.echo("nonsense"))
    }

    // ---------- when the music starts ----------

    private fun alarm(
        e: Echo, id: String = "rem:a@1", source: String = Alarm.SOURCE_REMINDER, ringing: Boolean = true, puzzle: String = "",
        role: String = "", again: Int = 0
    ) = Alarm(id, source, "A", "Reminder", now - 100, now - 100, ringing = ringing, ringingSince = if (ringing) now else 0L,
        puzzle = puzzle, role = role, ring = Ring(echo = e, again = again))

    private val after = Echo(true, listOf(list))
    private val along = after.copy(after = false)

    private fun started(): Int {
        var n = 0
        while (true) {
            val i = shadowOf(app).nextStartedService ?: return n
            if (i.action == "com.fatherman.calendaralarm.ECHO_PLAY") n++
        }
    }

    private fun dismissed(a: Alarm, askAgain: Boolean = false): Int {
        AlarmStore(app).save(listOf(a))
        started()
        AlarmEngine.dismissRinging(app, true, setOf(a.id), askAgain)
        // A second tap finds nothing left to turn off.
        AlarmEngine.dismissRinging(app, true, setOf(a.id), askAgain)
        return started()
    }

    @Test fun dismissingStartsItOnce() {
        assertEquals(1, dismissed(alarm(after)))
        assertEquals(1, dismissed(alarm(after, source = Alarm.SOURCE_CALENDAR)))
        assertEquals(1, dismissed(alarm(after, source = Alarm.SOURCE_PLAN, role = Planner.WAKE_FINAL, puzzle = "math")))
        assertEquals(1, dismissed(alarm(after, role = Planner.TOMORROW)))
        assertEquals(0, dismissed(alarm(along)))
        assertEquals(0, dismissed(alarm(after.copy(on = false))))
        assertEquals(0, dismissed(alarm(after.copy(lists = emptyList()))))
    }

    @Test fun puttingOffStartsNothing() {
        assertEquals(0, dismissed(alarm(after, role = Planner.TOMORROW), askAgain = true))
        // The puzzle was not solved.
        AlarmStore(app).save(listOf(alarm(after, puzzle = "math")))
        assertFalse(AlarmEngine.dismissRinging(app, false))
        assertTrue(AlarmEngine.snoozeRinging(app))
        AlarmStore(app).save(listOf(alarm(after, source = Alarm.SOURCE_CALENDAR)))
        AlarmEngine.remindLater(app, setOf("rem:a@1"), 5)
        AlarmStore(app).save(listOf(alarm(after, again = 10)))
        AlarmEngine.notDoneYet(app, setOf("rem:a@1"), 5)
        assertEquals(0, started())
    }

    @Test fun startingAlongRingsOnlyTheFirstTime() {
        val a = alarm(along)
        val usual = Ring()
        assertEquals(along, Echo.atRing(a))
        assertNull(Echo.atRing(alarm(after)))
        assertNull(Echo.atRing(AlarmLogic.snooze(a, now, 5, usual)))
        assertNull(Echo.atRing(AlarmLogic.later(a, now, 5)))
        assertNull(Echo.atRing(AlarmLogic.notDone(a, now, usual, 5)))
        assertNull(Echo.atRing(a.copy(id = "nag:5")))
    }

    @Test fun theServiceStartsItAfterTheSoundAndOnlyOnce() {
        AlarmStore(app).save(listOf(alarm(along, ringing = false)))
        val i = Intent(app, AlarmService::class.java).setAction(AlarmService.ACTION_RING).putExtra(AlarmService.EXTRA_ID, "rem:a@1")
        val s = Robolectric.buildService(AlarmService::class.java, i).create()
        s.startCommand(0, 1)
        assertTrue(AlarmService.running)
        s.startCommand(0, 2)
        assertEquals(1, started())
        AlarmStore(app).save(emptyList())
        s.destroy()
    }

    // ---------- with a pretend Spotify ----------

    private fun saved() = Storage.ctx(app).getSharedPreferences("spotify", Context.MODE_PRIVATE)

    private fun signedIn(until: Long) = saved().edit().putString("client", "c").putString("refresh", "r1").putString("access", "a1")
        .putLong("until", until).putString("speakerId", "old").putString("speakerName", "Echo Dot").commit()

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 40_000_000_000L
        while (!ok()) {
            assertTrue("Too slow: $what", System.nanoTime() < end)
            Thread.sleep(50)
            ShadowLooper.idleMainLooper()
        }
    }

    @Test fun sleepyEchoIsTriedAgainAndStoppedOnlyByItsOwnEnd() {
        signedIn(Long.MAX_VALUE)
        val asked = Collections.synchronizedList(ArrayList<String>())
        var plays = 0
        var on = false
        var from = list
        Spotify.wire = { method, url, body, _, _ ->
            val path = url.substringAfter("/v1").substringBefore('?')
            asked.add("$method $path")
            when {
                path == "/me/player/devices" -> 200 to """{"devices":[{"id":"new","name":"Echo Dot","is_restricted":false}]}"""
                method == "GET" -> 200 to """{"device":{"id":"new","name":"Echo Dot","volume_percent":30},"context":{"uri":"$from"},"is_playing":$on}"""
                path == "/me/player" -> 500 to ""
                path == "/me/player/play" -> if (++plays == 1) 404 to "" else {
                    assertEquals(list, JSONObject(body!!).getString("context_uri"))
                    on = true
                    204 to ""
                }
                path == "/me/player/pause" -> { on = false; 204 to "" }
                else -> 204 to ""
            }
        }
        val s = Robolectric.buildService(EchoService::class.java, EchoService.playIntent(app, after.copy(stop = 30))).create()
        s.startCommand(0, 1)
        waitFor("start") { Spotify.turn(app) != 0L && shadowOf(s.get()).isStoppedBySelf }
        assertEquals(2, plays)
        assertEquals("new", Spotify.speaker(app)!!.id)
        val alarms = shadowOf(app.getSystemService(android.app.AlarmManager::class.java)).scheduledAlarms
        assertNotNull(alarms.firstOrNull { it.triggerAtMs in now + 29 * 60_000L..System.currentTimeMillis() + 30 * 60_000L })

        val turn = Spotify.turn(app)
        fun end(l: String, t: Long, seen: String = list) {
            asked.clear()
            val e = Robolectric.buildService(EchoService::class.java, EchoService.endIntent(app, l, seen, t)).create()
            e.startCommand(0, 1)
            waitFor("end") { shadowOf(e.get()).isStoppedBySelf }
        }
        end(list, turn - 1)
        assertTrue("An old end must not even ask", asked.isEmpty())
        from = "spotify:playlist:his"
        end(list, turn)
        assertTrue(on)
        from = ""
        end(list, turn)
        assertTrue(on)
        from = "spotify:user:me:playlist:one"
        end(list, turn)
        assertFalse(on)
        // Spotify never said what was playing.
        on = true
        from = ""
        end(list, turn, "")
        assertFalse(on)
    }

    @Test fun aNewKeyIsKeptEvenIfTheMusicIsBrokenOff() {
        signedIn(0L)
        var refreshes = 0
        Spotify.wire = { _, url, _, _, _ ->
            if (url.endsWith("/api/token")) {
                refreshes++
                Thread.sleep(400)
                200 to """{"access_token":"a2","expires_in":3600,"refresh_token":"r2"}"""
            } else 200 to """{"devices":[]}"""
        }
        val t = Thread { try { Spotify.speakers(app) } catch (_: Throwable) {} }
        t.start()
        Thread.sleep(150)
        t.interrupt()
        t.join()
        // Asks at once, while the first fetch is still on its way.
        Spotify.speakers(app)
        assertEquals("r2", saved().getString("refresh", ""))
        assertEquals(1, refreshes)
    }

    @Test fun onlyAnEndedSignInSignsOut() {
        signedIn(0L)
        Spotify.wire = { _, _, _, _, _ -> 503 to "" }
        try { Spotify.speakers(app) } catch (_: Spotify.Refused) {}
        assertTrue(Spotify.signedIn(app))
        Spotify.wire = { _, _, _, _, _ -> 400 to """{"error":"invalid_grant"}""" }
        try { Spotify.speakers(app) } catch (_: Spotify.SignIn) {}
        assertFalse(Spotify.signedIn(app))
        assertEquals("Echo Dot", Spotify.speaker(app)!!.name)
    }

    @Test fun playlistsInOldAndNewForm() {
        signedIn(Long.MAX_VALUE)
        Spotify.wire = { _, _, _, _, _ -> 200 to """{"items":[{"uri":"u1","name":"New","items":{"total":7}},{"uri":"u2","name":"Old","tracks":{"total":9}},{"uri":"u3","name":null},null],"next":null}""" }
        val want = listOf(Playlist("u1", "New", 7), Playlist("u2", "Old", 9), Playlist("u3", "No name", 0))
        assertEquals(want, Spotify.loadPlaylists(app))
        assertEquals(want, Spotify.playlists(app))
    }
}
