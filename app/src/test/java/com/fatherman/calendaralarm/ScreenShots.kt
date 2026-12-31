package com.fatherman.calendaralarm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import java.io.File
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Draws the real screens to picture files, to look at. Only when SHOTS is set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h1500dp-xhdpi")
class ScreenShots {
    @Before
    fun only() {
        Assume.assumeTrue(System.getenv("SHOTS") != null)
        // Most pictures are of the looks he can set; [plainLook] takes the app's own.
        Prefs(org.robolectric.RuntimeEnvironment.getApplication()).customLook = true
    }

    /** The app's own look, then his old settings brought back. */
    private fun described(v: View, start: String): View? =
        if (v.contentDescription?.toString()?.startsWith(start) == true) v
        else (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { described(g.getChildAt(it), start) } }

    /** Ticking a sound grows the card above the list; the tapped button must not move on the screen. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun tickedSoundStaysPut() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        var ring = Ring(loudness = 60, sound = "n_ding")
        val open = hashSetOf("sound", "nts_all")
        val sheet = Ui(app, android.widget.LinearLayout(app)).sheet("Heads-up") { _, redraw -> ringRows(ring, open, redraw, chime = true) { ring = it } }
        ShadowLooper.idleMainLooper()
        val view = sheet.window!!.decorView
        fun chime() = find(view) { it.text.toString().startsWith("Chime ") }!!
        fun top() = IntArray(2).also { chime().getLocationOnScreen(it) }[1]
        var up = chime().parent
        while (up !is android.widget.ScrollView) up = up.parent
        up.scrollBy(0, top() - 700)
        for (round in listOf("tick", "untick")) {
            val was = top()
            val scrolled = up.scrollY
            chime().performClick()
            ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
            view.viewTreeObserver.dispatchOnPreDraw()
            org.junit.Assert.assertEquals(round, was, top())
            // The card did change above it, so staying put took a scroll.
            org.junit.Assert.assertNotEquals(round, scrolled, up.scrollY)
        }
    }

    /** The wheel of one quick button of the Sleep tab: the best number in green, named, only here. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun quickButtonWheel() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Ui(app, android.widget.LinearLayout(app)).askNumber("Change this button (minutes)", 19, 1, 45, show = { "${it}m" }, ok = "Confirm", best = 20) {}
        ShadowLooper.idleMainLooper()
        save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "quick_wheel", 900)
    }

    /** Name, "Notify", time and day of an alarm start at one line on the left, close together, and nothing covers anything, in several fonts. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun alarmCardsAreTight() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.problems = emptyList()
        val now = System.currentTimeMillis()
        val h = 3_600_000L
        app.prefs.tomorrowAt = 1200
        AlarmStore(app).save(listOf(
            Alarm("rem:1@1", Alarm.SOURCE_REMINDER, "\u2702\uFE0F Trim bodEE", "", now + 150 * h, now + 150 * h, ring = Ring(), pinned = true),
            Alarm("rem:2@1", Alarm.SOURCE_REMINDER, "Light test", "", now + 9 * h, now + 9 * h, ring = Ring(), enabled = false),
            Alarm("rem:3@1", Alarm.SOURCE_REMINDER, "Test", "", now + 10 * h, now + 10 * h, ring = Ring().withAhead(true)),
        ))
        val root = app.window.decorView
        fun place(v: View): android.graphics.Rect {
            val r = android.graphics.Rect(0, 0, v.width, v.height)
            var x: View = v
            while (x !== root) {
                r.offset(x.left, x.top)
                x = x.parent as View
            }
            return r
        }
        app.prefs.customLook = true
        for (font in listOf(app.prefs.font, "merriweather")) {
            app.prefs.font = font
            Theme.load(app)
            app.show(MainActivity.ALARMS)
            app.render()
            ShadowLooper.idleMainLooper()
            save(root, "tc_$font", 2000)
            val name = find(root) { it.text.toString() == "Test" } as android.widget.TextView
            val card = name.parent as android.view.ViewGroup
            val notify = card.getChildAt(1)
            val clock = card.getChildAt(2) as android.widget.TextView
            val day = card.getChildAt(3)
            val bounds = android.graphics.Rect()
            clock.paint.getTextBounds(clock.text.toString(), 0, 1, bounds)
            org.junit.Assert.assertEquals(font, place(name).left.toFloat(), place(notify).left.toFloat(), 2f)
            org.junit.Assert.assertEquals(font, place(name).left.toFloat(), (place(clock).left + bounds.left).toFloat(), 2f)
            clock.paint.getTextBounds("0123456789", 0, 10, bounds)
            val base = place(clock).top + clock.layout.getLineBaseline(0)
            org.junit.Assert.assertTrue("$font above", base + bounds.top - place(notify).bottom in 0..14)
            org.junit.Assert.assertTrue("$font below", place(day).top - base - bounds.bottom in 0..14)
        }
    }

    /** "Notify before" on every card and in the settings, "Load" beside "Play timer", and the time it went off. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun notifyBefore() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.prefs.customLook = false
        Theme.load(app)
        val now = System.currentTimeMillis()
        val on = Ring(sound = "calm_kalimba", loudness = 60).withAhead(true)
        fun shot(tab: String, name: String, high: Int = 1782) {
            app.show(tab)
            app.render()
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, high)
        }
        app.prefs.tomorrowAt = 1200
        app.prefs.tomorrowRing = on.copy(aheadMin = 90)
        val h = 3_600_000L
        AlarmStore(app).save(listOf(
            Alarm("rem:1@1", Alarm.SOURCE_REMINDER, "Stonks", "", now + 9 * h, now + 9 * h, ring = on),
            Alarm("rem:2@1", Alarm.SOURCE_REMINDER, "Trash", "", now + 10 * h, now + 10 * h, ring = Ring()),
            Alarm("plan:wake@1", Alarm.SOURCE_PLAN, "WAKE UP NOW", "Wake-up", now + 11 * h, now + 11 * h, group = "n1", role = "wake", ring = on),
            Alarm("7_${now + 5 * h}_1", Alarm.SOURCE_CALENDAR, "Dentist", "Starting now", now + 5 * h, now + 5 * h, ring = on),
        ))
        app.open.add("n1")
        shot(MainActivity.ALARMS, "nb_alarms", 2600)
        app.open.add("cal:7_${now + 5 * h}")
        shot(MainActivity.CALENDAR, "nb_calendar")
        val saved = { id: String, name: String, s: Int -> org.json.JSONObject().put("id", id).put("name", name).put("s", s).put("ring", RingJson.write(on).toString()).put("pin", false) }
        Storage.ctx(app).getSharedPreferences("timers", android.content.Context.MODE_PRIVATE).edit()
            .putString("loadouts", org.json.JSONArray(listOf(saved("a", "Pasta", 660), saved("b", "Tea", 240))).toString())
            .putString("recents", org.json.JSONArray(listOf(saved("c", "", 900), saved("d", "Nap", 1200))).toString()).commit()
        app.open.add(TimerScreen.LOADOUTS)
        shot(MainActivity.TIMER, "nb_timer", 3000)
        app.timerAsk = "a"
        app.render()
        save(app.window.decorView, "nb_ask", 3000)
        fun press(words: String) = find(app.window.decorView) { it.isShown && it.text.toString().endsWith(words) && it.text.length < words.length + 4 }!!.performClick()
        press("Load")
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertEquals(660, app.timerSeconds)
        org.junit.Assert.assertEquals("Pasta", app.timerName)
        // Timers saved before they had a vibration of their own lose it.
        org.junit.Assert.assertEquals(on.copy(vibrate = ""), app.timerRing)
        org.junit.Assert.assertEquals("", app.timerAsk)
        app.timerAsk = "d"
        app.render()
        press("Play timer")
        shot(MainActivity.TIMER, "nb_running", 1782)
        Ui(app, android.widget.LinearLayout(app)).sheet("Change alarm") { _, redraw -> ringRows(on, hashSetOf("ahead"), redraw) {} }
        dialog("nb_settings", 2600)
        Ui(app, android.widget.LinearLayout(app)).sheet("Change alarm") { _, redraw -> ringRows(on, hashSetOf("ahead", "aheadSound"), redraw) {} }
        dialog("nb_sound", 3200)
        for ((name, ago) in listOf("nb_ring" to 0L, "nb_ring_late" to 4L)) {
            val since = now - ago * 60_000L - 1_000L
            AlarmStore(app).save(listOf(Alarm("rem:9@1", Alarm.SOURCE_REMINDER, "Stonks", "Reminder", since, since, ringing = true, ringingSince = since, puzzle = "math")))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.isShown && it.text.toString() == "Went off $ago min ago" })
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.isShown && it.text.toString() == ClockFormat("h:mm").format(java.util.Date(since)) })
            save(a.window.decorView, name, 1782)
        }
    }

    /** The screens changed after the review of December 29. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun reviewDec29() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.prefs.customLook = false
        Theme.load(app)
        app.problems = listOf(Health.Item.BATTERY, Health.Item.SYNC, Health.Item.OVERLAY, Health.Item.DND)
        fun shot(tab: String, name: String, high: Int = 1782) {
            app.show(tab)
            app.render()
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, high)
        }
        shot(MainActivity.ALARMS, "r_banner")
        app.prefs.hiddenProblems = app.problems.map { it.name }.toSet()
        shot(MainActivity.TONIGHT, "r_tonight", 2400)
        // Another picture may have left a time picked.
        Draft.stopNow()
        Draft.clear()
        // Set for so soon that its first alarms are already over.
        val soon = java.util.Calendar.getInstance().also { it.add(java.util.Calendar.HOUR_OF_DAY, 2) }
        Loadouts.save(app, Loadouts.current(app).copy(readyAt = soon.get(java.util.Calendar.HOUR_OF_DAY) * 60 + soon.get(java.util.Calendar.MINUTE)))
        shot(MainActivity.TONIGHT, "r_past", 1782)
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.isShown && it.text.contains("will not ring: its time was") })
        app.timerSeconds = 600
        shot(MainActivity.TIMER, "r_timer")
        app.open.clear()
        app.open.add(SettingsScreen.ADVANCED)
        shot(MainActivity.SETTINGS, "r_settings", 2600)
        val at = System.currentTimeMillis() + 5_400_000L
        fun c(before: Int, on: Boolean, quiet: Boolean) = (at - before * 60_000L).let { Alarm("7_${at}_$it", Alarm.SOURCE_CALENDAR, "Dentist", "$before min before", it, at, enabled = on, quiet = quiet) }
        AlarmStore(app).save(listOf(c(30, false, false), c(10, true, true), c(0, true, false)))
        app.open.add("cal:7_$at")
        shot(MainActivity.CALENDAR, "r_calendar")
        Ui(app, android.widget.LinearLayout(app)).sheet("Alarm") { _, redraw -> ringRows(Ring(sound = Sounds.OFF, vibrate = ""), hashSetOf("sound"), redraw) {} }
        dialog("r_silent", 2600)
        CalendarScreen(app).edit(Ui(app, android.widget.LinearLayout(app)), "This reminder", c(0, true, false), true)
        dialog("r_calendar_edit", 1700)
        val now = System.currentTimeMillis()
        fun ring(n: Int, puzzle: String) = Alarm("rem:$n@1", Alarm.SOURCE_REMINDER, if (n == 1) "Wake up" else "Stonks", "Reminder", now, now, ringing = true, ringingSince = now + n, puzzle = puzzle)
        AlarmStore(app).save(listOf(ring(1, "math"), ring(2, "math+tiles")))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        save(a.window.decorView, "r_two", 1782)
    }

    /** Step two: its rows in an alarm, its count on the ringing screen, and the end time on the timer. */
    /** A notification of a loadout has its own sounds; a folder has a time left on every line. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun notificationSounds() {
        val now = System.currentTimeMillis()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun night(id: String, name: String, hours: Int) = Alarm("plan:$id@$now", Alarm.SOURCE_PLAN, name, "Wake-up", now + hours * 3_600_000L,
            now + hours * 3_600_000L, group = "n1", role = id, onFolder = true)
        AlarmStore(app).save(listOf(night("bed", "Get in bed", 10), night("wake", "WAKE UP NOW", 19), night("leave", "LEAVE NOW", 20)))
        app.show(MainActivity.ALARMS)
        app.render()
        save(app.window.decorView, "ns_folder", 2400)
        // A song imported for alarms stays out; one imported for notifications shows.
        java.io.File(Sounds.dir(app), "1~Alarm Song.mp3").writeText("x")
        java.io.File(Sounds.noticeDir(app), "2~My Ping.mp3").writeText("x")
        val ring = Ring(loudness = 80, fade = 3)
        fun last() = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        Ui(app, android.widget.LinearLayout(app)).sheet("Heads-up") { _, redraw -> ringRows(ring, hashSetOf("sound", "credits"), redraw, chime = true) {} }
        ShadowLooper.idleMainLooper()
        dialog("ns_sounds", 4200)
        for (words in listOf("Sounds", "Ticked (1 of 8)", "Volume: 80%"))
            org.junit.Assert.assertNotNull(words, find(last()) { it.text.toString().startsWith(words) })
        // One drop-down holds all three titles; open, with several ticked.
        val mixed = Ring(loudness = 80, fade = 3, sound = "random:n_chime*60/n_bowl_low*40")
        Ui(app, android.widget.LinearLayout(app)).sheet("Heads-up") { _, redraw -> ringRows(mixed, hashSetOf("sound", "nts_all"), redraw, chime = true) {} }
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertEquals(listOf("n_chime", "n_bowl_low"), RandomSound.left(app, mixed.sound))
        org.junit.Assert.assertTrue(RandomSound.pick(app, mixed.sound) in listOf("n_chime", "n_bowl_low"))
        org.junit.Assert.assertEquals("n_cue_a", RandomSound.pick(app, "random:@dream"))
        for (words in listOf("Notification noises", "Reality check noises", "Dream cue noises"))
            org.junit.Assert.assertNotNull(words, find(last()) { it.text.toString().startsWith(words) })
        org.junit.Assert.assertNull(find(last()) { it.text.toString().startsWith("Same as") })
        val gone = described(last(), "Remove ")!!
        gone.performClick()
        dialog("ns_mixed", 9000)
        // What the page sends is what Clock shows, and the other way round.
        SoundShare.set(app, """{"order":["rc5","A"],"pin":["rc5"],"names":{"rc5":"Closer","A":"Harp tune, up and down"},"titles":{"rc5":"note","A":"cue"},"mix":[{"id":"rc5","p":100}]}""")
        org.junit.Assert.assertEquals("Closer", Sounds.label(app, Prefs(app), "n_rc5"))
        org.junit.Assert.assertEquals("note", SoundShare.title(Prefs(app), "n_rc5"))
        org.junit.Assert.assertEquals("n_rc5", RandomSound.pick(app, "random:@dream"))
        val back = org.json.JSONObject(SoundShare.get(app))
        org.junit.Assert.assertEquals("rc5", back.getJSONArray("pin").getString(0))
        org.junit.Assert.assertFalse(back.getBoolean("set"))
        org.junit.Assert.assertEquals(listOf(60, 40), SoundShare.shares(listOf(RandomSound.Entry("a", 60), RandomSound.Entry("b", 40)), -1).map { it.share })
        org.junit.Assert.assertEquals(100, SoundShare.shares(listOf(RandomSound.Entry("a", 70), RandomSound.Entry("b", 50), RandomSound.Entry("c", 50)), 0).sumOf { it.share })
        org.junit.Assert.assertNotNull(find(last()) { it.text.toString().endsWith("Test") })
        org.junit.Assert.assertNotNull(find(last()) { it.text.toString().startsWith("Double Ding \u00B7 ") })
        org.junit.Assert.assertNull(find(last()) { it.text.toString() == "Flashlight" || it.text.toString() == "Vibration" })
        org.junit.Assert.assertNull(find(last()) { it.text.toString() == "Alarm Song" })
        org.junit.Assert.assertNotNull(find(last()) { it.text.toString().startsWith("My Ping") })
        org.junit.Assert.assertEquals("n_chime", Sounds.notice(app, "file:1~Alarm Song.mp3"))
        org.junit.Assert.assertFalse("note:2~My Ping.mp3" in Sounds.ordered(app))
        // Every one of them is there to play and over within six seconds.
        for (b in Sounds.notices) app.resources.openRawResourceFd(b.resId).use { org.junit.Assert.assertTrue(b.key, it.length > 0) }
        // Copying between the two kinds keeps each one's own list of sounds.
        val alarm = Ring(sound = "soft_chimes", fade = 30, strobe = "fast")
        val notice = Ring(sound = "n_ding", fade = 2)
        org.junit.Assert.assertEquals("n_ding", notice.given(alarm, false, false, toChime = true).sound)
        org.junit.Assert.assertEquals(ChimeService.MOST_FADE, notice.given(alarm, false, false, toChime = true).fade)
        org.junit.Assert.assertEquals("soft_chimes", alarm.given(notice, true, false).sound)
        org.junit.Assert.assertEquals("fast", alarm.given(notice, true, false).strobe)
    }

    /** A sound's settings without Save and Cancel, its wheel of titles, and the card that asks where to play while Bluetooth is there. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun soundEditAndWhere() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        java.io.File(Sounds.noticeDir(app), "2~My Ping.mp3").writeText("x")
        fun last() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        fun view() = last().window!!.decorView
        fun press(words: String) { find(view()) { it.text.toString().endsWith(words) && it.hasOnClickListeners() }!!.performClick(); ShadowLooper.idleMainLooper() }
        var ring = Ring(loudness = 60, fade = 3, sound = "note:2~My Ping.mp3")
        val sheet = Ui(app, android.widget.LinearLayout(app)).sheet("Heads-up") { _, redraw -> ringRows(ring, hashSetOf("sound", "nts_all"), redraw, chime = true) { ring = it } }
        ShadowLooper.idleMainLooper()
        described(view(), "Settings of My Ping")!!.performClick()
        ShadowLooper.idleMainLooper()
        for (words in listOf("Save", "Cancel")) org.junit.Assert.assertNull(words, find(view()) { it.text.toString() == words })
        org.junit.Assert.assertNotNull(find(view()) { it.text.toString() == "Tap to change" })
        (find(view()) { it is android.widget.EditText } as android.widget.EditText).setText("Pling")
        org.junit.Assert.assertEquals("Pling", Sounds.label(app, app.prefs, "note:2~My Ping.mp3"))
        save(view(), "se_edit", 900)
        val edit = last()
        press("Notification noises")
        save(view(), "se_wheel", 900)
        fun wheel(v: View): WheelView? = v as? WheelView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { wheel(g.getChildAt(it)) } }
        val w = wheel(view())!!
        // One row down.
        for ((action, y) in listOf(0 to 0.86f, 1 to 0.86f)) android.view.MotionEvent.obtain(0, 0, action, 100f, w.height * y, 0).let { w.dispatchTouchEvent(it) }
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        w.computeScroll()
        press("Confirm")
        org.junit.Assert.assertEquals("rc", SoundShare.title(app.prefs, "note:2~My Ping.mp3"))
        org.junit.Assert.assertNotNull(find(edit.window!!.decorView) { it.text.toString() == "Reality check noises" })
        edit.dismiss()
        ShadowLooper.idleMainLooper()
        // Without Bluetooth a test begins at once, with it the card asks first.
        fun test() = (find(sheet.window!!.decorView) { it.text.toString().endsWith("Test") && it.hasOnClickListeners() })!!.performClick()
        test()
        org.junit.Assert.assertEquals(RingTest.SOUND, RingTest.what)
        RingTest.stop()
        val audio = app.getSystemService(android.media.AudioManager::class.java)
        org.robolectric.Shadows.shadowOf(audio).setOutputDevices(listOf(org.robolectric.shadows.AudioDeviceInfoBuilder.newBuilder().setType(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()))
        test()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNull("asks first", RingTest.what)
        org.junit.Assert.assertNull("no volume note", find(view()) { it.text.toString().startsWith("Volume:") })
        save(view(), "se_where", 420)
        press("Play on Bluetooth")
        org.junit.Assert.assertEquals(RingTest.SOUND, RingTest.what)
        org.junit.Assert.assertTrue(RingTest.bluetooth)
        save(sheet.window!!.decorView, "se_playing", 1600)
        RingTest.stop()
        org.robolectric.Shadows.shadowOf(audio).setOutputDevices(emptyList())
        sheet.dismiss()
    }

    /** The titles of Tonight, the reminder and the wake-up group start at one point at the left; the check box says "Away from home". */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun titlesOnOneLine() {
        val now = System.currentTimeMillis()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.problems = emptyList()
        fun night(id: String, name: String, hours: Int) = Alarm("plan:$id@$now", Alarm.SOURCE_PLAN, name, "Wake-up", now + hours * 3_600_000L,
            now + hours * 3_600_000L, group = "n1", role = id, onFolder = true)
        AlarmStore(app).save(listOf(night("bed", "Get in bed", 10), night("wake", "WAKE UP NOW", 19), night("leave", "LEAVE NOW", 20)))
        app.open.add("folder:n1")
        app.open.add("n1")
        app.show(MainActivity.ALARMS)
        save(app.window.decorView, "tl_titles", 1664)
        fun left(words: String): Float {
            val t = find(app.window.decorView) { it.text.toString() == words } as android.widget.TextView
            var x = t.totalPaddingLeft + t.layout.getLineLeft(0) + t.translationX
            var v: View = t
            while (v !is android.widget.ScrollView) {
                x += v.left
                v = v.parent as View
            }
            return x
        }
        val group = find(app.window.decorView) { Regex("[A-Z][a-z]{2} [A-Z][a-z]{2} \\d+").matches(it.text.toString()) }.let { it as android.widget.TextView }.text.toString()
        for (name in listOf("Alarm sequence generator", "Reality check generator")) {
            val t = find(app.window.decorView) { it.text.toString() == name } as android.widget.TextView
            org.junit.Assert.assertEquals("All of it shows: $name", 0, t.layout.getEllipsisCount(0))
            org.junit.Assert.assertEquals(name, left("Set alarm reminder"), left(name), 1.5f)
        }
        org.junit.Assert.assertEquals(left("Set alarm reminder"), left(group), 1.5f)
    }

