package com.fatherman.calendaralarm

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import java.util.Date

/**
 * "Are you up?": asked a few minutes after an alarm that has it on was turned off. Until he answers, that alarm waits in the list
 * like a snoozed one, so it rings again by itself whatever happens to the question.
 */
object UpCheck {
    /** How long he has to answer. */
    const val ANSWER = 3 * AlarmLogic.MINUTE
    /** The value of [Alarm.upAt] once the question is out. */
    const val ASKED = 1L
    private const val OLD_CHANNEL = "are_you_up"
    private const val NOTIF_ID = 51

    // ---------- rules ----------

    /** True while [a] will ring again unless he says he is up. */
    fun waits(a: Alarm) = a.upAt != 0L && can(a) && a.enabled && !a.ringing && a.snoozeCount > 0

    /** Every alarm but those of the calendar, and the set-alarm reminder, which asks again by itself. */
    private fun can(a: Alarm) = !a.quiet && a.role != Planner.TOMORROW && (a.source == Alarm.SOURCE_PLAN || a.source == Alarm.SOURCE_REMINDER)

    /** What counts for a wake-up alarm of the kind [role] whose own settings say nothing. */
    fun old(prefs: Prefs, role: String) = if (role == Planner.WAKE_FINAL && prefs.upCheck) prefs.upMinutes else 0

    /** Minutes until [a] asks, or 0. */
    fun minutes(prefs: Prefs, a: Alarm): Int =
        if (!can(a)) 0 else a.ring?.up?.takeIf { it >= 0 } ?: if (a.source == Alarm.SOURCE_PLAN) old(prefs, a.role) else 0

    /** The [list] after [done] were turned off: each among them that asks, after so many [minutes], waits instead of being over. */
    fun begin(list: List<Alarm>, done: List<Alarm>, now: Long, skipped: String = "", answer: Long = ANSWER, minutes: (Alarm) -> Int): List<Alarm> {
        fun series(a: Alarm) = a.id.substringBefore('@')
        val again = done.filter { a ->
            minutes(a) > 0 && if (a.source == Alarm.SOURCE_PLAN)
                (skipped.isEmpty() || !Planner.sameDay(a.group, skipped)) &&
                    // Its group was switched off while it rang.
                    list.filter { it.source == Alarm.SOURCE_PLAN && it.group == a.group }.let { l -> l.none { it.held } || l.any { it.enabled } }
            // The same for one that repeats: its series was switched off or deleted while it rang.
            else a.repeatAt < 0 || list.any { series(it) == series(a) && it.id != a.id && it.repeatDays > 0 && it.enabled }
        }.map {
            val at = now + minutes(it) * AlarmLogic.MINUTE
            it.copy(enabled = true, ringing = false, ringingSince = 0L, held = false, snoozeCount = 1, upAt = at, fireAt = at + answer)
        }.associateBy { it.id }
        val here = list.map { it.id }.toSet()
        // One that repeats has left the list already, only its next time is there.
        return list.map { again[it.id] ?: it } + again.values.filter { it.id !in here }
    }

    /** Marks the questions that are due as asked. He always gets the whole time to answer, also when the phone was off. */
    fun ask(list: List<Alarm>, now: Long, answer: Long = ANSWER, late: Long = AlarmLogic.MAX_LATE): List<Alarm> = list.map {
        if (waits(it) && it.upAt > ASKED && it.upAt <= now && now - it.fireAt <= late)
            it.copy(upAt = ASKED, fireAt = maxOf(it.fireAt, now + answer))
        else it
    }

    fun nextAsk(list: List<Alarm>): Long? = list.filter { waits(it) && it.upAt > ASKED }.minOfOrNull { it.upAt }

    fun asked(list: List<Alarm>): List<Alarm> = list.filter { waits(it) && it.upAt == ASKED }

    /** He is up: what was asked is over. [all] takes back the questions still to come too. */
    fun answer(list: List<Alarm>, all: Boolean): List<Alarm> =
        list.mapNotNull { if (!waits(it) || !all && it.upAt != ASKED) it else if (AlarmLogic.staysWhenDone(it)) AlarmLogic.spent(it) else null }

    // ---------- the question ----------

