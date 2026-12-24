package com.fatherman.calendaralarm

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import java.text.DateFormat
import java.util.Date

class AlarmActivity : Activity() {

    private lateinit var pinned: LinearLayout
    private var quietShown = false
    private var quietButton: android.widget.Button? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val countdown = object : Runnable {
        override fun run() {
            val left = (AlarmService.quietUntil - android.os.SystemClock.elapsedRealtime() + 999) / 1000
            val seconds = Prefs(this@AlarmActivity).quietSeconds
            quietButton?.text = if (left > 0) "Quiet for $left s, touch to restart" else "Quiet for $seconds s"
            if (left > 0) handler.postDelayed(this, 500L)
        }
    }
    private lateinit var top: LinearLayout
    private lateinit var bottom: LinearLayout
    private var shownPuzzle: String? = null
    private var shownIds: Array<String> = emptyArray()
    private var puzzleViews: PuzzleViews? = null

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            countdown()
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Theme.load(this)
        Theme.bars(window)

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Theme.bg)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(16), dp(20), dp(24))
        top = LinearLayout(this)
        top.orientation = LinearLayout.VERTICAL
        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setPadding(0, dp(6), 0, 0)
        root.addView(top)
        root.addView(bottom)
        scroll.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        // The quiet button stays put below the scrolling part, even with the keyboard open.
        // At the top, the alarm's own pop-down notification would cover it.
        val frame = LinearLayout(this)
        frame.orientation = LinearLayout.VERTICAL
        frame.setBackgroundColor(Theme.bg)
        frame.fitsSystemWindows = true
        pinned = LinearLayout(this)
        pinned.orientation = LinearLayout.VERTICAL
        pinned.setPadding(dp(20), dp(8), dp(20), dp(4))
        frame.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        frame.addView(pinned)
        setContentView(frame)
        render()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(AlarmService.ACTION_UPDATE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(updateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(updateReceiver, filter)
        }
        render()
    }

    override fun onDestroy() {
        puzzleViews?.stop()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onStop() {
        try {
            unregisterReceiver(updateReceiver)
        } catch (_: Throwable) {
        }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        render()
    }

    /** Back must not hide a ringing alarm. */
    @Deprecated("Deprecated in Java")
    @android.annotation.SuppressLint("MissingSuperCall")
    override fun onBackPressed() {
    }

    /** Volume keys do nothing here, so a sleepy hand cannot turn the alarm down. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = when (event.keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> true
        else -> super.dispatchKeyEvent(event)
    }

    /** Any touch or typing means he is busy with it, so it goes quiet; the button is only a backup. */
    fun touched() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTouch < 300) return
        lastTouch = now
        AlarmService.quietNow()
        countdown()
    }

    private var lastTouch = 0L

    private fun countdown() {
        handler.removeCallbacks(countdown)
        countdown.run()
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        touched()
        return super.dispatchTouchEvent(event)
    }

    private fun send(action: String, minutes: Int = 0) {
        startService(
            Intent(this, AlarmService::class.java).setAction(action)
                .putExtra(AlarmService.EXTRA_SHOWN, shownIds).putExtra(AlarmService.EXTRA_MINUTES, minutes)
        )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun turnOff() {
        // If another alarm is still ringing afterwards, it gets a fresh puzzle.
        shownPuzzle = null
        startService(
            Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_DISMISS)
                .putExtra(AlarmService.EXTRA_SOLVED, true)
                .putExtra(AlarmService.EXTRA_SHOWN, shownIds)
        )
    }

    private fun render() {
        val list = AlarmEngine.ringing(this)
        if (list.isEmpty()) {
            puzzleViews?.stop()
            finish()
            return
        }
        shownIds = list.map { it.id }.toTypedArray()
        val usual = Prefs(this).usualRing()
        val ui = Ui(this, top)
        top.removeAllViews()

        // Kept short so the snooze button and a whole puzzle fit on one screen.
        val timeFmt = DateFormat.getTimeInstance(DateFormat.SHORT)
        val dateFmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
        val r = list.last()
        val title = ui.text(r.title, Theme.text, 28f, true)
        title.gravity = Gravity.CENTER
        val whenText = if (r.allDay) {
            "All day - " + dateFmt.format(Date(r.eventStart))
        } else {
            timeFmt.format(Date(r.eventStart)) + ", " + dateFmt.format(Date(r.eventStart))
        }
        ui.text(if (r.label.isNotEmpty()) r.label + "  -  " + whenText else whenText, Theme.text, 15f)
            .gravity = Gravity.CENTER
        if (list.size > 1) {
            val others = list.dropLast(1).joinToString(", ") { it.title }
            val more = ui.note("Also ringing: " + others)
            more.gravity = Gravity.CENTER
            more.maxLines = 2
        }

        // One big snooze button, gone on the last wake-up alarm.
        if (AlarmLogic.canSnooze(list, usual)) {
            val snooze = ui.button("SNOOZE " + AlarmLogic.snoozeMinutes(list, usual) + " MIN", true) {
                startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE))
            }
            snooze.textSize = 30f
            snooze.layoutParams = (snooze.layoutParams as LinearLayout.LayoutParams).also {
                it.height = dp(120)
                it.topMargin = dp(12)
            }
        }

        if (list.any { it.source == Alarm.SOURCE_CALENDAR }) {
            ui.label("REMIND ME LATER, IN")
            for (three in Prefs(this).laterMinutes.chunked(3)) {
                ui.row(*three.map { m -> hoursText(m) to { send(AlarmService.ACTION_LATER, m) } }.toTypedArray())
            }
        }
        val again = list.map { Ring.of(it, usual).again }.filter { it > 0 }.minOrNull()
        if (again != null) ui.button("Not done yet, ring again in " + hoursText(again)) { send(AlarmService.ACTION_NOT_DONE) }

        val reading = Reminders.forAlarms(this, list)
        val asksTomorrow = list.any { it.role == Planner.TOMORROW }
        showQuiet()
        val puzzle = AlarmLogic.puzzleFor(list)
        val wanted = puzzle + "|" + reading.joinToString(",") { it.id + it.text } + "|" + asksTomorrow
        if (wanted == shownPuzzle) return
        // Only rebuilt when what is asked changes, so a new alarm does not reset progress.
        shownPuzzle = wanted
        puzzleViews?.stop()
        puzzleViews = null
        bottom.removeAllViews()

        fun finishStep() {
            bottom.removeAllViews()
            if (asksTomorrow) tomorrowChoices() else if (puzzle.isEmpty() && reading.isEmpty()) plainDismiss() else turnOff()
        }
        fun puzzleStep() {
            bottom.removeAllViews()
            if (puzzle.isEmpty()) {
                finishStep()
                return
            }
            try {
                puzzleViews = PuzzleViews(this, bottom) { if (asksTomorrow) finishStep() else turnOff() }.also { it.show(puzzle) }
            } catch (t: Throwable) {
                // A broken puzzle must never leave an alarm that cannot be turned off.
                AlarmLog.add(this, "Puzzle failed: " + t.javaClass.simpleName)
                bottom.removeAllViews()
                plainDismiss()
            }
        }
        if (reading.isEmpty()) {
            puzzleStep()
            return
        }
        try {
            ReadView(this, bottom, reading) { puzzleStep() }.show()
        } catch (t: Throwable) {
            AlarmLog.add(this, "Reading screen failed: " + t.javaClass.simpleName)
            bottom.removeAllViews()
            plainDismiss()
        }
    }

    private fun showQuiet() {
        if (quietShown) return
        quietShown = true
        quietButton = Ui(this, pinned).button("") { touched() }
        countdown()
    }

    /** "Set tomorrow's alarms" ends in an answer; closing it without one brings it back later. */
    private fun tomorrowChoices() {
        val ui = Ui(this, bottom)
        ui.space(12)
        ui.button("Set alarm", true) {
            val open = Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TONIGHT)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            turnOff()
            startActivity(open)
        }
        ui.button("No alarms tomorrow") {
            AlarmEngine.noAlarmTomorrow(this)
            turnOff()
        }
        val wait = Prefs(this).nagMinutes
        ui.button(if (wait > 0) "Ask me again in $wait min" else "Close") { turnOff() }
    }

    private fun plainDismiss() {
        val list = AlarmEngine.ringing(this)
        val usual = Prefs(this).usualRing()
        val name = when {
            list.all { it.source == Alarm.SOURCE_CALENDAR } -> "I read it"
            list.any { Ring.of(it, usual).again > 0 } -> "Done"
            else -> "Dismiss"
        }
        val b = Ui(this, bottom).button(name, true) { turnOff() }
        b.textSize = 20f
        b.layoutParams = (b.layoutParams as LinearLayout.LayoutParams).also {
            it.height = dp(64)
            it.topMargin = dp(20)
        }
    }
}