    /** The fade around the Lucid page: only where there is more to scroll to. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun softFrame() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val list = android.widget.ScrollView(app)
        val words = android.widget.TextView(app)
        words.text = (1..60).joinToString("\n") { "Line $it of a long page" }
        words.textSize = 20f
        words.setTextColor(android.graphics.Color.BLACK)
        list.addView(words)
        val soft = SoftFrame(app, list)
        fun draw(): android.graphics.Bitmap {
            soft.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
            soft.layout(0, 0, 768, 600)
            val b = android.graphics.Bitmap.createBitmap(768, 600, android.graphics.Bitmap.Config.ARGB_8888)
            soft.draw(android.graphics.Canvas(b))
            return b
        }
        list.setBackgroundColor(android.graphics.Color.WHITE)
        val start = draw()
        org.junit.Assert.assertEquals(255, android.graphics.Color.alpha(start.getPixel(700, 0)))
        org.junit.Assert.assertTrue(android.graphics.Color.alpha(start.getPixel(700, 598)) < 40)
        list.scrollTo(0, 200)
        val on = draw()
        org.junit.Assert.assertTrue(android.graphics.Color.alpha(on.getPixel(700, 1)) < 40)
        org.junit.Assert.assertEquals(255, android.graphics.Color.alpha(on.getPixel(700, 300)))
    }

    /** Five tabs with Sleep first; the app opens on Alarms; Alarm log and Backup are small and by themselves; Lucid's look follows Clock's. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun lucidTab() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val app = c.get()
        fun root() = app.window.decorView
        org.junit.Assert.assertNotNull(find(root()) { it.text.toString() == "Sleep" })
        org.junit.Assert.assertNull(find(root()) { "Lucid" in it.text })
        org.junit.Assert.assertNotNull(described(root(), "Add alarm"))
        save(root(), "lt_alarms", 1664)
        app.show(MainActivity.SETTINGS)
        save(root(), "lt_settings", 2400)
        val look = org.json.JSONObject(PageLook.json(app))
        org.junit.Assert.assertEquals(String.format("#%06x", Theme.surface and 0xFFFFFF), look.getString("surface"))
        // The two permissions of Sleep sounds stand in the same banner, on every tab.
        SleepSounds.set(app, true)
        for ((i, name) in listOf(MainActivity.LUCID, MainActivity.ALARMS, MainActivity.CALENDAR, MainActivity.TIMER, MainActivity.STOPWATCH, MainActivity.SETTINGS).withIndex()) {
            app.problems = Health.sleep.toList()
            app.show(name)
            org.junit.Assert.assertNotNull(name, find(root()) { it.text.toString() == Health.Item.MIC.problem })
            org.junit.Assert.assertNotNull(name, find(root()) { it.text.toString() == Health.Item.LISTEN.problem })
            if (i < 2) save(root(), "lt_sleep$i", 1664)
        }
        app.show(MainActivity.LUCID)
        save(root(), "lt_lucid", 1664)
        c.newIntent(com.fatherman.lucidalarms.LucidTab.intent(app).putExtra("notes", true))
        app.show(MainActivity.ALARMS)
        org.junit.Assert.assertNotNull(described(root(), "Add alarm"))
        // What the Lucid tab keeps travels in the same file.
        val part = java.io.File(app.cacheDir, "l.zip").also { it.writeText("lucid") }
        val file = java.io.ByteArrayOutputStream().also { Backup.write(app, it, part) }.toByteArray()
        Backup.read(app, file.inputStream())
        org.junit.Assert.assertEquals("lucid", java.io.File(Storage.ctx(app).filesDir, "backup_new/" + BackupData.LUCID).readText())
    }

    /** The two generators, and what they made: pinned at the top of the pinned cluster, the reality checks under the alarms. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun realityChecks() {
        val now = System.currentTimeMillis()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.problems = emptyList()
        fun root() = app.window.decorView
        app.show(MainActivity.ALARMS)
        save(root(), "rc_off", 1664)
        val day = com.fatherman.lucidalarms.DayCue
        fun night(id: String, name: String, hours: Int) = Alarm("plan:$id@$now", Alarm.SOURCE_PLAN, name, "Wake-up", now + hours * 3_600_000L,
            now + hours * 3_600_000L, group = "n1", role = id, onFolder = true)
        fun own(name: String, pinned: Boolean) = Alarm("rem:$name@$now", Alarm.SOURCE_REMINDER, name, "Reminder", now + 5_400_000L, now + 5_400_000L, pinned = pinned)
        AlarmStore(app).save(listOf(night("wake", "WAKE UP NOW", 19), night("leave", "LEAVE NOW", 20), own("Laundry", true), own("Bins", false)))
        val cfg = """{"start":0,"end":0,"lo":60,"hi":60,"vol":40,"quiet":[]}"""
        org.junit.Assert.assertTrue(day.make(app, cfg).getInt("n") > 0)
        val d = day.days(app).single()
        day.setCheck(app, d.day, d.list[1].at, false)
        app.render()
        for (custom in listOf(true, false)) {
            app.prefs.customLook = custom
            app.reskin()
            save(root(), if (custom) "rc_closed" else "rc_closed_plain", 2000)
        }
        app.prefs.customLook = true
        app.reskin()
        fun top(start: String): Int {
            val at = IntArray(2)
            described(root(), start)!!.getLocationInWindow(at)
            return at[1]
        }
        val folder = "Reality checks " + day.name(d.day)
        val order = listOf("Alarm sequence generator", "Reality check generator", "Set alarm reminder on or off", "WAKE UP NOW".let { described(root(), "Open ")!!.contentDescription.toString() }, "$folder, folder", "Unpin Laundry", "Pin Bins")
        org.junit.Assert.assertEquals(order, order.sortedBy { top(it) })
        app.open.add("day:" + d.day)
        app.render()
        save(root(), "rc_open", 2600)
        // Each one opens like a notification of the alarm generator, and the gear changes the rest of the day at once.
        fun last() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        described(root(), "Change the reality check at")!!.performClick()
        ShadowLooper.idleMainLooper()
        save(last().window!!.decorView, "rc_one", 2600)
        org.junit.Assert.assertNotNull(find(last().window!!.decorView) { it.text.toString().startsWith("This reality check was made by") })
        find(last().window!!.decorView) { it.text.toString() == "Save" }!!.performClick()
        described(root(), "Change all of")!!.performClick()
        ShadowLooper.idleMainLooper()
        save(last().window!!.decorView, "rc_all", 2600)
        last().dismiss()
        val before = day.days(app).single()
        org.junit.Assert.assertTrue(day.changeRest(app, before.day, 0, 0, 60, 60, 70, "n_rc9"))
        day.days(app).single().let {
            org.junit.Assert.assertEquals("same times", before.list.map { k -> k.at }, it.list.map { k -> k.at })
            org.junit.Assert.assertEquals(listOf(70, "n_rc9"), listOf(it.cfg.getInt("vol"), it.cfg.getString("sound")))
        }
        val first = day.days(app).single().list.first()
        day.changeCheck(app, before.day, first.at, first.at + 60_000L, 20, null)
        day.days(app).single().let { now -> org.junit.Assert.assertEquals("was ${first.at} ${first.own}, is ${now.json()}", "${first.at + 60_000L} 20", now.list.first().let { "${it.at} ${it.own?.optInt("vol")}" }) }
        app.render()
        described(root(), "Delete folder")!!.let { it.performClick(); it.performClick() }
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertTrue(day.days(app).isEmpty())
        org.junit.Assert.assertNull(described(root(), folder))
    }

    /** The reminder's buttons say what they do, whatever is left, and the card of the generators stays until nothing is. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun reminderForBoth() {
        val now = System.currentTimeMillis()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.problems = emptyList()
        val coming = Planner.comingMorning(now)
        fun ring(name: String, vararg words: String) {
            AlarmStore(app).save(listOf(Alarm("nag:1", Alarm.SOURCE_REMINDER, "Set alarm reminder", "Still not set", now, now, role = Planner.TOMORROW, ringing = true, ringingSince = now)))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            save(a.window.decorView, name, 1664)
            for (w in words) org.junit.Assert.assertNotNull(w, find(a.window.decorView) { it.text.toString() == w })
            org.junit.Assert.assertNull(find(a.window.decorView) { it.text.startsWith("No wake-up") || it.text.startsWith("No reality") })
            org.junit.Assert.assertEquals("Set reality checks" in words, find(a.window.decorView) { it.text.toString() == "Set reality checks" } != null)
            a.finish()
        }
        ring("rb_both", "Set alarm", "Ask me again in 30 min")
        AlarmEngine.noAlarmTomorrow(app)
        ring("rb_checks", "Set reality checks", "Ask me again in 30 min")
        app.prefs.skipMorning = ""
        app.prefs.skipChecks = com.fatherman.lucidalarms.DayCue.coming(now)
        ring("rb_alarms", "Set alarm", "Ask me again in 30 min")
        app.prefs.skipMorning = coming
        ring("rb_none", "Dismiss", "Everything is set")
        AlarmStore(app).save(emptyList())
        app.prefs.skipMorning = ""
        app.prefs.skipChecks = ""
        fun card() = described(app.window.decorView, "Reality check generator, ") != null && described(app.window.decorView, "Alarm sequence generator, ") != null
        app.show(MainActivity.TONIGHT)
        org.junit.Assert.assertFalse(card())
        save(app.window.decorView, "rb_page", 1664)
        org.junit.Assert.assertEquals("The whole name is on one line", 1, (find(app.window.decorView) { it.text.toString() == "Alarm sequence generator" } as android.widget.TextView).layout.lineCount)
        app.prefs.askCard = coming
        for ((i, tab) in listOf(MainActivity.TONIGHT, MainActivity.LUCID, MainActivity.ALARMS, MainActivity.TIMER, MainActivity.SETTINGS).withIndex()) {
            app.show(tab)
            ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
            org.junit.Assert.assertTrue(tab, card())
            save(app.window.decorView, "rb_card$i", 1664)
        }
        // One he hid is left out; with the reminder hidden nothing is asked at all.
        app.prefs.showChecks = false
        app.show(MainActivity.ALARMS)
        org.junit.Assert.assertNull(described(app.window.decorView, "Reality check generator, "))
        org.junit.Assert.assertNotNull(described(app.window.decorView, "Alarm sequence generator, "))
        org.junit.Assert.assertFalse(AlarmEngine.open(app).checks)
        app.prefs.showChecks = true
        app.prefs.showReminder = false
        AlarmEngine.entriesChanged(app)
        app.render()
        org.junit.Assert.assertFalse(card())
        org.junit.Assert.assertTrue(AlarmEngine.all(app).none { it.role == Planner.TOMORROW })
        app.prefs.showReminder = true
        AlarmEngine.entriesChanged(app)
        org.junit.Assert.assertEquals(1, AlarmEngine.all(app).count { it.role == Planner.TOMORROW && it.repeatDays > 0 })
        AlarmEngine.noChecksTomorrow(app, true)
        app.prefs.customLook = false
        app.reskin()
        app.show(MainActivity.TONIGHT)
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.startsWith("None for") })
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.startsWith("Not set for") })
        save(app.window.decorView, "rb_card_half", 1664)
        AlarmEngine.noAlarmTomorrow(app)
        app.render()
        org.junit.Assert.assertFalse(card())
        // Another day: whatever was left, the card is gone.
        app.prefs.skipMorning = ""
        app.prefs.askCard = "plan:2020-1-1"
        app.render()
        org.junit.Assert.assertFalse(card())
    }

    /** From the reminder's "Set alarm": the alarms decided, it goes on to the reality checks, but not once he left. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun reminderLeadsOn() {
        val coming = Planner.comingMorning(System.currentTimeMillis())
        // The Sleep tab is the one whose page is on screen.
        fun where(app: MainActivity) = android.os.Bundle().also { app.onSaveInstanceState(it) }.getString(MainActivity.EXTRA_TAB)
        fun start(): org.robolectric.android.controller.ActivityController<MainActivity> {
            Prefs(org.robolectric.RuntimeEnvironment.getApplication()).let { it.skipMorning = ""; it.skipChecks = ""; it.askCard = coming }
            val at = MainActivity.open(org.robolectric.RuntimeEnvironment.getApplication(), MainActivity.TONIGHT).putExtra(MainActivity.EXTRA_GUIDE, true)
            val c = Robolectric.buildActivity(MainActivity::class.java, at).setup()
            c.get().prefs.skipMorning = ""
            c.get().prefs.skipChecks = ""
            c.get().prefs.askCard = coming
            c.get().render()
            ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
            org.junit.Assert.assertEquals(MainActivity.TONIGHT, where(c.get()))
            return c
        }
        fun decide(app: MainActivity): String? {
            AlarmEngine.noAlarmTomorrow(app)
            app.render()
            ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
            return where(app)
        }
        org.junit.Assert.assertEquals(MainActivity.LUCID, decide(start().get()))
        // He looked at another tab in between.
        val b = start().get()
        b.show(MainActivity.ALARMS)
        b.show(MainActivity.TONIGHT)
        org.junit.Assert.assertEquals(MainActivity.TONIGHT, decide(b))
        // He left the app in between.
        val c = start()
        c.windowFocusChanged(true)
        c.pause().stop().start().resume()
        org.junit.Assert.assertEquals(MainActivity.TONIGHT, decide(c.get()))
        // The reality checks are decided already: nowhere to go.
        val d = start().get()
        AlarmEngine.noChecksTomorrow(d, true)
        org.junit.Assert.assertEquals(MainActivity.TONIGHT, decide(d))
    }

    /** One tick list for folder and notification; "What will be set" starts closed; no notification is offered to start from. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun pickLists() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun root() = app.window.decorView
        fun shows(words: String) = find(root()) { it.text.toString().startsWith(words) }
        app.show(MainActivity.TONIGHT)
        app.render()
        org.junit.Assert.assertNotNull(shows("What will be set"))
        org.junit.Assert.assertNull(shows("Get ready for bed"))
        save(root(), "pl_closed", 1700)
        app.open.add("willset")
        app.render()
        org.junit.Assert.assertNotNull(shows("Get ready for bed"))
        save(root(), "pl_open", 2400)
        app.open.addAll(listOf(SettingsScreen.ALL_DEFAULTS, SettingsScreen.LOADOUT))
        app.show(MainActivity.SETTINGS)
        app.render()
        org.junit.Assert.assertNotNull(shows("COUNTDOWN ON FOLDER AND NOTIFICATION"))
        org.junit.Assert.assertNull(shows("SHOWN ON THE FOLDER"))
        save(root(), "pl_default", 3600)
        var row: View = shows("Start now from")!!
        while (!row.isClickable) row = row.parent as View
        row.performClick()
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        org.junit.Assert.assertNotNull(find(sheet) { it.text.toString() == "LEAVE NOW" })
        org.junit.Assert.assertNull(find(sheet) { it.text.toString() == "Heads-up before leaving" })
        dialog("pl_from", 1600)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun stepTwo() {
        val now = System.currentTimeMillis()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val two = Ring(loudness = 100, fade = 30, strobe = "fast")
        val ring = Ring(loudness = 40, twoAfter = 120, stepTwo = two)
        org.junit.Assert.assertEquals(ring, RingJson.read(RingJson.write(ring)))
        org.junit.Assert.assertEquals(100, ring.stepped().loudness)
        org.junit.Assert.assertEquals(0, ring.stepped().twoAfter)
        AlarmStore(app).save(listOf(Alarm("rem:s@$now", Alarm.SOURCE_REMINDER, "Laundry", "Reminder", now + 3_600_000L, now + 3_600_000L, ring = ring)))
        AlarmsScreen(app).edit(Ui(app, android.widget.LinearLayout(app)), AlarmEngine.all(app).single())
        for (row in listOf("If I don't get up,", "Flashlight, Fast", "Sound, 100%")) {
            ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
            described(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, row)?.performClick()
        }
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        dialog("s2_edit", 4200)
        find(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) { it is android.widget.CompoundButton && it.text.toString() == "Turn the alarm off instead" }!!.performClick()
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        dialog("s2_off", 4200)
        app.show(MainActivity.SETTINGS)
        app.open.remove(SettingsScreen.SETUP)
        app.open.addAll(listOf(SettingsScreen.ALL_DEFAULTS, SettingsScreen.LOADOUT))
        app.render()
        save(app.window.decorView, "s2_default_loadout", 9000)
        // An alarm there copies its settings to the other alarms of the default loadout only.
        val first = Loadouts.fresh(app).let { it.nameOf(it.steps.first()) }
        generateSequence<android.view.ViewParent>(find(app.window.decorView) { it.text.toString() == first && it !is android.widget.CompoundButton && it !is android.widget.Button }!!.parent) { it.parent }
            .filterIsInstance<View>().first { it.hasOnClickListeners() }.performClick()
        ShadowLooper.idleMainLooper()
        fun last() = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        dialog("s2_default_step", 4200)
        find(last()) { it.text.toString().endsWith("Copy settings to...") }!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(find(last()) { it.text.toString() == "DEFAULT LOADOUT" })
        org.junit.Assert.assertNull(find(last()) { it.text.toString().endsWith("New alarm") || it.text.toString() == "UNPINNED ALARMS" })
        dialog("s2_default_copy", 2600)
        org.robolectric.shadows.ShadowDialog.getShownDialogs().forEach { it.dismiss() }
        val made = Loadouts.fresh(app).let { it.copy(steps = it.steps.map { s -> s.copy(gap = 25) }) }
        Loadouts.keepFresh(app, made)
        org.junit.Assert.assertEquals(made, Loadouts.fresh(app))
        // A group for this day is there already, so setting it again asks with a long sentence.
        app.show(MainActivity.TONIGHT)
        app.editingLoadout = null
        app.render()
        fun press(start: String) {
            find(app.window.decorView) { it is android.widget.Button && it.text.startsWith(start) }!!.performClick()
        }
        press("Set these")
        press("Confirm")
        press("Set these")
        save(app.window.decorView, "s2_clash", 4200)
        // A Test button drawn on a screen that is already up still counts down.
        val page = android.widget.LinearLayout(app)
        val decor = app.window.decorView as android.view.ViewGroup
        decor.addView(page)
        var left = "0:09"
        val counting = Ui(app, page).countingButton("Test", { left }, {}, {})
        left = "0:08"
        ShadowLooper.idleMainLooper(500, java.util.concurrent.TimeUnit.MILLISECONDS)
        org.junit.Assert.assertTrue(counting.text.toString(), counting.text.toString().contains("0:08"))
        decor.removeView(page)
        notesLock(app)
        org.junit.Assert.assertEquals(
            listOf("soon", "later", "held"),
            Notices.timerOrder(listOf(Notices.Running("held", "", 0L, 5L), Notices.Running("later", "", 900L), Notices.Running("soon", "", 100L))).map { it.id }
        )
        app.timerSeconds = 754
        app.show(MainActivity.TIMER)
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "s2_timer", 1660)
        AlarmStore(app).save(listOf(Alarm("rem:t@$now", Alarm.SOURCE_REMINDER, "Laundry", "Reminder", now, now, ringing = true, ringingSince = now, ring = ring)))
        val service = Robolectric.buildService(AlarmService::class.java).create()
        service.startCommand(0, 1)
        val screen = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(find(screen.window.decorView) { it.text.toString().contains(ring.twoWord + " in ") })
        val loud = Ring(loudness = 60)
        fun word(then: Ring, stop: Boolean = false) = loud.copy(twoAfter = 60, stepTwo = then, twoStop = stop).twoWord
        org.junit.Assert.assertEquals(listOf("Amplifies", "Amplifies", "Softens", "Softens", "Turns off"),
            listOf(word(Ring(loudness = 90)), word(loud), word(Ring(loudness = 30)), word(Ring(sound = Sounds.OFF, loudness = 100)), word(loud, true)))
        save(screen.window.decorView, "s2_ringing", 1660)
        ShadowLooper.idleMainLooper(130, java.util.concurrent.TimeUnit.SECONDS)
        AlarmStore(app).save(emptyList())
        screen.finish()
        service.destroy()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun plainLook() {
        Draft.clear()
        val prefs = Prefs(org.robolectric.RuntimeEnvironment.getApplication())
        prefs.customLook = false
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fill(app)
        fun shot(name: String, high: Int = 1660) {
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, high)
        }
        app.open.addAll(listOf("folder:f1", "plan:x"))
        app.render()
        shot("p_alarms", 3400)
        app.show(MainActivity.TIMER)
        app.open.add(TimerScreen.LOADOUTS)
        app.render()
        shot("p_timer", 2800)
        app.show(MainActivity.STOPWATCH)
        shot("p_stopwatch")
        app.show(MainActivity.TONIGHT)
        shot("p_tonight", 2600)
        app.editingLoadout = Loadouts.current(app).id
        app.render()
        shot("p_loadout_edit", 7000)
        app.editingLoadout = null
        app.show(MainActivity.SETTINGS)
        app.open.remove(SettingsScreen.SETUP)
        app.open.addAll(listOf(SettingsScreen.COLORS, SettingsScreen.ADVANCED))
        app.render()
        shot("p_settings_off", 4200)
        ringing(app, "p_ringing")
        // Old values of his own come back with the check mark.
        prefs.gradient = listOf(0xFFFF7A3C.toInt(), 0xFF5A1BE0.toInt(), 0xFF12B5A5.toInt()).joinToString(",")
        prefs.borderWidth = 6
        app.open.clear()
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:shapes"))
        app.render()
        find(app.window.decorView) { it.text.toString() == "Custom appearance" }!!.performClick()
        shot("p_settings_custom", 3600)
        app.show(MainActivity.ALARMS)
        shot("p_custom_alarms")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun finishedNight() {
        Draft.clear()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val now = System.currentTimeMillis()
        fun rung(i: Int, name: String) = Alarm(
            "plan:x:$i", Alarm.SOURCE_PLAN, name, "", now - i * 60_000L, now - i * 60_000L, group = "plan:x", enabled = false
        )
        AlarmStore(app).save(listOf(rung(9, "Get in bed"), rung(5, "WAKE UP NOW"), rung(2, "LEAVE NOW")))
        AlarmEngine.sync(app)
        org.junit.Assert.assertEquals(3, AlarmEngine.all(app).size)
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "g_finished", 1400)
        app.open.add("plan:x")
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "g_finished_open", 2400)
    }

    private fun save(v: View, name: String, high: Int = 3000) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(high, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 768, high)
        if (v.isAttachedToWindow) v.viewTreeObserver.dispatchOnPreDraw()
        borders(v, name)
        val b = Bitmap.createBitmap(768, high, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val half = Bitmap.createScaledBitmap(b, 512, high * 2 / 3, true)
        File("build/shots").mkdirs()
        File("build/shots/$name.jpg").outputStream().use { half.compress(Bitmap.CompressFormat.JPEG, 82, it) }
    }

    /** Every pair of borders that touch or nearly touch, written beside the pictures. */
    private fun borders(root: View, name: String) {
        fun hex(d: android.graphics.drawable.Drawable?): Hex? = when (d) {
            is Hex -> d
            is android.graphics.drawable.LayerDrawable -> (0 until d.numberOfLayers).firstNotNullOfOrNull { hex(d.getDrawable(it)) }
            else -> null
        }
        class Box(val v: View, val r: android.graphics.Rect)
        val found = ArrayList<Box>()
        fun walk(v: View, x: Int, y: Int) {
            if (v.visibility != View.VISIBLE || v.alpha == 0f) return
            val r = android.graphics.Rect(x, y, x + v.width, y + v.height)
            if (v.width > 1 && hex(v.background)?.bordered == true) found.add(Box(v, r))
            // A switch draws its knob inside its own rim on purpose.
            if (v is ViewGroup && !v.javaClass.simpleName.contains("Switch")) for (i in 0 until v.childCount) {
                val c = v.getChildAt(i)
                walk(c, x + c.left - v.scrollX + c.translationX.toInt(), y + c.top - v.scrollY + c.translationY.toInt())
            }
        }
        walk(root, 0, 0)
        fun called(v: View): String {
            val words = find(v) { it.text.isNotEmpty() }?.let { (it as android.widget.TextView).text.toString() } ?: v.contentDescription?.toString() ?: ""
            return v.javaClass.simpleName + " '" + words.replace('\n', ' ').take(30) + "'"
        }
        fun inside(a: View, b: View) = generateSequence(b.parent) { it.parent }.any { it === a }
        val gap = 4 // 2 dp
        val bad = ArrayList<String>()
        for ((i, a) in found.withIndex()) for ((j, b) in found.withIndex()) {
            if (i == j) continue
            if (inside(a.v, b.v)) {
                val d = minOf(b.r.left - a.r.left, b.r.top - a.r.top, a.r.right - b.r.right, a.r.bottom - b.r.bottom)
                if (d < gap * 2) bad.add("inside $d ${called(a.v)} > ${called(b.v)}")
            } else if (j > i && !inside(b.v, a.v)) {
                val d = maxOf(b.r.left - a.r.right, a.r.left - b.r.right, b.r.top - a.r.bottom, a.r.top - b.r.bottom)
                if (d < gap) bad.add("beside $d ${called(a.v)} | ${called(b.v)}")
            }
        }
        File("build/shots").mkdirs()
        if (bad.isNotEmpty()) File("build/shots/borders.txt").appendText(bad.distinct().joinToString("") { "$name: $it\n" })
    }

