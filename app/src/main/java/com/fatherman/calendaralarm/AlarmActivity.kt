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
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The ringing alarm. It fills the whole screen: title and time, then the puzzle, with the buttons at the bottom. */
class AlarmActivity : Activity() {

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        try {
            Fonts.size(this, base)
        } catch (_: Throwable) {
        }
    }

    companion object {
        /** Minutes of ringing after which "Went off ... ago" turns red. */
        private const val LONG_AGO = 3

        /** True while this screen is the one being looked at. */
        @Volatile
        var visible = false
            private set

        private const val EXTRA_PREVIEW = "preview"
        private const val EXTRA_TEST = "test"

        private fun kept(ctx: Context) = Storage.ctx(ctx).getSharedPreferences("alarm_screen", Context.MODE_PRIVATE)
        private fun ringingNow(ctx: Context) = AlarmEngine.ringing(ctx).joinToString { it.id + "|" + it.ringingSince }

        /** The app is about to end because of an error. With this screen up it may be the cause: next time this ringing gets the plain one. */
        @android.annotation.SuppressLint("ApplySharedPref")
        fun crashed(ctx: Context) {
            if (visible) kept(ctx).edit().putString("plain", ringingNow(ctx)).commit()
        }
        private var shownSample: Alarm? = null

        /** The ringing screen as [a] would fill it, without sound, vibration, flashlight or lights. */
        fun preview(context: Context, a: Alarm) {
            shownSample = a
            context.startActivity(Intent(context, AlarmActivity::class.java).putExtra(EXTRA_PREVIEW, true))
        }

        /** The same to try out: every button does what it would, except that nothing is set, saved or turned off. */
        fun test(context: Context, a: Alarm) {
            shownSample = a
            context.startActivity(Intent(context, AlarmActivity::class.java).putExtra(EXTRA_PREVIEW, true).putExtra(EXTRA_TEST, true))
        }

        /** For an alarm that is still being set up: [minutes] is its time of day. */
        fun preview(context: Context, title: String, minutes: Int, puzzle: String, read: List<String>, ring: Ring) {
            val at = Planner.nextClock(System.currentTimeMillis(), minutes)
            preview(context, Alarm("preview", Alarm.SOURCE_REMINDER, title, "", at, at, puzzle = puzzle, read = read, ring = ring))
        }
    }

    /** MAIN shows Dismiss, PUZZLE the puzzle behind it, SOLVED what is left to choose afterwards. */
    private enum class Stage { MAIN, PUZZLE, SOLVED }

    private var stage = Stage.MAIN
    /** A broken puzzle must never leave an alarm that cannot be turned off. */
    private var broken = false
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var top: LinearLayout
    private lateinit var middle: LinearLayout
    /** The height there is between the header and the buttons. */
    private var left = 0
    private lateinit var bottom: LinearLayout
    private var quietBox: CheckBox? = null
    private var noteButton: Button? = null
    /** How long the button under the notes keeps it quiet. */
    private var noteSeconds = 30

    /** One of the notes on the screen has the quiet button. */
    private var hushes = false
    /** Set while this only shows what the screen would look like: nothing sounds, and every way out just closes it. */
    private var sample: Alarm? = null
    private var sampleUntil = 0L
    /** The sample can be used like a real one, puzzles too, with a strip at the top that a real one does not have. */
    private var trying = false
    private var strip: LinearLayout? = null
    private var sampleQuiet = 0L
    private var sampleTwoAt = 0L
    /** The card with the notes: as tall as there is room for, and scrolling inside itself past that. */
    private var noteCard: Capped? = null
    private var noteScroll: ScrollView? = null
    /** The large time and title, and the one-line form used when there is no room for them. */
    private var bigHead: LinearLayout? = null
    private var smallHead: LinearLayout? = null

    private class Capped(context: Context) : FrameLayout(context) {
        var cap = Int.MAX_VALUE
        /** What scrolls inside, and the color of the mark that says where in it he is. */
        var of: ScrollView? = null
        var ink = 0
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)

        /** A thin track down the right margin with a piece on it: how much of the notes shows, and from where. It takes no room. */
        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            super.dispatchDraw(canvas)
            val view = of ?: return
            val all = view.getChildAt(0)?.height ?: return
            val seen = view.height
            if (seen <= 0 || all <= seen) return
            val d = resources.displayMetrics.density
            val w = 4 * d
            val left = width - 10 * d
            val from = view.top + 4 * d
            val h = seen - 8 * d
            paint.color = (ink and 0x00FFFFFF) or 0x38000000
            canvas.drawRoundRect(left, from, left + w, from + h, w / 2, w / 2, paint)
            val piece = maxOf(h * seen / all, w * 6)
            val top = from + (h - piece) * (view.scrollY.toFloat() / (all - seen)).coerceIn(0f, 1f)
            paint.color = (ink and 0x00FFFFFF) or (0xD0 shl 24)
            canvas.drawRoundRect(left, top, left + w, top + piece, w / 2, w / 2, paint)
        }
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            super.onMeasure(widthSpec, heightSpec)
            if (measuredHeight > cap) super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.EXACTLY))
        }
    }
    private var shownPuzzle: String? = null
    /** One puzzle of one ringing alarm, with that alarm's own reminders for the typing one. */
    private data class Task(val spec: String, val lines: List<String>)

    /** What has been solved for this ringing, and what is being solved. */
    private val done = ArrayList<Task>()
    private var current: Task? = null

    /** Everything the alarms in [list] ask for, the oldest alarm's first. */
    private fun tasks(list: List<Alarm>): List<Task> = list.sortedBy { it.ringingSince }.flatMap { a ->
        val lines = Reminders.forAlarms(this, listOf(a))
        Puzzles.steps(Puzzles.join(AlarmEngine.puzzles(this, a)), lines.isNotEmpty()).map { Task(it, if (Puzzles.type(it) == Puzzles.TYPE) lines else emptyList()) }
    }

    /** What of [all] is still to be solved. Two alarms with the same puzzle ask for it twice. */
    private fun open(all: List<Task>): List<Task> = all.toMutableList().also { left -> for (t in done) left.remove(t) }

    /** Draws again when a code no longer has to be scanned. */
    private val placeOver = Runnable { render() }
    private var shownIds: Array<String> = emptyArray()
    private var puzzleViews: PuzzleViews? = null
    private var middleBack = 0
    /** The typing puzzle's button at the very bottom: what it says, whether it works yet, what it does. */
    private var finishState: Triple<String, Boolean, () -> Unit>? = null
    private var finishButton: Button? = null

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            render()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sample = if (intent.getBooleanExtra(EXTRA_PREVIEW, false)) shownSample else null
        startTrying(intent)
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
        val before = kept(this).getString("plain", "") ?: ""
        if (sample == null && before.isNotEmpty() && before == ringingNow(this)) return plain("it ended the app before")
        try {
            build()
        } catch (t: Throwable) {
            plain(t.javaClass.simpleName + ": " + t.message)
        }
    }

    private fun startTrying(intent: Intent?) {
        trying = sample != null && intent?.getBooleanExtra(EXTRA_TEST, false) == true
        val after = sample?.ring?.takeIf { it.stepTwo != null }?.twoAfter ?: 0
        sampleTwoAt = if (trying && after > 0) System.currentTimeMillis() + after * 1000L else 0L
    }

    /** Above the screen while it is only tried out: that it is a test, the way past a puzzle, and the way out. */
    private fun drawStrip() {
        val s = strip ?: return
        s.removeAllViews()
        s.visibility = if (trying && sample != null) android.view.View.VISIBLE else android.view.View.GONE
        if (s.visibility != android.view.View.VISIBLE) return
        val orange = 0xFFF2993A.toInt()
        val ui = Ui(this, s, orange)
        s.setBackgroundColor(orange)
        s.gravity = Gravity.CENTER_VERTICAL
        s.setPadding(dp(14), dp(4), dp(8), dp(4))
        val t = ui.label2("TEST: this orange bar is not on the real screen", 13f, Color.BLACK)
        t.typeface = Fonts.bold
        t.maxLines = 2
        s.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        fun small(name: String, run: () -> Unit) {
            val b = ui.plainButton(name, false)
            b.textSize = 14f
            b.maxLines = 1
            b.minWidth = 0
            b.minimumWidth = 0
            b.minHeight = dp(40)
            b.minimumHeight = dp(40)
            b.setPadding(dp(14), 0, dp(14), 0)
            b.setOnClickListener { run() }
            s.addView(b, LinearLayout.LayoutParams(-2, dp(40)).also { it.marginStart = dp(8) })
        }
        if (stage == Stage.PUZZLE) small("Skip puzzle") { current?.let { solvedOne(it) } }
        small("Exit") { finish() }
    }

    /** Set once the screen could not be drawn: from then on it is only words and buttons, which always work. */
    private var plain = false

    /** An alarm must never be left ringing without a way to turn it off, so here no puzzle is asked for either. */
    private fun plain(why: String) {
        if (sample != null) return finish()
        if (!plain) AlarmLog.add(this, "Alarm screen failed, the plain one is used: $why")
        plain = true
        try {
            stopPuzzle()
        } catch (_: Throwable) {
        }
        val list = AlarmEngine.ringing(this)
        if (list.isEmpty()) return finish()
        shownIds = list.map { it.id }.toTypedArray()
        val d = resources.displayMetrics.density
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        col.setBackgroundColor(Color.BLACK)
        col.setPadding((24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt(), (24 * d).toInt())
        val words = android.widget.TextView(this)
        words.text = list.joinToString(" + ") { it.title }
        words.textSize = 32f
        words.setTextColor(Color.WHITE)
        words.gravity = Gravity.CENTER
        col.addView(words, LinearLayout.LayoutParams(-1, 0, 1f))
        fun button(name: String, run: () -> Unit) {
            val b = Button(this)
            b.text = name
            b.isAllCaps = false
            b.textSize = 26f
            b.setOnClickListener { run() }
            col.addView(b, LinearLayout.LayoutParams(-1, (96 * d).toInt()))
        }
        Prefs(this).usualRing().let { usual -> AlarmLogic.snoozeMinutes(AlarmLogic.snoozable(list, usual), usual) }.let {
            if (it > 0) button("Snooze " + spanText(it)) { send(AlarmService.ACTION_SNOOZE) }
        }
        button("Dismiss") { send(AlarmService.ACTION_DISMISS, solved = true) }
        setContentView(col)
    }

    private fun build() {
        Theme.load(this)
        middleBack = Theme.blend(Theme.alarmTop, Theme.alarmBottom, 0.5f)
        window.setBackgroundDrawable(Theme.background(resources.displayMetrics.density))

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        top = LinearLayout(this)
        middle = LinearLayout(this)
        bottom = LinearLayout(this)
        for (part in listOf(top, middle, bottom)) part.orientation = LinearLayout.VERTICAL
        top.setPadding(dp(20), dp(12), dp(20), 0)
        middle.setPadding(dp(20), dp(8), dp(20), dp(4))
        bottom.setPadding(dp(20), 0, dp(20), dp(14))
        // The middle takes all the room left over and centers what is in it.
        middle.gravity = Gravity.CENTER
        val scroll = ScrollView(this)
        scroll.softEdges()
        scroll.isFillViewport = true
        // Only this part can scroll, so a long title or large phone text can never push Dismiss off the screen. It stays still
        // as long as the notes card can give up enough room.
        val upper = object : LinearLayout(this) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                measureChildWithMargins(this@AlarmActivity.top, widthSpec, 0, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), 0)
                val room = MeasureSpec.getSize(heightSpec)
                this@AlarmActivity.left = room - this@AlarmActivity.top.measuredHeight
                if (this@AlarmActivity.stage != Stage.PUZZLE && room > 0) fit(widthSpec, room)
                // The card of the reminders takes what the keyboard leaves.
                else if (this@AlarmActivity.stage == Stage.PUZZLE && puzzleViews?.anew() == true) this@AlarmActivity.middle.forceLayout()
                super.onMeasure(widthSpec, heightSpec)
            }
        }
        upper.orientation = LinearLayout.VERTICAL

        upper.addView(top)
        upper.addView(middle, LinearLayout.LayoutParams(-1, -2, 1f))
        scroll.addView(upper, FrameLayout.LayoutParams(-1, -2))
        strip = LinearLayout(this).also { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(bottom)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            // Where the bottom bar stays, the background goes on under it.
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
            window.isNavigationBarContrastEnforced = false
            root.setOnApplyWindowInsetsListener { v, i ->
                val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
                WindowInsets.CONSUMED
            }
        } else {
            root.fitsSystemWindows = true
        }
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.also {
            it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        setContentView(root)
        Fonts.keep(root)
        hideBars()
        render()
    }

    /**
     * Keeps everything above the buttons on one screen: first the notes card gets shorter (it scrolls inside), and if that is
     * not enough the time and title shrink to one line.
     */
    private fun fit(widthSpec: Int, room: Int) {
        val free = android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
        val card = noteCard
        fun measure(): Int {
            var tall = 0
            for (part in listOfNotNull(card, top, middle)) part.forceLayout()
            for (part in listOf(top, middle)) {
                part.measure(android.view.ViewGroup.getChildMeasureSpec(widthSpec, 0, -1), free)
                tall += part.measuredHeight
            }
            return tall - room
        }
        card?.cap = Int.MAX_VALUE
        card?.minimumHeight = 0
        // The notes card grows into whatever room is left over.
        fun fill(over: Int) {
            if (over < 0 && card != null) card.minimumHeight = card.measuredHeight - over
        }
        bigHead?.visibility = android.view.View.VISIBLE
        smallHead?.visibility = android.view.View.GONE
        var over = measure()
        if (over <= 0) return fill(over)
        if (over > (card?.let { it.measuredHeight - dp(110) } ?: 0) && smallHead != null) {
            bigHead?.visibility = android.view.View.GONE
            smallHead?.visibility = android.view.View.VISIBLE
            over = measure()
        }
        fill(over)
        if (over > 0 && card != null) {
            card.cap = maxOf(dp(110), card.measuredHeight - over)
            card.forceLayout()
            middle.forceLayout()
        }
    }

    /**
     * Android covers the first screen that hides everything with "Viewing full screen", which has to be closed before
     * anything under it can be tapped. A ringing alarm must not get that, so until he has closed it once somewhere the bottom bar stays.
     */
    private fun explained(): Boolean = try {
        android.provider.Settings.Secure.getString(contentResolver, "immersive_mode_confirmations") == "confirmed"
    } catch (_: Throwable) {
        false
    }

    /** The phone's own top row goes too: its flashlight sign would jump in and out with every flash. */
    private fun hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(if (explained()) WindowInsets.Type.systemBars() else WindowInsets.Type.statusBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !plain) hideBars()
    }

    override fun onStart() {
        super.onStart()
        if (sample == null) visible = true
        val filter = IntentFilter(AlarmService.ACTION_UPDATE)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(updateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(updateReceiver, filter)
        }
        if (sample == null) AlarmService.screenShown()
        render()
    }

    override fun onDestroy() {
        stopPuzzle()
        asking?.dismiss()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onStop() {
        visible = false
        try {
            unregisterReceiver(updateReceiver)
        } catch (_: Throwable) {
        }
        super.onStop()
        // A preview left behind does not stay around.
        if (sample != null && !isChangingConfigurations) finish()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        sample = if (intent?.getBooleanExtra(EXTRA_PREVIEW, false) == true) shownSample else null
        startTrying(intent)
        if (sample == null) {
            visible = true
            AlarmService.screenShown()
        }
        render()
    }

    /** Back must not hide a ringing alarm. */
    @Deprecated("Deprecated in Java")
    @android.annotation.SuppressLint("MissingSuperCall")
    override fun onBackPressed() {
        if (sample != null) finish()
    }

    /** Volume keys do nothing here, so a sleepy hand cannot turn the alarm down. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = if (sample != null) super.dispatchKeyEvent(event) else when (event.keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> true
        else -> super.dispatchKeyEvent(event)
    }

    // ---------- quiet ----------

    /** Off if any ringing alarm has its quiet button switched off. */
    private var mayQuiet = true
    private var lastTouch = 0L

    private fun quietLeft() = ((if (sample != null) sampleQuiet else AlarmService.quietUntil) - android.os.SystemClock.elapsedRealtime() + 999) / 1000

    /** A touch or typing on the puzzle means he is busy with it, so it goes quiet; the checkbox shows for how long. */
    fun touched() {
        // Only while a puzzle is being solved, and never topped up: it starts again once the sound is back.
        if (!mayQuiet || stage != Stage.PUZZLE || quietLeft() > 0) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTouch < 300) return
        lastTouch = now
        if (sample != null) sampleQuiet = now + Prefs(this).quietSeconds * 1000L else AlarmService.quietNow()
        countdown.run()
    }

    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        touched()
        return super.dispatchTouchEvent(event)
    }

    /** Ticks the box while it is quiet and unticks it when the sound comes back. */
    private val countdown = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            val left = quietLeft()
            quietBox?.let {
                it.isChecked = left > 0
                it.isEnabled = left <= 0
                it.text = "Quiet for " + (if (left > 0) left else Prefs(this@AlarmActivity).quietSeconds) + " seconds"
            }
            val until = if (sample != null) sampleUntil else AlarmService.noteUntil
            val note = (until - android.os.SystemClock.elapsedRealtime() + 999) / 1000
            noteButton?.text = "Quiet\n" + Notes.length(if (note > 0) note.toInt() else noteSeconds)
            if (left > 0 || note > 0) handler.postDelayed(this, 250L)
        }
    }

    // ---------- actions ----------

    private fun send(action: String, minutes: Int = 0, solved: Boolean = false, askAgain: Boolean = false) {
        if (sample != null) {
            if (trying) android.widget.Toast.makeText(
                this, "Test: " + if (action == AlarmService.ACTION_SNOOZE) "it would ring again in " + spanText(minutes.takeIf { it > 0 } ?: 5) else if (askAgain) "it would ask again later" else "it would be off now",
                android.widget.Toast.LENGTH_LONG
            ).show()
            return finish()
        }
        startService(
            Intent(this, AlarmService::class.java).setAction(action).putExtra(AlarmService.EXTRA_SOLVED, solved)
                .putExtra(AlarmService.EXTRA_SHOWN, shownIds).putExtra(AlarmService.EXTRA_MINUTES, minutes)
                .putExtra(AlarmService.EXTRA_ASK_AGAIN, askAgain)
        )
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun turnOff(askAgain: Boolean = false) {
        // If another alarm is still ringing afterwards, it starts over with its own puzzle.
        shownPuzzle = null
        send(AlarmService.ACTION_DISMISS, solved = true, askAgain = askAgain)
    }

    private fun stopPuzzle() {
        puzzleViews?.stop()
        puzzleViews = null
        finishState = null
        finishButton?.let { (it.parent as? android.view.ViewGroup)?.removeView(it) }
        finishButton = null
    }

    // ---------- drawing ----------

    private fun render() {
        if (plain) return plain("")
        try {
            draw()
        } catch (t: Throwable) {
            plain(t.javaClass.simpleName + ": " + t.message)
        }
    }

    private fun draw() {
        val ringing = AlarmEngine.ringing(this)
        // A real alarm always wins over a preview.
        if (ringing.isNotEmpty()) sample = null
        val list = sample?.let { listOf(it) } ?: ringing
        if (list.isEmpty()) {
            stopPuzzle()
            finish()
            return
        }
        val ids = list.map { it.id }.toTypedArray()
        // Another alarm starts as its kind does.
        if (!ids.contentEquals(shownIds)) {
            later = null
            unpick()
        }
        val same = ids.any { it in shownIds }
        shownIds = ids
        val all = tasks(list)
        val asksTomorrow = list.any { it.role == Planner.TOMORROW }
        val wanted = all.toString() + "|" + asksTomorrow
        if (shownPuzzle == null || !same) {
            stage = Stage.MAIN
            broken = false
            done.clear()
            current = null
            stopPuzzle()
        } else if (wanted != shownPuzzle) {
            // Another alarm joined, one was put off, or a code need not be scanned any more: what is solved stays solved.
            broken = false
            val still = all.toMutableList()
            done.retainAll { still.remove(it) }
            val left = open(all)
            if (stage == Stage.SOLVED && left.isNotEmpty()) stage = Stage.MAIN
            if (stage == Stage.PUZZLE && current !in left) {
                stopPuzzle()
                current = null
                if (left.isEmpty()) stage = Stage.MAIN
            }
        }
        shownPuzzle = wanted
        val locked = !broken && stage != Stage.SOLVED && open(all).isNotEmpty()
        handler.removeCallbacks(placeOver)
        val now = System.currentTimeMillis()
        val minutes = Prefs(this).placeMinutes
        list.mapNotNull { AlarmLogic.placeEnds(it, minutes) }.filter { it > now }.minOrNull()?.let { handler.postDelayed(placeOver, it - now + 200L) }
        header(list)
        drawStrip()
        if (sample != null && !trying) Ui(this, top, Theme.alarmTop).text("Preview \u00B7 Back or Dismiss closes it", Theme.ink(Theme.alarmTop), 14f).gravity = Gravity.CENTER
        if (stage == Stage.PUZZLE) {
            noteCard = null
            noteScroll = null
            if (puzzleViews == null) puzzle(list)
            drawStrip()
            // It broke or was solved while being built, and that already drew the screen again.
            if (stage != Stage.PUZZLE) return
        } else {
            middle.removeAllViews()
            notes(list)
            times(list)
        }
        footer(list, locked, asksTomorrow)
        Fonts.dress(window.decorView)
    }

    /** The notes he marked as read, by [notesKey]; ringing again asks again. */
    private var notesRead = ""

    /** Which notes are up, for which ringing; "" with none. */
    private fun notesKey(list: List<Alarm>): String {
        val usual = Prefs(this).usualRing()
        val written = list.mapNotNull { a -> Ring.of(a, usual).takeIf { it.notesOn && it.notes.isNotBlank() }?.let { a.id + a.ringingSince + it.notes } }
        return written.joinToString("\n")
    }

    private fun unread(list: List<Alarm>): Boolean = notesKey(list).let { it.isNotEmpty() && it != notesRead }

    /** The notes of what rings, and under them on the left the button for 30 seconds of quiet. */
    private fun notes(list: List<Alarm>) {
        noteButton = null
        // Drawn again, it stays where he had scrolled to.
        val at = noteScroll?.scrollY ?: 0
        noteScroll = null
        noteCard = null
        hushes = false
        val usual = Prefs(this).usualRing()
        val written = list.map { Ring.of(it, usual) }.filter { it.notesOn && it.notes.isNotBlank() }
        if (written.isEmpty()) return
        val standard = usualNoteSeconds(Prefs(this))
        noteSeconds = written.filter { it.notesHush }.maxOfOrNull { Notes.seconds(it.notesSec, standard) } ?: Notes.seconds(0, standard)
        val box = Capped(this)
        box.background = Ui(this, middle).rounded(Theme.surface, 20).apply { setStroke(dp(3), Theme.thickLine) }
        box.setPadding(dp(3), dp(6), dp(3), dp(3))
        middle.addView(box, LinearLayout.LayoutParams(-1, -2))
        val words = LinearLayout(this)
        words.orientation = LinearLayout.VERTICAL
        words.setPadding(dp(13), dp(4), dp(14), dp(4))
        written.map { it.notes.trim() to it.notesSize }.distinct().forEachIndexed { i, (note, size) ->
            val t = Ui(this, words, Theme.surface).text(Rich.clean(note), Theme.text, size.toFloat())
            t.styled(note)
            if (i > 0) t.setPadding(t.paddingLeft, dp(14), t.paddingRight, t.paddingBottom)
        }
        val scroll = ScrollView(this)
        // Words fade only where more of them go on past the edge.
        scroll.softEdges()
        scroll.setFadingEdgeLength(dp(24))
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(words, FrameLayout.LayoutParams(-1, -2))
        // The words stop above the row at the bottom.
        box.addView(scroll, FrameLayout.LayoutParams(-1, -2).also { it.bottomMargin = dp(42) })
        box.of = scroll
        box.ink = Theme.ink(Theme.surface)
        // Shown while there are more words under what can be seen, on one line with "Mark as read".
        val more = android.widget.TextView(this)
        more.text = "\u25bc  More below"
        more.textSize = 14f
        more.typeface = Fonts.bold
        more.setTextColor(Theme.ink(Theme.surface))
        more.gravity = Gravity.CENTER
        more.maxLines = 1
        more.visibility = android.view.View.INVISIBLE
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(more, LinearLayout.LayoutParams(0, -1, 1f))
        box.addView(row, FrameLayout.LayoutParams(-1, dp(36), Gravity.BOTTOM).also { it.setMargins(dp(8), 0, dp(8), dp(3)) })
        val key = notesKey(list)
        val ui = Ui(this, middle, Theme.surface)
        val unread = key != notesRead
        val mark = ui.plainButton(if (unread) "Mark as read" else "Read \u2713", false)
        mark.textSize = 14f
        mark.minWidth = 0
        mark.minimumWidth = 0
        mark.minHeight = dp(34)
        mark.minimumHeight = dp(34)
        mark.setPadding(dp(16), 0, dp(16), 0)
        if (unread) ui.twice(mark, "Tap again") {
            notesRead = key
            render()
        } else {
            mark.isEnabled = false
            mark.setTextColor(Theme.fit(Theme.good, Theme.raised))
        }
        // Clear of the card's cut corner.
        row.addView(mark, LinearLayout.LayoutParams(-2, dp(34)).also { it.marginEnd = dp(16) })
        fun mark() {
            more.visibility = if (scroll.canScrollVertically(1)) android.view.View.VISIBLE else android.view.View.INVISIBLE
            box.invalidate()
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> mark() }
        var placed = false
        scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (!placed) scroll.scrollTo(0, at)
            placed = true
            mark()
        }
        // Where the whole screen has to scroll too, a finger on the notes moves the notes.
        scroll.setOnTouchListener { v, _ ->
            if (v.canScrollVertically(1) || v.canScrollVertically(-1)) v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }
        noteScroll = scroll
        noteCard = box
        hushes = written.any { it.notesHush }
    }

    /**
     * The round quiet button of the notes, at the left of the last button under the screen, which gets narrower
     * for it. With no last button it stands there alone.
     */
    private fun besideQuiet(last: Button?) {
        if (!hushes) return
        val ui = Ui(this, bottom, Theme.alarmBottom)
        val b = ui.plainButton("", false)
        val ink = Theme.ink(Theme.raised)
        val round = android.graphics.drawable.GradientDrawable()
        round.shape = android.graphics.drawable.GradientDrawable.OVAL
        round.setColor(Theme.raised)
        round.setStroke(dp(3), Theme.blend(ink, Theme.raised, 0.55f))
        b.background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(ink and 0x44FFFFFF), round, null
        )
        b.textSize = 13f
        b.typeface = Fonts.bold
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        b.setPadding(0, 0, 0, 0)
        b.setOnClickListener {
            // In a preview only the number counts down.
            if (sample != null) sampleUntil = android.os.SystemClock.elapsedRealtime() + noteSeconds * 1000L
            else AlarmService.noteQuiet(noteSeconds)
            countdown.run()
        }
        val row = LinearLayout(this)
        row.gravity = Gravity.CENTER_VERTICAL
        val at = if (last != null) bottom.indexOfChild(last) else bottom.childCount
        row.addView(b, LinearLayout.LayoutParams(dp(76), dp(76)).also { it.marginEnd = dp(10) })
        if (last != null) {
            val height = last.layoutParams.height
            bottom.removeView(last)
            last.maxLines = 2
            val room = resources.displayMetrics.widthPixels - dp(40) - dp(86) - last.paddingLeft - last.paddingRight
            val need = last.paint.measureText(last.text.toString())
            if (need > room) last.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, last.textSize * maxOf(room / need, 0.7f))
            row.addView(last, LinearLayout.LayoutParams(0, height, 1f))
        }
        bottom.addView(row, at, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(12) })
        noteButton = b
        countdown.run()
    }

    /** The times to snooze for are shown. Until he taps "Snooze", they are for calendar alarms and not for his own. */
    private var later: Boolean? = null

    /** The minutes picked to snooze for, 0 for none, and whether they came from "Custom". Nothing is picked each time it comes up. */
    private var pick = 0
    private var pickOwn = false
    /** What "Custom" was set to on this screen, 0 while it still says so. */
    private var custom = 0
    private var asking: android.app.Dialog? = null

    private fun unpick() {
        pick = 0
        pickOwn = false
        custom = 0
        asking?.dismiss()
        asking = null
    }

    /** Whether the times are open, for the alarms that can be snoozed; null if none lets him pick. */
    private fun timesOpen(can: List<Alarm>): Boolean? {
        val usual = Prefs(this).usualRing()
        if (stage != Stage.MAIN || can.none { Ring.of(it, usual).choose }) return null
        return later ?: can.any { it.source == Alarm.SOURCE_CALENDAR }
    }

    /** Five times and "Custom" to snooze for, over the Snooze button. His own and calendar alarms each have their own times. */
    private fun times(list: List<Alarm>) {
        val prefs = Prefs(this)
        val can = AlarmLogic.snoozable(list, prefs.usualRing())
        if (timesOpen(can) != true) return
        // Of several alarms the newest one that lets him pick brings its buttons.
        val from = can.filter { Ring.of(it, prefs.usualRing()).choose }.maxByOrNull { it.ringingSince } ?: return
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = Ui(this, middle).rounded(Theme.surface, 28).apply { setStroke(dp(3), Theme.thickLine) }
        panel.setPadding(dp(14), dp(6), dp(14), dp(14))
        middle.addView(panel, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        val inner = Ui(this, panel, Theme.surface)
        inner.label("SNOOZE FOR").gravity = Gravity.CENTER
        // From the shortest to the longest, then "Custom" if there is one. A tap picks one, the Snooze button does it.
        val all = prefs.snoozeTimes(Ring.of(from, prefs.usualRing()), from.source == Alarm.SOURCE_CALENDAR)
        val buttons = all.filter { it != Ring.ASK }.map { m -> Triple(hoursText(m), !pickOwn && pick == m) {
            pick = if (!pickOwn && pick == m) 0 else m
            pickOwn = false
            render()
        } } + (if (Ring.ASK in all) listOf(Triple(if (custom > 0) spanText(custom) else CUSTOM, pickOwn) { askCustom() }) else emptyList())
        for (three in buttons.chunked(3)) {
            val r = LinearLayout(this)
            for ((words, on, tap) in three) {
                val t = inner.plainButton(words, false)
                t.maxLines = 1
                val room = (resources.displayMetrics.widthPixels - dp(40 + 28 + 16)) / 3 - t.paddingLeft - t.paddingRight
                val need = t.paint.measureText(words)
                if (need > room) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.textSize * room / need)
                if (on) {
                    t.background = pressable(inner.outlined(Theme.accent, 16, style = Hex.POINTED), Theme.onAccent)
                    t.setTextColor(Theme.onAccent)
                }
                t.isSelected = on
                t.setOnClickListener { tap() }
                r.addView(t, LinearLayout.LayoutParams(0, -2, 1f).also { if (r.childCount > 0) it.marginStart = dp(8) })
            }
            panel.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
        }
    }

    /** Days, hours and minutes on wheels; confirmed, they stand on the button and are picked. */
    private fun askCustom() {
        asking = Ui(this, LinearLayout(this), Theme.accent).askDays("Snooze for", if (custom > 0) custom else 60) {
            custom = it
            pick = it
            pickOwn = true
            render()
        }
    }

    /** The moment [at], when it went off. It stands still: how long ago that was is under it. */
    private fun clock(at: Long, format: String, size: Float, light: Boolean): TextView {
        val t = TextView(this)
        t.text = ClockFormat(format).format(Date(at))
        t.textSize = size
        t.gravity = Gravity.CENTER
        t.includeFontPadding = false
        t.setTextColor(Theme.ink(Theme.surface))
        t.typeface = if (light) Fonts.light else Fonts.regular
        t.fontFeatureSettings = Fonts.figures
        return t
    }

    /** "Went off 2 min ago", counted on by itself; red and bold once it is more than [LONG_AGO] minutes. */
    private fun agoLine(into: LinearLayout, at: Long, gap: Int = dp(4)): TextView {
        val t = TextView(this)
        t.textSize = 13f
        t.gravity = Gravity.CENTER
        t.includeFontPadding = false
        val tick = object : Runnable {
            private var first = true
            override fun run() {
                // What is drawn anew starts its own.
                if (!first && !t.isAttachedToWindow) return
                first = false
                val now = System.currentTimeMillis()
                val since = if (sample != null && !trying) 0L else maxOf(now - at, 0L)
                val minutes = since / 60_000L
                val long = minutes > LONG_AGO
                val ago = "Went off $minutes min ago"
                val step = stepWords()
                t.text = if (step.isEmpty()) ago else android.text.SpannableString("$ago  \u00B7  $step").also {
                    // The countdown to step two stays plain and readable beside a red "long ago".
                    it.setSpan(android.text.style.ForegroundColorSpan(Theme.ink(Theme.surface)), ago.length, it.length, 0)
                }
                t.setTextColor(Theme.fit(if (long) Theme.bad else Theme.dim, Theme.surface))
                t.typeface = if (long) Fonts.bold else Fonts.regular
                // Bold beside any font and weight he picks.
                t.paint.isFakeBoldText = long
                t.postDelayed(this, if (step.isEmpty()) minOf(1000L, 60_000L - since % 60_000L + 50L) else 500L)
            }
        }
        into.addView(t, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = gap })
        tick.run()
        return t
    }

    /**
     * How far down [under] goes so that [space] is seen between its letters and those of [over] above it: the room a
     * font keeps over and under its letters is taken out.
     */
    private fun closeUp(over: TextView, under: TextView, space: Int = dp(8)): Int {
        fun inked(t: TextView) = android.graphics.Rect().also { t.paint.getTextBounds(t.text.toString(), 0, t.text.length, it) }
        val below = over.paint.fontMetricsInt.descent
        val above = inked(under).top - under.paint.fontMetricsInt.ascent
        return space - maxOf(below, 0) - maxOf(above, 0)
    }

    /** What rings next and in how long, counted from now, on a small card of its own. */
    private fun nextCard(a: Alarm) {
        fun words(): String = if (sample != null || trying) a.label else AlarmLogic.nextWords(a, AlarmEngine.all(this), System.currentTimeMillis())
        if (words().isEmpty()) return
        val t = TextView(this)
        t.textSize = 14f
        t.gravity = Gravity.CENTER
        t.setTextColor(Theme.ink(Theme.surface))
        t.typeface = Fonts.regular
        t.background = Ui(this, top).rounded(Theme.surface, 18).apply { setStroke(dp(2), Theme.thickLine) }
        t.setPadding(dp(12), dp(7), dp(12), dp(7))
        val tick = object : Runnable {
            private var first = true
            override fun run() {
                if (!first && !t.isAttachedToWindow) return
                first = false
                val now = words()
                t.text = now
                t.visibility = if (now.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                t.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L + 50L)
            }
        }
        top.addView(t, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        tick.run()
    }

    /** Makes all of [parts] smaller by the same share if their widest words would not fit in the panel. */
    private fun fitAcross(vararg parts: Pair<TextView, String>) {
        val room = resources.displayMetrics.widthPixels - dp(80)
        val need = parts.sumOf { (t, widest) -> t.paint.measureText(widest).toDouble() }.toFloat()
        if (need <= room) return
        for ((t, _) in parts) t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, t.textSize * room / need)
    }

    /** The time and the name on one line, in their own panel. */
    private fun oneLine(name: String, part: String, at: Long): LinearLayout {
        val panel = panel(top)
        val ui = Ui(this, panel, Theme.surface)
        val r = ui.hrow()
        r.addView(clock(at, "h:mm a", 24f, false))
        val t = ui.label2(name, 20f)
        if (part.isNotEmpty()) r.addView(ui.label2(part, 20f), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(12) })
        t.gravity = Gravity.END
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(16) })
        agoLine(panel, at)
        return panel
    }

    private fun panel(into: LinearLayout): LinearLayout {
        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = Ui(this, into).rounded(Theme.surface, 28).apply { setStroke(dp(3), Theme.thickLine) }
        panel.setPadding(dp(16), dp(8), dp(16), dp(10))
        into.addView(panel, LinearLayout.LayoutParams(-1, -2))
        return panel
    }

    /** Large while it rings; small while a puzzle, or long notes with the snooze times open, need the room. */
    private fun header(list: List<Alarm>) {
        top.removeAllViews()
        bigHead = null
        smallHead = null
        val a = list.last()
        val name = if (list.size == 1) a.title else list.joinToString(" + ") { it.title }
        // Of several, the one that began last, as its sound is the one that leads.
        val newest = list.maxByOrNull { it.ringingSince } ?: a
        val at = if (newest.ringingSince > 0) newest.ringingSince else newest.fireAt
        val part = if (a.parts > 1) "${a.part}/${a.parts}" else ""
        if (stage == Stage.PUZZLE) {
            val panel = oneLine(name, part, at)
            val all = done.size + open(tasks(list)).size
            if (all > 1) Ui(this, panel, Theme.surface).text("Puzzle ${done.size + 1} of $all", Theme.text, 16f).gravity = Gravity.CENTER
            return
        }
        val panel = panel(top)
        bigHead = panel
        smallHead = oneLine(name, part, at).also { it.visibility = android.view.View.GONE }
        val ui = Ui(this, panel, Theme.surface)
        val r = ui.hrow()
        r.gravity = Gravity.CENTER or Gravity.BOTTOM
        r.isBaselineAligned = true
        val hours = clock(at, "h:mm", 92f, true)
        val half = clock(at, " a", 32f, false)
        val morning = java.util.Calendar.getInstance().also { it.timeInMillis = at }.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM
        half.setTextColor(if (morning) Theme.amColor(Theme.surface) else Theme.pmColor(Theme.surface))
        // Wide fonts must not push AM or PM off the screen.
        fitAcross(hours to "12:00", half to " PM")
        r.addView(hours)
        r.addView(half)
        val date = clock(at, "EEEE, MMMM d", 26f, false)
        fitAcross(date to "Wednesday, September 30")
        // The date and how long ago sit close under the time, with about the same little space over each.
        panel.addView(date, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = closeUp(hours, date) })
        val ago = agoLine(panel, at)
        (ago.layoutParams as LinearLayout.LayoutParams).topMargin = closeUp(date, ago)
        val title = ui.text(name, Theme.text, if (name.length > 40) 27f else 37f, true)
        title.gravity = Gravity.CENTER
        title.maxLines = 4
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.setPadding(0, dp(6), 0, 0)
        if (a.source == Alarm.SOURCE_CALENDAR) {
            val at = Date(a.eventStart)
            ui.text(
                "Event: " + if (a.allDay) SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(at) + ", all day"
                else ClockFormat("EEE h:mm a").format(at), Theme.text, 22f
            ).gravity = Gravity.CENTER
            if (part.isNotEmpty()) ui.text("Alarm $part", Theme.text, 22f, true).gravity = Gravity.CENTER
        }
        // The reminder says what is still to be set.
        val left = if (a.role != Planner.TOMORROW) null else if (trying) AlarmEngine.Open(true, true) else if (sample == null) AlarmEngine.open(this) else null
        val label = when {
            left == null -> a.label
            !left.any -> "Everything is set"
            else -> {
                // A folder that is there and switched off is not "not set".
                val off = left.checks && try { com.fatherman.lucidalarms.DayCue.switchedOff(this) } catch (_: Throwable) { false }
                val what = if (!left.checks) "Alarms not set" else if (!left.alarms) "Reality checks " + (if (off) "switched off" else "not set")
                else if (off) "Alarms not set, reality checks switched off," else "Alarms and reality checks not set"
                what + " for " + SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(Planner.comingNoon(System.currentTimeMillis())))
            }
        }
        // A wake-up alarm names the one after it, which gets a card of its own.
        if (a.source == Alarm.SOURCE_PLAN && left == null) nextCard(a)
        else if (label.isNotEmpty() && label != "Reminder" && label != "Timer") {
            ui.text(label, Theme.text, 18f).gravity = Gravity.CENTER
        }
    }

    private fun big(ui: Ui, name: String, main: Boolean, height: Int = 84, onClick: () -> Unit): Button {
        val b = ui.button(name, main, onClick)
        val fill = if (main) Theme.go else Theme.raised
        val ink = Theme.ink(fill)
        b.background = pressable(ui.rounded(fill, 28, Hex.POINTED).also { it.setStroke(dp(3), Theme.blend(ink, fill, 0.55f)) }, ink)
        b.textSize = if (name.length > 18) 20f else 26f
        b.typeface = Fonts.bold
        // The buttons have a fixed height, so long words get smaller: one line, or two for the very long ones.
        val room = resources.displayMetrics.widthPixels - dp(40) - b.paddingLeft - b.paddingRight
        val need = name.split('\n').maxOf { b.paint.measureText(it) }
        val lines = if (name.length > 24 && '\n' !in name) 1.8f else 1f
        if (need > room * lines) b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, b.textSize * room * lines / need)
        b.maxLines = if (name.length > 24) 2 else 1
        b.layoutParams = (b.layoutParams as LinearLayout.LayoutParams).also {
            it.height = dp(height)
            it.topMargin = dp(12)
        }
        return b
    }

    /** From the bottom up: Dismiss, Snooze, the quiet checkbox. */
    private fun footer(list: List<Alarm>, locked: Boolean, asksTomorrow: Boolean) {
        bottom.removeAllViews()
        quietBox = null
        finishButton = null
        val ui = Ui(this, bottom, Theme.alarmBottom)
        val usual = Prefs(this).usualRing()
        mayQuiet = list.all { Ring.of(it, usual).quiet }
        if (mayQuiet && locked && stage == Stage.PUZZLE) {
            val c = ui.check("", false) {}
            c.setOnCheckedChangeListener(null)
            c.textSize = 16f
            c.layoutParams = LinearLayout.LayoutParams(-2, -2)
            // The touch itself already made it quiet.
            c.setOnClickListener { countdown.run() }
            quietBox = c
            countdown.run()
        }
        // With everything set in the meantime there is nothing left to choose. No other alarm looks at any of it.
        val open = if (asksTomorrow && trying) AlarmEngine.Open(true, true) else if (asksTomorrow && !locked) AlarmEngine.open(this) else AlarmEngine.Open(false, false)
        val choosing = open.any
        // Nothing turns it off until the notes are marked as read.
        val unread = stage == Stage.MAIN && unread(list)
        if (choosing && !unread) {
            // With both left, the alarms come first; once they are decided, the app leads on to the reality checks.
            big(ui, if (open.alarms) "Set alarm" else "Set reality checks", true) {
                if (sample != null) {
                    if (trying) android.widget.Toast.makeText(this, "Test: it would open " + Prefs(this).tonightName, android.widget.Toast.LENGTH_LONG).show()
                    return@big finish()
                }
                val to = MainActivity.open(this, if (open.alarms) MainActivity.TONIGHT else MainActivity.LUCID).putExtra(MainActivity.EXTRA_DAY, !open.alarms).putExtra(MainActivity.EXTRA_GUIDE, open.alarms)
                Prefs(this).askCard = Planner.comingMorning(System.currentTimeMillis())
                // Nothing is set yet, so this counts as "Ask me again": no recording or lights until it is answered.
                turnOff(askAgain = Prefs(this).nagMinutes > 0)
                startActivity(to)
            }
        }
        snooze(ui, list)
        if (stage == Stage.PUZZLE) {
            finishState?.let { state ->
                finishButton = big(ui, state.first, true) { finishState?.third?.invoke() }
                showFinish()
            }
            besideQuiet(finishButton)
            return
        }
        val wait = Prefs(this).nagMinutes
        val name = when {
            unread -> "Mark the note as read first"
            choosing -> if (wait > 0) "Ask me again in " + hoursText(wait) else "Dismiss"
            locked -> "Dismiss: " + puzzleName(list)
            list.all { it.source == Alarm.SOURCE_CALENDAR } -> "I read it"
            else -> "Dismiss"
        }
        val last = big(ui, name, !choosing) {
            if (sample != null && !trying) finish()
            else if (locked) {
                stage = Stage.PUZZLE
                render()
            } else turnOff(askAgain = choosing && wait > 0)
        }
        if (unread) ui.usable(last, false)
        besideQuiet(last)
    }

    /**
     * Snoozes at once for the time that is set. If he picks the time, it first opens the times over it; then it stands for the
     * default time, if there is one, until he picks another.
     */
    private fun snooze(ui: Ui, list: List<Alarm>) {
        val usual = Prefs(this).usualRing()
        val can = AlarmLogic.snoozable(list, usual)
        if (can.isEmpty()) return
        val open = timesOpen(can)
        val minutes = if (open == true && pick > 0) pick else AlarmLogic.snoozeMinutes(can, usual)
        // While solving there is no Dismiss beside it, and the puzzle gets the room.
        val high = if (stage == Stage.PUZZLE) 60 else 67
        if (open != false && minutes > 0) {
            val b = big(ui, "Snooze " + spanText(minutes), false, high) {
                // Pressed for a time he saw, so that one counts; else each start of a ring decides anew.
                send(AlarmService.ACTION_SNOOZE, if (open == null) 0 else minutes)
            }
            // Until he picks another time it is the default one, and says so.
            if (open == true && pick == 0) {
                val at = bottom.indexOfChild(b)
                val place = b.layoutParams
                bottom.removeView(b)
                val both = android.widget.FrameLayout(this)
                both.addView(b, android.widget.FrameLayout.LayoutParams(-1, -1))
                val small = Ui(this, bottom, Theme.raised).label2("Default", 12f, Theme.ink(Theme.raised))
                small.elevation = dp(8).toFloat()
                small.includeFontPadding = false
                both.addView(small, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(if (high > 70) 9 else 5) })
                bottom.addView(both, at, place)
            }
            return
        }
        if (open == null) return
        val b = big(ui, "Snooze", false, high) {
            later = !open
            unpick()
            render()
        }
        b.contentDescription = "Snooze, " + if (open) "close the times" else "pick a time"
        val at = bottom.indexOfChild(b)
        val place = b.layoutParams
        bottom.removeView(b)
        val both = android.widget.FrameLayout(this)
        both.addView(b, android.widget.FrameLayout.LayoutParams(-1, -1))
        val arrow = Ui(this, bottom, Theme.raised).arrow(open)
        arrow.elevation = dp(8).toFloat()
        val size = arrow.layoutParams
        both.addView(arrow, android.widget.FrameLayout.LayoutParams(size?.width ?: -2, size?.height ?: -2, Gravity.CENTER_VERTICAL or Gravity.END).also { it.marginEnd = dp(28) })
        bottom.addView(both, at, place)
    }

    /** How soon step two begins, or "" when none is coming. */
    private fun stepWords(): String {
        if (sample != null && !trying) return ""
        val at = if (sample != null) sampleTwoAt else AlarmService.stepTwoAt
        val word = if (sample != null) sample?.ring?.twoWord.orEmpty() else AlarmService.stepTwoWord
        val left = at - System.currentTimeMillis()
        return if (at > 0 && left > 0) word + " in " + Counting.countdown(left + 999) else ""
    }

    // ---------- puzzle ----------

    /** Faded and dead until the typing is good enough. */
    private fun showFinish() {
        val state = finishState ?: return
        finishButton?.let {
            it.text = state.first
            it.visibility = if (state.first == "Next") android.view.View.GONE else android.view.View.VISIBLE
            Ui(this, bottom, Theme.alarmBottom).usable(it, state.second)
        }
    }

    /** What has to be solved, in the order it will be asked. */
    private fun puzzleName(list: List<Alarm>): String {
        val all = open(tasks(list)).map { it.spec }
        return if (all.size > 2) "${all.size} puzzles" else Puzzles.name(Puzzles.join(all))
    }

    private fun solved(asksTomorrow: Boolean) {
        if (!asksTomorrow) return turnOff()
        stopPuzzle()
        stage = Stage.SOLVED
        render()
    }

    /** [task] is done: on to the next one, or the alarm goes off. */
    private fun solvedOne(task: Task) {
        done.add(task)
        current = null
        val now = sample?.let { listOf(it) } ?: AlarmEngine.ringing(this)
        val still = open(tasks(now)).isNotEmpty()
        // An alarm that joined in the meantime has puzzles of its own, and maybe a note nobody has seen yet.
        if (still || unread(now)) {
            if (!still) stage = Stage.MAIN
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(window.decorView.windowToken, 0)
            stopPuzzle()
            render()
        } else solved(AlarmEngine.ringing(this).any { it.role == Planner.TOMORROW })
    }

    /** Builds the one that is due. After it comes the next, and after the last one the alarm goes off. */
    private fun puzzle(list: List<Alarm>) {
        val still = open(tasks(list))
        // The last one may be gone since the screen was drawn.
        val task = still.firstOrNull() ?: return run {
            stage = Stage.MAIN
            render()
        }
        current = task
        val more = still.size > 1
        try {
            stopPuzzle()
            puzzleViews = PuzzleViews(this, middle, middleBack) { solvedOne(task) }
            puzzleViews?.ringing = list.joinToString { it.id + it.ringingSince }
            puzzleViews?.room = { left }
            puzzleViews?.lastLabel = if (more) "Next" else "Dismiss"
            puzzleViews?.gate = { label, ready, onTap ->
                finishState = Triple(label, ready, onTap)
                showFinish()
            }
            puzzleViews?.show(task.spec, task.lines)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Puzzle failed: " + t.javaClass.simpleName)
            stopPuzzle()
            current = null
            broken = true
            stage = Stage.MAIN
            render()
        }
    }
}
