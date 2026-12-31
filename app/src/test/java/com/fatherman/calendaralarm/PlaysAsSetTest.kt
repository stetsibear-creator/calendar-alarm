package com.fatherman.calendaralarm

import android.app.Application
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.HandlerThread
import android.os.Vibrator
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer

/** Every kind of alarm, rung for real, against what its settings say: sound, volume, fade, vibration, light, lights, snooze and music. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaysAsSetTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val camera get() = app.getSystemService(CameraManager::class.java)
    private val players = ArrayList<MediaPlayer>()
    private val wrong = ArrayList<String>()

    @Before fun start() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        ShadowMediaPlayer.setCreateListener { p, _ -> players.add(p) }
        val c = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(c).set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
        shadowOf(camera).addCamera("0", c)
        camera.setTorchMode("0", false)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        PlayFiles.save(app, Music("song", "Song", Clip(0, 500)))
        Prefs(app).nagMinutes = 30
        // Has its own tests; here an alarm that is turned off is over.
        Prefs(app).upCheck = false
    }

    @After fun end() = ShadowMediaPlayer.setCreateListener(null)

    private fun check(what: String, want: Any?, got: Any?) {
        if (want != got) wrong.add("$what: set $want, plays $got")
    }

    private fun light() {
        val t = Thread.getAllStackTraces().keys.firstOrNull { it.name == "strobe" && it.isAlive } as? HandlerThread ?: return
        shadowOf(t.looper).idle()
    }

    private fun torch() = shadowOf(camera).getTorchMode("0")

    private fun asked(action: String?, of: Class<*>): List<Intent> {
        val out = ArrayList<Intent>()
        while (true) {
            val i = shadowOf(app).nextStartedService ?: return out
            if (i.component?.className == of.name && i.action == action) out.add(i)
        }
    }

    private fun send(s: ServiceController<AlarmService>, action: String, a: Alarm, minutes: Int = 0) = s.withIntent(
        Intent(app, AlarmService::class.java).setAction(action).putExtra(AlarmService.EXTRA_ID, a.id).putExtra(AlarmService.EXTRA_SOLVED, true)
            .putExtra(AlarmService.EXTRA_SHOWN, arrayOf(a.id)).putExtra(AlarmService.EXTRA_MINUTES, minutes)
    ).startCommand(0, 1)

    private fun kinds(ring: Ring?): Map<String, Alarm> {
        val at = System.currentTimeMillis() - 1_000L
        fun a(id: String, source: String, role: String = "", days: Int = 0, group: String = "", max: Int = -1) =
            Alarm(id, source, id, "", at, at, role = role, repeatDays = days, repeatAt = if (days > 0) 60 else -1, group = group, snoozeMax = max, ring = ring)
        return mapOf(
            "own" to a("rem:1@$at", Alarm.SOURCE_REMINDER),
            "every day" to a("rem:2@$at", Alarm.SOURCE_REMINDER, days = 1),
            "wake-up warning" to a("plan:x:wake", Alarm.SOURCE_PLAN, Planner.WAKE, group = "plan:x"),
            "WAKE UP NOW" to a("plan:y:final", Alarm.SOURCE_PLAN, Planner.WAKE_FINAL, group = "plan:y", max = 0),
            "own one of Tonight" to a("plan:z:added", Alarm.SOURCE_PLAN, Planner.ADDED, group = "plan:z"),
            "calendar" to a("5_1_2", Alarm.SOURCE_CALENDAR),
            "set alarm reminder" to a("tomorrow:1@$at", Alarm.SOURCE_REMINDER, Planner.TOMORROW),
            "timer" to a("timer:1", Alarm.SOURCE_TIMER, max = 0)
        )
    }

    private fun play(name: String, a: Alarm, r: Ring) {
        val w = name + " " + r.copy(echo = Echo())
        AlarmStore(app).save(listOf(a))
        players.clear()
        asked("", AlarmService::class.java)
        val before = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val s = Robolectric.buildService(AlarmService::class.java, Intent(app, AlarmService::class.java)).create()
        send(s, AlarmService.ACTION_RING, a)
        val buzz = shadowOf(s.get().getSystemService(Vibrator::class.java))
        light()
        check("$w rings", true, AlarmService.running)
        val lamp = asked(null, LightService::class.java)
        check("$w lights", if (r.scene.isEmpty()) emptyList() else listOf(r.scene to r.lightFade), lamp.map { it.getStringExtra("scene") to it.getIntExtra("fade", -9) })
        val p = shadowOf(players.last())
        check("$w sound plays", true, p.isReallyPlaying)
        check("$w volume", AlarmLogic.volumeStep(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), r.loudness), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        check("$w starts at", if (r.fade > 0) 0 else 100, Math.round(p.leftVolume * 100))
        check("$w vibrates", r.vibrate.isNotEmpty(), buzz.isVibrating)
        check("$w flashlight", r.strobe.isNotEmpty(), torch())
        if (r.fade > 0) {
            ShadowLooper.idleMainLooper(r.fade * 500L, java.util.concurrent.TimeUnit.MILLISECONDS)
            check("$w half way sounds half as loud", 30, Math.round(shadowOf(players.last()).leftVolume * 20) * 5)
            ShadowLooper.idleMainLooper(r.fade * 500L + 600L, java.util.concurrent.TimeUnit.MILLISECONDS)
            check("$w after the fade", 100, Math.round(shadowOf(players.last()).leftVolume * 100))
        }
        check("$w one player at a time", 1, players.count { shadowOf(it).isReallyPlaying })
        // A touch on the puzzle: everything is quiet for the time he set, then all of it is back.
        AlarmService.quietNow()
        light()
        check("$w quiet sound", 0f, shadowOf(players.last()).leftVolume)
        check("$w quiet vibration", false, buzz.isVibrating)
        check("$w quiet flashlight", false, torch())
        ShadowLooper.idleMainLooper(Prefs(app).quietSeconds * 1000L + 100L, java.util.concurrent.TimeUnit.MILLISECONDS)
        light()
        check("$w sound is back", 1f, shadowOf(players.last()).leftVolume)
        check("$w vibration is back", r.vibrate.isNotEmpty(), buzz.isVibrating)
        check("$w flashlight is back", r.strobe.isNotEmpty(), torch())

        val usual = Prefs(app).usualRing()
        var left = r.snoozes
        // As often as it is set to, and not once more.
        while (true) {
            val ringing = AlarmEngine.ringing(app)
            if (Ring.of(ringing[0], usual).snoozes >= Ring.NO_LIMIT) {
                // No time of its own: only one he picks puts it off, and as often as he likes.
                check("$w needs a picked time", false, AlarmEngine.snoozeRinging(app))
                s.withIntent(android.content.Intent(app, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE)
                    .putExtra(AlarmService.EXTRA_SHOWN, arrayOf(a.id)).putExtra(AlarmService.EXTRA_MINUTES, 7)).startCommand(0, 1)
                val later = AlarmStore(app).load().first { it.id == a.id }
                check("$w picked snooze", 7L, Math.round((later.fireAt - System.currentTimeMillis()) / 60_000.0))
                check("$w keeps its settings", a.ring, later.ring)
                AlarmStore(app).save(AlarmStore(app).load().map { if (it.id == a.id) it.copy(fireAt = System.currentTimeMillis()) else it })
                send(s, AlarmService.ACTION_RING, a)
                light()
                break
            }
            if (!AlarmLogic.canSnooze(ringing, usual)) break
            left--
            send(s, AlarmService.ACTION_SNOOZE, ringing[0])
            light()
            val later = AlarmStore(app).load().first { it.id == a.id }
            check("$w snooze length", r.snoozeMinutes.toLong(), Math.round((later.fireAt - System.currentTimeMillis()) / 60_000.0))
            check("$w silent when snoozed", listOf(false, false, false), listOf(shadowOf(players.last()).isReallyPlaying, buzz.isVibrating, torch()))
            check("$w no music for a snooze", 0, asked("com.fatherman.calendaralarm.ECHO_PLAY", EchoService::class.java).size)
            AlarmStore(app).save(AlarmStore(app).load().map { if (it.id == a.id) it.copy(fireAt = System.currentTimeMillis()) else it })
            send(s, AlarmService.ACTION_RING, a)
            light()
            check("$w rings after a snooze", listOf(true, r.vibrate.isNotEmpty(), r.strobe.isNotEmpty()),
                listOf(shadowOf(players.last()).isReallyPlaying, buzz.isVibrating, torch()))
            check("$w volume after a snooze", AlarmLogic.volumeStep(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), r.loudness), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        }
        check("$w snoozes", 0, left)
        asked("", AlarmService::class.java)
        send(s, AlarmService.ACTION_DISMISS, a)
        light()
        check("$w off", listOf(false, false, false, false), listOf(AlarmService.running, shadowOf(players.last()).isReallyPlaying, buzz.isVibrating, torch()))
        check("$w his own volume is back", before, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        check("$w music after it", if (r.echo.ready) 1 else 0, asked("com.fatherman.calendaralarm.ECHO_PLAY", EchoService::class.java).size)
        val rest = AlarmStore(app).load()
        check("$w what stays", when (name) {
            "own" -> listOf(false)
            "every day" -> listOf(true)
            // The finished night stays in the list for an hour, switched off.
            "wake-up warning", "WAKE UP NOW", "own one of Tonight" -> listOf(false)
            "calendar", "timer" -> emptyList()
            // It asks again until it is answered.
            else -> listOf(true)
        }, rest.map { it.enabled })
        check("$w next one keeps its settings", rest.map { a.ring }, rest.map { it.ring })
        s.destroy()
    }

    @Test fun everyKindPlaysItsOwnSettings() {
        val music = Echo(true, pick = "song")
        val all = listOf(
            Ring(),
            Ring("gentle_pulse", 40, 0, 9, 1, false, "", 100, "on", "scene1", 90, true, 60, music),
            Ring("calm_kalimba", 10, 60, 5, 0, false, "heartbeat", 30, "", "scene2", 0),
            Ring("sunrise_bells", 70, 300, 2, 3, true, "rapid", 60, "on", "", -1, false, 100, music),
            Ring("soft_chimes", 100, 5, 1, 2, false, "nonstop", 100, "on", "", 0, true, 100, Echo(true))
        )
        for (r in all) for ((name, a) in kinds(r)) play(name, a, r)
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test fun withoutItsOwnTheUsualOnesPlay() {
        val p = Prefs(app)
        for ((name, a) in kinds(null)) {
            val none = name == "WAKE UP NOW" || name == "calendar" || name == "set alarm reminder" || name == "timer"
            play(name, a, p.usualRing().copy(snoozes = if (none) 0 else p.usualRing().snoozes))
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    /** The song of a timer repeats until it is dismissed, and only its very first start is quiet. */
    @Test fun aTimerRepeatsWithoutFadingInAgain() {
        val t = kinds(Ring(fade = 300, snoozes = 0)).getValue("timer")
        for ((since, percent) in listOf(0L to 0, 60_000L to 100)) {
            players.clear()
            AlarmStore(app).save(listOf(t.copy(ringing = true, ringingSince = System.currentTimeMillis() - since)))
            // Android closed the app while it rang, and it goes on.
            val s = Robolectric.buildService(AlarmService::class.java, Intent(app, AlarmService::class.java)).create()
            send(s, AlarmService.ACTION_SHOW, t)
            check("start after $since ms", percent, Math.round(shadowOf(players.last()).leftVolume * 100))
            check("repeats", true, players.last().isLooping)
            ShadowLooper.idleMainLooper(310, java.util.concurrent.TimeUnit.SECONDS)
            check("still plays after five rounds", listOf(true, 1f), listOf(shadowOf(players.last()).isReallyPlaying, shadowOf(players.last()).leftVolume))
            send(s, AlarmService.ACTION_DISMISS, t)
            check("off", false, shadowOf(players.last()).isReallyPlaying)
            s.destroy()
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test fun theLowPartOfABlinkGoesDownWithTheHighOne() {
        fun pair(percent: Int, most: Int) = Strobe.step(1f, percent, most, true) to Strobe.step(0f, percent, most, true)
        assertEquals(listOf(5 to 1, 3 to 1, 2 to 1, 1 to 0), listOf(100, 60, 40, 20).map { pair(it, 5) })
        assertEquals(listOf(100 to 5, 60 to 3, 20 to 1, 5 to 1, 1 to 0), listOf(100, 60, 20, 5, 1).map { pair(it, 100) })
        // The beacon goes through the steps between, up and down again, in 2 seconds as before.
        val beacon = Ring.beats("beacon")
        assertEquals(2_000L, beacon.sumOf { it.ms })
        assertEquals(listOf(5, 16, 36, 64, 100, 64, 36, 16, 5, 5), beacon.map { Strobe.step(it.level, 100, 100, true) }.map { if (it == 4) 5 else it })
        assertEquals("the end of the ringing is dark", 0, Strobe.step(0f, 100, 5, false))
    }

    @Test fun testingAllTogetherFadesInAsWell() {
        val r = Ring(fade = 30)
        fun loud() = Math.round(shadowOf(players.last()).leftVolume * 100)
        RingTest.start(app, r, RingTest.SOUND) {}
        assertEquals("the sound alone fades in too", 0, loud())
        ShadowLooper.idleMainLooper(31, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(100, loud())
        RingTest.volume(40)
        assertEquals("the bar counts while it plays", AlarmLogic.volumeStep(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 40), audio.getStreamVolume(AudioManager.STREAM_ALARM))
        RingTest.start(app, r, RingTest.ALL) {}
        assertEquals(0, loud())
        ShadowLooper.idleMainLooper(31, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(100, loud())
        assertEquals("goes on until the fade is over", RingTest.ALL, RingTest.what)
        ShadowLooper.idleMainLooper(10, java.util.concurrent.TimeUnit.SECONDS)
        assertEquals(null, RingTest.what)
    }

    @Test fun theFadeInGoesEvenlyFromNothing() {
        assertEquals(listOf(0f, 0.25f, 0.5f, 1f, 1f), listOf(0L, 5_000L, 10_000L, 20_000L, 30_000L).map { fadeShare(it, 20) })
        assertEquals("no fade is full at once", 1f, fadeShare(0L, 0))
        // Vibration: one waveform that is stronger with every slice, and ends in a full round that repeats.
        val g = Buzz.grown(Buzz.timed("nonstop", 100)!!, 15_000L) { (255 * fadeShare(it, 15)).toInt() }
        val on = g.strengths.take(g.again).filter { it > 0 }
        assertEquals(on.sorted(), on)
        assertEquals("begins at nothing", true, on.first() <= 2)
        assertEquals("no jumps", true, on.zipWithNext().all { (a, b) -> b - a <= 3 })
        assertEquals(255, g.strengths.drop(g.again).max())
        // Flashlight: the brightness between two of the phone's steps is made by switching fast between them.
        assertEquals(listOf(1 to 7L, 1 to 0L, 2 to 0L), listOf(1.5f, 1.05f, 1.95f).map { Strobe.between(it).let { f -> f.step to f.on } })
        val breathe = Ring.beats("breathe")
        val levels = (0L..1_800L step Strobe.FRAME).map { Strobe.levelAt(breathe, it, between = true) }
        assertEquals("a swell glides", true, levels.zipWithNext().all { (a, b) -> b >= a && b - a < 0.03f })
    }

    @Test fun vibrationFollowsItsSpeed() {
        assertEquals(listOf(0L, 500L, 900L, 500L, 2500L), Buzz.timed("pulse", 100)!!.toList())
        assertEquals(listOf(0L, 250L, 450L, 250L, 1250L), Buzz.timed("pulse", 200)!!.toList())
        assertEquals(listOf(0L, 1000L, 1800L, 1000L, 5000L), Buzz.timed("pulse", 50)!!.toList())
        // Never shorter than a motor can follow, and one without pauses stays as it is.
        assertEquals(listOf(0L, 40L, 40L), Buzz.timed("rapid", 300)!!.toList())
        assertEquals(Buzz.timed("nonstop", 100)!!.toList(), Buzz.timed("nonstop", 300)!!.toList())
        assertEquals(null, Buzz.timed("", 100))
        val r = Ring(pace = 170)
        assertEquals(170, RingJson.read(RingJson.write(r))!!.pace)
        assertEquals(170, Ring().withOutputOf(r).pace)
        assertEquals("A notification's vibration is the phone's own", 100, Ring().given(r, chime = true, up = false).pace)
    }

    @Test fun aNewerAlarmTakesOverWithItsOwnSettings() {
        val one = kinds(Ring(loudness = 30, vibrate = "", strobe = "on")).getValue("own")
        val two = kinds(Ring(loudness = 90, vibrate = "rapid", strobe = "")).getValue("calendar")
        AlarmStore(app).save(listOf(one, two))
        val s = Robolectric.buildService(AlarmService::class.java, Intent(app, AlarmService::class.java)).create()
        send(s, AlarmService.ACTION_RING, one)
        Thread.sleep(5)
        send(s, AlarmService.ACTION_RING, two)
        light()
        val buzz = shadowOf(s.get().getSystemService(Vibrator::class.java))
        fun now() = listOf(audio.getStreamVolume(AudioManager.STREAM_ALARM), buzz.isVibrating, torch(), players.count { shadowOf(it).isReallyPlaying })
        val top = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        // It has no flashlight of its own, so the first one's goes on.
        assertEquals(listOf(AlarmLogic.volumeStep(top, 90), true, true, 1), now())
        send(s, AlarmService.ACTION_DISMISS, two)
        light()
        assertEquals("The first one goes on as it was", listOf(AlarmLogic.volumeStep(top, 30), false, true, 1), now())
        send(s, AlarmService.ACTION_DISMISS, one)
        light()
        assertEquals(listOf(2, false, false, 0), now())
        s.destroy()
    }

    @Test fun theHeadsUpIsShortAndPlaysItsOwnSettings() {
        for (fade in listOf(0, 3, 600)) {
            players.clear()
            // Vibration and flashlight left over from before are not used.
            val r = Ring(loudness = 60, fade = fade, vibrate = "long", strobe = "on")
            val i = Intent(app, ChimeService::class.java).putExtra("title", "Leave soon").putExtra("text", "5 min").putExtra("ring", RingJson.write(r).toString())
            val s = Robolectric.buildService(ChimeService::class.java, i).create()
            s.startCommand(0, 1)
            light()
            val buzz = shadowOf(s.get().getSystemService(Vibrator::class.java))
            assertTrue(shadowOf(players.last()).isReallyPlaying)
            assertFalse(buzz.isVibrating || torch() || players.last().isLooping)
            assertEquals(AlarmLogic.volumeStep(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 60), audio.getStreamVolume(AudioManager.STREAM_ALARM))
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(7))
            light()
            assertFalse(players.any { shadowOf(it).isReallyPlaying })
            assertEquals(2, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            s.destroy()
        }
    }

    @Test fun aDeletedSoundIsShownAndPlayedAsTheUsualOne() {
        val p = Prefs(app)
        p.soundKey = "calm_kalimba"
        assertEquals("calm_kalimba", Sounds.played(app, p, "file:1~gone.mp3"))
        assertEquals("sunrise_bells", Sounds.played(app, p, "sunrise_bells"))
        assertEquals("calm_kalimba", Sounds.played(app, p, ""))
        p.soundKey = "file:1~gone.mp3"
        assertEquals("soft_chimes", Sounds.played(app, p, ""))
        val f = java.io.File(Sounds.dir(app), "2~mine.mp3").also { it.writeText("x") }
        assertEquals("file:2~mine.mp3", Sounds.played(app, p, "file:2~mine.mp3"))
        f.delete()
    }

    @Test fun noWakeUpAlarmIsTakenBackWhole() {
        val now = System.currentTimeMillis()
        val day = Planner.comingMorning(now)
        fun a(g: String, i: Int) = Alarm("$g:$i", Alarm.SOURCE_PLAN, "W$i", "", now + 3_600_000L * (i + 1), now + 3_600_000L * (i + 1), group = g, role = Planner.WAKE_FINAL)
        AlarmStore(app).save(listOf(a(day, 0), a("$day#2", 1)))
        AlarmEngine.noAlarmTomorrow(app)
        AlarmEngine.noAlarmTomorrow(app)
        assertTrue(AlarmStore(app).load().none { it.enabled })
        AlarmEngine.alarmTomorrowAfterAll(app)
        assertTrue(AlarmStore(app).load().all { it.enabled })
        // Switching one on by hand also means there is a wake-up alarm after all.
        AlarmEngine.noAlarmTomorrow(app)
        AlarmEngine.switchPlan(app, day, true)
        assertEquals("", Prefs(app).skipMorning)
        // One whose time is over stays over instead of moving to the next day.
        val old = a(day, 0).copy(fireAt = now - 60_000L, eventStart = now - 60_000L, enabled = false)
        assertEquals(old, AlarmLogic.switchAlarm(listOf(old), old.id, true, now).single())
    }
}
