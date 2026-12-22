package com.fatherman.calendaralarm

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.DateFormat
import java.util.Date

class AlarmActivity : Activity() {

    private lateinit var root: LinearLayout

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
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

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(Color.parseColor("#1B2440"))
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setPadding(dp(24), dp(72), dp(24), dp(48))
        scroll.addView(
            root,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        setContentView(scroll)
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun render() {
        val list = AlarmEngine.ringing(this)
        if (list.isEmpty()) {
            finish()
            return
        }
        val prefs = Prefs(this)
        root.removeAllViews()

        val header = TextView(this)
        header.text = if (list.size == 1) "Alarm" else list.size.toString() + " alarms"
        header.setTextColor(Color.parseColor("#9FB3E6"))
        header.textSize = 16f
        header.gravity = Gravity.CENTER
        root.addView(header)

        val timeFmt = DateFormat.getTimeInstance(DateFormat.SHORT)
        val dateFmt = DateFormat.getDateInstance(DateFormat.FULL)

        for (r in list.reversed()) {
            val title = TextView(this)
            title.text = r.title
            title.setTextColor(Color.WHITE)
            title.textSize = 30f
            title.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            title.gravity = Gravity.CENTER
            title.setPadding(0, dp(28), 0, dp(6))
            root.addView(title)

            val whenText = if (r.allDay) {
                "All day - " + dateFmt.format(Date(r.eventStart))
            } else {
                dateFmt.format(Date(r.eventStart)) + " at " + timeFmt.format(Date(r.eventStart))
            }
            val sub = TextView(this)
            sub.text = if (r.label.isNotEmpty()) r.label + "\n" + whenText else whenText
            sub.setTextColor(Color.parseColor("#D7E0F7"))
            sub.textSize = 17f
            sub.gravity = Gravity.CENTER
            root.addView(sub)
        }

        val canSnooze = AlarmLogic.canSnooze(list, prefs.maxSnoozes)

        val spacer = View(this)
        root.addView(spacer, LinearLayout.LayoutParams(1, dp(56)))

        if (canSnooze) {
            val snooze = pillButton("Snooze " + prefs.snoozeMinutes + " min", "#3B4F8A", Color.WHITE)
            snooze.setOnClickListener {
                startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_SNOOZE))
            }
            root.addView(snooze, buttonParams())
        }

        val dismiss = pillButton("Dismiss", "#E8EEFF", Color.parseColor("#1B2440"))
        dismiss.setOnClickListener {
            startService(Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_DISMISS))
        }
        root.addView(dismiss, buttonParams())
    }

    private fun buttonParams(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(64)
        )
        lp.topMargin = dp(16)
        return lp
    }

    private fun pillButton(text: String, bg: String, fg: Int): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.textSize = 20f
        b.setTextColor(fg)
        val shape = GradientDrawable()
        shape.cornerRadius = dp(32).toFloat()
        shape.setColor(Color.parseColor(bg))
        b.background = shape
        return b
    }
}
