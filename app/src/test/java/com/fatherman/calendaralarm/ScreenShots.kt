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
    fun only() = Assume.assumeTrue(System.getenv("SHOTS") != null)

    private fun save(v: View, name: String, high: Int = 3000) {
        v.measure(
            View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(high, View.MeasureSpec.EXACTLY)
        )
        v.layout(0, 0, 768, high)
        val b = Bitmap.createBitmap(768, high, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val half = Bitmap.createScaledBitmap(b, 512, high * 2 / 3, true)
        File("build/shots").mkdirs()
        File("build/shots/$name.jpg").outputStream().use { half.compress(Bitmap.CompressFormat.JPEG, 82, it) }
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
            "plan:x:$role:$i", Alarm.SOURCE_PLAN, name, "", now + i * 3_600_000L, now + i * 3_600_000L, group = "plan:x", role = role
        )
        Folders.save(app, Folder("f1", "Work days"))
        Folders.save(app, Folder("f2", "Weekend"))
        AlarmStore(app).save(listOf(
            plan(5, "Wake-up warning 1/2", "wake#0"), plan(6, "Wake-up warning 2/2", "wake#1"), plan(7, "WAKE UP NOW", Planner.WAKE_FINAL),
            own(1, "Take out the trash", "f1", true), own(2, "Call the shop", "f1", false), own(4, "Sleep in", "f2", true),
            own(3, "Laundry", "", true), own(30, "Dentist appointment", "", true)
        ))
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
        app.open.addAll(listOf("plan:x", "folder:f1", SettingsScreen.COLORS))
        app.colorKey = "shape"
        app.reskin()
        shot("a_alarms", 3400)
        app.picked.addAll(listOf("x"))
        app.picked.clear()
        app.picked.add(AlarmEngine.all(app).first { it.title == "Laundry" }.id)
        app.render()
        shot("a_picking", 3400)
        app.picked.clear()
        for (t in listOf(MainActivity.TONIGHT, MainActivity.TIMER, MainActivity.STOPWATCH, MainActivity.CALENDAR, MainActivity.SETTINGS)) {
            app.show(t)
            app.open.remove(SettingsScreen.SETUP)
            shot("a_" + t.lowercase(), if (t == MainActivity.SETTINGS) 5600 else 2600)
        }
        app.colorKey = "font"
        app.render()
        shot("a_settings_font", 5600)
        app.colorKey = "gradient"
        app.render()
        shot("a_settings_background", 5600)
        app.open.addAll(listOf(SettingsScreen.SPOTIFY, SettingsScreen.CALENDAR, "Sounds", "Saved reminders", "App icon", "Top of the alarm list", "Quiet while I touch the screen"))
        app.open.remove(SettingsScreen.COLORS)
        app.render()
        shot("a_settings_all", 9000)
        app.show(MainActivity.ALARMS)
        AlarmsScreen(app).edit(blank, AlarmEngine.all(app).first { it.title == "Laundry" })
        dialog("a_edit")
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

    /** Echo music, the Spotify settings and the flashlight. */
    @Test
    fun echo() {
        val wire = Spotify.wire
        Spotify.wire = { _, _, _, _, _ -> 500 to "" }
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
            app.open.clear()
            app.open.add(SettingsScreen.SPOTIFY)
            app.show(MainActivity.SETTINGS)
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, 2600)
        }
        fun tap(v: View, words: String): Boolean {
            if (v is android.widget.TextView && v.text.toString() == words) {
                var at: View? = v
                while (at != null && !at.hasOnClickListeners()) at = at.parent as? View
                return at?.performClick() ?: false
            }
            return v is ViewGroup && (0 until v.childCount).any { tap(v.getChildAt(it), words) }
        }
        val one = Echo(true, listOf("spotify:playlist:p1"))
        rows("e_row_new", "echo", Ring())
        settings("e_settings_new")
        val sp = Storage.ctx(app).getSharedPreferences("spotify", android.content.Context.MODE_PRIVATE)
        val lists = org.json.JSONArray()
        listOf("Morning coffee", "Chill", "Songs to wake up to when it is still dark outside in winter", "Piano", "80s", "Focus", "Rain", "Gym", "Road trip", "Jazz").forEachIndexed { i, n ->
            lists.put(org.json.JSONObject().put("uri", "spotify:playlist:p$i").put("name", n).put("count", 12 * i))
        }
        sp.edit().putString("client", "0123456789abcdef0123456789abcdef").putString("refresh", "r").putString("access", "a")
            .putLong("until", Long.MAX_VALUE).putLong("signedAt", 1L).commit()
        settings("e_settings_signed")
        sp.edit().putString("speakerId", "e").putString("speakerName", "Echo Dot").putString("lists", lists.toString())
            .putLong("signedAt", System.currentTimeMillis()).commit()
        settings("e_settings_ready")
        rows("e_row_off", "echo", Ring())
        rows("e_row_one", "echo", Ring(echo = one), 2000)
        rows("e_row_many", "echo", Ring(echo = one.copy(lists = listOf("spotify:playlist:p1", "spotify:playlist:p2", "spotify:playlist:p5"), fade = 300, stop = 45, volume = 55)), 2000)
        ui.sheet("Change alarm") { _, redraw -> ringRows(Ring(echo = one), hashSetOf("echo"), redraw) {} }
        ShadowLooper.idleMainLooper()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window?.let { tap(it.decorView, "Playlist") }
        dialog("e_playlists", 1900)
        org.robolectric.shadows.ShadowDialog.reset()
        rows("e_flash", "flash", Ring(strobe = "sos", flash = 60))
        sp.edit().remove("refresh").commit()
        rows("e_row_signed_out", "echo", Ring(echo = one), 2000)
        ui.sheet("Change alarm") { _, redraw -> ringRows(Ring(), hashSetOf("echo"), redraw) {} }
        ShadowLooper.idleMainLooper()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().window?.let { tap(it.decorView, "Sign in to Spotify") }
        dialog("e_set_up", 1300)
        Spotify.wire = wire
    }
}