    internal fun pending(ctx: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, 14, Intent(ctx, CheckReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Heard like an alarm, so a silent phone or Do Not Disturb at night does not swallow it. */
    internal fun loudChannel(ctx: Context, id: String, name: String) {
        val c = NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH)
        c.setSound(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        )
        c.enableVibration(true)
        c.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(c)
    }

    fun again(a: Alarm) = a.title + " rings again at " + ClockFormat("h:mm a").format(Date(a.fireAt))

    private fun show(ctx: Context, a: Alarm) {
        // The channel is silent: the sound is the one set for the alarm, played like a notification's.
        Notices.createChannels(ctx)
        ctx.getSystemService(NotificationManager::class.java).deleteNotificationChannel(OLD_CHANNEL)
        val open = PendingIntent.getActivity(
            ctx, 15, Intent(ctx, UpActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = Notification.Builder(ctx, Notices.CHANNEL_CHIME).appIcon(ctx)
            .setContentTitle("Are you up?")
            .setContentText(again(a))
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setTimeoutAfter(maxOf(a.fireAt - System.currentTimeMillis(), 1L))
            .addAction(
                Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_check), "I'm up", pending(ctx, CheckReceiver.UP)).build()
            )
        // A ringing alarm keeps the screen and the sound for itself.
        if (AlarmService.running) b.setGroup("up").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        else b.setFullScreenIntent(open, true)
        val note = b.build()
        ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, note)
        // While the phone is in use Android only shows a banner, or nothing over this app itself. A call is never covered.
        val call = ctx.getSystemService(android.media.AudioManager::class.java).mode != android.media.AudioManager.MODE_NORMAL
        if (!AlarmService.running && !call && (MainActivity.showing || android.provider.Settings.canDrawOverlays(ctx))) try {
            ctx.startActivity(Intent(ctx, UpActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } catch (_: Throwable) {
        }
        // A ringing alarm and a call are not talked over.
        if (!AlarmService.running && !call) try {
            ChimeService.play(ctx, a.ring?.upRing ?: Prefs(ctx).noticeDefault, NOTIF_ID, note)
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Are you up? sound not started: " + t.javaClass.simpleName)
        }
        AlarmLog.add(ctx, "ASKED: Are you up?", AlarmLog.group(a))
    }

    /** Makes the question match the list: [new] ones are asked, one that no longer counts goes. */
    fun update(ctx: Context, new: List<Alarm>) {
        try {
            val a = new.minByOrNull { it.fireAt }
            if (a != null) show(ctx, a)
            else if (asked(AlarmEngine.all(ctx)).isEmpty()) {
                ctx.getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
                // Its sound stops too.
                ChimeService.clear(ctx, NOTIF_ID)
            }
        } catch (t: Throwable) {
            AlarmLog.add(ctx, "Are you up? not shown: " + t.javaClass.simpleName)
        }
    }

    /** A restart takes notifications away, so one still open is put back. */
    fun afterRestart(ctx: Context) = update(ctx, asked(AlarmEngine.all(ctx)).filter { it.fireAt > System.currentTimeMillis() + 5_000L })
}

/** Wakes the app for a question or the battery check, and takes the "I'm up" of the notification. */
class CheckReceiver : BroadcastReceiver() {
    companion object {
        const val UP = "com.fatherman.calendaralarm.UP"
        const val ASK = "com.fatherman.calendaralarm.ASK"
        const val LIGHTS = "com.fatherman.calendaralarm.LIGHTS"
        const val NOTICE = "com.fatherman.calendaralarm.NOTICE"
        const val BATTERY = "com.fatherman.calendaralarm.BATTERY"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        // Keeps the phone awake until the service it starts holds its own wake lock.
        if (intent?.action == LIGHTS || intent?.action == NOTICE) context.getSystemService(android.os.PowerManager::class.java)
            ?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "calendaralarm:lightsahead")?.acquire(20_000L)
        if (intent?.action == UP) AlarmEngine.imUp(context) else AlarmEngine.syncSafely(context)
    }
}

/** The question over the lock screen, with one big button. */
class UpActivity : Activity() {
    companion object {
        private const val TEST = "test"

        /** The same screen to try out: nothing is asked, and the button only closes it. */
        fun test(ctx: Context) = ctx.startActivity(Intent(ctx, UpActivity::class.java).putExtra(TEST, true))
    }

    private val trying get() = intent?.getBooleanExtra(TEST, false) == true

    /** The real question while the test is open takes its place. */
    override fun onNewIntent(new: Intent?) {
        super.onNewIntent(new)
        setIntent(new)
        render()
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        Fonts.size(this, base)
    }

    private lateinit var root: LinearLayout
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())

    private val ringing = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        Theme.load(this)
        window.setBackgroundDrawable(Theme.background(resources.displayMetrics.density))
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER
        root.fitsSystemWindows = true
        setContentView(root)
        Fonts.keep(root)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(AlarmService.ACTION_UPDATE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(ringing, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(ringing, filter)
        }
        render()
    }

    override fun onStop() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(ringing)
        } catch (_: Throwable) {
        }
        super.onStop()
        if (trying && !isChangingConfigurations) finish()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun render() {
        handler.removeCallbacksAndMessages(null)
        // An alarm that began to ring takes this screen's place.
        if (AlarmEngine.ringing(this).isNotEmpty()) {
            startActivity(Intent(this, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            finish()
            return
        }
        val a = if (trying) (System.currentTimeMillis() + 3 * 60_000L).let { Alarm("preview", Alarm.SOURCE_REMINDER, "Your alarm", "", it, it) }
        else UpCheck.asked(AlarmEngine.all(this)).minByOrNull { it.fireAt }
        if (a == null) {
            finish()
            return
        }
        // Not left behind once its time is over.
        handler.postDelayed(::render, maxOf(a.fireAt - System.currentTimeMillis(), 0L) + 3_000L)
        root.removeAllViews()
        fun room() { if (trying) root.addView(android.view.View(this), LinearLayout.LayoutParams(-1, 0, 1f)) }
        if (trying) testStrip(this, root)
        room()
        val side = dp(20)
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = Ui(this, root).rounded(Theme.surface, 28).apply { setStroke(dp(3), Theme.thickLine) }
        panel.setPadding(dp(16), dp(28), dp(16), dp(28))
        root.addView(panel, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(side, side, side, 0) })
        val ui = Ui(this, panel, Theme.surface)
        ui.text("Are you up?", Theme.text, 44f, true).gravity = Gravity.CENTER
        ui.text(UpCheck.again(a), Theme.text, 18f).gravity = Gravity.CENTER
        val b = Ui(this, root, Theme.alarmBottom).button("I'm up", true) {
            if (!trying) AlarmEngine.imUp(this)
            finish()
        }
        b.textSize = 40f
        b.typeface = Fonts.bold
        b.background = pressable(ui.rounded(Theme.go, 28, Hex.POINTED).also { it.setStroke(dp(3), Theme.blend(Theme.onGo, Theme.go, 0.55f)) }, Theme.onGo)
        b.layoutParams = LinearLayout.LayoutParams(-1, dp(220)).also { it.setMargins(side, dp(24), side, side) }
        room()
        Fonts.dress(window.decorView)
    }
}
