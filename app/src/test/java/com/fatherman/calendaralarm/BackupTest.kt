package com.fatherman.calendaralarm

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Everything in one file, and back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()
    private val hour = AlarmLogic.HOUR
    private val zone = TimeZone.getDefault()

    private fun own(id: String, at: Long, days: Int = 0, on: Boolean = true) = Alarm(
        "rem:$id@$at", Alarm.SOURCE_REMINDER, id, "Reminder", at, at, repeatDays = days,
        repeatAt = if (days > 0) Calendar.getInstance().let { it.timeInMillis = at; it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) } else -1,
        enabled = on
    )

    // ---------- rules ----------

    @Test fun typesSurvive() {
        val all = mapOf(
            "b" to true, "i" to 7, "l" to 7L, "big" to Long.MAX_VALUE, "f" to 0.1f, "s" to "a \"b\"\n\u00e9", "empty" to "", "set" to setOf("x", "y,z")
        )
        val back = BackupData.read(BackupData.write(all))
        assertEquals(all, back)
        assertTrue(back["l"] is Long)
        assertTrue(back["i"] is Int)
        assertTrue(back["f"] is Float)
    }

    @Test fun onlyKnownNames() {
        for (good in listOf("manifest.json", "prefs/settings.json", "prefs/stopwatch.json", "custom_sound", "sounds/1~My song...mp3", "clips/ab12.whole.wav"))
            assertTrue(good, BackupData.known(good))
        for (bad in listOf(
            "", "sounds/", "sounds/..", "sounds/.", "sounds/../x", "../sounds/x", "/sounds/x", "sounds/a/b", "sounds/a\\b", "sounds/a\u0000",
            "prefs/other.json", "prefs/../settings.json", "alarm_log.txt", "custom_sound/x", "sounds/" + "x".repeat(300)
        )) assertFalse(bad, BackupData.known(bad))
    }

    @Test fun nothingOfTheMomentIsSaved() {
        val at = now + hour
        val plain = own("plain", at)
        val daily = own("daily", at, 1)
        val snoozed = own("snoozed", now - hour).copy(fireAt = now + 60_000, snoozeCount = 1)
        val list = listOf(
            plain, daily, snoozed, own("ringing", now - 1).copy(ringing = true, ringingSince = now),
            daily.copy(id = "rem:daily@1", repeatDays = 0, snoozeCount = 1),
            Alarm("timer:1", Alarm.SOURCE_TIMER, "T", "Timer", at, at),
            Alarm("nag:1", Alarm.SOURCE_REMINDER, "N", "Still not set", at, at, role = Planner.TOMORROW),
            Alarm("1_2_3", Alarm.SOURCE_CALENDAR, "C", "", at, at + hour),
            Alarm("1_2_4", Alarm.SOURCE_CALENDAR, "C", "", at, at + hour, snoozeCount = 1)
        )
        val out = BackupData.settled(list)
        assertEquals(listOf("rem:plain", "rem:daily", "rem:snoozed", "rem:ringing", "1_2_3"), out.map { it.id.substringBefore('@') })
        assertTrue(out.none { it.ringing || it.snoozeCount > 0 })
        assertEquals(listOf(true, true, false, false, true), out.map { it.enabled })
    }

    @Test fun whatIsOverDoesNotRing() {
        val timer = Alarm("timer:9", Alarm.SOURCE_TIMER, "T", "Timer", now + 5, now + 5)
        val old = now - 40 * hour
        val out = BackupData.restored(
            listOf(own("once", old), own("daily", old, 1), own("off", old, 1, false), own("later", now + hour),
                Alarm("1_2_3", Alarm.SOURCE_CALENDAR, "C", "", old, old), timer.copy(id = "timer:old")),
            listOf(own("mine", now + hour), timer), now, zone, zone
        ).associateBy { it.id.substringBefore('@') }
        assertEquals(setOf("rem:once", "rem:daily", "rem:off", "rem:later", "timer:9"), out.keys)
        assertFalse(out.getValue("rem:once").enabled)
        assertTrue(out.getValue("rem:daily").let { it.enabled && it.fireAt > now && it.fireAt <= now + 25 * hour })
        assertFalse(out.getValue("rem:off").enabled)
        assertTrue(out.values.none { it.enabled && it.fireAt <= now })
    }

    @Test fun aRunningStopwatchIsStopped() {
        val out = BackupData.stopped(mapOf("running" to true, "before" to 1000L, "startWall" to now - 5000, "startUp" to 3L, "laps" to "7"), now)
        assertEquals(mapOf("running" to false, "before" to 6000L, "laps" to "7"), out)
    }

    @Test fun webAddressesStayOnThePhone() {
        val list = """[{"id":"a","name":"A","url":"https://secret/1"},{"id":"b","name":"B","url":"","from":0,"to":5,"volume":100}]"""
        val out = BackupData.withoutAddresses(list)
        assertFalse(out.contains("secret"))
        assertTrue(out.contains("\"b\""))
        assertEquals(2, org.json.JSONArray(BackupData.withAddresses(out, list)).length())
    }

    // ---------- the file ----------

    private val prefs get() = Prefs(app)
    private val song get() = File(Sounds.dir(app), "1~Song.mp3")

    private fun state() {
        prefs.goveeKey = "SECRET-KEY"
        prefs.quietSeconds = 33
        prefs.favoriteSounds = setOf("file:1~Song.mp3")
        song.writeText("first")
        AlarmStore(app).save(listOf(own("one", now + hour), own("two", now + 2 * hour, 1)))
    }

    private fun file(): ByteArray = ByteArrayOutputStream().also { Backup.write(app, it) }.toByteArray()

    private fun entries(b: ByteArray): LinkedHashMap<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(b)).use { z -> while (true) out[(z.nextEntry ?: break).name] = z.readBytes() }
        return out
    }

    private fun zip(e: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> for ((n, b) in e) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    private fun names() = AlarmStore(app).load().map { it.title }.toSet()

    @Test fun thereAndBackAndUndone() {
        state()
        val b = file()
        assertTrue(entries(b).values.none { String(it).contains("SECRET-KEY") })
        // Everything is different by the time it is restored.
        prefs.goveeKey = "NEW-KEY"
        prefs.quietSeconds = 60
        prefs.nagMinutes = 7
        song.delete()
        File(Sounds.dir(app), "2~Other.mp3").writeText("second")
        AlarmStore(app).save(listOf(own("three", now + hour)))
        val held = Backup.read(app, ByteArrayInputStream(b))
        assertEquals(listOf(2, 1), listOf(held.alarms, held.sounds))
        // Reading alone changes nothing.
        assertEquals(setOf("three"), names())
        Backup.restore(app)
        assertEquals(setOf("one", "two"), names())
        assertEquals(33, prefs.quietSeconds)
        assertEquals(30, prefs.nagMinutes)
        assertEquals("NEW-KEY", prefs.goveeKey)
        assertEquals(setOf("file:1~Song.mp3"), prefs.favoriteSounds)
        assertEquals("first", song.readText())
        assertFalse(File(Sounds.dir(app), "2~Other.mp3").exists())
        assertTrue(Backup.canUndo(app))
        Backup.undo(app)
        assertEquals(setOf("three"), names())
        assertEquals(60, prefs.quietSeconds)
        assertEquals(7, prefs.nagMinutes)
        assertFalse(song.exists())
        assertEquals("second", File(Sounds.dir(app), "2~Other.mp3").readText())
        assertFalse(Backup.canUndo(app))
    }

    private fun refused(b: ByteArray, words: String = "") {
        try {
            Backup.read(app, ByteArrayInputStream(b))
        } catch (t: Throwable) {
            if (words.isNotEmpty()) assertTrue("" + t.message, (t.message ?: "").contains(words))
            assertEquals(33, prefs.quietSeconds)
            assertEquals(setOf("one", "two"), names())
            return
        }
        fail("It was taken")
    }

    @Test fun badFilesChangeNothing() {
        state()
        val good = entries(file())
        refused("no zip at all".toByteArray(), "not a Clock backup")
        refused(zip(mapOf("photo.jpg" to byteArrayOf(1))), "not a Clock backup")
        refused(zip(good + ("sounds/../../x" to byteArrayOf(1))))
        refused(zip(good - "sounds/1~Song.mp3"), "missing")
        refused(zip(good - "prefs/alarms.json"))
        refused(zip(good + ("prefs/settings.json" to "{oops".toByteArray())))
        refused(zip(good + ("manifest.json" to """{"format":2}""".toByteArray())), "newer")
    }

    @Test fun notWhileItRings() {
        state()
        val b = file()
        AlarmStore(app).save(listOf(own("loud", now - 1).copy(ringing = true, ringingSince = now)))
        Backup.read(app, ByteArrayInputStream(b))
        try {
            Backup.restore(app)
            fail("It was restored")
        } catch (_: Backup.Refused) {
        }
        assertEquals(setOf("loud"), names())
        assertEquals("first", song.readText())
    }

    /** The app was closed after the sounds had moved and before the settings had. */
    @Test fun cutOffHalfway() {
        state()
        Backup.read(app, ByteArrayInputStream(file()))
        Backup.restore(app)
        val dir = Storage.ctx(app).filesDir
        // As a swap leaves it: the state before in backup_tmp, the new sounds in place.
        File(dir, "backup_old").renameTo(File(dir, "backup_tmp"))
        song.writeText("new")
        prefs.quietSeconds = 99
        File(dir, "backup_busy").writeText("backup_new\nsounds\nclips")
        File(dir, "backup_new").mkdirs()
        Backup.recover(app)
        assertEquals("first", song.readText())
        assertEquals(33, prefs.quietSeconds)
        assertEquals(setOf("one", "two"), names())
        assertFalse(File(dir, "backup_busy").exists())
    }
}