    private fun dialog(name: String, high: Int = 2600) {
        ShadowLooper.idleMainLooper()
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog() ?: return
        d.window?.decorView?.let { save(it, name, high) }
        d.dismiss()
        ShadowLooper.idleMainLooper()
    }

    private fun fill(app: MainActivity) {
        val now = System.currentTimeMillis()
        fun own(i: Int, name: String, folder: String, on: Boolean) = Alarm(
            "rem:t$i@$now", Alarm.SOURCE_REMINDER, name, "Reminder", now + i * 5_400_000L, now + i * 5_400_000L,
            folder = folder, enabled = on
        )
        fun plan(i: Int, name: String, role: String) = Alarm(
            "plan:x:$role:$i", Alarm.SOURCE_PLAN, name, "", now + i * 3_600_000L + 1_800_000L, now + i * 3_600_000L + 1_800_000L, group = "plan:x", role = role, count = role == Planner.BED_WIND || role == Planner.WAKE_FINAL
        )
        Folders.save(app, Folder("f1", "Work days"))
        Folders.save(app, Folder("f2", "Weekend"))
        AlarmStore(app).save(listOf(
            plan(2, "Get in bed", Planner.BED_WIND), plan(5, "Wake-up warning 1/2", "wake#0"), plan(6, "Wake-up warning 2/2", "wake#1"), plan(7, "WAKE UP NOW", Planner.WAKE_FINAL),
            own(1, "Take out the trash", "f1", true), own(2, "Call the shop", "f1", false), own(4, "Sleep in", "f2", true),
            own(3, "Laundry", "", true), own(30, "Dentist appointment", "", true)
        ))
    }

