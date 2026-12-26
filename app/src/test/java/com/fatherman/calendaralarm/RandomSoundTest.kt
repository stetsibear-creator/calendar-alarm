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
}
