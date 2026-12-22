package com.fatherman.calendaralarm

import android.content.Context
import android.os.UserManager

/**
 * Everything needed to ring lives in storage that is readable before the first unlock,
 * so alarms still work when the phone restarts overnight.
 */
object Storage {
    fun ctx(context: Context): Context {
        val app = context.applicationContext ?: context
        return if (app.isDeviceProtectedStorage) app else app.createDeviceProtectedStorageContext()
    }

    fun isUnlocked(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked != false

    /** Moves settings and the imported sound from builds 1-5. Does nothing after the first time. */
    fun migrate(context: Context) {
        if (!isUnlocked(context)) return
        val app = context.applicationContext ?: context
        val dp = ctx(app)
        try {
            val oldPrefs = java.io.File(app.dataDir, "shared_prefs/settings.xml")
            if (oldPrefs.exists()) dp.moveSharedPreferencesFrom(app, "settings")
            val old = java.io.File(app.filesDir, "custom_sound")
            val new = Sounds.customFile(app)
            if (old.exists() && !new.exists()) {
                val tmp = java.io.File(dp.filesDir, "custom_sound.move")
                old.copyTo(tmp, overwrite = true)
                if (tmp.renameTo(new)) old.delete()
            }
        } catch (t: Throwable) {
            AlarmLog.add(app, "Could not move old settings: " + t.javaClass.simpleName)
        }
    }
}
