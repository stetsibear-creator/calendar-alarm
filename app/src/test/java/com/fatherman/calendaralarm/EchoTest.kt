package com.fatherman.calendaralarm

import android.app.Application
import android.content.Intent
import java.util.Collections
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    private val wire = Alexa.wire
    private val now = System.currentTimeMillis()
    private val list = "m1"

    @Before fun start() {
        // Nothing here may ever go online.
        Alexa.wire = { 500 to "" }
    }

    @After fun back() {
        Alexa.wire = wire
    }

    // ---------- the rules ----------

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
        val e = Echo(true, listOf("a", "b"), false)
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

    // ---------- with a pretend trigger service ----------

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 40_000_000_000L
        while (!ok()) {
            assertTrue("Too slow: $what", System.nanoTime() < end)
            Thread.sleep(50)
            ShadowLooper.idleMainLooper()
        }
    }

    private fun run(e: Echo) {
        val s = Robolectric.buildService(EchoService::class.java, EchoService.playIntent(app, e)).create()
        s.startCommand(0, 1)
        waitFor("start") { shadowOf(s.get()).isStoppedBySelf }
    }

    private fun failed() = shadowOf(app.getSystemService(android.app.NotificationManager::class.java)).allNotifications
        .any { it.extras.getString("android.text")?.startsWith("It did not play") == true }

    @Test fun triesAgainUntilTheServiceAnswersAndThenOnlyOnce() {
        Alexa.save(app, Music("m1", "Morning", "https://a.b/1"))
        val asked = Collections.synchronizedList(ArrayList<String>())
        Alexa.wire = {
            asked.add(it)
            when (asked.size) { 1 -> throw java.net.UnknownHostException(); 2 -> 503 to ""; else -> 200 to "{\"success\":true}" }
        }
        run(after)
        assertEquals(List(3) { "https://a.b/1" }, asked)
        assertFalse(failed())
    }

    @Test fun aWrongAddressIsToldAtOnce() {
        Alexa.save(app, Music("m1", "Morning", "https://a.b/1"))
        var n = 0
        Alexa.wire = { n++; 404 to "" }
        run(after)
        assertEquals(1, n)
        assertTrue(failed())
    }

    @Test fun picksOnlyTickedMusicThatStillExists() {
        for (i in 1..3) Alexa.save(app, Music("m$i", "M$i", "https://a.b/$i"))
        Alexa.delete(app, "m2")
        val asked = Collections.synchronizedSet(HashSet<String>())
        Alexa.wire = { asked.add(it); 200 to "" }
        repeat(6) { run(after.copy(lists = listOf("m1", "m2"))) }
        assertEquals(setOf("https://a.b/1"), asked)
        assertFalse(failed())
        run(after.copy(lists = listOf("m2")))
        assertTrue(failed())
    }

    @Test fun addressesAreCheckedAndAnswersRead() {
        assertEquals("https://x.y/z?a=1&b=2", Alexa.address("  Url: https://x.y/z?a=1&b=2 \n"))
        assertEquals("https://x.y/z?a=1&b=2", Alexa.address("curl 'https://x.y/z?a=1&b=2'"))
        assertEquals("https://x.y/z?a=1&b=2", Alexa.address("curl -X GET \"https://x.y/z?a=1&b=2\""))
        assertEquals("https://www.virtualsmarthome.xyz/a.php?trigger=1&token=2&response=json",
            Alexa.address("https://www.virtualsmarthome.xyz/a.php?trigger=1&token=2&response=html"))
        for (bad in listOf("", "http://x.y/z", "x.y/z", "https://", "https://localhost/a")) assertNull(bad, Alexa.address(bad))
        assertTrue(Alexa.saysNo("{\"success\": false}"))
        assertTrue(Alexa.saysNo("{\"URLRoutineTrigger\":{\"triggerActivationStatus\":\"error\"}}"))
        assertFalse(Alexa.saysNo("{\"URLRoutineTrigger\":{\"triggerActivationStatus\":\"success\"}}"))
        assertFalse(Alexa.saysNo("<html>ok</html>"))
    }

    // ---------- recordings ----------

    private val whole = Clips.Sound(8_000, ShortArray(16_000) { if (it in 4_000 until 12_000) (if (it % 20 < 10) 1_000 else -1_000).toShort() else 0 })

    @Test fun aRecordingIsCutAndMadeLouder() {
        val f = java.io.File(app.cacheDir, "t.wav")
        Clips.write(f, whole)
        val back = Clips.read(f)!!
        assertEquals(8_000, back.rate)
        assertTrue(whole.data.contentEquals(back.data))
        assertEquals(2_000, back.ms)
        val c = Clips.cut(back, Clip(500, 1_250))
        assertEquals(750, c.ms)
        assertEquals(32_000, c.data[3_000].toInt().let { kotlin.math.abs(it) })
        assertEquals(8_000, Clips.cut(back, Clip(500, 1_250, 25)).data[3_000].toInt().let { kotlin.math.abs(it) })
        // Louder than the most stays at the most instead of wrapping round.
        assertTrue(Clips.cut(back, Clip(500, 1_250, 300)).data.all { kotlin.math.abs(it.toInt()) <= 32_767 })
        assertEquals(0, Clips.cut(back, Clip(0, 400)).data.maxOf { it.toInt() })
        assertEquals(0f, Clips.peaks(back, 4)[0])
        assertEquals(1f, Clips.peaks(back, 4)[1])
        assertNull(Clips.read(java.io.File(app.cacheDir, "none.wav")))
    }

    private fun recording(id: String): Music {
        val m = Music(id, "Say $id", "", Clip(500, 1_500, 80))
        Clips.write(Clips.original(app, id), whole)
        Clips.save(app, id, whole, m.clip!!)
        Alexa.save(app, m)
        return m
    }

    @Test fun recordingsAreKeptRenamedAndDeleted() {
        val m = recording("c1")
        assertEquals(m, Alexa.all(app).single())
        Alexa.save(app, m.copy(name = "New"))
        assertEquals("New", Alexa.all(app).single().name)
        Alexa.save(app, Music("m1", "Old kind", "https://a.b/1"))
        assertNull(Alexa.all(app).last().clip)
        Alexa.delete(app, "c1")
        assertFalse(Clips.file(app, "c1").exists() || Clips.original(app, "c1").exists())
    }

    @Test fun theServicePlaysTheRecordingOnceAndTellsWhenItCannot() {
        recording("c1")
        EchoService.pause = 10
        val begin = ClipPlayer.begin
        val played = ArrayList<String>()
        try {
            ClipPlayer.begin = { _, f, end ->
                played.add(f.name)
                end(true)
            }
            run(after.copy(lists = listOf("c1")))
            assertEquals(listOf("c1.wav"), played)
            assertFalse(failed())
            ClipPlayer.begin = { _, _, _ -> throw java.io.IOException() }
            run(after.copy(lists = listOf("c1")))
            assertTrue(failed())
        } finally {
            ClipPlayer.begin = begin
        }
    }

    @Test fun oneFileOrADrawFromTheTickedOnes() {
        // Before build 55 one ticked file was simply the one it played.
        val old = RingJson.echo("""{"on":true,"lists":["a"],"after":true}""")!!
        assertEquals("a", old.pick)
        assertEquals("", RingJson.echo("""{"on":true,"lists":["a","b"],"after":true}""")!!.pick)
        val e = Echo(true, listOf("a", "b"), true, "c")
        assertEquals(e, RingJson.echo(RingJson.write(e).toString()))
        assertEquals(listOf("c"), e.ids)
        assertEquals(listOf("a", "b"), e.copy(pick = "").ids)
        assertFalse(Echo(true).ready)
    }

    @Test fun filesKeepTheirOrderAndSoundsTheirNames() {
        for (id in listOf("c1", "c2", "c3")) recording(id)
        Alexa.arrange(app, Alexa.files(app).reversed())
        Alexa.save(app, Alexa.all(app).first { it.id == "c1" }.copy(star = true))
        assertEquals(listOf("c1", "c3", "c2"), Alexa.files(app).map { it.id })
        val p = Prefs(app)
        val key = "file:123~My Own Summer.mp3"
        assertEquals("My Own Summer", Sounds.label(app, p, key))
        p.nameSound(key, "Loud one")
        assertEquals("Loud one", Sounds.label(app, p, key))
        p.nameSound(key, "")
        assertEquals("My Own Summer", Sounds.label(app, p, key))
    }
}
