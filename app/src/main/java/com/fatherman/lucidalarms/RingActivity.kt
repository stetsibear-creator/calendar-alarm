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
import com.fatherman.calendaralarm.Fonts
import com.fatherman.calendaralarm.Hex
import com.fatherman.calendaralarm.Theme
import com.fatherman.calendaralarm.Ui
import com.fatherman.calendaralarm.pressable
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
        val recall = if (trying.isEmpty()) AlarmService.curRecall else trying == "recall"
        val title = when (kind) { "wbtb" -> if (recall) "Note prompt alarm" else "Wake back to bed alarm"; "deild" -> "Dream re-entry alarm"; else -> "Test alarm" }
        val msg = when (kind) {
            "wbtb" -> if (recall) "Tap the button and write your dream." else "Time to wake up. Tap the button when you are awake."
            "deild" -> "Stay still. Go back to sleep."
            else -> "Tap Stop to end it."
        }
        val button = if (wbtb) (if (recall) "I'm awake" else "I'm awake and ready") else "Stop"
        // The look he picked, like Clock's own ringing screen; should any of it fail, the plain one, which always works.
        try { styled(title, msg, button, wbtb, opened) } catch (e: Throwable) {
            tickH.removeCallbacksAndMessages(null)
            NightService.err(this, "ringlook", Exception(e))
            plain(title, msg, button, wbtb, opened)
        }
    }

    private fun press(wbtb: Boolean) {
        if (trying.isNotEmpty()) finish() else if (wbtb) turnOff() else { stopRing(null); finish() }
    }

    /** Keeps the clock and, where they are shown, how long it has rung going. */
    private fun run(time: TextView, date: TextView?, rings: TextView?, risen: TextView?, opened: Long) {
        fun put(t: TextView?, words: String) { if (t != null && t.text.toString() != words) t.text = words }
        fun m(ms: Long): String { val s = ms / 1000; return (s / 60).toString() + ":" + (s % 60).toString().padStart(2, '0') }
        val tick = object : Runnable {
            override fun run() {
                put(time, com.fatherman.calendaralarm.ClockFormat("h:mm a").format(Date()))
                put(date, java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()).format(Date()))
                if (rings != null) {
                    val st = if (trying.isEmpty()) AlarmService.ringStats() else (System.currentTimeMillis() - opened).let { longArrayOf(it, minOf(it, 30_000L)) }
                    put(rings, "Ringing for " + m(st[0]))
                    put(risen, if (trying.isNotEmpty() || AlarmService.riseSec > 0) m(st[1]) + " of that was the fade in" else "No fade in: full volume from the start")
                }
                tickH.postDelayed(this, 1000)
            }
        }
        tick.run()
    }

    private fun styled(title: String, msg: String, button: String, wbtb: Boolean, opened: Long) {
        Theme.load(this)
        window.setBackgroundDrawable(Theme.background(resources.displayMetrics.density))
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true
        if (trying.isNotEmpty()) com.fatherman.calendaralarm.testStrip(this, root)
        val out = Ui(this, root, Theme.alarmTop)
        fun dp(v: Int) = out.dp(v)
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = out.rounded(Theme.surface, 28).apply { setStroke(dp(3), Theme.thickLine) }
        panel.setPadding(dp(16), dp(16), dp(16), dp(20))
        root.addView(panel, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(dp(16), dp(20), dp(16), 0) })
        val ui = Ui(this, panel, Theme.surface)
        fun line(words: String, size: Float, color: Int, bold: Boolean = false) = ui.text(words, color, size, bold).also {
            it.gravity = Gravity.CENTER
            it.includeFontPadding = false
        }
        line("\u263E", 34f, Theme.dim)
        val time = line("", 62f, Theme.text)
        time.maxLines = 1
        time.fontFeatureSettings = Fonts.figures
        val date = line("", 22f, Theme.text)
        val rings = if (wbtb) line("", 15f, Theme.dim) else null
        val risen = if (wbtb) line("", 13f, Theme.dim) else null
        line(title, 30f, Theme.text, true).setPadding(0, dp(12), 0, dp(4))
        line(msg, 17f, Theme.text)
        root.addView(android.view.View(this), LinearLayout.LayoutParams(-1, 0, 1f))
        val b = out.button(button, true) { press(wbtb) }
        b.textSize = 26f
        b.typeface = Fonts.bold
        b.maxLines = 2
        b.background = pressable(out.rounded(Theme.go, 28, Hex.POINTED).also { it.setStroke(dp(3), Theme.blend(Theme.onGo, Theme.go, 0.55f)) }, Theme.onGo)
        b.layoutParams = LinearLayout.LayoutParams(-1, dp(96)).also { it.setMargins(dp(16), dp(12), dp(16), dp(20)) }
        run(time, date, rings, risen, opened)
        setContentView(root)
        Fonts.keep(root)
    }

    private fun plain(title: String, msg: String, button: String, wbtb: Boolean, opened: Long) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0F1B3D"))
            setPadding(60, 60, 60, 60)
        }
        fun line(words: String, size: Float) = TextView(this).apply { text = words; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, 8, 0, 8); col.addView(this) }
        val time = line("", 56f)
        line(title, 20f)
        val rings = if (wbtb) line("", 20f) else null
        line(msg, 17f)
        col.addView(Button(this).apply {
            text = button; textSize = 24f; setTextColor(Color.parseColor("#0F1B3D")); isAllCaps = false
            background = GradientDrawable().apply { cornerRadius = 60f; setColor(Color.parseColor("#8A94FF")) }
            setPadding(0, 40, 0, 40)
            setOnClickListener { press(wbtb) }
        }, LinearLayout.LayoutParams(-1, -2))
        run(time, null, rings, null, opened)
        setContentView(col)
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
