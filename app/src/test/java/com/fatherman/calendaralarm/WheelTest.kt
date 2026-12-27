package com.fatherman.calendaralarm

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import java.io.File
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** Sliding the hour past 12 changes AM and PM. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w384dp-h832dp-xhdpi")
class WheelTest {
    private var picked = -1

    private fun page(minutes: Int): LinearLayout {
        val app = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        Theme.load(app)
        val page = LinearLayout(app)
        page.orientation = LinearLayout.VERTICAL
        page.background = Theme.background(2f)
        Ui(app, page, Theme.page).timeWheels(minutes) { picked = it }
        app.setContentView(page)
        lay(page)
        return page
    }

    private fun lay(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(768, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 768, 360)
    }

    private fun wheels(page: LinearLayout) = (page.getChildAt(0) as ViewGroup).let { r -> (0 until 3).map { r.getChildAt(it) as WheelView } }

    /** Taps the number [rows] below the middle of [w] and lets it come to rest. */
    private fun tap(w: WheelView, rows: Int) {
        val y = w.height / 2f + rows * 96f
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val e = MotionEvent.obtain(0, 0, action, w.width / 2f, y, 0)
            w.onTouchEvent(e)
            e.recycle()
        }
        repeat(40) {
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(16))
            for (other in wheels(w.parent.parent as LinearLayout)) other.computeScroll()
        }
    }

    @Test
    fun passingTwelveChangesTheHalfAndBack() {
        val page = page(11 * 60 + 30)
        val (hour, _, half) = wheels(page)
        tap(hour, 1)
        assertEquals(12 * 60 + 30, picked)
        assertEquals(1, half.value)
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(300))
        assert(half.glow() > 0.5f)
        if (System.getenv("SHOTS") != null) {
            val b = Bitmap.createBitmap(768, 360, Bitmap.Config.ARGB_8888)
            page.draw(Canvas(b))
            File("build/shots").mkdirs()
            File("build/shots/wheel_lit.jpg").outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        }
        tap(hour, -1)
        assertEquals(11 * 60 + 30, picked)
        assertEquals(0, half.value)
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(2100))
        assertEquals(0f, half.glow(), 0f)
    }

    @Test
    fun otherHoursLeaveTheHalfAlone() {
        val (hour, _, half) = wheels(page(14 * 60))
        tap(hour, 1)
        assertEquals(15 * 60, picked)
        assertEquals(1, half.value)
        assertEquals(0f, half.glow(), 0f)
    }

    @Test
    fun pastTwelveGoingDownAtNight() {
        val (hour, _, half) = wheels(page(0))
        tap(hour, -1)
        assertEquals(23 * 60, picked)
        assertEquals(1, half.value)
    }
}
