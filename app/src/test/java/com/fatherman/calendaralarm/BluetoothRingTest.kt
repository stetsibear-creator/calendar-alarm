package com.fatherman.calendaralarm

import android.app.Application
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import java.util.concurrent.TimeUnit
import kotlin.math.pow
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
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowMediaPlayer

/** The same alarm on a connected Bluetooth device, beside the phone's own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BluetoothRingTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val players = ArrayList<MediaPlayer>()
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val max get() = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    private var volume: Int
        get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        set(v) = audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
    private lateinit var service: ServiceController<AlarmService>

    @Before fun start() {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        ShadowMediaPlayer.setCreateListener { p, _ -> synchronized(players) { players.add(p) } }
        service = Robolectric.buildService(AlarmService::class.java, Intent(app, AlarmService::class.java)).create()
        Prefs(app).upCheck = false
    }

    @After fun end() {
        service.destroy()
        blue()
        ShadowMediaPlayer.setCreateListener(null)
    }

    /** Lets the thread of the Bluetooth part catch up, then what it told the main one. */
    private fun blue() {
        shadowOf(BluetoothRing.thread().looper).idle()
        ShadowLooper.idleMainLooper()
    }

    /** Half a second at a time, as the two threads would run side by side. */
    private fun pass(ms: Long) {
        var left = ms
        while (left > 0) {
            ShadowLooper.idleMainLooper(minOf(left, 500L), TimeUnit.MILLISECONDS)
            blue()
            left -= 500L
        }
    }

    private fun connect(on: Boolean) {
        val d = if (on) listOf(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()) else emptyList()
        shadowOf(audio).setOutputDevices(d)
    }

    private fun music(on: Boolean) {
        shadowOf(audio).setActivePlaybackConfigurationsFor(if (on) listOf(media) else emptyList(), true)
        blue()
    }

    private fun send(action: String, a: Alarm) = service.withIntent(
        Intent(app, AlarmService::class.java).setAction(action).putExtra(AlarmService.EXTRA_ID, a.id).putExtra(AlarmService.EXTRA_SOLVED, true)
            .putExtra(AlarmService.EXTRA_SHOWN, arrayOf(a.id))
    ).startCommand(0, 1)

    private fun alarm(ring: Ring, id: String = "rem:1@1") = System.currentTimeMillis().let {
        Alarm(id, Alarm.SOURCE_REMINDER, "Test", "", it - 1_000L, it - 1_000L, ring = ring)
    }

    private fun ring(a: Alarm) {
        AlarmStore(app).save(AlarmStore(app).load().filter { it.id != a.id } + a)
        send(AlarmService.ACTION_RING, a)
        blue()
    }

    /** The first one is always the phone's: it never waits for the other. */
    private fun sounding() = synchronized(players) { players.toList() }.filter { shadowOf(it).isReallyPlaying }
    private fun log() = AlarmLog.read(app, 40)
    private fun logged(words: String) = log().any { words in it }

    // ---------- the sums ----------

    @Test fun mediaGoesToTwoThirds() {
        assertEquals(listOf(0, 1, 1, 2, 3, 5, 10, 100), listOf(0, 1, 2, 3, 4, 7, 15, 150).map { BlueRules.music(it) })
    }

    @Test fun mediaVolumeDuringTheAlarm() {
        // Beside music two thirds, even when the alarm would need more.
        assertEquals(10, BlueRules.media(15, 15, true, 30f))
        assertEquals(2, BlueRules.media(3, 15, true, 30f))
        // Alone it stays when it is enough, and goes up only as far as it has to.
        assertEquals(12, BlueRules.media(12, 15, false, 30f))
        assertEquals(5, BlueRules.media(0, 15, false, 30f))
        assertEquals(5, BlueRules.media(1, 15, false, 100 / 3f))
    }

    @Test fun theAlarmIsAThirdOfItsOwnVolumeWhateverTheMediaVolume() {
        val at = { step: Int -> BlueRules.guess(step, 15) }
        val wanted = BlueRules.decibels(BlueRules.alarm(90), 15, at)
        assertEquals("30 % lies between steps 4 and 5", (at(4) + at(5)) / 2, wanted, 0.01f)
        for (step in 5..15) {
            val heard = at(step) + 20 * kotlin.math.log10(BlueRules.gain(wanted, at(step)))
            assertEquals("at media step $step", wanted, heard, 0.01f)
        }
        // Never above what is asked, and never above what the player can do.
        for (step in 1..4) assertEquals(1f, BlueRules.gain(wanted, at(step)), 0f)
        assertEquals(0f, BlueRules.gain(wanted, Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0f, BlueRules.gain(wanted, Float.NaN), 0f)
    }

    @Test fun belowTheFirstStepItIsStillQuieter() {
        val at = { step: Int -> BlueRules.guess(step, 15) }
        val soft = BlueRules.decibels(BlueRules.alarm(3), 15, at)
        assertTrue(soft < at(1))
        assertEquals(at(15), BlueRules.decibels(100f, 15, at), 0f)
    }

    @Test fun pressesCountFromThreeSeconds() {
        assertEquals(listOf(false, false, true, true), listOf(0L, 2_999L, 3_000L, 60_000L).map { BlueRules.counts(it) })
        assertEquals(120, BlueRules.fade(60))
    }

    @Test fun onlyMusicThatStopsOrStartsIsAPress() {
        assertEquals("pause", BlueRules.press(1, 0))
        assertEquals("play", BlueRules.press(0, 1))
        assertNull(BlueRules.press(1, 2))
        assertNull(BlueRules.press(2, 1))
        assertNull(BlueRules.press(0, 0))
        assertEquals("play pause", BlueRules.name("KEYCODE_MEDIA_PLAY_PAUSE"))
    }

    @Test fun theSilenceOfTheSleepPageIsNotMusic() {
        assertEquals("not allowed to ask", 1, BlueRules.others(1, null, true))
        assertEquals("only the page", 0, BlueRules.others(1, 0, true))
        assertEquals("page and music", 1, BlueRules.others(2, 1, true))
        assertEquals("a game without a session", 1, BlueRules.others(1, 0, false))
    }

    @Test fun hisOwnVolumeIsLeftAlone() {
        assertEquals(15, BlueRules.back(15, 10, 10))
        assertNull(BlueRules.back(15, 10, 11))
        assertTrue(BlueRules.echoed(10, 11, 15, 500))
        assertFalse(BlueRules.echoed(10, 13, 15, 500))
        assertFalse(BlueRules.echoed(10, 11, 15, 4_000))
    }

    @Test fun onlyTheLastTenAreRemembered() {
        var s = ""
        for (i in 1..12) s = BlueRules.remember(s, "a$i")
        assertEquals((3..12).map { "a$it" }, s.split('\n'))
        assertEquals("b\na", BlueRules.remember("a\nb", "a"))
    }

    // ---------- a ringing alarm ----------

    @Test fun withoutADeviceNothingIsDifferent() {
        music(true)
        volume = 12
        ring(alarm(Ring(fade = 0)))
        pass(5_000)
        assertEquals(1, sounding().size)
        assertEquals(12, volume)
        assertNotNull("other apps are paused", shadowOf(audio).lastAudioFocusRequest)
        assertFalse(logged("BLUETOOTH"))
    }

    @Test fun bothPlayAndEverythingComesBack() {
        connect(true)
        music(true)
        volume = 12
        val a = alarm(Ring(loudness = 90, fade = 60))
        ring(a)
        assertEquals("phone and device", 2, sounding().size)
        val (phone, device) = sounding()
        assertEquals(8, volume)
        assertNull("other apps go on", shadowOf(audio).lastAudioFocusRequest)
        assertEquals("from nothing", 0f, shadowOf(phone).leftVolume, 0.01f)
        // As loud as 30 % of the media volume would be, although that is on step 8.
        val at = { step: Int -> audio.getStreamVolumeDb(AudioManager.STREAM_MUSIC, step, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) }
        val most = 10.0.pow(((at(4) + at(5)) / 2 - at(8)) / 20.0).toFloat()
        assertEquals(0f, shadowOf(device).leftVolume, 0.0005f)
        pass(61_000)
        assertEquals("the phone is all the way up", 1f, shadowOf(phone).leftVolume, 0f)
        assertEquals("the device is half way", fadeGain(0.5f) * most, shadowOf(device).leftVolume, 0.002f)
        pass(60_000)
        assertEquals(most, shadowOf(device).leftVolume, 0.0005f)
        assertEquals("still both", listOf(phone, device), sounding())
        send(AlarmService.ACTION_DISMISS, a)
        pass(1_000)
        assertEquals(0, sounding().size)
        assertEquals(12, volume)
        assertFalse(MediaBack.waiting(app))
    }

    @Test fun aPressEndsItOnTheDeviceOnly() {
        connect(true)
        music(true)
        volume = 12
        val a = alarm(Ring(fade = 0, snoozes = 3, snoozeMinutes = 5))
        ring(a)
        val phone = sounding().first()
        pass(1_000)
        music(false)
        pass(2_000)
        assertEquals("too early", 2, sounding().size)
        assertTrue(logged("BLUETOOTH press ignored (pause, other media)"))
        pass(1_500)
        music(true)
        pass(2_000)
        assertEquals("only the phone", listOf(phone), sounding())
        assertEquals(1f, shadowOf(phone).leftVolume, 0f)
        assertEquals(12, volume)
        assertTrue(logged("BLUETOOTH stopped by a press (play, other media)"))
        pass(30_000)
        assertEquals("stays stopped", 1, sounding().size)
        // After a snooze it is a new ringing.
        send(AlarmService.ACTION_SNOOZE, a)
        pass(1_000)
        assertEquals(0, sounding().size)
        val later = AlarmStore(app).load().first { it.id == a.id }
        AlarmStore(app).save(listOf(later.copy(fireAt = System.currentTimeMillis())))
        send(AlarmService.ACTION_RING, later)
        blue()
        assertEquals(2, sounding().size)
    }

    @Test fun aSongThatFollowsAnotherIsNoPress() {
        connect(true)
        music(true)
        ring(alarm(Ring(fade = 0)))
        pass(5_000)
        music(false)
        pass(500)
        music(true)
        pass(5_000)
        assertEquals(2, sounding().size)
    }

    @Test fun hisVolumeStaysAndIsAPress() {
        connect(true)
        music(true)
        volume = 12
        ring(alarm(Ring(fade = 0)))
        pass(4_000)
        volume = 5
        pass(1_000)
        assertEquals(1, sounding().size)
        assertEquals(5, volume)
        assertTrue(logged("stopped by a press (volume)"))
        assertFalse(MediaBack.waiting(app))
    }

    @Test fun theQuietButtonIsForBoth() {
        connect(true)
        ring(alarm(Ring(fade = 0)))
        AlarmService.quietNow()
        blue()
        assertEquals(listOf(0f, 0f), sounding().map { shadowOf(it).leftVolume })
        pass(Prefs(app).quietSeconds * 1000L + 600L)
        assertTrue(sounding().size == 2 && sounding().all { shadowOf(it).leftVolume > 0f })
    }

    @Test fun aDeviceMayComeAndGo() {
        connect(false)
        volume = 12
        ring(alarm(Ring(fade = 0)))
        val phone = sounding().single()
        connect(true)
        music(true)
        pass(3_000)
        assertEquals(2, sounding().size)
        assertEquals(8, volume)
        connect(false)
        pass(1_000)
        assertEquals("the phone rings through", listOf(phone), sounding())
        assertTrue("goes back once it is there again", MediaBack.waiting(app))
        send(AlarmService.ACTION_DISMISS, AlarmStore(app).load().first())
        connect(true)
        pass(11_000)
        assertEquals(12, volume)
        assertFalse(MediaBack.waiting(app))
    }

    @Test fun nothingOfItIntoACall() {
        connect(true)
        ring(alarm(Ring(fade = 0)))
        pass(4_000)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        music(true)
        pass(4_000)
        assertEquals("silent on the device", 0f, shadowOf(sounding().last()).leftVolume, 0f)
        audio.mode = AudioManager.MODE_NORMAL
        music(false)
        pass(6_000)
        assertEquals("and back after it", 2, sounding().size)
        assertTrue(shadowOf(sounding().last()).leftVolume > 0f)
    }

    @Test fun anAlarmSetToTurnOffDoesSoByItself() {
        val a = alarm(Ring(fade = 0, twoAfter = 30, stepTwo = Ring(), twoStop = true), "rem:off@1")
        assertTrue("kept when saved", RingJson.parse(RingJson.write(a.ring!!).toString())!!.twoStop)
        ring(a)
        pass(25_000)
        assertEquals(1, sounding().size)
        pass(6_000)
        assertTrue(logged("TURNED OFF BY ITSELF"))
        assertTrue(AlarmEngine.ringing(app).isEmpty())
        // The service is told to look again, which the test has to pass on.
        send(AlarmService.ACTION_SHOW, a)
        pass(1_000)
        assertEquals(0, sounding().size)
    }

    @Test fun stepTwoGoesOnWhereItMayStillPlay() {
        connect(true)
        for (press in listOf(false, true)) {
            val two = Ring(sound = "sunrise_bells", loudness = 60, fade = 0)
            val a = alarm(Ring(fade = 0, twoAfter = 30, stepTwo = two), "rem:$press@1")
            ring(a)
            pass(4_000)
            if (press) {
                volume = volume + 3
                pass(1_000)
            }
            pass(31_000)
            assertTrue(logged("STEP TWO"))
            assertEquals(if (press) 1 else 2, sounding().size)
            send(AlarmService.ACTION_DISMISS, a)
            pass(1_000)
            assertEquals(0, sounding().size)
        }
    }

    @Test fun afterACrashTheVolumeGoesBackUnlessHeChangedIt() {
        connect(true)
        val id = BluetoothRing.idOf(BluetoothRing.device(app)!!)
        volume = 8
        MediaBack.hold(app, id, 12, 8)
        assertTrue(MediaBack.now(app))
        assertEquals(12, volume)
        volume = 9
        MediaBack.hold(app, id, 12, 8)
        assertTrue(MediaBack.now(app))
        assertEquals(9, volume)
        // Without the device it waits.
        connect(false)
        MediaBack.hold(app, id, 12, 9)
        assertFalse(MediaBack.now(app))
        assertTrue(MediaBack.waiting(app))
    }

    @Test fun thePhoneRingsWhateverFailsBesideIt() {
        connect(true)
        ring(alarm(Ring(fade = 0)))
        val phone = sounding().first()
        shadowOf(sounding().last()).invokeErrorListener(1, 2)
        assertEquals(listOf(phone), sounding())
        assertTrue(logged("the phone rings on"))
        pass(20_000)
        assertTrue(phone in sounding())
        assertEquals(1f, shadowOf(phone).leftVolume, 0f)
    }

    @Test fun aTestEndsByAPressOrWithTheDevice() {
        connect(true)
        volume = 12
        for (press in listOf(true, false)) {
            var ended: Boolean? = null
            val t = BluetoothRing(app, "sunrise_bells", 90, 30, test = true, ended = { ended = it })
            t.start()
            blue()
            assertEquals("only the device", 1, sounding().size)
            pass(4_000)
            assertNull(ended)
            if (press) volume = 5 else connect(false)
            pass(1_000)
            assertEquals(press, ended)
            assertEquals(0, sounding().size)
        }
    }

    /** A test there is a third as loud with twice the fade, follows the bar, and leaves the phone silent. */
    @Test fun aTestButtonPlaysThereAsARealAlarmDoes() {
        connect(true)
        volume = max
        var told = 0
        RingTest.start(app, Ring(sound = "sunrise_bells", loudness = 90, fade = 10), RingTest.SOUND, onBluetooth = true) { told++ }
        blue()
        assertEquals("only one plays", 1, players.size)
        val p = players.single()
        pass(10_000)
        val half = shadowOf(p).leftVolume
        pass(11_000)
        val full = shadowOf(p).leftVolume
        assertTrue("still rising after the phone's ten seconds: $half of $full", half < full * 0.7f)
        RingTest.volume(30)
        blue()
        assertTrue("follows the bar", shadowOf(p).leftVolume < full)
        val audio = shadowOf(app.getSystemService(android.media.AudioManager::class.java))
        assertNotNull("other media is paused", audio.lastAudioFocusRequest)
        // The device goes: the button is itself again.
        connect(false)
        pass(1_000)
        assertEquals(null, RingTest.what)
        assertEquals(1, told)
        assertNotNull("and given back", audio.lastAbandonedAudioFocusRequest)
        // A real alarm ends one that is running.
        connect(true)
        RingTest.start(app, Ring(sound = "sunrise_bells"), RingTest.ALL, onBluetooth = true) {}
        blue()
        RingTest.stop()
        blue()
        assertFalse(shadowOf(players.last()).isReallyPlaying)
        assertEquals("the media volume is as before", max, volume)
    }

    /** The Sleep page's tests: the volumes go up for them and come back, on the phone alone while a device is there. */
    @Test fun theSleepPagesTests() {
        val f = java.io.File(app.cacheDir, "hear.wav").also { it.writeBytes(ByteArray(100)) }.absolutePath
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 3, 0)
        volume = 4
        val top = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val t = com.fatherman.lucidalarms.PageTest
        assertEquals(-1, t.position())
        t.cue(app, f, 0.5, false, "")
        assertEquals(max, volume)
        assertEquals(0.25f, shadowOf(players.last()).leftVolume, 0.01f)
        t.volume(0.8)
        assertEquals(0.64f, shadowOf(players.last()).leftVolume, 0.01f)
        t.stop()
        assertEquals(4, volume)
        connect(true)
        t.cue(app, f, 0.5, false, t.PHONE)
        assertEquals("the device's volume is left alone", 4, volume)
        assertEquals(top, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        t.alarm(app, f, t.BLUE)
        assertEquals(top, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        t.stop()
        assertEquals(3, audio.getStreamVolume(AudioManager.STREAM_ALARM))
        assertEquals(-1, t.position())
    }
}
