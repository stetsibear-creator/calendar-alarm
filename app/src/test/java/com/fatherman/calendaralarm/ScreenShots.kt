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
        val b = Bitmap.createBitmap(768, 3000, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        File("build/shots").mkdirs()
        File("build/shots/$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun screens() {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        val app = c.get()
        val p = app.prefs
        p.gradient = listOf(0xFFFF7A3C.toInt(), 0xFF5A1BE0.toInt(), 0xFF4A2A5A.toInt()).joinToString(",")
        val now = System.currentTimeMillis()
        fun own(i: Int, name: String, folder: String, on: Boolean) = Alarm(
            "rem:t$i@$now", Alarm.SOURCE_REMINDER, name, "Reminder", now + i * 5_400_000L, now + i * 5_400_000L,
            folder = folder, enabled = on
        )
        fun plan(i: Int, name: String, role: String) = Alarm(
            "plan:x:$role:$i", Alarm.SOURCE_PLAN, name, "", now + i * 3_600_000L, now + i * 3_600_000L, group = "plan:x", role = role
        )
        Folders.save(app, Folder("f1", "Work days"))
        AlarmStore(app).save(listOf(
            plan(5, "Wake-up warning 1/2", "wake#0"), plan(6, "Wake-up warning 2/2", "wake#1"), plan(7, "WAKE UP NOW", Planner.WAKE_FINAL),
            own(1, "Take out the trash", "f1", true), own(2, "Call the shop", "f1", false),
            own(3, "Laundry", "", true), own(30, "Dentist appointment", "", true)
        ))
        app.open.addAll(listOf("plan:x", "folder:f1"))
        app.reskin()
        fun shot(name: String) {
            ShadowLooper.idleMainLooper()
            save(app.window.decorView, name, if (name == "settings") 5200 else 3000)
        }
        shot("alarms")
        app.open.add("Color schematics")
        app.colorKey = "cell"
        for (t in listOf(MainActivity.TONIGHT, MainActivity.TIMER, MainActivity.STOPWATCH, MainActivity.CALENDAR, MainActivity.SETTINGS)) {
            app.open.remove(SettingsScreen.SETUP)
            app.show(t)
            shot(t.lowercase())
        }
        // One alarm's pop-up, with one setting open.
        AlarmsScreen(app).edit(Ui(app, android.widget.LinearLayout(app)), AlarmEngine.all(app).first { it.title == "Laundry" })
        ShadowLooper.idleMainLooper()
        org.robolectric.shadows.ShadowDialog.getLatestDialog()?.window?.decorView?.let { save(it, "edit") }
    }
}
