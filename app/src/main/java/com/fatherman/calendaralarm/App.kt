package com.fatherman.calendaralarm

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                AlarmLog.add(this, "APP CRASHED: " + error.javaClass.simpleName + ": " + error.message +
                    " at " + error.stackTrace.firstOrNull { it.className.startsWith("com.fatherman") })
                if (AlarmEngine.ringing(this).isNotEmpty()) AlarmEngine.startHeartbeat(this, 2_000L)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
        // Before anything reads the settings.
        Backup.recover(this)
        Storage.migrate(this)
        SoundShare.settle(this)
        try {
            Hours.zero = Prefs(this).zeroHour
            com.fatherman.lucidalarms.AlarmVolume.afterCutOff(this)
        } catch (_: Throwable) {
        }
        // An alarm on a Bluetooth device that was cut off could not put the media volume back.
        try {
            if (MediaBack.waiting(this)) MediaBack.soon(this)
        } catch (_: Throwable) {
        }
    }
}
