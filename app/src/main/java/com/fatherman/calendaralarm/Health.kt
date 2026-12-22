package com.fatherman.calendaralarm

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

/** Phone settings that can stop an alarm. */
object Health {
    enum class Item(val label: String) {
        NOTIFICATIONS("Notifications"),
        ALARM_CHANNEL("\"Alarms\" notifications can pop up"),
        FULL_SCREEN("Full-screen alarm over the lock screen"),
        EXACT("Exact alarm times"),
        BATTERY("Battery: not restricted"),
        DND("Do Not Disturb is not silencing alarms"),
        CALENDAR("Calendar access")
    }

    fun isOk(ctx: Context, item: Item): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        return when (item) {
            Item.NOTIFICATIONS -> nm.areNotificationsEnabled()
            Item.ALARM_CHANNEL -> {
                Notices.createChannels(ctx)
                val c = nm.getNotificationChannel(Notices.CHANNEL_ALARM)
                c != null && c.importance >= NotificationManager.IMPORTANCE_HIGH
            }
            Item.FULL_SCREEN -> Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
            Item.EXACT -> Build.VERSION.SDK_INT < 31 ||
                ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
            Item.BATTERY -> {
                val pm = ctx.getSystemService(PowerManager::class.java)
                val restricted = Build.VERSION.SDK_INT >= 28 &&
                    ctx.getSystemService(ActivityManager::class.java).isBackgroundRestricted
                pm.isIgnoringBatteryOptimizations(ctx.packageName) && !restricted
            }
            Item.DND -> !silencesAlarms(nm)
            Item.CALENDAR ->
                ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED
        }
    }

    /** Total silence, or a Do Not Disturb or Sleep mode in which "Alarms" is switched off. */
    private fun silencesAlarms(nm: NotificationManager): Boolean = when (nm.currentInterruptionFilter) {
        NotificationManager.INTERRUPTION_FILTER_NONE -> true
        NotificationManager.INTERRUPTION_FILTER_PRIORITY -> try {
            Build.VERSION.SDK_INT >= 30 && nm.consolidatedNotificationPolicy.priorityCategories and
                NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0
        } catch (_: Throwable) {
            false
        }
        else -> false
    }

    fun problems(ctx: Context): List<Item> = Item.entries.filter { !isOk(ctx, it) }
}
