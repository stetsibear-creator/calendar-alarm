package com.fatherman.calendaralarm

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** "Random" as an alarm's sound. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RandomSoundTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val odd = "file:123~A, B; \"C\" | 100% random:x \u00e9.mp3"

    @Test fun ticksSurviveSaving() {
        val ticked = listOf("soft_chimes", odd, "custom")
        val key = RandomSound.of(ticked)
        assertEquals(ticked, RandomSound.ticked(key))
        assertEquals(key, RingJson.parse(RingJson.write(Ring(sound = key)).toString())!!.sound)
        assertEquals(emptyList<String>(), RandomSound.ticked(RandomSound.of(emptyList())))
        assertTrue(RandomSound.on(RandomSound.of(emptyList())))
        assertFalse(RandomSound.on(odd))
        assertEquals(emptyList<String>(), RandomSound.ticked(odd))
    }

    @Test fun neverTheSameTwice() {
        val all = listOf("a", "b", "c")
        var last = ""
        val heard = HashSet<String>()
        repeat(200) {
            val now = RandomSound.choose(all, last, Random(it)) { true }
            assertTrue(now != last)
            heard.add(now)
            last = now
        }
        assertEquals(all.toSet(), heard)
        assertEquals("a", RandomSound.choose(listOf("a"), "a") { true })
    }

    @Test fun deletedOnesAreSkipped() {
        repeat(20) { assertEquals("b", RandomSound.choose(listOf("a", "b"), "b") { it == "b" }) }
        assertEquals("", RandomSound.choose(listOf("a", "b"), "") { false })
        assertEquals("", RandomSound.choose(emptyList(), "") { true })
    }

    @Test fun picksWhatIsThere() {
        val f = File(Sounds.dir(app), "7~mine.mp3").also { it.writeBytes(byteArrayOf(1)) }
        val key = RandomSound.of(listOf("file:7~mine.mp3", "calm_kalimba"))
        var last = RandomSound.pick(app, key)
        repeat(6) {
            val now = RandomSound.pick(app, key)
            assertTrue(now != last)
            last = now
        }
        assertEquals(2, RandomSound.left(app, key).size)
        f.delete()
        repeat(3) { assertEquals("calm_kalimba", RandomSound.pick(app, key)) }
        // None left: the usual sound.
        assertEquals("", RandomSound.pick(app, RandomSound.of(listOf("file:7~mine.mp3"))))
        assertEquals("gentle_pulse", RandomSound.pick(app, "gentle_pulse"))
        assertEquals(Prefs(app).soundKey, Sounds.played(app, Prefs(app), key))
    }

    @Test fun oldSetsAreForgotten() {
        for (i in 0 until 50) RandomSound.pick(app, RandomSound.of(listOf("calm_kalimba", "x$i")))
        assertEquals(30, org.json.JSONObject(Prefs(app).randomLast).length())
    }

    private fun mix(vararg l: Pair<Int, Boolean>) = l.mapIndexed { i, x -> RandomSound.Entry("s$i", x.first, x.second) }
    private fun List<RandomSound.Entry>.all() = map { it.share }

    /** Whatever is moved, ticked or removed, the shares make 100, and what is locked keeps its own as long as that can be. */
    @Test fun sharesAlwaysMakeAHundred() {
        assertEquals(listOf(60, 40), SoundShare.shares(mix(60 to true, 90 to false), 1).all())
        assertEquals(listOf(50, 50), SoundShare.without(mix(50 to true, 20 to false, 30 to false), "s1").all())
        assertEquals(listOf(true, false), SoundShare.without(mix(50 to true, 20 to false, 30 to false), "s1").map { it.locked })
        // Only locked ones are left: they have to give way.
        assertEquals(100, SoundShare.without(mix(30 to true, 30 to true, 40 to false), "s2").all().sum())
        assertEquals(listOf(100), SoundShare.without(mix(30 to true, 70 to false), "s1").all())
        assertEquals(100, SoundShare.with(mix(50 to true, 50 to true), "new")!!.all().sum())
        assertEquals(listOf(50, 25, 25), SoundShare.with(mix(50 to true, 50 to false), "new")!!.all().let { listOf(it[0], it.sum() - it[0] - it[2], 100 - it[0] - it[1]) })
        assertEquals(null, SoundShare.with(mix(*Array(8) { 12 to false }), "new"))
    }

    /** "Same as the dream cues" is gone; whoever had it keeps those sounds, in alarms, folders, loadouts, timers and defaults. */
    @Test fun sameAsTheDreamCuesBecomesTheirSounds() {
        val p = Prefs(app)
        p.cueMix = """[{"key":"n_bowl_mid","p":70},{"key":"n_ding","p":30}]"""
        val old = "random:@dream"
        val new = "random:n_bowl_mid*70/n_ding*30"
        val now = System.currentTimeMillis() + 3_600_000L
        AlarmStore(app).save(listOf(Alarm("plan:a@1", Alarm.SOURCE_PLAN, "Leave soon", "", now, now, quiet = true, ring = Ring(sound = old, loudness = 33))))
        val settings = Storage.ctx(app).getSharedPreferences("settings", 0)
        settings.edit().putString("x1", old).putString("x2", org.json.JSONObject().put("in", RingJson.write(Ring(sound = old)).toString()).toString()).putString("x3", "random:n_ding*100").commit()
        SoundShare.settle(app)
        assertEquals(new, AlarmStore(app).load().single().ring!!.sound)
        assertEquals(33, AlarmStore(app).load().single().ring!!.loudness)
        assertEquals(new, settings.getString("x1", ""))
        assertEquals(new, RingJson.parse(org.json.JSONObject(settings.getString("x2", "")!!).getString("in"))!!.sound)
        assertEquals("random:n_ding*100", settings.getString("x3", ""))
        // What the dream cues are set to later no longer matters.
        p.cueMix = """[{"key":"n_pop","p":100}]"""
        SoundShare.settle(app)
        assertEquals(new, AlarmStore(app).load().single().ring!!.sound)
        assertEquals("n_pop", SoundShare.own(p, old))
    }
}
