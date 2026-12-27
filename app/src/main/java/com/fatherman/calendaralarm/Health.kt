package com.fatherman.calendaralarm

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

/** Phone settings that can stop an alarm. */
object Health {
    /** [label] is shown when it is fine, [problem] in the red banner when it is not. */
    enum class Item(val label: String, val problem: String) {
        NOTIFICATIONS("Notifications", "Notifications are off"),
        ALARM_CHANNEL("\"Alarms\" notifications can pop up", "Alarm pop-ups are off"),
        FULL_SCREEN("Full-screen alarm over the lock screen", "Full-screen alarms are off"),
        OVERLAY("Alarms take over the whole screen", "Alarms can't take over the whole screen"),
        EXACT("Exact alarm times", "Exact alarm times are off"),
        BATTERY("Battery: not restricted", "Battery saving can stop alarms"),
        DND("Do Not Disturb is not silencing alarms", "Do Not Disturb is silencing alarms"),
        CALENDAR("Calendar access", "Calendar access is off"),
        CALENDAR_FOUND("Your calendar is on this phone", "Your calendar was not found"),
        SYNC("Account sync", "Account sync is off, so new calendar events will not arrive"),
        NEARBY("Nearby devices, for smooth light changes", "Smooth light changes are off"),
        BLUETOOTH("Bluetooth, for smooth light changes", "Bluetooth is off, so lights can't fade"),
        CAMERA("Camera, for scanning codes", "Camera is off, so codes can't be scanned"),
        ZONE("Time zone", "Is the phone's time right?"),
        MIC("Microphone, for Sleep sounds", "Microphone is off (needed for Sleep sounds)"),
        LISTEN("Notification access, for Sleep sounds", "Notification access is off (Sleep sounds needs it to skip phone sounds)")
    }

    /** These only spoil the lights; no alarm depends on them. */
    val lights = setOf(Item.NEARBY, Item.BLUETOOTH)

    /** Only asked for while Sleep sounds in the Lucid tab is on. */
    val sleep = setOf(Item.MIC, Item.LISTEN)

    /** No alarm stays silent because of these. */
    val extras = lights + sleep + Item.CAMERA + Item.ZONE

    /** Shown under Permissions only while they are off. */
    val rare = sleep + Item.BLUETOOTH + Item.CAMERA + Item.ZONE

    /** What the banner says over [problems]. */
    fun title(problems: List<Item>): String {
        return when {
            lights.containsAll(problems) -> "Lights"
            sleep.containsAll(problems) -> "Sleep sounds"
            (lights + sleep).containsAll(problems) -> "Lights and Sleep sounds"
            else -> "Alarms"
        } + " may not work right"
    }

    private fun hasBulbs(ctx: Context) = Prefs(ctx).goveeKey.isNotEmpty() && Govee.bulbs(ctx).isNotEmpty()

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
            Item.OVERLAY -> android.provider.Settings.canDrawOverlays(ctx)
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
            Item.CALENDAR_FOUND -> calendarFound(ctx)
            Item.SYNC -> ContentResolver.getMasterSyncAutomatically()
            Item.MIC -> !SleepSounds.on(ctx) || com.fatherman.lucidalarms.SleepRecService.micOk(ctx)
            Item.LISTEN -> !SleepSounds.on(ctx) || com.fatherman.lucidalarms.NotifListener.ok(ctx)
            Item.ZONE -> ZoneCheck.ok(ctx)
            Item.CAMERA -> Codes.allowed(ctx) || Codes.all(ctx).isEmpty()
            Item.NEARBY -> BulbLink.allowed(ctx) || !hasBulbs(ctx)
            // Without the permission that one comes first.
            Item.BLUETOOTH -> BulbLink.on(ctx) || !BulbLink.allowed(ctx) || !hasBulbs(ctx)
        }
    }

    /** False if there is no calendar, or every calendar he ticked is gone (an account was removed and added again). */
    private fun calendarFound(ctx: Context): Boolean = try {
        // Without access, or before the first unlock, nothing can be said about it.
        if (!Scheduler.hasCalendarPermission(ctx) || !Storage.isUnlocked(ctx)) true
        else {
            val here = CalendarList.load(ctx)
            val ticked = Prefs(ctx).calendarIds
            when {
                ticked == null -> here.any { it.defaultOn }
                ticked.isEmpty() -> true // he turned them all off himself
                else -> here.any { it.id in ticked }
            }
        }
    } catch (_: Throwable) {
        true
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