    /** Dismiss stays dead until the notes are marked as read with two taps. */
    private fun notesLock(app: MainActivity) {
        val old = AlarmStore(app).load()
        val now = System.currentTimeMillis()
        val ring = Ring(notesOn = true, notes = "\u2022 CLEAN OIL SPILL ASAP\n\u2022 CHUG THAT COFFEE ASAP", notesSize = 30)
        AlarmStore(app).save(listOf(Alarm("rem:n@$now", Alarm.SOURCE_REMINDER, "WAKE UP NOW", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = "math", ring = ring)))
        org.junit.Assert.assertFalse(AlarmEngine.dismissRinging(app, false))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        fun button(start: String) = find(a.window.decorView) { it is android.widget.Button && it.text.startsWith(start) } as android.widget.Button
        org.junit.Assert.assertFalse(button("Mark the note as read first").isEnabled)
        save(a.window.decorView, "r_notes_locked", 1660)
        val mark = button("Mark as read")
        mark.performClick()
        org.junit.Assert.assertFalse(button("Mark the note as read first").isEnabled)
        mark.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertTrue(button("Dismiss: ").isEnabled)
        save(a.window.decorView, "r_notes_read", 1660)
        AlarmStore(app).save(old)
        a.finish()
        puzzle(app, "type:follow:0", "r_follow")
        // Ringing, all of an alarm's reminders are on one card; what is to be typed further down is announced.
        run {
            val now = System.currentTimeMillis()
            val many = (1..9).map { "Reminder number $it, with a few more words so that it is long enough" }
            val spec = Puzzles.typeSpec(Puzzles.PICK, 10, 1, setOf(Puzzles.mark(many[1]), Puzzles.mark(many[8])))
            AlarmStore(app).save(listOf(Alarm("rem:r@$now", Alarm.SOURCE_REMINDER, "Read", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = spec, read = many)))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            find(a.window.decorView) { it.text.startsWith("Dismiss: ") }!!.performClick()
            fun lay(high: Int) {
                a.window.decorView.forceLayout()
                repeat(2) {
                    save(a.window.decorView, "r_card_$high", high)
                    ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
                }
                save(a.window.decorView, "r_card_$high", high)
            }
            lay(1660)
            for (l in many) org.junit.Assert.assertNotNull(l, find(a.window.decorView) { it.text.toString() == l })
            val more = find(a.window.decorView) { it.text.endsWith("More to type below") }!!
            org.junit.Assert.assertEquals(View.VISIBLE, more.visibility)
            // With the keyboard up there is less room.
            lay(980)
            val box = find(a.window.decorView) { it is android.widget.EditText } as android.widget.EditText
            // The keyboard's Enter is "Next", but only once the line is right; it never adds a new line.
            fun enter() = box.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT)
            box.setText("Reminder")
            enter()
            ShadowLooper.idleMainLooper()
            org.junit.Assert.assertEquals("Reminder", box.text.toString())
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.text.toString() == "Type it: 1 of 2" })
            box.setText(many[1])
            ShadowLooper.idleMainLooper()
            enter()
            ShadowLooper.idleMainLooper(2, java.util.concurrent.TimeUnit.SECONDS)
            save(a.window.decorView, "r_card_next", 980)
            val third = find(a.window.decorView) { it.text.toString() == many[2] }!!
            val scroll = third.parent.parent as android.widget.ScrollView
            org.junit.Assert.assertEquals("the one after it is at the top", third.top, scroll.scrollY)
            org.junit.Assert.assertEquals("", box.text.toString())
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.text.toString() == "Type it: 2 of 2" })
            // On the last one it does not turn the alarm off.
            box.setText(many[8])
            enter()
            ShadowLooper.idleMainLooper()
            org.junit.Assert.assertTrue(AlarmEngine.ringing(app).isNotEmpty())
            AlarmStore(app).save(old)
            a.finish()
        }
        for ((ring, name) in listOf(Ring() to "q_set_fixed", Ring(choose = true) to "q_set_choose", Ring().choosing() to "q_set_free")) {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(Theme.surface)
            Ui(app, page, Theme.surface).ringRows(ring, mutableSetOf("snooze"), {}) {}
            Fonts.dress(page)
            save(page, name, 2400)
        }
        for ((ring, name) in listOf(Ring(up = 5, vibrate = Ring.PULSE) to "q_up", Ring(strobe = "slow", vibrate = Ring.PULSE, soundFade = 20) to "q_fades", Ring(strobe = "slow", vibrate = Ring.PULSE, fade = 45, synced = true, sound = RandomSound.of(listOf("soft_chimes", "calm_kalimba", "sunrise_bells"))) to "q_synced")) {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(Theme.surface)
            val opened = if (name == "q_up") mutableSetOf("up", "upSound") else mutableSetOf("vibration", "flash", "sound", "fade", "soundRandom")
            Ui(app, page, Theme.surface).ringRows(ring, opened, {}, upNow = if (name == "q_up") 5 else null) {}
            Fonts.dress(page)
            save(page, name, 3600)
            if (name == "q_synced") {
                org.junit.Assert.assertTrue(count(page) { it.text.toString() == "Synced 0:45" } >= 3)
                org.junit.Assert.assertEquals(3, count(page) { it.text.toString().startsWith("Share") })
            }
        }
        // Its settings: how each is read, their order, and the mistakes as one row.
        val reads = listOf("Take out the trash", "Call mom before noon", "Take the laundry out of the dryer and fold it")
        for ((mode, name) in listOf(Puzzles.PICK to "r_set_pick", Puzzles.ALL to "r_set_all", Puzzles.ONE to "r_set_random", Puzzles.FOLLOW to "r_set_follow")) {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(Theme.surface)
            Ui(app, page, Theme.surface).puzzleRow(Puzzles.typeSpec(mode, 10, 1, setOf(Puzzles.mark(reads[1])), if (mode == Puzzles.ONE) 2 else 1), reads, mutableSetOf("puzzle"), {}, true, {}) { _, _ -> }
            org.junit.Assert.assertEquals(mode != Puzzles.FOLLOW, find(page) { it.text.startsWith("Spelling mistakes") } != null)
            org.junit.Assert.assertEquals(mode == Puzzles.PICK, find(page) { it.text.toString() == "Select all" } != null)
            org.junit.Assert.assertEquals(mode == Puzzles.ALL || mode == Puzzles.FOLLOW, find(page) { it.text.toString() == "Unselect all" } != null)
            org.junit.Assert.assertNotNull(find(page) { it.text.toString() == if (mode == Puzzles.ONE) "Type 2 random" else "Type 1 random" })
            org.junit.Assert.assertNull(find(page) { it.text.startsWith("First and last") || it.text.startsWith("3 random") })
            Fonts.dress(page)
            save(page, name, 2600)
        }
        puzzle(app, "type:all:0", "r_typing_all")
    }

    private fun puzzle(app: MainActivity, spec: String, name: String) {
        val page = android.widget.LinearLayout(app)
        page.orientation = android.widget.LinearLayout.VERTICAL
        page.setPadding(40, 40, 40, 40)
        page.background = Theme.background(2f)
        val p = PuzzleViews(app, page, Theme.page) {}
        p.show(spec, listOf("Take out the trash"))
        Fonts.dress(page)
        save(page, name, 1500)
        p.stop()
    }

    private fun ringing(app: MainActivity, name: String) {
        val now = System.currentTimeMillis()
        val old = AlarmStore(app).load()
        AlarmStore(app).save(listOf(Alarm("rem:r@$now", Alarm.SOURCE_REMINDER, "Take out the trash", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = "math")))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        save(a.window.decorView, name, 1660)
        AlarmStore(app).save(old)
        a.finish()
    }

    /** A wake-up alarm that rang a while ago: the next one is counted from now, on its own card. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun nextOnItsOwnCard() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val was = now - 20 * 60_000L
        val later = now + 500 * 60_000L
        AlarmStore(app).save(
            listOf(
                Alarm("n:wake:0:$was", Alarm.SOURCE_PLAN, "Sleep time", "x", was, was, group = "n", ringing = true, ringingSince = was),
                Alarm("n:wake:1:$later", Alarm.SOURCE_PLAN, "Wake-up warning 1/3", "x", later, later, group = "n")
            )
        )
        val screen = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        save(screen.window.decorView, "p_next_card", 1660)
        screen.finish()
    }

    /** A short note fills the free room, and still leaves all of it that the snooze times need. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun shortNoteWithTheTimesOpen() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val ring = Ring(notesOn = true, notes = "Keys", choose = true, snoozeMinutes = 0)
        AlarmStore(app).save(listOf(Alarm("rem:s@$now", Alarm.SOURCE_REMINDER, "Short", "Reminder", now, now, ringing = true, ringingSince = now, ring = ring)))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        val root = a.window.decorView
        fun lay() {
            root.forceLayout()
            root.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1664, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 768, 1664)
            ShadowLooper.idleMainLooper()
        }
        lay()
        save(root, "p_short_note", 1664)
        find(root) { it.text.toString() == "Snooze" }!!.performClick()
        ShadowLooper.idleMainLooper()
        lay()
        lay()
        org.junit.Assert.assertTrue("the last time button has no room", find(root) { it.text.toString() == "Custom" }!!.height > 0)
        save(root, "p_short_note_times", 1664)
        a.finish()
    }

    /** Which calendars ring is inside Default settings > Calendar alarms, and nowhere else. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun oneCalendarCard() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        a.settings(SettingsScreen.CALENDAR)
        ShadowLooper.idleMainLooper(700, java.util.concurrent.TimeUnit.MILLISECONDS)
        val root = a.window.decorView
        org.junit.Assert.assertTrue(find(root) { it.text.toString() == "When they ring" } != null)
        for (gone in listOf("Google Calendar alarms", "When an alarm rings")) org.junit.Assert.assertTrue(find(root) { it.text.toString() == gone } == null)
        root.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(3400, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 768, 3400)
        save(root, "p_calendar_card", 3400)
    }

    /** One event with three alarms: the ringing screen says which of them this is. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun fraction() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        val a = Alarm("7_5_30", Alarm.SOURCE_CALENDAR, "Gym", "1 hour until event", now, now + 3_600_000L, ringing = true, ringingSince = now)
        val it = AlarmLogic.numbered(listOf(a), listOf("7_5_90", "7_5_10", "7_5_30", "8_5_30")).single()
        org.junit.Assert.assertEquals(listOf(2, 3), listOf(it.part, it.parts))
        org.junit.Assert.assertEquals(0, AlarmLogic.numbered(listOf(a), listOf("7_5_30")).single().parts)
        AlarmStore(app).save(listOf(it))
        val screen = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(find(screen.window.decorView) { t -> t.text.toString() == "Alarm 2/3" })
        save(screen.window.decorView, "q_fraction", 1660)
        // Open from the start, and a tap closes it.
        org.junit.Assert.assertNotNull(find(screen.window.decorView) { t -> t.text.toString() == "Custom" })
        find(screen.window.decorView) { t -> t.text.toString() == "Snooze" }!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNull(find(screen.window.decorView) { t -> t.text.toString() == "Custom" })
        save(screen.window.decorView, "q_not_yet_calendar", 1660)
        // His own alarm looks the same, with its own times.
        AlarmStore(app).save(listOf(Alarm("rem:q@$now", Alarm.SOURCE_REMINDER, "Take out the trash", "Reminder", now, now, ringing = true, ringingSince = now, ring = Ring(choose = true, snoozeMinutes = 0))))
        val own = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        save(own.window.decorView, "q_not_yet_closed", 1660)
        find(own.window.decorView) { t -> t.text.toString() == "Snooze" }!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNull(find(own.window.decorView) { t -> t.text.toString() == "24 h" })
        save(own.window.decorView, "q_not_yet", 1660)
        fun words(s: String) = find(own.window.decorView) { t -> t.text.toString() == s }
        // A tap only picks; the button at the bottom says what it does then. A second tap takes it back.
        words("15 min")!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(words("Snooze 15 min"))
        org.junit.Assert.assertTrue(AlarmEngine.ringing(app).isNotEmpty())
        words("15 min")!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNull(words("Snooze 15 min"))
        // Custom: wheels, two taps on Confirm, then it stands on the button, picked.
        words("Custom")!!.performClick()
        ShadowLooper.idleMainLooper()
        val wheels = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        save(wheels.window!!.decorView, "q_custom_wheels", 900)
        val ok = find(wheels.window!!.decorView) { t -> t.text.toString() == "Confirm" }!!
        ok.performClick()
        org.junit.Assert.assertTrue(wheels.isShowing)
        ok.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertFalse(wheels.isShowing)
        org.junit.Assert.assertNull(words("Custom"))
        org.junit.Assert.assertNotNull(words("Snooze 1 h"))
        save(own.window.decorView, "q_custom_picked", 1660)
        // Closed and opened again, nothing is picked.
        own.finish()
        // With a default time the first tap opens the times, and the button then stands for that time. Nothing is picked again.
        AlarmStore(app).save(listOf(Alarm("rem:q2@$now", Alarm.SOURCE_REMINDER, "Take out the trash", "Reminder", now, now, ringing = true, ringingSince = now, ring = Ring(choose = true, snoozeMinutes = 7))))
        val third = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        fun now(s: String) = find(third.window.decorView) { t -> t.text.toString() == s }
        org.junit.Assert.assertNull(now("Custom"))
        now("Snooze")!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(now("Custom"))
        org.junit.Assert.assertNotNull(now("Snooze 7 min"))
        save(third.window.decorView, "q_default_time", 1660)
        now("30 min")!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(now("Snooze 30 min"))
        third.finish()
        org.junit.Assert.assertEquals("2 d 3 h 15 min", spanText(2 * 1440 + 3 * 60 + 15))
        AlarmStore(app).save(emptyList())
        screen.finish()
    }

    @Test
    fun screens() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        p.gradient = listOf(0xFFFF7A3C.toInt(), 0xFF5A1BE0.toInt(), 0xFF12B5A5.toInt()).joinToString(",")
        fill(app)
        val blank = Ui(app, android.widget.LinearLayout(app))
        fun shot(name: String, high: Int = 3000) {
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, high)
        }
        // The normal look: every screen, with things open.
        app.open.addAll(listOf("plan:x", "folder:f1"))
        app.reskin()
        shot("a_alarms", 3400)
        app.picking = true
        app.picked.add(AlarmEngine.all(app).first { it.title == "Laundry" }.id)
        app.render()
        shot("a_picking", 3400)
        Picking.stop(app)
        for (t in listOf(MainActivity.TONIGHT, MainActivity.TIMER, MainActivity.STOPWATCH, MainActivity.CALENDAR, MainActivity.SETTINGS)) {
            app.show(t)
            app.open.remove(SettingsScreen.SETUP)
            shot("a_" + t.lowercase(), if (t == MainActivity.SETTINGS) 5600 else 2600)
        }
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:colors", "look:background", "look:shapes"))
        app.colorKey = "field"
        p.setColorOverride("field", "#7A2E4F")
        p.setColorOverride("raised", "#1E2A16")
        Theme.load(app)
        app.render()
        shot("a_settings_colors", 5600)
        app.show(MainActivity.TIMER)
        shot("a_own_fields", 2000)
        app.show(MainActivity.SETTINGS)
        p.setColorOverride("field", "")
        p.setColorOverride("raised", "")
        app.reskin()
        app.open.removeAll(setOf("look:colors", "look:background", "look:shapes"))
        app.open.addAll(listOf("look:borders", "look:glass"))
        app.colorKey = "line"
        val fine = p.fineBorder
        p.borderWidth = 11
        p.fineBorder = fine
        app.reskin()
        shot("a_settings_borders", 5600)
        p.borderWidth = 4
        app.reskin()
        app.open.removeAll(setOf("look:borders", "look:glass"))
        app.open.addAll(listOf("look:font", "font:Future", "font:Fun"))
        app.render()
        shot("a_settings_fonts", 7800)
        // All of the background lighter or darker, but not its lines.
        val lines = Theme.colorOf(app, "cell")
        for ((light, end) in listOf(0 to -1, 200 to -0x1000000, 60 to null, 140 to null)) {
            app.prefs.gradientLight = light
            app.reskin()
            if (end != null) org.junit.Assert.assertTrue(Theme.gradient.all { it == end })
            org.junit.Assert.assertEquals(lines, Theme.colorOf(app, "cell"))
            app.show(MainActivity.ALARMS)
            shot("a_light_$light", 1660)
        }
        app.prefs.gradientLight = 100
        app.reskin()
        app.show(MainActivity.SETTINGS)
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:font", "font:Future", "font:Fun"))
        app.render()
        app.light(150)
        app.light(100)
        for (size in listOf(50, 250)) {
            app.prefs.cellSize = size
            app.reskin()
            shot("a_size_$size", 1660)
        }
        app.shapeSize(170)
        app.prefs.cellSize = 100
        app.reskin()
        // Closing the long dropdown from its bottom brings its title to the top.
        save(app.window.decorView, "a_page", 1660)
        ShadowLooper.idleMainLooper()
        val close = picture(app.window.decorView, "Close " + SettingsScreen.COLORS)!!
        org.junit.Assert.assertEquals(View.VISIBLE, close.visibility)
        close.performClick()
        ShadowLooper.idleMainLooper(800, java.util.concurrent.TimeUnit.MILLISECONDS)
        save(app.window.decorView, "a_page", 1660)
        // Drawn on a phone long before this; here it has to be asked for.
        app.window.decorView.let { it.requestLayout(); save(it, "a_page", 1660) }
        ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
        org.junit.Assert.assertFalse(SettingsScreen.COLORS in app.open)
        save(app.window.decorView, "a_page", 1660)
        ShadowLooper.idleMainLooper(700, java.util.concurrent.TimeUnit.MILLISECONDS)
        save(app.window.decorView, "a_closed_from_below", 1660)
        app.open.removeAll(setOf("look:font", "font:Future", "font:Fun"))
        SettingsScreen.uncover(app.open, SettingsScreen.ECHO)
        org.junit.Assert.assertTrue(SettingsScreen.DEFAULTS in app.open && SettingsScreen.ALL_DEFAULTS in app.open)
        app.open.addAll(listOf(
            SettingsScreen.CALENDAR, SettingsScreen.ALL_DEFAULTS, SettingsScreen.DEFAULTS, SettingsScreen.NOTICE_DEFAULTS, SettingsScreen.CALENDAR_DEFAULTS, "Top of the alarm list", "top:tonight",
            SettingsScreen.ADVANCED, SettingsScreen.COLORS, "look:icon"
        ))
        app.render()
        shot("a_settings_all", 9000)
        app.alarmRows.addAll(listOf("sound", "vibration", "up", "puzzle", "spare:type", "lights", "echo"))
        app.render()
        shot("a_defaults", 7000)
        app.alarmRows.clear()
        app.show(MainActivity.ALARMS)
        AlarmsScreen(app).edit(blank, AlarmEngine.all(app).first { it.title == "Laundry" })
        dialog("a_edit_closed", 1660)
        fun openSettings() = ShadowLooper.idleMainLooper()
        AlarmsScreen(app).edit(blank, AlarmEngine.all(app).first { it.title == "Laundry" })
        openSettings()
        dialog("a_edit")
        find(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) { it.text.toString().contains("Copy settings to...") }!!.performClick()
        dialog("a_copy_to", 3600)
        blank.confirm("Delete the 3 alarms of this wake-up? Your saved loadout stays.", "Delete") {}
        dialog("a_confirm", 700)
        blank.askDate(System.currentTimeMillis()) {}
        dialog("a_date", 1300)
        blank.askNumber("Snooze length (minutes)", 5, 1, 120, listOf(5, 9, 10, 15)) {}
        dialog("a_number", 1000)
        app.toast("Alarm set for Tomorrow 7:30 AM")
        dialog("a_message", 300)

        // Every shape, at three softnesses.
        for ((kind, _) in Shapes.all) for (soft in listOf(0, 5, 10)) {
            p.shape = kind
            p.softness = soft
            p.ownFill = soft != 10
            p.borderWidth = when (soft) { 0 -> 2; 5 -> 4; else -> 7 }
            app.open.clear()
            app.open.add("folder:f1")
            app.reskin()
            val name = kind + "_" + soft
            shot(name + "_alarms", 1900)
            if (soft == 5) {
                app.show(MainActivity.STOPWATCH)
                shot(name + "_stopwatch", 1660)
                app.show(MainActivity.TONIGHT)
                shot(name + "_tonight", 2000)
                app.show(MainActivity.ALARMS)
                AlarmsScreen(app).edit(blank, AlarmEngine.all(app).first { it.title == "Laundry" })
                dialog(name + "_edit")
                puzzle(app, "math", name + "_math")
                puzzle(app, "tiles", name + "_tiles")
                puzzle(app, "type", name + "_type")
                ringing(app, name + "_ringing")
            }
            puzzle(app, "memory:" + (when (soft) { 0 -> "easy"; 5 -> "medium"; else -> "hard" }), name + "_memory")
        }
        // Fonts that are wide or bold.
        p.shape = Shapes.HEX
        p.softness = 5
        p.borderWidth = 4
        for ((font, bold) in listOf("orbitron" to 4, "oxanium" to 9, "playfair" to 1)) {
            p.font = font
            p.boldness = bold
            app.reskin()
            app.show(MainActivity.ALARMS)
            shot("font_$font" + "_alarms", 1900)
            app.show(MainActivity.TONIGHT)
            shot("font_$font" + "_tonight", 2600)
        }
    }

    /** The settings of the checks and the question itself, as high as his phone. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun ringChecks() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.show(MainActivity.SETTINGS)
        app.open.clear()
        app.open.add(SettingsScreen.ADVANCED)
        app.render()
        ShadowLooper.idleMainLooper()
        app.problems = emptyList()
        app.open.remove(SettingsScreen.SETUP)
        app.render()
        ShadowLooper.idleMainLooper()
        var up: View? = find(app.window.decorView) { it.text.toString() == "Calendar looks ahead" }
        while (up != null && up !is android.widget.ScrollView) up = up.parent as? View
        (up as android.widget.ScrollView).scrollTo(0, 100_000)
        save(app.window.decorView, "u_advanced", 1700)
        Ui(app, android.widget.LinearLayout(app)).askSpan("WBTB alarm", 5, 30) { _, _ -> }
        dialog("u_span", 1000)
        Ui(app, android.widget.LinearLayout(app)).askNumber("Time until it asks (minutes)", 5, 1, 60, listOf(3, 5, 10, 15, 30)) {}
        dialog("u_minutes", 1000)
        val now = System.currentTimeMillis()
        AlarmStore(app).save(listOf(Alarm(
            "plan:x:w", Alarm.SOURCE_PLAN, "WAKE UP NOW", "Get up", now + UpCheck.ANSWER, now - 60_000L, group = "plan:x",
            role = Planner.WAKE_FINAL, snoozeCount = 1, upAt = UpCheck.ASKED
        )))
        val a = Robolectric.buildActivity(UpActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        save(a.window.decorView, "u_question", 1660)
        val button = find(a.window.decorView) { it.text.toString() == "I'm up" }!!
        button.performClick()
        org.junit.Assert.assertTrue(a.isFinishing)
        org.junit.Assert.assertTrue(AlarmStore(app).load().none { it.enabled })
    }

    /** Every control in every shape, from thin and sharp to wide and round. */
    @Test
    fun controls() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        fun page(name: String, high: Int = 1500) {
            Theme.load(app)
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(24, 24, 24, 24)
            page.background = Theme.background(2f)
            Ui(app, page, Theme.page).card {
                val r = hrow()
                r.addView(bareSwitch(true, "") {})
                r.addView(bareSwitch(false, "") {})
                for (i in listOf(R.drawable.ic_gear, R.drawable.ic_back, R.drawable.ic_add)) r.addView(iconButton(i, "") {})
                switch("Switch", true) {}
                check("Check mark", true) {}
                repeatButtons(RepeatPick(false, 42), true) {}
                weekdays(42) {}
                stepper("Times", 3, 1, 9) {}
                button("Main button", true) {}
                row("Cancel" to {}, "Save" to {})
                slider("Slider", 60, 0, 100, {}) {}
                timeWheels(610) {}
                setting("Sound", "Soft Chimes") {}
                field("Words")
                innerCard { text("Card inside a card") }
            }
            Ui(app, page, Theme.page).heroCard({}, fixed = true, alarm = true) { text("On top, all corners") }
            val dial = StopwatchDial(app, Theme.page)
            dial.show(3_723_450L, 23_450L)
            page.addView(dial, android.widget.LinearLayout.LayoutParams(-1, -2))
            Fonts.dress(page)
            save(page, name, high)
            // The second time it knows how large everything is.
            Fonts.dress(page)
            save(page, name, high)
        }
        for ((kind, _) in Shapes.all) for ((soft, wide) in listOf(0 to 2, 0 to 7, 5 to 4, 10 to 7, 3 to 10)) {
            p.shape = kind
            p.softness = soft
            p.borderWidth = wide
            page("c_${kind}_${soft}_$wide", 2700)
        }
        p.shape = Shapes.LONG
        p.softness = 5
        p.borderWidth = 4
        // One of each kind; all of them would take too long.
        for (f in Fonts.kinds.map { it.second.last() } + Fonts.all.filter { it.key in listOf("pressstart2p", "greatvibes", "unbounded", "bebasneue") }) {
            p.font = f.key
            p.boldness = 9
            page("f_" + f.key, 2200)
        }
        p.font = "orbitron"
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:shapes", "look:borders"))
        p.shape = Shapes.FLORET
        app.reskin()
        app.show(MainActivity.SETTINGS)
        app.open.remove(SettingsScreen.SETUP)
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "c_settings_floret", 4600)
    }

    private fun count(v: View, match: (android.widget.TextView) -> Boolean): Int =
        (if (v is android.widget.TextView && match(v)) 1 else 0) + if (v is ViewGroup) (0 until v.childCount).sumOf { count(v.getChildAt(it), match) } else 0

    private fun find(v: View, match: (android.widget.TextView) -> Boolean): View? {
        if (v is android.widget.TextView && match(v)) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), match)?.let { return it }
        return null
    }

    private fun picture(v: View, what: String): View? {
        if (v.contentDescription?.startsWith(what) == true) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) picture(v.getChildAt(i), what)?.let { return it }
        return null
    }

    /** The height of his phone, so anything that does not fit shows. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun states() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        p.gradient = listOf(0xFFFF7A3C.toInt(), 0xFF5A1BE0.toInt(), 0xFF12B5A5.toInt()).joinToString(",")
        fill(app)
        val blank = Ui(app, android.widget.LinearLayout(app))
        fun shot(name: String, high: Int = 1660) {
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, high)
        }
        app.reskin()
        shot("b_closed")
        app.picking = true
        app.render()
        shot("b_pick_none")
        app.pickedFolders.add("f2")
        app.render()
        shot("b_pick_folder")
        app.pickedFolders.add("f1")
        app.picked.addAll(Picking.mine(AlarmEngine.all(app)).filter { it.folder.isEmpty() }.map { it.id })
        app.open.add("folder:f1")
        app.render()
        shot("b_pick_all", 3000)
        val both = Picking.chosen(Picking.mine(AlarmEngine.all(app)), Folders.all(app), app.picked, app.pickedFolders)
        Picking.askDelete(app, blank, both)
        dialog("b_delete_folders", 900)
        app.toast("Alarm set for Tomorrow 7:30 AM")
        dialog("b_message", 200)
        Picking.delete(app, both, false)
        shot("b_undo")
        app.undo = null
        Folders.delete(app, "f1")
        Folders.delete(app, "f2")
        AlarmStore(app).save(emptyList())
        app.render()
        shot("b_empty")
        // A day that already has a wake-up group: told first, then added beside it or in its place.
        fun tap(words: String) = find(app.window.decorView) { it.text.toString().contains(words) && it.hasOnClickListeners() }!!.performClick()
        Draft.clear()
        fun nights() = AlarmEngine.all(app).filter { Picking.isPlan(it) }.map { it.group }.toSet()
        app.show(MainActivity.TONIGHT)
        fun skip() = find(app.window.decorView) { it.text.toString().startsWith("No wake-up alarm") } as android.widget.CompoundButton
        // Only for the coming morning, and taken back by the same switch.
        skip().isChecked = true
        org.junit.Assert.assertEquals(Planner.comingMorning(System.currentTimeMillis()), app.prefs.skipMorning)
        org.junit.Assert.assertTrue(skip().isChecked)
        shot("b_night_none", 2000)
        skip().isChecked = false
        org.junit.Assert.assertEquals("", app.prefs.skipMorning)
        org.junit.Assert.assertFalse(skip().isChecked)
        AlarmStore(app).save(AlarmStore(app).load().filter { Picking.isPlan(it) })
        // The first tap only asks, and it takes the question back by itself.
        tap("Set these")
        org.junit.Assert.assertTrue(nights().isEmpty())
        shot("b_set_confirm", 3500)
        ShadowLooper.idleMainLooper(2600, java.util.concurrent.TimeUnit.MILLISECONDS)
        tap("Set these")
        tap("Confirm")
        org.junit.Assert.assertEquals(1, nights().size)
        skip().isChecked = true
        // Late in the morning the alarms just set are for the day after, and there is nothing to ask about.
        val coming = Planner.sameDay(nights().single(), Planner.comingMorning(System.currentTimeMillis()))
        if (coming) find(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) { it.text.toString() == "Turn off" }!!.performClick()
        org.junit.Assert.assertEquals(!coming, AlarmEngine.all(app).any { Picking.isPlan(it) && it.enabled })
        skip().isChecked = false
        // One whose time had already passed was off from the start.
        org.junit.Assert.assertTrue(AlarmEngine.all(app).filter { Picking.isPlan(it) && it.fireAt > System.currentTimeMillis() }.all { it.enabled })
        shot("b_night_twice", 3500)
        tap("Set these")
        org.junit.Assert.assertEquals(1, nights().size)
        shot("b_night_asked", 3700)
        tap("are you sure?")
        org.junit.Assert.assertEquals(2, nights().size)
        app.show(MainActivity.ALARMS)
        app.open.add(nights().last())
        app.render()
        shot("b_nights", 3400)
        app.picking = true
        app.pickedFolders.add(nights().last())
        app.render()
        shot("b_nights_picked", 3400)
        Picking.stop(app)
        // One of them can be changed like any alarm, after a warning and a question.
        val one = AlarmEngine.all(app).last { it.role == Planner.WAKE_FINAL }
        AlarmsScreen(app).edit(blank, one)
        ShadowLooper.idleMainLooper()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        save(sheet.window!!.decorView, "b_night_edit", 2600)
        (find(sheet.window!!.decorView) { it.hint?.toString() == "Alarm title..." } as android.widget.EditText).setText("Up")
        val once = find(sheet.window!!.decorView) { it.text.toString() == "Save" }!!
        once.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertEquals("Confirm", (once as android.widget.TextView).text.toString())
        org.junit.Assert.assertEquals(one.title, AlarmEngine.all(app).single { it.id == one.id }.title)
        save(sheet.window!!.decorView, "b_night_sure", 2600)
        once.performClick()
        ShadowLooper.idleMainLooper()
        AlarmEngine.all(app).single { it.id == one.id }.let {
            org.junit.Assert.assertEquals("Up", it.title)
            org.junit.Assert.assertEquals(one.group, it.group)
            org.junit.Assert.assertEquals(one.role, it.role)
            // The last wake-up still cannot be snoozed.
            org.junit.Assert.assertEquals(0, it.ring!!.snoozes)
        }
        app.show(MainActivity.TONIGHT)
        tap("Set these")
        tap("Add it and remove")
        org.junit.Assert.assertEquals(1, nights().size)
        AlarmStore(app).save(emptyList())
        app.editingLoadout = Loadouts.current(app).id
        app.render()
        shot("b_loadout_edit", 5600)
        // The first press of "Start now from" fills in the time, the second sets the alarms.
        Loadouts.save(app, Loadouts.current(app).copy(from = Planner.BEDTIME))
        app.render()
        shot("b_now", 2600)
        // The pencil changes the alarm it starts from.
        (picture(app.window.decorView, "Change the alarm it starts from")!!).performClick()
        ShadowLooper.idleMainLooper()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().let { d ->
            save(d.window!!.decorView, "b_now_pick", 1900)
            d.dismiss()
        }
        ShadowLooper.idleMainLooper()
        tap("Start now from")
        shot("b_now_confirm", 2600)
        org.junit.Assert.assertTrue(nights().isEmpty())
        // Left alone, it is itself again, and so is the time at the top.
        fun words() = find(app.window.decorView) { it.text.toString().startsWith("Start now from") }
        org.junit.Assert.assertNull(words())
        val filled = Loadouts.current(app).readyAt
        ShadowLooper.idleMainLooper(2600, java.util.concurrent.TimeUnit.MILLISECONDS)
        org.junit.Assert.assertNotNull(words())
        org.junit.Assert.assertNotEquals(filled, Loadouts.current(app).readyAt)
        tap("Start now from")
        // The same button, now with the words of the one at the bottom, sets them.
        tap("Set these")
        org.junit.Assert.assertEquals(1, nights().size)
        org.junit.Assert.assertEquals(listOf(Planner.BED_WARN, Planner.BED_WIND, Planner.BEDTIME), AlarmEngine.all(app).filter { Picking.isPlan(it) && !it.enabled }.map { it.role })
        app.show(MainActivity.ALARMS)
        app.open.add(nights().single())
        app.render()
        shot("b_now_list", 4600)
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.toString() == "Notification" })
        AlarmStore(app).save(emptyList())
        app.show(MainActivity.TONIGHT)
        // A deleted alarm next to the night's long gap: told in orange and red, and not saved until he says so.
        fun row(words: String) {
            fun above(v: android.view.View) = generateSequence(v.parent) { it.parent }.filterIsInstance<android.view.View>().firstOrNull { it.hasOnClickListeners() }
            above(find(app.window.decorView) { it.text.toString() == words && above(it) != null }!!)!!.performClick()
        }
        fun top() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        row("Sleep time")
        save(top().window!!.decorView, "b_step", 2600)
        fun trash(v: android.view.View): android.view.View? = if (v.contentDescription == "Delete this alarm") v else
            (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { trash(g.getChildAt(it)) } }
        val bin = trash(top().window!!.decorView)!!
        val steps = Loadouts.current(app).steps.size
        bin.performClick()
        ShadowLooper.idleMainLooper()
        // One tap only asks.
        org.junit.Assert.assertTrue(top().isShowing)
        org.junit.Assert.assertEquals(steps, Loadouts.current(app).steps.size)
        save(top().window!!.decorView, "b_step_trash", 2600)
        bin.performClick()
        ShadowLooper.idleMainLooper()
        app.render()
        shot("b_gap_lost", 5600)
        org.junit.Assert.assertNotNull(Loadouts.current(app).step(Planner.BEDTIME))
        tap("Add alarm")
        save(top().window!!.decorView, "b_add_step", 3400)
        top().dismiss()
        find(app.window.decorView) { it.text.toString().contains("until Get in bed") }!!.performClick()
        save(top().window!!.decorView, "b_gap", 1700)
        top().dismiss()
        app.editingLoadout = null
        app.show(MainActivity.ALARMS)
        // The hour 12 as 00, in the list, the wheels and a notification, which also has his icon.
        app.prefs.zeroHour = true
        app.prefs.iconIndex = IconList.number(0, 3)
        Theme.load(app)
        val half = Planner.nextClock(System.currentTimeMillis(), 30)
        val late = Alarm("rem:z@$half", Alarm.SOURCE_REMINDER, "Late snack", "Reminder", half, half)
        AlarmStore(app).save(listOf(late))
        app.render()
        shot("b_zero", 1660)
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.toString() == "00:30 AM" })
        AlarmsScreen(app).edit(blank, late)
        dialog("b_zero_edit", 1700)
        Notices.missed(app, listOf(late))
        val sent = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
            .allNotifications.single { it.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString() == "Missed alarm" }
        org.junit.Assert.assertEquals(R.drawable.ic_stat1, sent.smallIcon.resId)
        org.junit.Assert.assertNull("Only one icon", sent.getLargeIcon())
        org.junit.Assert.assertTrue(sent.extras.getCharSequence(android.app.Notification.EXTRA_TEXT).toString().startsWith("00:30 AM"))
        app.prefs.zeroHour = false
        app.prefs.iconIndex = IconList.DEFAULT
        Theme.load(app)
        AlarmStore(app).save(emptyList())
        app.show(MainActivity.CALENDAR)
        shot("b_calendar")
        val weekly = Alarm("7_${half}_$half", Alarm.SOURCE_CALENDAR, "Gym", "Starting now", half, half)
        CalendarExtras.keepSeries(app.prefs, mapOf("7" to "7"))
        CalendarScreen(app).edit(blank, "This reminder", weekly, true, CalendarExtras.Extra(puzzle = "math"))
        ShadowLooper.idleMainLooper()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
        ShadowLooper.idleMainLooper()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.let { v ->
            save(v, "b_calendar_which", 700)
            find(v) { it.text.toString() == "All upcoming ones" }!!.performClick()
        }
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertEquals("math", CalendarExtras.own(app.prefs, weekly, true)!!.puzzle)
        app.show(MainActivity.STOPWATCH)
        find(app.window.decorView) { it.contentDescription == "Start" }?.performClick()
        ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        find(app.window.decorView) { it.contentDescription == "Lap" }?.performClick()
        shot("b_stopwatch")
        find(app.window.decorView) { it.contentDescription == "Stop" }?.performClick()
        shot("b_stopped")
        app.show(MainActivity.TIMER)
        app.timerSeconds = 300
        app.timerName = "Pasta"
        app.open.add("timerSound")
        app.timerRing = Ring(sound = "calm_kalimba", loudness = 60, fade = 20, snoozes = 0)
        app.render()
        shot("b_timer_sound", 3900)
        fun saveLoadout(button: String, picture: String = "") {
            find(app.window.decorView) { it.text.toString().endsWith(button) }!!.performClick()
            ShadowLooper.idleMainLooper()
            val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            if (picture.isNotEmpty()) save(sheet.window!!.decorView, picture, 1200)
            find(sheet.window!!.decorView) { it.text.toString() == "Save" }!!.let { it.performClick(); it.performClick() }
            ShadowLooper.idleMainLooper()
        }
        saveLoadout("Add to loadouts", "b_timer_save")
        app.timerName = "Tea"
        app.timerSeconds = 240
        app.open.add(TimerScreen.LOADOUTS)
        app.render()
        // The same with the box in the list itself.
        find(app.window.decorView) { it.text.toString() == "Save" }!!.let { it.performClick(); it.performClick() }
        ShadowLooper.idleMainLooper()
        val kept = org.json.JSONArray(Storage.ctx(app).getSharedPreferences("timers", android.content.Context.MODE_PRIVATE).getString("loadouts", "[]"))
        org.junit.Assert.assertEquals(listOf("Pasta 300", "Tea 240"), List(kept.length()) { kept.getJSONObject(it).let { o -> o.getString("name") + " " + o.getInt("s") } })
        org.junit.Assert.assertEquals("calm_kalimba", RingJson.parse(kept.getJSONObject(1).getString("ring"))!!.sound)
        app.open.remove(TimerScreen.LOADOUTS)
        app.timerSeconds = 300
        app.timerName = "Pasta"
        find(app.window.decorView) { it.text.toString().endsWith("Save as default") }!!.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotEquals("calm_kalimba", TimerScreen(app).usual.sound)
        find(app.window.decorView) { it.text.toString() == "Save as default?" }!!.performClick()
        find(app.window.decorView) { it.contentDescription == "Start" }!!.performClick()
        shot("b_timer", 2800)
        // The alarm carries the name and sound, and the next timer starts from the new default.
        val timer = AlarmEngine.all(app).single { it.source == Alarm.SOURCE_TIMER }
        org.junit.Assert.assertEquals("Pasta", timer.title)
        org.junit.Assert.assertEquals("calm_kalimba", timer.ring!!.sound)
        org.junit.Assert.assertEquals(0, timer.ring!!.snoozes)
        org.junit.Assert.assertEquals(60, TimerScreen(app).usual.loudness)
        app.open.add(TimerScreen.LOADOUTS)
        app.render()
        shot("b_timer_loadouts_free", 3600)
        picture(app.window.decorView, "Pin Tea")!!.performClick()
        shot("b_timer_loadouts", 3600)
        // Leaving and coming back closes the sound row again.
        app.open.add("timerSound")
        app.show(MainActivity.STOPWATCH)
        app.show(MainActivity.TIMER)
        org.junit.Assert.assertFalse("timerSound" in app.open)
        fill(app)
        app.show(MainActivity.ALARMS)
        AlarmsScreen(app).edit(blank, null)
        dialog("b_new", 2400)
        find(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) { it.text.toString() == "Weekdays" }!!.performClick()
        ShadowLooper.idleMainLooper()
        dialog("b_new_weekdays", 2400)
        // The ringing screen with each puzzle on it.
        for ((kind, name) in listOf(Shapes.HEX to "hex", Shapes.FLORET to "floret")) {
            p.shape = kind
            for (spec in listOf("math", "memory:hard", "tiles", "type")) {
                val now = System.currentTimeMillis()
                AlarmStore(app).save(listOf(Alarm("rem:r@$now", Alarm.SOURCE_REMINDER, "Take out the trash", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = spec)))
                val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
                ShadowLooper.idleMainLooper()
                find(a.window.decorView) { it.text.startsWith("Dismiss:") }?.performClick()
                ShadowLooper.idleMainLooper()
                save(a.window.decorView, "b_ring_" + name + "_" + spec.substringBefore(':'), 1660)
                a.finish()
            }
        }
    }

    /** An alarm with notes rings: the words and the quiet button under them. */
    @Test
    fun notesWhileRinging() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val now = System.currentTimeMillis()
        val ring = Ring(notesOn = true, notes = "Razor is in the top drawer.\nCharge it after.", notesHush = true)
        AlarmStore(app).save(listOf(Alarm("rem:n@$now", Alarm.SOURCE_REMINDER, "Trim body", "Reminder", now, now, ringing = true, ringingSince = now, ring = ring)))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(find(a.window.decorView) { it.text.toString() == "Quiet\n30 s" })
        save(a.window.decorView, "n_ring", 2200)
        org.junit.Assert.assertEquals(ring, RingJson.read(RingJson.write(ring)))
        org.junit.Assert.assertEquals(ring.notes, ring.given(Ring(), chime = false, up = true).notes)
        a.finish()
    }

    /** Long notes scroll inside their card, so the ringing screen itself stays still. */
    @Test
    @Config(qualifiers = "w384dp-h832dp-xhdpi")
    fun longNotesWhileRinging() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val now = System.currentTimeMillis()
        val notes = (1..30).joinToString("\n") { "Line $it of a long note that goes on and on" }
        val ring = Ring(notesOn = true, notes = notes, notesHush = true, choose = true, snoozeMinutes = 0)
        AlarmStore(app).save(listOf(Alarm("rem:l@$now", Alarm.SOURCE_REMINDER, "Light test", "Reminder", now, now, ringing = true, ringingSince = now, ring = ring)))
        val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper()
        val root = a.window.decorView
        fun lay() {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1664, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, 768, 1664)
            ShadowLooper.idleMainLooper()
        }
        fun still() {
            var v: View? = find(root) { it.text.startsWith("Line 1 of") }
            var outer: android.widget.ScrollView? = null
            while (v != null) {
                if (v is android.widget.ScrollView) outer = v
                v = v.parent as? View
            }
            org.junit.Assert.assertFalse("the whole screen scrolls", outer!!.canScrollVertically(1))
        }
        lay()
        still()
        save(root, "n_long", 1664)
        find(root) { it.text.toString() == "Snooze" }!!.performClick()
        ShadowLooper.idleMainLooper()
        lay()
        still()
        save(root, "n_long_notyet", 1664)
        a.finish()
    }

    /** "Set alarm reminder" beside an ordinary alarm, its pop-up, and what only some alarms have. */
    @Test
    fun reminderLikeTheOthers() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun at(h: Int, plus: Int = 0) = java.util.Calendar.getInstance().also {
            it.set(java.util.Calendar.HOUR_OF_DAY, h); it.set(java.util.Calendar.MINUTE, 0); it.add(java.util.Calendar.DAY_OF_YEAR, plus)
        }.timeInMillis
        val base = System.currentTimeMillis()
        val list = listOf(1, 5, 9, 13, 18, 22).map { h -> if (at(h) > base) at(h) else at(h, 1) }.mapIndexed { i, t ->
            Alarm("rem:q$i@$t", Alarm.SOURCE_REMINDER, "Alarm $i", "Reminder", t, t)
        } + at(9, 3).let { Alarm("rem:far@$it", Alarm.SOURCE_REMINDER, "Far", "Reminder", it, it) }
        for ((custom, name) in listOf(false to "q_plain", true to "q_custom")) {
            app.prefs.customLook = custom
            app.reskin()
            AlarmStore(app).save(AlarmStore(app).load().filter { it.role == Planner.TOMORROW } + list)
            app.show(MainActivity.ALARMS)
            app.render()
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, 2900)
            var v: View? = find(app.window.decorView) { it.text.toString() == app.prefs.reminderName }
            while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
            v!!.performClick()
            dialog(name + "_sheet", 2000)
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(Theme.surface)
            Ui(app, page, Theme.surface).run {
                chips(listOf(1 to "Alarm", 2 to "Notification"), 1) {}
                special { chips(listOf(1 to "Alarm", 2 to "Notification"), 1) {} }
                switch("Ordinary", true) {}
                special { switch("Special", true) {} }
                setting("Ordinary", "5 min") {}
                special { setting("Special", "5 min") {} }
                for (h in listOf(5, 10, 23, 30)) page.addView(badge(base + h * AlarmLogic.HOUR, true), android.widget.LinearLayout.LayoutParams(-2, -2).also { it.topMargin = 14 })
            }
            Fonts.dress(page)
            save(page, name + "_parts", 1000)
        }
        app.prefs.customLook = false
    }

    /** Days under a name, the notes drop-down, its preview, copying, the panel of selecting and the wake-ups at the bottom. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun notesCopyAndSelect() {
        Draft.clear()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fill(app)
        val now = Planner.nextClock(System.currentTimeMillis(), 420)
        val ring = Ring(notesOn = true, notes = "\u2022 Keys\n\u2022 Water the plant", notesHush = true, notesSec = 75, notesSize = 26)
        val days = Alarm("rem:d@$now", Alarm.SOURCE_REMINDER, "Gym", "Mon, Wed, Fri", now, now, repeatDays = 1, repeatAt = 420, days = 0b0101010, ring = ring, pinned = true)
        val long = days.copy(id = "rem:e@$now", title = "A rather long name for one alarm", days = 0b0111110, pinned = false)
        AlarmStore(app).save(AlarmStore(app).load() + days + long)
        app.show(MainActivity.ALARMS)
        app.open.add("folder:f1")
        app.render()
        fun lay(v: View, high: Int = 1664) {
            v.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(high, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 768, high)
            ShadowLooper.idleMainLooper()
        }
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "w_list", 3400)
        Picking.toggleAlarm(app, days)
        ShadowLooper.idleMainLooper()
        lay(app.window.decorView)
        save(app.window.decorView, "w_select", 1664)
        Picking.stop(app)
        app.render()
        // The wake-ups are below the rest.
        var list: android.widget.ScrollView? = null
        var up: View? = find(app.window.decorView) { it.text.toString() == "Laundry" }
        while (up != null && list == null) {
            list = up as? android.widget.ScrollView
            up = up.parent as? View
        }
        lay(app.window.decorView)
        list!!.scrollTo(0, 100_000)
        save(app.window.decorView, "w_end", 1664)

        AlarmsScreen(app).edit(Ui(app, android.widget.LinearLayout(app)), days)
        ShadowLooper.idleMainLooper()
        fun sheet() = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        fun press(words: String) {
            find(sheet()) { it.text.toString().endsWith(words) }!!.performClick()
            ShadowLooper.idleMainLooper()
        }
        fun title(words: String) {
            generateSequence<android.view.ViewParent>(find(sheet()) { it.text.toString() == words }!!.parent) { it.parent }
                .filterIsInstance<View>().first { it.hasOnClickListeners() }.performClick()
            ShadowLooper.idleMainLooper()
        }
        title("Notes")
        save(sheet(), "w_notes", 4200)
        press("Test preview")
        val screen = Robolectric.buildActivity(AlarmActivity::class.java, org.robolectric.Shadows.shadowOf(app).nextStartedActivity).setup().get()
        ShadowLooper.idleMainLooper()
        lay(screen.window.decorView)
        org.junit.Assert.assertNotNull(find(screen.window.decorView) { it.text.toString() == "Quiet\n1 min 15 s" })
        save(screen.window.decorView, "w_preview", 1664)
        screen.finish()

        press("Copy settings to...")
        save(sheet(), "w_copy", 2600)
        find(sheet()) { it.text.toString().contains("WAKE UP NOW") }!!.performClick()
        ShadowLooper.idleMainLooper()
        press("Copy")
        save(sheet(), "w_copy_sure", 2600)
    }

    /** "Copy settings to..." a new alarm: named one further, the same time, days and settings, and switched off. */
    @Test
    fun copyToANewAlarm() {
        org.junit.Assert.assertEquals("Stonks 2", Twin.next("Stonks", listOf("Stonks")))
        org.junit.Assert.assertEquals("Stonks 3", Twin.next("Stonks 2", listOf("Stonks", "Stonks 2")))
        org.junit.Assert.assertEquals("Stonks 4", Twin.next("Stonks", listOf("Stonks", "stonks 2", "Stonks 3")))
        org.junit.Assert.assertEquals("Alarm 2", Twin.next("", emptyList()))
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val at = Planner.nextClock(System.currentTimeMillis(), 860)
        val old = Alarm("rem:z@$at", Alarm.SOURCE_REMINDER, "Stonks", "Weekdays", at, at, puzzle = "math:hard:mix", repeatDays = 1, repeatAt = 860, days = 0b0111110,
            ring = Ring(loudness = 23, fade = 15, power = 30, pace = 150, snoozes = 1))
        AlarmStore(app).save(listOf(old))
        app.show(MainActivity.ALARMS)
        AlarmsScreen(app).edit(Ui(app, android.widget.LinearLayout(app)), old)
        fun tap(words: String) {
            ShadowLooper.idleMainLooper()
            find(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) { it.text.toString().endsWith(words) }!!.performClick()
            ShadowLooper.idleMainLooper()
        }
        // It only turns once it is on the screen.
        ShadowLooper.idleMainLooper()
        tap("Copy settings to...")
        save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "n_copy", 1660)
        tap("New alarm")
        save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "n_name", 1660)
        org.junit.Assert.assertNotNull(find(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView) { it.text.toString() == "Stonks 2" })
        tap("Save")
        tap("Confirm")
        val all = AlarmEngine.all(app).filter { it.title.startsWith("Stonks") }
        val new = all.single { it.title == "Stonks 2" }
        org.junit.Assert.assertEquals(2, all.size)
        org.junit.Assert.assertFalse(new.enabled)
        org.junit.Assert.assertTrue(all.single { it.title == "Stonks" }.enabled)
        org.junit.Assert.assertEquals(listOf(860, 0b0111110, 1, "math:hard:mix"), listOf(AlarmLogic.clockMinutes(new), new.days, new.repeatDays, new.puzzle))
        org.junit.Assert.assertEquals(old.ring!!.copy(up = 0), new.ring!!.copy(up = 0))
    }

    /** What he tries out ends with the drop-down it is in, or the one around that, with the page and with the app. */
    @Test
    fun testsEndWhereTheyBegan() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val app = c.get()
        fun wait(ms: Long) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        fun tap(words: String) {
            wait(50)
            find(app.window.decorView) { it.text.toString().endsWith(words) }!!.performClick()
            wait(50)
        }
        /** Taps the title [words] of a drop-down. */
        fun title(words: String) {
            generateSequence<android.view.ViewParent>(find(app.window.decorView) { it.text.toString() == words }!!.parent) { it.parent }
                .filterIsInstance<View>().first { it.hasOnClickListeners() }.performClick()
        }
        fun begin() {
            app.open.addAll(listOf(SettingsScreen.ALL_DEFAULTS, SettingsScreen.TIMERS))
            app.timerDefaultRows.add("sound")
            app.show(MainActivity.SETTINGS)
            val v = app.window.decorView
            v.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1664, View.MeasureSpec.EXACTLY))
            v.layout(0, 0, 768, 1664)
            tap("Test")
            org.junit.Assert.assertEquals(RingTest.SOUND, RingTest.what)
        }
        begin()
        title("Sound")
        org.junit.Assert.assertNull("its own drop-down", RingTest.what)
        wait(1500)
        org.junit.Assert.assertFalse("sound" in app.timerDefaultRows)
        begin()
        title("Timers")
        org.junit.Assert.assertNull("the one around it", RingTest.what)
        wait(1500)
        org.junit.Assert.assertFalse(SettingsScreen.TIMERS in app.open)
        begin()
        title("Vibration")
        org.junit.Assert.assertEquals("another one is none of its business", RingTest.SOUND, RingTest.what)
        wait(1500)
        app.show(MainActivity.ALARMS)
        org.junit.Assert.assertNull("another page", RingTest.what)
        wait(1500)
        begin()
        fun says(words: String) = find(app.window.decorView) { it.text.toString().contains(words) } != null
        org.junit.Assert.assertTrue("it counts down", says("Stop \u00B7 "))
        save(app.window.decorView, "b_test_counting", 1664)
        c.pause()
        org.junit.Assert.assertNull("the app", RingTest.what)
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertTrue("itself again", says("Test") && !says("Stop \u00B7 "))
        RingTest.start(app, Ring(), RingTest.SOUND) {}
        org.junit.Assert.assertNull("nothing starts behind his back", RingTest.what)
        c.resume()
        RingTest.start(app, Ring(), RingTest.SOUND) {}
        org.junit.Assert.assertEquals(RingTest.SOUND, RingTest.what)
        RingTest.stop()
    }

    /** The timer tab in every shape, and what one and two taps on a preset do. */
    @Test
    fun presets() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.prefs.customLook = true
        fun key(s: String) = find(app.window.decorView) { it.text.toString() == s }!!
        fun inner(v: View): Boolean = (v.background as android.graphics.drawable.LayerDrawable).let { l -> (0 until l.numberOfLayers).any { (l.getDrawable(it) as? Hex)?.twice == true } }
        for ((kind, _) in Shapes.all) {
            app.prefs.shape = kind
            app.prefs.borderWidth = 6
            app.prefs.fineBorder = 6
            app.reskin()
            app.show(MainActivity.TIMER)
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, "t_" + kind, 2400)
        }
        fun timers() = AlarmEngine.all(app).filter { it.source == Alarm.SOURCE_TIMER }
        val two = key("2:00")
        org.junit.Assert.assertTrue(inner(two))
        two.performClick()
        org.junit.Assert.assertEquals(120, app.timerSeconds)
        org.junit.Assert.assertFalse("one more tap is enough", inner(two))
        ShadowLooper.idleMainLooper(1100, java.util.concurrent.TimeUnit.MILLISECONDS)
        org.junit.Assert.assertTrue("back once a tap no longer edits", inner(two))
        two.performClick()
        two.performClick()
        dialog("t_change", 1500)
        org.junit.Assert.assertEquals("nothing starts by itself", 0, timers().size)
        // Without its countdown there is no notification; with it there is one.
        val notes = org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.NotificationManager::class.java))
        for (on in listOf(false, true)) {
            app.timerSeconds = 300
            app.timerName = if (on) "Pasta" else ""
            app.timerRing = TimerScreen(app).usual.copy(countdown = on)
            app.render()
            find(app.window.decorView) { it.contentDescription == "Start" }!!.performClick()
            ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            val t = timers().maxByOrNull { it.fireAt }!!
            org.junit.Assert.assertEquals(on, t.ring!!.countdown)
            org.junit.Assert.assertEquals(on, timers().any { notes.getNotification(it.id, 0) != null })
            org.junit.Assert.assertEquals("", t.ring!!.vibrate)
        }
        save(app.window.decorView, "t_running", 2400)
        // The notification: what was set, and under it the time left.
        val shown = timers().mapNotNull { t -> notes.getNotification(t.id, 0) }.single()
        @Suppress("DEPRECATION")
        for ((name, v) in listOf("t_notice" to shown.contentView)) {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(android.graphics.Color.LTGRAY)
            page.addView(v.apply(app, page))
            org.junit.Assert.assertNotNull(find(page) { it.text.toString() == "Pasta  (00 05 00)" })
            save(page, name, 200)
        }
        // Pause, resume and cancel from the notification.
        val id = timers().first { notes.getNotification(it.id, 0) != null }.id
        fun press(action: String) = TimerNoticeReceiver().onReceive(
            app, android.content.Intent(action).putExtra(TimerNoticeReceiver.EXTRA_ID, id)
        )
        press(TimerNoticeReceiver.PAUSE)
        org.junit.Assert.assertFalse(timers().any { it.id == id })
        org.junit.Assert.assertNotNull(notes.getNotification(id, 0))
        press(TimerNoticeReceiver.RESUME)
        org.junit.Assert.assertTrue(timers().any { it.id == id })
        fun x() {
            val page = android.widget.LinearLayout(app)
            page.setBackgroundColor(android.graphics.Color.LTGRAY)
            @Suppress("DEPRECATION")
            page.addView(notes.getNotification(id, 0).contentView.apply(app, page))
            save(page, if (TimerNoticeReceiver.asks(id)) "t_notice_sure" else "t_notice_again", 200)
        }
        press(TimerNoticeReceiver.CANCEL)
        org.junit.Assert.assertTrue("one tap only asks", timers().any { it.id == id })
        x()
        ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        org.junit.Assert.assertFalse(TimerNoticeReceiver.asks(id))
        x()
        press(TimerNoticeReceiver.CANCEL)
        // However late the second tap arrives, the red X cancels.
        ShadowLooper.idleMainLooper(3, java.util.concurrent.TimeUnit.SECONDS)
        press(TimerNoticeReceiver.SURE)
        org.junit.Assert.assertFalse(timers().any { it.id == id })
        org.junit.Assert.assertNull(notes.getNotification(id, 0))
        app.open.add(TimerScreen.SOUND)
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "t_settings", 3400)
        app.open.addAll(listOf(SettingsScreen.ALL_DEFAULTS, SettingsScreen.TIMERS))
        app.show(MainActivity.SETTINGS)
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "t_gear", 3000)
    }

    /** Every puzzle in every shape on the ringing screen of his phone. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun boards() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Govee.saveScenes(app, listOf(LightScene("s", "Morning")))
        val page = android.widget.LinearLayout(app)
        page.orientation = android.widget.LinearLayout.VERTICAL
        page.setPadding(30, 30, 30, 30)
        page.setBackgroundColor(Theme.surface)
        Ui(app, page, Theme.surface).ringRows(
            Ring(scene = "s", lightFade = 360, lightWhen = Ring.LIGHTS_LATER, pace = 200), mutableSetOf("lights", "vibration"), {}, upNow = 0
        ) {}
        Fonts.dress(page)
        save(page, "p_lights", 1800)
        find(page) { it.contentDescription == "Test lights" }!!.performClick()
        save(page, "p_lights_testing", 2600)
        org.junit.Assert.assertEquals("Stop", find(page) { it.text.toString().contains("calling lights") }!!.contentDescription)
        find(page) { it.text.toString().contains("calling lights") }!!.performClick()
        org.junit.Assert.assertFalse(LightService.testing)
        // Bluetooth only matters to him with bulbs, once it is allowed, and while it is off.
        val blue = app.getSystemService(android.bluetooth.BluetoothManager::class.java).adapter
        fun off() = Health.Item.BLUETOOTH in Health.problems(app)
        org.robolectric.Shadows.shadowOf(blue).setEnabled(false)
        org.robolectric.Shadows.shadowOf(app.application).grantPermissions(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN)
        org.junit.Assert.assertFalse(off())
        app.prefs.goveeKey = "k"
        Govee.saveBulbs(app, listOf(Bulb("H6006", "1F:80:C5:32:32:36:72:4E", "Bed")))
        org.junit.Assert.assertTrue(off())
        app.problems = Health.problems(app).filter { it in Health.lights }
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "p_bluetooth", 1660)
        org.robolectric.Shadows.shadowOf(blue).setEnabled(true)
        org.junit.Assert.assertFalse(off())
        for ((kind, _) in Shapes.all) for (spec in listOf("math", "memory:easy", "memory:medium", "memory:hard", "tiles")) {
            app.prefs.shape = kind
            val now = System.currentTimeMillis()
            AlarmStore(app).save(listOf(Alarm("rem:r@$now", Alarm.SOURCE_REMINDER, "WAKE UP NOW", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = spec)))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            find(a.window.decorView) { it.text.startsWith("Dismiss:") }?.performClick()
            ShadowLooper.idleMainLooper()
            save(a.window.decorView, "p_" + kind + "_" + spec.replace(":", "_"), 1664)
            a.finish()
        }
    }

    /** Whatever is picked under Govee lights comes and goes as it was set. */
    @Test
    fun lightTiming() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val sent = org.robolectric.Shadows.shadowOf(app)
        fun lamp(): Int? {
            var out: Int? = null
            while (true) {
                val i = sent.nextStartedService ?: return out
                if (i.component?.className?.endsWith(".LightService") == true) out = i.getIntExtra("fade", -9)
            }
        }
        val now = System.currentTimeMillis()
        val r = Ring(scene = "s", lightFade = 360, lightWhen = Ring.LIGHTS_END)
        fun a(at: Long, ring: Ring) = Alarm("rem:l@1", Alarm.SOURCE_REMINDER, "L", "Reminder", at, at, ring = ring)
        fun fresh() { Prefs(app).lightsAhead = ""; lamp() }
        fresh()
        LightsAhead.sync(app, listOf(a(now + 600_000, r)), now)
        org.junit.Assert.assertEquals(null, lamp())
        LightsAhead.sync(app, listOf(a(now + 600_000, r)), now + 240_000)
        org.junit.Assert.assertEquals(360, lamp())
        LightsAhead.sync(app, listOf(a(now + 600_000, r)), now + 250_000)
        org.junit.Assert.assertEquals("begun only once", null, lamp())
        LightsAhead.rang(app, a(now + 600_000, r), r)
        org.junit.Assert.assertEquals("not again when it rings", null, lamp())
        // Set only 2 minutes ahead, it is still done in time.
        fresh()
        LightsAhead.sync(app, listOf(a(now + 120_000, r)), now)
        org.junit.Assert.assertEquals(120, lamp())
        // Done 10 minutes after: begins 4 minutes after the alarm, which is gone by then.
        fresh()
        val later = r.copy(lightWhen = Ring.LIGHTS_LATER, lightEnd = 10)
        LightsAhead.rang(app, a(now, later), later)
        org.junit.Assert.assertEquals(null, lamp())
        LightsAhead.sync(app, emptyList(), now + 239_000)
        org.junit.Assert.assertEquals(null, lamp())
        LightsAhead.sync(app, emptyList(), now + 240_000)
        org.junit.Assert.assertEquals(360, lamp())
        // Waits until it is turned off.
        fresh()
        val off = r.copy(lightWhen = Ring.LIGHTS_DISMISS)
        LightsAhead.sync(app, listOf(a(now + 1_000, off)), now)
        LightsAhead.rang(app, a(now, off), off)
        org.junit.Assert.assertEquals(null, lamp())
        LightsAhead.dismissed(app, listOf(a(now, off)))
        org.junit.Assert.assertEquals(360, lamp())
        fresh()
    }

    /** The ringing screen with everything that makes it crowded, at the height of his phone. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun crowded() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        p.font = "orbitron"
        p.boldness = 9
        p.borderWidth = 10
        val title = "Take the trash cans out to the street before the truck comes"
        for ((kind, _) in Shapes.all) for ((soft, role) in listOf(0 to "", 5 to Planner.TOMORROW, 10 to "")) {
            p.shape = kind
            p.softness = soft
            val now = System.currentTimeMillis()
            AlarmStore(app).save(listOf(Alarm(
                "rem:r@$now", Alarm.SOURCE_REMINDER, title, "Reminder", now, now, ringing = true, ringingSince = now,
                role = role, puzzle = if (role.isEmpty()) "memory:hard" else "", ring = Ring(choose = true)
            )))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            val screen = a.window.decorView
            save(screen, "r_" + kind + "_" + soft, 1664)
            // The last button is the one that turns it off.
            val words = if (role.isEmpty()) "Dismiss:" else "Ask me again"
            val off = find(screen) { it.text.startsWith(words) || it.text.toString() == "Dismiss" }!!
            val at = android.graphics.Rect(0, 0, off.width, off.height)
            (screen as ViewGroup).offsetDescendantRectToMyCoords(off, at)
            org.junit.Assert.assertTrue("Dismiss off screen: $kind $soft $at", off.height > 0 && at.top >= 0 && at.bottom <= 1664)
            a.finish()
        }
    }

    /** The largest and the smallest words, and the widest borders. */
    /** Several puzzles on one alarm, shaking, scanning and its backup. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun severalPuzzles() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Codes.save(app, listOf(Code("a", "Toothpaste", "036000291452"), Code("b", "Coffee machine", "x")))
        org.robolectric.Shadows.shadowOf(app.application).grantPermissions(android.Manifest.permission.CAMERA)
        fun row(spec: String, name: String) {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(Theme.surface)
            Ui(app, page, Theme.surface).puzzleRow(spec, emptyList(), mutableSetOf("puzzle"), {}, true, {}) { _, _ -> }
            Fonts.dress(page)
            save(page, name, 4200)
        }
        row("", "d_puzzle_none")
        row("shake+math+" + Puzzles.scanSpec(listOf("a")), "d_puzzle_three")
        // The order list and the ticks under it both go by the order he set.
        run {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            Ui(app, page, Theme.surface).puzzleRow("shake+math", emptyList(), mutableSetOf("puzzle"), {}, true, {}) { _, _ -> }
            val words = ArrayList<String>()
            fun walk(v: View) {
                if (v is android.widget.TextView) words.add(v.text.toString())
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(page)
            org.junit.Assert.assertEquals(listOf("1. Shake phone", "2. Math", "1. Shake phone", "2. Math"), words.filter { it.startsWith("1. ") || it.startsWith("2. ") })
        }
        fun ring(spec: String, then: (AlarmActivity) -> Unit) {
            val now = System.currentTimeMillis()
            AlarmStore(app).save(listOf(Alarm("rem:r@$now", Alarm.SOURCE_REMINDER, "WAKE UP NOW", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = spec)))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            then(a)
            a.finish()
        }
        fun AlarmActivity.tap(words: String): Boolean = (find(window.decorView) { it.text.startsWith(words) && it.hasOnClickListeners() }?.performClick() ?: false)
            .also { ShadowLooper.idleMainLooper() }
        val scan = Puzzles.scanSpec(listOf("a"))
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.hardware.SensorManager::class.java))
            .addSensor(org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_ACCELEROMETER))
        ring("shake+$scan+math") { a ->
            save(a.window.decorView, "d_ring_three", 1664)
            org.junit.Assert.assertTrue(a.tap("Dismiss: 3 puzzles"))
            save(a.window.decorView, "d_ring_shake", 1664)
        }
        ring(scan) { a ->
            a.tap("Dismiss:")
            save(a.window.decorView, "d_ring_scan", 1664)
            org.junit.Assert.assertNull(find(a.window.decorView) { it.text.startsWith("Can't scan") })
            ShadowLooper.idleMainLooper(6, java.util.concurrent.TimeUnit.MINUTES)
            save(a.window.decorView, "d_ring_cant", 1664)
            org.junit.Assert.assertTrue(a.tap("Can't scan"))
            save(a.window.decorView, "d_ring_sure", 1664)
            org.junit.Assert.assertTrue(a.tap("Yes"))
            save(a.window.decorView, "d_ring_backup", 1664)
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.text.contains("of 4") })
        }
        // The next puzzle comes only after the first is solved.
        ring("math:easy:add:1+tiles") { a ->
            a.tap("Dismiss:")
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.text.toString() == "Puzzle 1 of 2" })
            val sum = (find(a.window.decorView) { it.text.endsWith("= ?") } as android.widget.TextView).text.split(' ')
            for (c in (sum[0].toInt() + sum[2].toInt()).toString()) a.tap(c.toString())
            find(a.window.decorView) { it.contentDescription == "Check answer" }!!.performClick()
            ShadowLooper.idleMainLooper()
            org.junit.Assert.assertNotNull(find(a.window.decorView) { it.text.toString() == "Puzzle 2 of 2" })
            org.junit.Assert.assertTrue(AlarmStore(app).load().any { it.ringing })
            save(a.window.decorView, "d_ring_second", 1664)
        }
    }

    @Test
    fun sizes() {
        val prefs = Prefs(org.robolectric.RuntimeEnvironment.getApplication())
        prefs.borderWidth = 15
        prefs.thickBorder = 9
        prefs.setColorOverride("line2", "#FFD23F")
        for (size in listOf(70, 130)) {
            prefs.fontSize = size
            val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            org.junit.Assert.assertEquals(size / 100f, app.resources.configuration.fontScale, 0.01f)
            fill(app)
            for (t in listOf(MainActivity.ALARMS, MainActivity.TIMER)) {
                app.show(t)
                ShadowLooper.idleMainLooper()
                save(app.window.decorView, "z_${size}_" + t.lowercase(), 2600)
            }
            ringing(app, "z_${size}_ringing")
            app.finish()
        }
    }

    /** Dragging a screen aside brings in the next one; a short drag or one at the end does not. */
    /** On a screen as high as his phone's: the title goes to the top, or as near as the page allows. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun closingFromBelow() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun wait(ms: Long) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        app.show(MainActivity.SETTINGS)
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:font", "font:Fun", SettingsScreen.ALL_DEFAULTS, SettingsScreen.DEFAULTS))
        app.render()
        wait(400)
        fun close(key: String, name: String): Pair<Int, Int> {
            picture(app.window.decorView, "Close $name")!!.performClick()
            wait(300)
            save(app.window.decorView, "g_" + name.substringBefore(' ') + "_1", 1664)
            wait(1_300)
            save(app.window.decorView, "g_" + name.substringBefore(' ') + "_2", 1664)
            wait(3_000)
            val title = app.window.decorView.findViewWithTag<View>("fold:$key")
            org.junit.Assert.assertNull(title.foreground)
            var up: android.view.ViewParent = title.parent
            while (up !is android.widget.ScrollView) up = up.parent
            val page = up as android.widget.ScrollView
            org.junit.Assert.assertEquals(0f, page.getChildAt(0).translationY)
            val at = android.graphics.Rect(0, 0, title.width, title.height)
            page.offsetDescendantRectToMyCoords(title, at)
            val most = maxOf(0, page.getChildAt(0).height - page.height)
            org.junit.Assert.assertEquals("$key top=${at.top} most=$most", minOf(at.top - 16, most), page.scrollY)
            return page.scrollY to most
        }
        val (y, most) = close(SettingsScreen.ALL_DEFAULTS, SettingsScreen.ALL_DEFAULTS)
        org.junit.Assert.assertTrue(y < most)
        val end = close(SettingsScreen.COLORS, SettingsScreen.COLORS)
        org.junit.Assert.assertEquals(end.second, end.first)
        // Opened and closed by its title: grows and folds up step by step, and ends as it should be.
        app.open.clear()
        app.show(MainActivity.SETTINGS)
        wait(400)
        fun whole() = app.window.decorView.findViewWithTag<View>("fold:Top of the alarm list")
        val closed = whole().height
        // The test's own Android finishes every movement at once unless told otherwise.
        org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16))
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        val speed = android.animation.ValueAnimator::class.java.getMethod("setDurationScale", Float::class.java)
        speed.invoke(null, 1f)
        var above: android.view.ViewParent = whole().parent
        while (above !is android.widget.ScrollView) above = above.parent
        (above as android.widget.ScrollView).scrollTo(0, whole().top - 300)
        for (word in listOf("open", "close")) {
            (whole() as ViewGroup).getChildAt(0).performClick()
            val heights = mutableListOf<Int>()
            for (i in 1..8) {
                wait(100)
                heights.add(whole().height)
                if (i <= 6) save(app.window.decorView, "g_${word}_$i", 1664)
            }
            File("build/shots/g_$word.txt").writeText("$closed $heights")
            wait(500)
        }
        speed.invoke(null, 0f)
        org.robolectric.shadows.ShadowChoreographer.setPaused(false)
        org.junit.Assert.assertEquals(closed, whole().height)
    }

    /** Every shape in the background, looking solid by the shade of whole shapes alone. */
    @Test
    fun solid() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        p.gradient = listOf(0xFFFF7A3C.toInt(), 0xFF5A1BE0.toInt(), 0xFF12B5A5.toInt()).joinToString(",")
        for ((kind, _) in Shapes.all) {
            p.shape = kind
            p.depth = true
            p.ownFill = kind != Shapes.LONG
            org.junit.Assert.assertEquals(kind != Shapes.SQUARE && kind != Shapes.WAVY, p.depth)
            // Gentle: no side is nearly black or white, but the sides can be told apart.
            for (turn in 0 until 360 step 15) {
                val all = Shapes.sides(kind).flatMap { side -> side.map { it.shade(turn.toDouble()) } }
                org.junit.Assert.assertTrue("$kind $turn", all.all { it in -0.4f..0.4f } && all.max() - all.min() > 0.25f)
            }
            Theme.load(app)
            val v = View(app)
            v.background = Theme.background(2f)
            save(v, "3d_$kind", 900)
        }
        // The light on them gets darker along with the colors.
        for (kind in listOf(Shapes.DIAMOND)) for (light in listOf(100, 150, 175)) for (own in listOf(true, false)) {
            p.shape = kind
            p.depth = true
            p.ownFill = own
            p.gradientLight = light
            Theme.load(app)
            val v = View(app)
            v.background = Theme.background(2f)
            save(v, "3d_${kind}_${light}_$own", 900)
        }
        p.gradientLight = 100
        // Close to his own colors.
        p.gradient = listOf("#2A0A6E", "#7A0C12", "#8A4A10", "#3A0730").joinToString(",") { android.graphics.Color.parseColor(it).toString() }
        p.ownFill = true
        for ((kind, _) in Shapes.all) {
            p.shape = kind
            Theme.load(app)
            val v = View(app)
            v.background = Theme.background(2f)
            save(v, "3e_$kind", 1200)
            // However far they turned, the light comes from the top.
            val turned = Drift::class.java.getDeclaredField("cellTurn").also { it.isAccessible = true }
            val was = turned.get(Drift)
            for (turn in listOf(0, 60, 120, 180, 270)) {
                turned.set(Drift, Math.toRadians(turn.toDouble()))
                save(v, "3t_${kind}_$turn", 700)
            }
            turned.set(Drift, was)
        }
    }

    /** Loadouts of the whole look: the default always on top, his own to save, load, rename and delete. */
    @Test
    fun lookLoadouts() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        p.customLook = true
        p.softness = 3
        p.saveDefaultLook()
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:loadouts"))
        app.show(MainActivity.SETTINGS)
        fun wait() = ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        fun words(v: View, s: String) = find(v) { it.text.toString() == s }
        val page = app.window.decorView
        org.junit.Assert.assertNotNull(words(page, "Loadouts: Default"))
        p.softness = 9
        p.setColorOverride("surface", "#3A203F")
        Theme.load(app)
        app.render()
        wait()
        org.junit.Assert.assertNotNull(words(page, "Status: Unsaved"))
        find(page) { it is android.widget.EditText }!!.let { (it as android.widget.EditText).setText("Purple") }
        words(page, "Save")!!.let { it.performClick(); it.performClick() }
        wait()
        org.junit.Assert.assertNotNull(words(page, "Loadouts: Purple"))
        org.junit.Assert.assertNotNull(words(page, "Status: Saved"))
        p.softness = 5
        app.render()
        wait()
        org.junit.Assert.assertNotNull(words(page, "Loadouts"))
        save(page, "l_looks", 3000)
        find(page) { it.contentDescription == "Load Purple" }!!.let { it.performClick(); it.performClick() }
        p.loadDefaultLook()
        org.junit.Assert.assertEquals(3, p.softness)
        org.junit.Assert.assertEquals("", p.colorOverride("surface"))
        org.junit.Assert.assertEquals("Purple", Looks.all(app).single().name)
    }

    /** The alarm loadouts: saved, renamed, pinned, dragged, updated, loaded and deleted from their list; an unsaved change is asked about. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun nightLoadouts() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.open.add("nightLoadouts")
        app.show(MainActivity.TONIGHT)
        val page = app.window.decorView
        fun wait() = ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        fun on(what: String, times: Int = 1) {
            val v = find(page) { it.contentDescription?.toString() == what } ?: picture(page, what)!!
            repeat(times) { v.performClick() }
            wait()
        }
        fun top() = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        wait()
        val first = Loadouts.current(app)
        find(page) { it is android.widget.EditText }!!.let { (it as android.widget.EditText).setText("Day off") }
        find(page) { it.text.toString() == "Save" }!!.let { it.performClick(); it.performClick() }
        wait()
        org.junit.Assert.assertEquals(listOf(first.name, "Day off"), Loadouts.all(app).map { it.name })
        org.junit.Assert.assertEquals("Day off", Loadouts.current(app).name)
        on("Pin Day off")
        org.junit.Assert.assertEquals(setOf(Loadouts.current(app).id), Loadouts.pinned(app))
        on("Rename Day off")
        find(top().window!!.decorView) { it is android.widget.EditText }!!.let { (it as android.widget.EditText).setText("Weekend") }
        find(top().window!!.decorView) { it.text.toString() == "Save" }!!.let { it.performClick(); it.performClick() }
        wait()
        org.junit.Assert.assertEquals("Weekend", Loadouts.current(app).name)
        save(page, "b_night_loadouts", 3000)
        // A change that is not saved is kept when he says so.
        val now = Loadouts.current(app)
        Draft.keep(now.copy(steps = now.steps.drop(1)), now)
        app.render()
        wait()
        org.junit.Assert.assertNotNull(find(page) { it.text.toString() == "Loadouts: Weekend (edited)" })
        on("Load " + first.name)
        find(top().window!!.decorView) { it.text.toString() == "Save loadout" }!!.let { it.performClick(); it.performClick() }
        wait()
        org.junit.Assert.assertEquals(first.id, Loadouts.current(app).id)
        org.junit.Assert.assertEquals(now.steps.size - 1, Loadouts.all(app).first { it.id == now.id }.steps.size)
        on("Update Weekend", 2)
        org.junit.Assert.assertEquals(first.steps, Loadouts.all(app).first { it.id == now.id }.let { it.steps })
        org.junit.Assert.assertEquals("Weekend", Loadouts.all(app).first { it.id == now.id }.name)
        on("Delete Weekend", 2)
        org.junit.Assert.assertEquals(listOf(first.id), Loadouts.all(app).map { it.id })
        // The last one stays.
        on("Delete " + first.name, 2)
        org.junit.Assert.assertEquals(1, Loadouts.all(app).size)
    }

    /** Ten saved colors above every wheel: one tap uses, two change the button and leave the color being edited alone. */
    @Test
    fun savedColors() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.open.addAll(listOf(SettingsScreen.COLORS, "look:colors"))
        app.prefs.customLook = true
        Theme.load(app)
        app.colorKey = "inside"
        app.show(MainActivity.SETTINGS)
        fun button(n: Int) = SavedColors.shown.entries.filter { it.value == n && it.key.isAttachedToWindow }
        fun wait(ms: Long) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        fun hex(c: Int) = String.format("#%06X", c and 0xFFFFFF)
        val p = app.prefs
        save(app.window.decorView, "k_colors", 3600)
        org.junit.Assert.assertEquals(1, button(4).size)
        val old = p.colorOverride("inside")
        button(4)[0].key.performClick()
        org.junit.Assert.assertEquals(hex(SavedColors.all(app)[4]), p.colorOverride("inside"))
        wait(300)
        // The whole app has it at once, and the buttons drawn anew still know the first tap.
        org.junit.Assert.assertEquals(hex(SavedColors.all(app)[4]), hex(Theme.bg))
        button(4)[0].key.performClick()
        org.junit.Assert.assertEquals(old, p.colorOverride("inside"))
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        save(sheet, "k_change", 1700)
        val code = ArrayList<android.widget.EditText>()
        fun seek(v: View) {
            if (v is android.widget.EditText) code.add(v)
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) seek(v.getChildAt(i))
        }
        seek(sheet)
        code[0].setText("#123456")
        find(sheet) { it.text.toString() == "Use this color" }!!.performClick()
        wait(50)
        org.junit.Assert.assertEquals("#123456", hex(SavedColors.all(app)[4]))
        org.junit.Assert.assertEquals(SavedColors.COUNT, SavedColors.all(app).size)
        button(4)[0].key.performClick()
        wait(50)
        org.junit.Assert.assertEquals("#123456", hex(Theme.bg))
        wait(1500)
        org.junit.Assert.assertEquals("#123456", hex(Theme.bg))
        save(app.window.decorView, "k_after", 3600)
        // Saving over one: only after it is picked and confirmed.
        fun words(s: String) = find(app.window.decorView) { it.text.toString() == s }
        p.setColorOverride("inside", "#3A203F")
        Theme.load(app)
        app.render()
        wait(50)
        words("Save over a saved color")!!.performClick()
        val seven = SavedColors.all(app)[7]
        button(7)[0].key.performClick()
        org.junit.Assert.assertEquals(seven, SavedColors.all(app)[7])
        org.junit.Assert.assertEquals("#3A203F", p.colorOverride("inside"))
        val part = button(7)[0].key.parent.parent as View
        val pic = android.graphics.Bitmap.createBitmap(part.width, part.height, android.graphics.Bitmap.Config.ARGB_8888)
        part.draw(android.graphics.Canvas(pic))
        File("build/shots/k_saving.jpg").outputStream().use { pic.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
        words("Confirm")!!.performClick()
        org.junit.Assert.assertEquals("#3A203F", hex(SavedColors.all(app)[7]))
        org.junit.Assert.assertNotNull(words("Save over a saved color"))
        // A typed code counts as soon as it is whole.
        val typed = words("#3A203F") as android.widget.EditText
        typed.setText("#3A20")
        wait(50)
        org.junit.Assert.assertEquals("#3A203F", p.colorOverride("inside"))
        typed.setText("204060")
        wait(50)
        org.junit.Assert.assertEquals("#204060", p.colorOverride("inside"))
        org.junit.Assert.assertEquals("#204060", hex(Theme.bg))
        Ui(app, android.widget.LinearLayout(app)).pickColor("Bulb color", 0xFF8800, darkness = false) {}
        save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "k_bulb", 1700)
    }

    /** The gradient at four moments, weak and strong, then with a color for each shape. Neighboring moments must be close: it flows, never jumps. */
    @Test
    fun gradientSwirls() {
        val colors = listOf("#17161C", "#4B1E5E", "#1C2C7E", "#127078").map { android.graphics.Color.parseColor(it) }.toIntArray()
        fun shot(speed: Int, swirl: Int, own: Boolean): android.graphics.Bitmap {
            val b = android.graphics.Bitmap.createBitmap(384, 832, android.graphics.Bitmap.Config.ARGB_8888)
            val h = Honeycomb(colors, speed, 0, 0xFF24212E.toInt(), Shapes.HEX, 0.3f, own, false, 0.4f, 1f, swirl = swirl)
            h.setBounds(0, 0, 384, 832)
            h.draw(android.graphics.Canvas(b))
            return b
        }
        val out = android.graphics.Bitmap.createBitmap(384 * 4, 832 * 3, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        for ((row, set) in listOf(6 to false, 10 to false, 6 to true).withIndex()) for (k in 0..3) {
            val was = shot(10, set.first, set.second)
            c.drawBitmap(was, 384f * k, 832f * row, null)
            ShadowLooper.idleMainLooper(40, java.util.concurrent.TimeUnit.MILLISECONDS)
            val next = shot(10, set.first, set.second)
            val far = (5 until 830 step 25).sumOf { y -> Math.abs(android.graphics.Color.blue(was.getPixel(190, y)) - android.graphics.Color.blue(next.getPixel(190, y))) } / 33
            org.junit.Assert.assertTrue("flows, by $far", far < 25)
            repeat(40) {
                ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS)
                Drift.step(10, 0)
            }
        }
        val t = System.nanoTime()
        repeat(30) { shot(1, 6, false) }
        println("GRADIENT ms per picture: " + (System.nanoTime() - t) / 30_000_000.0)
        java.io.File("build/shots").mkdirs()
        val v = android.widget.ImageView(org.robolectric.RuntimeEnvironment.getApplication())
        v.setImageBitmap(out)
        save(v, "z_gradient", 1248)
    }

    /** Another size of the shapes or the gradient keeps the middle of the screen where it is, however far they drifted. */
    @Test
    fun growsFromTheMiddle() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val p = app.prefs
        p.gradient = listOf("#2A0A6E", "#7A0C12", "#8A4A10", "#3A0730").joinToString(",") { android.graphics.Color.parseColor(it).toString() }
        repeat(400) {
            Drift.step(10, 10)
            ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        org.junit.Assert.assertTrue(Math.abs(Drift.cellX) + Math.abs(Drift.cellY) > 5)
        p.gradientSpeed = 0
        p.hexSpeed = 0
        for (kind in listOf(Shapes.HEX, Shapes.CAIRO)) for (size in listOf(60, 100, 160, 250)) {
            p.shape = kind
            Theme.load(app)
            val v = View(app)
            v.background = Theme.background(2f, size)
            save(v, "mid_${kind}_$size", 900)
        }
        for (size in listOf(25, 50, 100, 200, 300)) {
            val v = View(app)
            v.background = Theme.background(2f, 100, size)
            save(v, "mid_gradient_$size", 900)
        }
    }

    /** The reality check generator can be hidden and renamed like the other two fixed entries. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun checkGeneratorInTopSettings() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.problems = emptyList()
        app.open.addAll(listOf("Top of the alarm list", "top:checks"))
        app.show(MainActivity.SETTINGS)
        save(app.window.decorView, "top_checks", 2400)
        app.prefs.checkName = "Day cues"
        app.show(MainActivity.ALARMS)
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.toString() == "Day cues" })
        app.prefs.showChecks = false
        app.show(MainActivity.ALARMS)
        org.junit.Assert.assertNull(find(app.window.decorView) { it.text.toString() == "Day cues" })
    }

    /** Default settings only count once saved, and say so. */
    @Test
    fun defaultsAreSavedOnPurpose() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.open.addAll(listOf(SettingsScreen.ALL_DEFAULTS, SettingsScreen.DEFAULTS))
        app.alarmRows.add("vibration")
        app.show(MainActivity.SETTINGS)
        fun find(s: String) = find(app.window.decorView) { it.text.toString() == s }
        fun tap(s: String) {
            find(s)!!.performClick()
            ShadowLooper.idleMainLooper(50, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        org.junit.Assert.assertNotNull(find("Status: default"))
        tap("Heartbeat")
        org.junit.Assert.assertNotNull(find("Status: not default"))
        org.junit.Assert.assertEquals("", app.prefs.alarmDefault.ring!!.vibrate)
        save(app.window.decorView, "d_changed", 3400)
        tap("Load default")
        tap("Load default?")
        org.junit.Assert.assertNotNull(find("Status: default"))
        tap("Heartbeat")
        tap("Save as default")
        tap("Save as default?")
        org.junit.Assert.assertNotNull(find("Status: default"))
        org.junit.Assert.assertEquals("heartbeat", app.prefs.alarmDefault.ring!!.vibrate)
        val p = app.prefs
        p.customLook = true
        org.junit.Assert.assertFalse(p.isDefaultLook())
        p.saveDefaultLook()
        org.junit.Assert.assertTrue(p.isDefaultLook())
        p.softness = 9
        org.junit.Assert.assertFalse(p.isDefaultLook())
        p.loadDefaultLook()
        org.junit.Assert.assertTrue(p.isDefaultLook())
    }

    /** An alarm's pop-up with its note box and the note's quiet button. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun noteEditor() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val at = System.currentTimeMillis() + 3_600_000L
        val ring = Prefs(app).alarmDefault.ring!!.copy(notesOn = true, notes = "Take the blue one with water", notesHush = true)
        app.render()
        ShadowLooper.idleMainLooper()
        val blank = Ui(app, android.widget.LinearLayout(app))
        AlarmsScreen(app).edit(blank, Alarm("rem:n@1", Alarm.SOURCE_REMINDER, "Pills", "Reminder", at, at, ring = ring))
        ShadowLooper.idleMainLooper()
        save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "e_note", 2600)
    }

    /** The countdown's notice is a colored one of a service, and goes when its alarms go. */
    @Test
    fun countdownNotice() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fill(app)
        val s = Robolectric.buildService(CountdownService::class.java).create()
        org.junit.Assert.assertEquals(android.app.Service.START_STICKY, s.get().onStartCommand(null, 0, 1))
        org.junit.Assert.assertTrue(CountdownService.running)
        val n = org.robolectric.Shadows.shadowOf(s.get()).lastForegroundNotification
        org.junit.Assert.assertTrue(n.extras.getBoolean(android.app.Notification.EXTRA_COLORIZED))
        org.junit.Assert.assertEquals("02h 30m  Get in bed", n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString())
        // Nothing on the app's icon.
        org.junit.Assert.assertFalse(app.getSystemService(android.app.NotificationManager::class.java).getNotificationChannel(n.channelId).canShowBadge())
        org.junit.Assert.assertEquals("05h 08m", Countdown.left(5 * 3_600_000L + 7 * 60_000L + 30_000L))
        org.junit.Assert.assertEquals("00h 01m", Countdown.left(900L))
        // As Android puts it together: there is no opened form, and the time is in the middle.
        @Suppress("DEPRECATION")
        org.junit.Assert.assertNull(n.bigContentView)
        val made = android.app.Notification.Builder.recoverBuilder(app, n)
        for (views in listOf(made.createContentView())) {
            val v = views.apply(app, android.widget.FrameLayout(app)) as android.view.ViewGroup
            v.measure(View.MeasureSpec.makeMeasureSpec(712, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            v.layout(0, 0, 712, v.measuredHeight)
            val t = v.findViewById<View>(R.id.count_time)
            val at = android.graphics.Rect(0, 0, t.width, t.height)
            v.offsetDescendantRectToMyCoords(t, at)
            println("COUNT time ${at.top}-${at.bottom} of ${v.height}")
            org.junit.Assert.assertEquals(v.height / 2f, at.exactCenterY(), 3f)
        }
        val box = android.widget.LinearLayout(app)
        box.orientation = android.widget.LinearLayout.VERTICAL
        box.setBackgroundColor(n.color)
        box.addView(made.createContentView().apply(app, box))
        for (name in listOf("WAKE UP NOW", "Get ready for bed")) box.addView(made.createContentView().apply(app, box).also {
            it.findViewById<android.widget.TextView>(R.id.count_title).text = name
            it.findViewById<android.widget.TextView>(R.id.count_at).text = "12:38 AM"
        })
        save(box, "n_countdown", 900)
        AlarmStore(app).save(emptyList())
        org.junit.Assert.assertEquals(android.app.Service.START_NOT_STICKY, s.get().onStartCommand(null, 0, 2))
        s.destroy()
        org.junit.Assert.assertFalse(CountdownService.running)
    }

    /** An alarm goes above a folder, a pinned one never takes part. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun dragging() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fill(app)
        Folders.save(app, Folder("f3", "Pinned one", true))
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "d_before", 1664)
        fun seen() = listOf("f:f3", "f:f1", "f:f2", "a:rem:t3", "a:rem:t30").map { k ->
            val at = IntArray(2)
            app.window.decorView.findViewWithTag<View>("drag:$k")!!.getLocationInWindow(at)
            k to at[1]
        }.sortedBy { it.second }.map { it.first }
        val start = seen()
        org.junit.Assert.assertEquals(listOf("f:f3", "f:f1", "f:f2"), start.take(3))
        org.junit.Assert.assertNull(app.window.decorView.findViewWithTag<View>("drag:plan:x"))
        val handle = app.window.decorView.findViewWithTag<View>("drag:a:rem:t3")!!
        val at = IntArray(2)
        handle.getLocationInWindow(at)
        fun send(action: Int, y: Float) {
            val e = android.view.MotionEvent.obtain(0L, android.os.SystemClock.uptimeMillis(), action, 10f, y, 0)
            handle.dispatchTouchEvent(e)
            e.recycle()
        }
        val y = at[1] + 40f
        send(android.view.MotionEvent.ACTION_DOWN, y)
        for (i in 1..10) send(android.view.MotionEvent.ACTION_MOVE, y - i * 90f)
        ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
        app.window.decorView.let { v ->
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File("build/shots/d_moving.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        }
        send(android.view.MotionEvent.ACTION_UP, y - 900f)
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        save(app.window.decorView, "d_after", 1664)
        org.junit.Assert.assertEquals(listOf("f:f3", "a:rem:t3", "f:f1", "f:f2", "a:rem:t30"), seen())
    }

    @Test
    fun swiping() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fill(app)
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "s_before", 1660)
        val wide = app.window.decorView.width.toFloat()
        val y = app.window.decorView.height * 0.6f
        var freed = false
        fun swipe(from: Float, to: Float, picture: String = "") {
            val start = android.os.SystemClock.uptimeMillis()
            var now = start
            fun send(action: Int, x: Float) {
                val e = android.view.MotionEvent.obtain(start, now, action, x, y, 0)
                app.dispatchTouchEvent(e)
                e.recycle()
            }
            send(android.view.MotionEvent.ACTION_DOWN, from)
            if (freed) app.lucidSide(true)
            for (i in 1..10) {
                now += 80
                send(android.view.MotionEvent.ACTION_MOVE, from + (to - from) * i / 10)
            }
            // Held still for a moment, so it is no flick.
            now += 400
            send(android.view.MotionEvent.ACTION_MOVE, to)
            if (picture.isNotEmpty()) save(app.window.decorView, picture, 1660)
            now += 80
            send(android.view.MotionEvent.ACTION_UP, to)
            ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        }
        fun tab() = android.os.Bundle().also { b ->
            MainActivity::class.java.getDeclaredMethod("onSaveInstanceState", android.os.Bundle::class.java).also { it.isAccessible = true }.invoke(app, b)
        }.getString(MainActivity.EXTRA_TAB)
        swipe(wide * 0.9f, wide * 0.3f, "s_half")
        org.junit.Assert.assertEquals(MainActivity.CALENDAR, tab())
        save(app.window.decorView, "s_after", 1660)
        swipe(wide * 0.5f, wide * 0.4f)
        org.junit.Assert.assertEquals(MainActivity.CALENDAR, tab())
        swipe(wide * 0.1f, wide * 0.8f)
        org.junit.Assert.assertEquals(MainActivity.ALARMS, tab())
        swipe(wide * 0.1f, wide * 0.2f)
        org.junit.Assert.assertEquals(MainActivity.ALARMS, tab())
        // Lucid is the first tab, left of Alarms.
        swipe(wide * 0.1f, wide * 0.9f, "s_lucid")
        org.junit.Assert.assertEquals(MainActivity.LUCID, tab())
        // A spot that the page drags itself, like a slider, keeps the tab; without an answer too.
        swipe(wide * 0.9f, wide * 0.1f)
        org.junit.Assert.assertEquals(MainActivity.LUCID, tab())
        freed = true
        swipe(wide * 0.1f, wide * 0.9f)
        org.junit.Assert.assertEquals(MainActivity.LUCID, tab())
        swipe(wide * 0.9f, wide * 0.1f, "s_lucid_back")
        org.junit.Assert.assertEquals(MainActivity.ALARMS, tab())
        save(app.window.decorView, "s_lucid_after", 1660)
        // The one kept page can come again and again.
        swipe(wide * 0.1f, wide * 0.9f)
        org.junit.Assert.assertEquals(MainActivity.LUCID, tab())
        // A night is on: the page stays.
        app.lucidGear(false)
        swipe(wide * 0.9f, wide * 0.1f)
        org.junit.Assert.assertEquals(MainActivity.LUCID, tab())
    }

    /** Play after dismiss, its settings and the flashlight. */
    @Test
    fun echo() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val cm = app.getSystemService(android.hardware.camera2.CameraManager::class.java)
        val light = org.robolectric.shadows.ShadowCameraCharacteristics.newCameraCharacteristics()
        org.robolectric.Shadows.shadowOf(light).set(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
        org.robolectric.Shadows.shadowOf(light).set(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL, 45)
        org.robolectric.Shadows.shadowOf(cm).addCamera("0", light)
        val ui = Ui(app, android.widget.LinearLayout(app))
        fun rows(name: String, key: String, r: Ring, high: Int = 1500) {
            ui.sheet("Change alarm") { _, redraw -> ringRows(r, hashSetOf(key), redraw) {} }
            dialog(name, high)
        }
        fun settings(name: String) {
            ui.sheet("Change alarm") { _, redraw -> ringRows(Ring(), hashSetOf("echo"), redraw) {} }
            dialog(name, 1300)
        }
        rows("e_row_new", "echo", Ring())
        settings("e_settings_new")
        val tone = Clips.Sound(16_000, ShortArray(16_000 * 5) { i ->
            val word = kotlin.math.abs(kotlin.math.sin(i / 5200.0)) * (if (i < 9_000 || i > 66_000) 0.03 else 1.0)
            (kotlin.math.sin(i / 6.0) * 9_000 * word).toInt().toShort()
        })
        for ((i, n) in listOf("Morning coffee", "Alexa, shuffle my morning playlist on Spotify, recorded in the car", "20261224_201530", "Piano").withIndex()) {
            Clips.write(Clips.original(app, "m$i"), tone)
            Clips.save(app, "m$i", tone, Clip(500, 4200))
            PlayFiles.save(app, Music("m$i", n, Clip(500, 4200, 140), star = i == 3))
        }
        settings("e_settings_ready")
        rows("e_row_off", "echo", Ring(), 2000)
        rows("e_row_one", "echo", Ring(echo = Echo(true, pick = "m1")), 2000)
        ui.sheet("Change alarm") { _, redraw -> ringRows(Ring(echo = Echo(true, listOf("m0", "m1", "m3"))), hashSetOf("echo", "echoRandom"), redraw) {} }
        dialog("e_row_random", 2400)
        ui.editClip(app, PlayFiles.all(app).first { it.id == "m1" }) {}
        dialog("e_clip", 1500)
        // An imported sound with a long name, in his shape and font.
        val file = java.io.File(Sounds.dir(app), "123~My Own Summer (Shove It) - Deftones, sped up reverb nightcore version.mp3")
        file.writeBytes(byteArrayOf(1))
        app.prefs.shape = Shapes.DIAMOND
        app.prefs.font = "outfit"
        app.reskin()
        rows("e_sounds", "sound", Ring(sound = "file:" + file.name), 2400)
        rows("e_row_diamond", "echo", Ring(echo = Echo(true, pick = "m1")), 2000)
        org.robolectric.shadows.ShadowDialog.reset()
        rows("e_flash", "flash", Ring(strobe = "sos", flash = 60))
    }

    /** The open Backup section and the open "Random" of an alarm's sounds. */
    @Test
    fun backupAndRandom() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fill(app)
        val copy = java.io.ByteArrayOutputStream().also { Backup.write(app, it) }.toByteArray()
        val held = Backup.read(app, copy.inputStream())
        Backup.restore(app)
        app.show(MainActivity.SETTINGS)
        app.open.clear()
        app.open.add(SettingsScreen.BACKUP)
        app.render()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.toString() == "Undo restore" })
        app.problems = emptyList()
        app.render()
        ShadowLooper.idleMainLooper()
        var up: View? = find(app.window.decorView) { it.text.toString() == "Undo restore" }
        while (up != null && up !is android.widget.ScrollView) up = up.parent as? View
        (up as android.widget.ScrollView).scrollTo(0, 100_000)
        save(app.window.decorView, "c_backup", 2200)
        Backup.ask(app, held)
        dialog("c_backup_ask", 900)
        java.io.File(Sounds.dir(app), "123~Rain on the roof.mp3").writeBytes(byteArrayOf(1))
        val r = Ring(sound = RandomSound.of(listOf("soft_chimes", "calm_kalimba", "file:123~Rain on the roof.mp3")))
        val ui = Ui(app, android.widget.LinearLayout(app))
        ui.sheet("Change alarm") { _, redraw -> ringRows(r, hashSetOf("sound", "soundRandom"), redraw) {} }
        dialog("c_random_sound", 3000)
    }

    /** The top of the screen when a newer Clock is out. */
    @Test
    fun oldVersion() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Storage.ctx(app).getSharedPreferences("updates", android.content.Context.MODE_PRIVATE).edit().putInt("latest", 999).commit()
        app.problems = listOf(Health.Item.CAMERA)
        app.show(MainActivity.STOPWATCH)
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "c_old_version", 900)
    }

    /** Notifications among his alarms and in a wake-up folder, and the warning before an alarm becomes one. */
    @Test
    fun notifications() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.prefs.hiddenProblems = app.problems.map { it.name }.toSet()
        val now = System.currentTimeMillis()
        val at = Planner.nextClock(now, 7 * 60)
        val ring = app.prefs.usualRing()
        fun own(id: String, name: String, m: Int, quiet: Boolean, every: Int = 0, folder: String = "", on: Boolean = true) = (at + m * 60_000L).let {
            Alarm("rem:$id@$it", Alarm.SOURCE_REMINDER, name, AlarmLogic.repeatLabel(every), it, it, repeatDays = every, repeatAt = if (every > 0) 7 * 60 + m else -1, ring = ring, quiet = quiet, folder = folder, enabled = on)
        }
        val day = Planner.comingMorning(now)
        fun wake(role: String, name: String, m: Int, quiet: Boolean) = (at + m * 60_000L).let {
            Alarm("$day:$role:$it", Alarm.SOURCE_PLAN, name, if (quiet) "Leave in 5 min" else "", it, it, group = day, role = role, ring = ring, quiet = quiet)
        }
        Folders.save(app, Folder("f1", "Morning things"))
        AlarmStore(app).save(listOf(
            wake(Planner.WAKE, "Wake 1/2", -30, false), wake(Planner.WAKE_FINAL, "WAKE UP NOW", 0, false), wake(Planner.LEAVE_SOON, "Heads-up before leaving", 55, true), wake(Planner.LEAVE, "Leave now", 60, false),
            own("a", "Work", 15, false, 1), own("b", "Take the trash out", 75, true, 1), own("c", "Water the plants in the living room and the kitchen", 90, true, on = false),
            own("d", "Call mom", 100, false, folder = "f1"), own("e", "Laundry", 120, true, folder = "f1")
        ))
        app.show(MainActivity.ALARMS)
        app.open.addAll(listOf(day, "folder:f1"))
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "n_list", 3600)
        app.picking = true
        app.picked.add(AlarmEngine.all(app).single { it.title == "Take the trash out" }.id)
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "n_pick", 3600)
        Picking.stop(app)
        app.render()
        ShadowLooper.idleMainLooper()
        fun top() = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        fun tap(words: String) {
            find(top()) { it.text.toString() == words && it.hasOnClickListeners() }!!.performClick()
            ShadowLooper.idleMainLooper()
        }
        fun open(title: String) {
            var v: View? = find(app.window.decorView) { it.text.toString().startsWith(title) }
            while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
            v!!.performClick()
            ShadowLooper.idleMainLooper()
        }
        fun saved(title: String) = AlarmEngine.all(app).single { it.title == title }
        open("Work")
        val editor = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        save(top(), "n_edit_alarm", 3000)
        tap("Notification")
        save(top(), "n_warning", 1300)
        // One tap is not enough, and nothing has changed yet.
        tap("Make it a notification")
        save(top(), "n_warning_sure", 1300)
        org.junit.Assert.assertTrue(editor.isShowing)
        org.junit.Assert.assertFalse(saved("Work").quiet)
        tap("Tap again: it won't ring")
        save(editor.window!!.decorView, "n_edit_notice", 2600)
        val yes = find(editor.window!!.decorView) { it.text.toString() == "Save" }!!
        yes.performClick()
        yes.performClick()
        ShadowLooper.idleMainLooper()
        org.junit.Assert.assertTrue(saved("Work").quiet)
        org.junit.Assert.assertEquals(1, saved("Work").repeatDays)
    }

    /** An alarm asked to ring again hangs as a tab under its own card. */
    @Test
    fun askedAgain() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.prefs.hiddenProblems = app.problems.map { it.name }.toSet()
        val now = System.currentTimeMillis()
        val next = now + 6 * 24 * AlarmLogic.HOUR
        AlarmStore(app).save(listOf(
            Alarm("rem:t@$next", Alarm.SOURCE_REMINDER, "Trim BodEE", "", next, next, repeatDays = 7, repeatAt = AlarmLogic.clockMinutes(Alarm("x", Alarm.SOURCE_REMINDER, "", "", next, next)), pinned = true),
            Alarm("rem:t@$now", Alarm.SOURCE_REMINDER, "Trim BodEE", "Snoozed", now + 24 * AlarmLogic.HOUR, now - AlarmLogic.HOUR, repeatAt = 1),
            Alarm("rem:o@$now", Alarm.SOURCE_REMINDER, "Test", "Snoozed", now + 5 * 60_000L, now - 60_000L),
            Alarm("rem:p@$next", Alarm.SOURCE_REMINDER, "After it", "", next, next)
        ))
        app.show(MainActivity.ALARMS)
        app.render()
        ShadowLooper.idleMainLooper()
        save(app.window.decorView, "tab_list")
        org.junit.Assert.assertNotNull(find(app.window.decorView) { it.text.startsWith("Again at ") })
    }

    /** Bold, italics and underlining from the clipboard to the box, the list, the ringing screen and back. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun pastedStyles() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val html = "<ul><li><strong>Take</strong> out the <u>trash</u></li><li>Call <em>mom</em> before noon</li></ul>"
        (app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newHtmlText("x", "Take out the trash\nCall mom before noon", html))
        val lines = Reminders.fromText(Rich.clipboard(app)!!)
        org.junit.Assert.assertEquals(2, lines.size)
        org.junit.Assert.assertTrue(lines.all { Rich.has(it) })
        for (l in lines) org.junit.Assert.assertEquals(l, Rich.of(Rich.show(l)))
        // The paste box shows each one behind a bullet.
        android.widget.LinearLayout(app).let { l ->
            Ui(app, l, Theme.surface).pasteList({}) {}
            l.getChildAt(0).performClick()
        }
        ShadowLooper.idleMainLooper()
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        save(sheet.window!!.decorView, "rich_paste", 1200)
        org.junit.Assert.assertNotNull(find(sheet.window!!.decorView) { it.text.toString() == "2 reminders" })
        sheet.dismiss()
        val page = android.widget.LinearLayout(app)
        page.orientation = android.widget.LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.surface)
        var added = emptyList<String>()
        Reminders.save(app, (lines + "Water the plants - only the big ones").map { Reminder(Reminders.newId(), it) })
        Ui(app, page, Theme.surface).puzzleRow(Puzzles.typeSpec(Puzzles.ALL, 10, 1, cut = true), lines, mutableSetOf("puzzle", "savedReminders"), {}, true, {}) { _, new -> added = new }
        Fonts.dress(page)
        save(page, "rich_list", 3000)
        inHisAlarm(app)
        // A double tap on a saved one adds it.
        val saved = find(page) { it.text.toString() == "Water the plants - only the big ones" }!!
        saved.performClick()
        saved.performClick()
        org.junit.Assert.assertEquals(lines + "Water the plants - only the big ones", added)
        val now = System.currentTimeMillis()
        for ((puzzle, name) in listOf("" to "rich_note", Puzzles.typeSpec(Puzzles.ALL, 10, 1, size = 28, cut = true) to "rich_puzzle")) {
            AlarmStore(app).save(listOf(Alarm("rem:n@$now", Alarm.SOURCE_REMINDER, "Laundry", "Reminder", now, now, ringing = true, ringingSince = now, puzzle = puzzle, read = if (puzzle.isEmpty()) emptyList() else listOf("Water the plants - only the big ones") + lines,
                ring = Ring(notesOn = puzzle.isEmpty(), notes = lines.joinToString("\n")))))
            val a = Robolectric.buildActivity(AlarmActivity::class.java).setup().get()
            ShadowLooper.idleMainLooper()
            if (puzzle.isNotEmpty()) find(a.window.decorView) { it.text.startsWith("Dismiss") }!!.performClick()
            ShadowLooper.idleMainLooper()
            save(a.window.decorView, name, 1660)
            a.finish()
        }
    }

    /** The lists inside a real alarm's pop-up, with a wide bold font and thick borders: words need their room there too. */
    private fun inHisAlarm(app: MainActivity) {
        val p = app.prefs
        val was = Triple(p.font, p.borderWidth, p.fineBorder)
        val saved = Reminders.all(app)
        p.font = "merriweather"
        p.borderWidth = 4
        p.fineBorder = 3
        for ((k, c) in mapOf("surface" to "#3A203F", "raised" to "#4F1755", "bg" to "#430015", "line" to "#000000", "line2" to "#000000", "line3" to "#000000")) p.setColorOverride(k, c)
        Theme.load(app)
        Fonts.load(app, p)
        val lines = listOf("This is a test", "This is another test", "This is an aditional test", "Humility is not thinking less of yourself, but thinking of yourself less. -Some Author")
        Reminders.save(app, lines.mapIndexed { i, l -> Reminder("r$i", l, i == 3) })
        for ((mode, name) in listOf(Puzzles.FOLLOW to "his_follow", Puzzles.ONE to "his_random")) {
            val open = mutableSetOf("settings", "puzzle", "savedReminders")
            val d = Ui(app, android.widget.LinearLayout(app)).sheet("Alarm") { _, redraw ->
                settingsFold(open, redraw, { "" }) { puzzleRow(Puzzles.typeSpec(mode, 10, 1), lines, open, redraw, true, {}) { _, _ -> } }
            }
            ShadowLooper.idleMainLooper()
            val whole = find(d.window!!.decorView) { it.text.toString() == "Reminders" }!!.let { v -> generateSequence(v.parent) { it.parent }.first { it is android.widget.ScrollView } as android.view.ViewGroup }.getChildAt(0)
            save(whole, name, 3900)
            // No word is broken in two.
            fun look(v: View) {
                if (v is android.widget.TextView && v.isShown && lines.any { it == v.text.toString() }) for (i in 0 until v.layout.lineCount - 1) {
                    val end = v.layout.getLineEnd(i)
                    org.junit.Assert.assertTrue("broken: " + v.text, v.text[end - 1].isWhitespace() || !v.text[end - 1].isLetter())
                }
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) look(v.getChildAt(i))
            }
            look(whole)
            if (mode == Puzzles.ONE) {
                find(whole) { it.text.toString() == "Text size" }!!.let { v -> generateSequence(v.parent) { it.parent }.first { (it as View).hasOnClickListeners() } as View }.performClick()
                ShadowLooper.idleMainLooper()
                save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "his_size", 900)
                org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
                described(whole, "Change Humility")!!.performClick()
                ShadowLooper.idleMainLooper()
                save(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "his_edit", 1100)
                org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
            }
            d.dismiss()
        }
        p.font = was.first
        p.borderWidth = was.second
        p.fineBorder = was.third
        for (k in listOf("surface", "raised", "bg", "line", "line2", "line3")) p.resetColor(k)
        Theme.load(app)
        Fonts.load(app, p)
        Reminders.save(app, saved)
    }

    /** One bar with two handles; only a touch on a handle moves it. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun gapBar() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val page = android.widget.LinearLayout(app)
        page.orientation = android.widget.LinearLayout.VERTICAL
        page.setBackgroundColor(Theme.surface)
        var now = 0 to 0
        val ui = Ui(app, page, Theme.surface)
        ui.rangeBar("Gap", 25, 120, 1, 240, "min") { a, b -> now = a to b }
        ui.slider("Volume", 40, 1, 100, {}) {}
        Fonts.dress(page)
        save(page, "range_bar", 400)
        val bar = page.getChildAt(1)
        fun touch(kind: Int, x: Float) = bar.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, kind, x, bar.height / 2f, 0))
        val side = 18 * app.resources.displayMetrics.density
        fun x(v: Int) = side + (bar.width - 2 * side) * (v - 1) / 239f
        touch(android.view.MotionEvent.ACTION_DOWN, x(200))
        touch(android.view.MotionEvent.ACTION_MOVE, x(230))
        touch(android.view.MotionEvent.ACTION_UP, x(230))
        org.junit.Assert.assertEquals(0 to 0, now)
        touch(android.view.MotionEvent.ACTION_DOWN, x(120))
        touch(android.view.MotionEvent.ACTION_MOVE, x(180))
        touch(android.view.MotionEvent.ACTION_UP, x(180))
        org.junit.Assert.assertEquals(25 to 180, now)
    }

    /** The screens of "Are you up?" and the Sleep tab's alarms, tried out. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun otherTestScreens() {
        val up = Robolectric.buildActivity(UpActivity::class.java, android.content.Intent().putExtra("test", true)).setup().get()
        org.junit.Assert.assertFalse(up.isFinishing)
        save(up.window.decorView, "up_test", 1660)
        for (kind in listOf("deild", "wbtb", "recall")) {
            val a = Robolectric.buildActivity(com.fatherman.lucidalarms.RingActivity::class.java, android.content.Intent().putExtra("test", kind)).setup().get()
            org.junit.Assert.assertFalse(a.isFinishing)
            save(a.window.decorView, "lr_$kind", 1660)
            find(a.window.decorView) { it.text.toString() == "Exit" }!!.performClick()
            org.junit.Assert.assertTrue(a.isFinishing)
        }
    }

    /** The snooze settings with their buttons, the wheels of one, and what default settings show of all that is off. */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun snoozeButtons() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun page(ring: Ring, template: Boolean, open: MutableSet<String>, onChange: (Ring) -> Unit = {}): android.widget.LinearLayout {
            val page = android.widget.LinearLayout(app)
            page.orientation = android.widget.LinearLayout.VERTICAL
            page.setPadding(30, 30, 30, 30)
            page.setBackgroundColor(Theme.surface)
            Ui(app, page, Theme.surface).ringRows(ring, open, {}, template = template, upNow = 0, puzzle = {
                puzzleRow("", emptyList(), open, {}, true, {}, ring, { _, _ -> }, template = template) { _, _ -> }
            }) { onChange(it) }
            Fonts.dress(page)
            return page
        }
        var now = Ring().choosing()
        fun again() = page(now, false, mutableSetOf("snooze")) { now = it }
        save(again(), "z_default_off", 2600)
        now = now.copy(snoozeMinutes = 5, snoozes = 4)
        val on = again()
        save(on, "z_default_on", 2600)
        org.junit.Assert.assertNull(find(on) { it.text.toString() == "No limit" })
        find(on) { it.contentDescription?.startsWith("No limit") == true }!!.performClick()
        org.junit.Assert.assertEquals(Ring.NO_LIMIT, now.snoozes)
        // While one button is "Custom", no other can become it; once it is a time, another can.
        find(again()) { it.text.toString() == "30 min" }!!.performClick()
        ShadowLooper.idleMainLooper()
        var d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        org.junit.Assert.assertFalse(find(d.window!!.decorView) { it.text.startsWith("Custom") }!!.isEnabled)
        save(d.window!!.decorView, "z_wheel_taken", 1660)
        d.dismiss()
        now = now.copy(times = listOf(5, 10, 15, 30, 60, 120))
        find(again()) { it.text.toString() == "15 min" }!!.performClick()
        ShadowLooper.idleMainLooper()
        d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        save(d.window!!.decorView, "z_wheel", 1660)
        find(d.window!!.decorView) { it.text.toString() == "Custom" }!!.performClick()
        org.junit.Assert.assertEquals(listOf(5, 10, 30, 60, 120, Ring.ASK), now.times)
        val all = mutableSetOf("sound", "vibration", "flash", "two", "snooze", "ahead", "up", "puzzle", "spare:math")
        save(page(Ring(vibrate = "", snoozes = 0, snoozeMinutes = 0, choose = true, up = 0), true, all), "z_template", 9000)
    }

    /** One drop-down for every default, the header on each tab, and "Not picked". */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun defaultsAndHeader() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun shot(name: String, height: Int) {
            app.window.decorView.let { it.requestLayout(); save(it, name, height) }
        }
        app.show(MainActivity.SETTINGS)
        shot("h_settings", 1660)
        app.open.add(SettingsScreen.ALL_DEFAULTS)
        app.render()
        shot("h_defaults", 1660)
        app.open.add(SettingsScreen.NOTICE_DEFAULTS)
        app.render()
        shot("h_notice", 2400)
        // Another tab and back: everything is closed, at once.
        app.show(MainActivity.ALARMS)
        org.junit.Assert.assertTrue(app.open.isEmpty())
        shot("h_alarms", 1660)
    }

    /** "Test screen": filled up, skippable, and nothing of it is saved. And the words beside "Settings". */
    @Test
    @Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
    fun testScreen() {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        app.prefs.hiddenProblems = app.problems.map { it.name }.toSet()
        val now = System.currentTimeMillis()
        AlarmStore(app).save(emptyList())
        val a = Alarm("x", Alarm.SOURCE_REMINDER, "Workout", "", now, now)
        fun go(b: Alarm, name: String): AlarmActivity {
            AlarmActivity.test(app, TestScreen.filled(app, b, app.prefs.alarmDefault.ring!!, app.prefs.alarmDefault))
            val i = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
            val s = Robolectric.buildActivity(AlarmActivity::class.java, i).setup().get()
            ShadowLooper.idleMainLooper()
            save(s.window.decorView, name, 1660)
            return s
        }
        val s = go(a, "y_test")
        fun words(w: String) = find(s.window.decorView) { it.text.toString() == w }
        org.junit.Assert.assertNull(words("Skip puzzle"))
        words("Mark as read")!!.let { it.performClick(); ShadowLooper.idleMainLooper() }
        words("Tap again")!!.performClick()
        ShadowLooper.idleMainLooper()
        words("Snooze")!!.performClick()
        ShadowLooper.idleMainLooper()
        save(s.window.decorView, "y_test_snooze", 1660)
        find(s.window.decorView) { it.text.startsWith("Dismiss") }!!.performClick()
        ShadowLooper.idleMainLooper()
        save(s.window.decorView, "y_test_puzzle", 1660)
        var n = 0
        while (!s.isFinishing && n < 20) {
            words("Skip puzzle")!!.performClick()
            ShadowLooper.idleMainLooper()
            n++
        }
        org.junit.Assert.assertTrue("puzzles skipped: $n", n in 4..6)
        org.junit.Assert.assertTrue(AlarmEngine.all(app).none { it.id == "preview" })
        go(a.copy(source = Alarm.SOURCE_TIMER, title = "Laundry", label = "Timer"), "y_test_timer").finish()
        val r = go(a.copy(title = "Set alarm reminder", role = Planner.TOMORROW), "y_test_reminder")
        org.junit.Assert.assertNotNull(find(r.window.decorView) { it.text.toString() == "Set alarm" || it.text.startsWith("Mark the note") })
        r.finish()

        val page = android.widget.LinearLayout(app)
        page.orientation = android.widget.LinearLayout.VERTICAL
        page.setPadding(30, 30, 30, 30)
        page.setBackgroundColor(Theme.surface)
        val ui = Ui(app, page, Theme.surface)
        val full = Ring(loudness = 60, strobe = "slow", ahead = true, twoAfter = 60, stepTwo = Ring(), notesOn = true, fade = 20, up = 5)
        for (w in listOf(ui.settingsWords(full, puzzle = "math+type"), ui.settingsWords(Ring(loudness = 60, vibrate = "", snoozes = 0)), ui.settingsWords(Ring(sound = Sounds.OFF, vibrate = "", snoozes = 0))))
            ui.settingsFold(mutableSetOf(), {}, { w }) {}
        Fonts.dress(page)
        save(page, "y_lines", 700)
        val high = (0 until page.childCount).map { page.getChildAt(it).height }.toSet()
        org.junit.Assert.assertEquals("all as high: $high", 1, high.size)
    }
}
