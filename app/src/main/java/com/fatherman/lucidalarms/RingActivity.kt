package com.fatherman.lucidalarms

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.Date

// Full-screen alarm shown over the lock screen.
class RingActivity : Activity() {
    companion object {
        private const val TEST = "test"

        /** The screen of [kind] ("deild", "wbtb" or "recall") to try out: nothing rings and nothing is changed. */
        fun test(ctx: android.content.Context, kind: String) = ctx.startActivity(Intent(ctx, RingActivity::class.java).putExtra(TEST, kind))
    }

    private var trying = ""

    /** A real alarm that begins while the test is open takes its place. */
    override fun onNewIntent(new: Intent?) {
        super.onNewIntent(new)
        setIntent(new)
        recreate()
    }

    override fun onStop() {
        super.onStop()
        if (trying.isNotEmpty() && !isChangingConfigurations) finish()
    }

    private val tickH = Handler(Looper.getMainLooper())
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // A real one always comes first.
        trying = if (AlarmService.ringing) "" else intent?.getStringExtra(TEST).orEmpty()
        if (trying.isEmpty()) {
            AlarmService.ringScreen = WeakReference(this)
            if (!AlarmService.ringing) { finish(); return }
        }
        val opened = System.currentTimeMillis()
        val kind = if (trying.isEmpty()) AlarmService.curKind else if (trying == "recall") "wbtb" else trying
        val wbtb = kind == "wbtb"
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0F1B3D"))
            setPadding(60, 60, 60, 60)
        }
        val moon = TextView(this).apply { text = "☾"; textSize = 72f; setTextColor(Color.parseColor("#F4E7B0")); gravity = Gravity.CENTER }
        val time = TextView(this).apply {
            text = com.fatherman.calendaralarm.ClockFormat("h:mm a").format(Date())
            textSize = 56f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        }
        val recall = if (trying.isEmpty()) AlarmService.curRecall else trying == "recall"
        val title = when (kind) { "wbtb" -> if (recall) "Note prompt alarm" else "Wake back to bed alarm"; "deild" -> "Dream re-entry alarm"; else -> "Test alarm" }
        val msg = when (kind) {
            "wbtb" -> if (recall) "Tap the button and write your dream." else "Time to wake up. Tap the button when you are awake."
            "deild" -> "Stay still. Go back to sleep."
            else -> "Tap Stop to end it."
        }
        val label = TextView(this).apply { text = title; textSize = 20f; setTextColor(Color.parseColor("#C9D0F0")); gravity = Gravity.CENTER; setPadding(0, 10, 0, 10) }
        val note = TextView(this).apply { text = msg; textSize = 17f; setTextColor(Color.parseColor("#C9D0F0")); gravity = Gravity.CENTER; setPadding(0, 0, 0, 80) }
        val stop = Button(this).apply {
            text = if (wbtb) (if (recall) "I'm awake" else "I'm awake and ready") else "Stop"; textSize = 24f; setTextColor(Color.parseColor("#0F1B3D")); isAllCaps = false
            background = GradientDrawable().apply { cornerRadius = 60f; setColor(Color.parseColor("#8A94FF")) }
            setPadding(0, 40, 0, 40)
            setOnClickListener { if (trying.isNotEmpty()) finish() else if (wbtb) turnOff() else { stopRing(null); finish() } }
        }
        col.addView(moon); col.addView(time); col.addView(label)
        // it can ring for many minutes, so the clock goes on
        val clock = object : Runnable {
            override fun run() {
                time.text = com.fatherman.calendaralarm.ClockFormat("h:mm a").format(Date())
                tickH.postDelayed(this, 1000)
            }
        }
        tickH.post(clock)
        if (wbtb) {
            // how long it has been ringing, and how much of that was the fade in
            val rt = TextView(this).apply { textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, 6, 0, 0) }
            val rr = TextView(this).apply { textSize = 12f; setTextColor(Color.parseColor("#9AA3D6")); gravity = Gravity.CENTER; setPadding(0, 2, 0, 14) }
            col.addView(rt); col.addView(rr)
            fun m(ms: Long): String { val s = ms / 1000; return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0') }
            val tick = object : Runnable {
                override fun run() {
                    val st = if (trying.isEmpty()) AlarmService.ringStats() else (System.currentTimeMillis() - opened).let { longArrayOf(it, minOf(it, 30_000L)) }
                    rt.text = "Ringing for " + m(st[0])
                    rr.text = if (trying.isNotEmpty() || AlarmService.riseSec > 0) m(st[1]) + " of that was the fade in (still getting louder)" else "No fade in: full volume from the start"
                    tickH.postDelayed(this, 1000)
                }
            }
            tickH.post(tick)
        }
        col.addView(note)
        col.addView(stop, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        if (trying.isEmpty()) setContentView(col) else {
            com.fatherman.calendaralarm.Theme.load(this)
            val whole = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            com.fatherman.calendaralarm.testStrip(this, whole)
            whole.addView(col, LinearLayout.LayoutParams(-1, 0, 1f))
            setContentView(whole)
        }
    }

    private fun stopRing(how: String?) {
        val i = Intent(this, AlarmService::class.java).setAction(AlarmService.ACTION_STOP)
        if (how != null) i.putExtra("how", how)
        startService(i)
    }

    // WBTB: stop the sound now, then open the app (after unlocking) so the awake screen shows
    private fun turnOff() {
        if (AlarmService.ringScreen?.get() === this) AlarmService.ringScreen = null
        stopRing("turnoff")
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        if (Build.VERSION.SDK_INT >= 26 && km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { openApp() }
                override fun onDismissCancelled() { finish() }
                override fun onDismissError() { finish() }
            })
        } else openApp()
    }

    private fun openApp() {
        try { startActivity(LucidTab.intent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
        finish()
    }

    override fun onDestroy() {
        tickH.removeCallbacksAndMessages(null)
        if (AlarmService.ringScreen?.get() === this) AlarmService.ringScreen = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { /* back does not dismiss a ringing alarm */ if (trying.isNotEmpty()) finish() }
}
