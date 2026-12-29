package com.fatherman.calendaralarm

import android.content.Context
import android.content.ContextWrapper
import android.os.Vibrator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/** A vibration ends only through the Vibrator that began it, whichever part of the app says stop. */
@RunWith(RobolectricTestRunner::class)
class BuzzStopTest {
    /** As a service or a screen: Android would hand it a Vibrator of its own. */
    private class Part(private val app: Context) : ContextWrapper(app) {
        override fun getApplicationContext(): Context = app
        override fun getSystemService(name: String): Any? =
            if (name == Context.VIBRATOR_SERVICE) error("another vibrator") else super.getSystemService(name)
    }

    @Test fun anyPartStopsIt() {
        val app = RuntimeEnvironment.getApplication()
        val motor = shadowOf(app.getSystemService(Vibrator::class.java))
        Buzz.start(Part(app), Ring.PULSE)
        assertTrue(motor.isVibrating)
        assertFalse(motor.isCancelled)
        Buzz.stop(Part(app))
        assertTrue(motor.isCancelled)
    }

    /** Nothing else in the alarm's code may take a Vibrator by itself. */
    @Test fun onlyOnePlaceTakesTheVibrator() {
        val dir = listOf("src/main/java", "app/src/main/java").map { File(it, "com/fatherman/calendaralarm") }.first { it.isDirectory }
        val found = dir.walk().filter { it.extension == "kt" }.sumOf { Regex("getSystemService\\(Vibrator").findAll(it.readText()).count() }
        assertTrue("$found places", found == 1)
    }
}
