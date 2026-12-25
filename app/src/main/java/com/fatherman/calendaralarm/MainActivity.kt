package com.fatherman.calendaralarm

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/** The app's frame: the tabs along the bottom and a gear for settings, each drawn by its own screen file. */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_TAB = "tab"
        /** A settings panel to open. */
        const val EXTRA_PANEL = "panel"
        const val TONIGHT = "Tonight"
        const val ALARMS = "Alarms"
        const val CALENDAR = "Calendar"
        const val SETTINGS = "Settings"
        const val TIMER = "Timer"
        const val STOPWATCH = "Stopwatch"
        const val REQ_CAL = 1
        const val REQ_NOTIF = 2
        private const val REQ_PICK = 3
        private const val REQ_RECORD = 4
        private const val REQ_CLIP = 5
        /** The bottom tabs, in the order they are shown and swiped through. */
        private val SWIPED = listOf(ALARMS, CALENDAR, TIMER, STOPWATCH)

        /** True while the app is in front, when it may open the alarm screen itself. */
        @Volatile
        var showing = false
            private set
    }

    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var tabs: LinearLayout
    /** The card the tabs lie on. */
    private lateinit var strip: HorizontalScrollView
    private lateinit var banner: LinearLayout
    lateinit var prefs: Prefs
        private set
    private lateinit var add: View
    private lateinit var page: View
    private var tab = ALARMS
    /** The tab to go back to from settings. */
    private var before = ALARMS
    /** Which of the colors is being changed. */
    var colorKey = ""
    /** What the timer wheels stand at, in seconds. */
    var timerSeconds = 0
    /** The name and sound of the timer being set; without a sound of its own it takes the default for timers. */
    var timerName = ""
    var timerRing: Ring? = null
    /** The loadout whose settings are showing on the Tonight screen. */
    var editingLoadout: String? = null

    /** True while alarms are being selected, even with none ticked. */
    var picking = false
    /** Alarms and whole folders picked by tap and hold, and what was just deleted, for Undo. */
    val picked = LinkedHashSet<String>()
    val pickedFolders = LinkedHashSet<String>()
    var undo: Picking.Undo? = null
    private lateinit var actions: LinearLayout

    fun refreshActions() = Picking.bar(this, actions)

    /** Which folding panels are open. */
    val open = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Theme.load(this)
        Theme.bars(window)
        savedInstanceState?.getStringArrayList("open")?.let { open.addAll(it) }
        tab = savedInstanceState?.getString(EXTRA_TAB) ?: intent.getStringExtra(EXTRA_TAB) ?: ALARMS
        if (savedInstanceState == null) intent.getStringExtra(EXTRA_PANEL)?.let { open.add(it) }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = Theme.background(resources.displayMetrics.density)
        page = root
        root.fitsSystemWindows = true
        scroll = ScrollView(this)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        // Room at the end so the round add button never covers the last row.
        content.setPadding(pad, pad, pad, pad * 7)
        scroll.addView(content)
        banner = LinearLayout(this)
        banner.orientation = LinearLayout.VERTICAL
        banner.setPadding(pad * 5 / 4, pad * 3 / 4, pad * 5 / 4, pad)
        root.addView(banner, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(pad / 2, pad / 2, pad / 2, 0) })
        styleBanner()
        val middle = FrameLayout(this)
        middle.addView(scroll)
        add = addButton()
        val side = (64 * resources.displayMetrics.density).toInt()
        middle.addView(add, FrameLayout.LayoutParams(side, side, Gravity.BOTTOM or Gravity.END).also {
            it.marginEnd = pad
            it.bottomMargin = pad
        })
        root.addView(middle, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        actions = LinearLayout(this)
        actions.orientation = LinearLayout.VERTICAL
        root.addView(actions)
        tabs = LinearLayout(this)
        strip = HorizontalScrollView(this)
        strip.isHorizontalScrollBarEnabled = false
        strip.addView(tabs)
        root.addView(strip, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(pad / 2, pad / 4, pad / 2, pad / 2) })
        setContentView(root)
        Fonts.keep(root)
        CalendarJobService.arm(this)
    }

    // ---------- swiping between tabs ----------

    private var downX = 0f
    private var downY = 0f
    private var downScroll = 0
    private var mostY = 0f
    private var mayswipe = false

    /**
     * A quick, flat flick to the side moves one tab over. Anything that wanders up or down is left alone,
     * so scrolling never changes tabs.
     */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        val dp = resources.displayMetrics.density
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                downScroll = scroll.scrollY
                mostY = 0f
                mayswipe = tab in SWIPED && !picking && !slidesSideways(window.decorView, e.rawX.toInt(), e.rawY.toInt())
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> mayswipe = false
            android.view.MotionEvent.ACTION_MOVE -> mostY = maxOf(mostY, kotlin.math.abs(e.rawY - downY))
            android.view.MotionEvent.ACTION_UP -> {
                val dx = e.rawX - downX
                val dy = maxOf(mostY, kotlin.math.abs(e.rawY - downY))
                val next = SWIPED.indexOf(tab) + if (dx < 0) 1 else -1
                if (mayswipe && kotlin.math.abs(dx) >= 90 * dp && dy <= minOf(kotlin.math.abs(dx) * 0.4f, 60 * dp) &&
                    e.eventTime - e.downTime <= 500 && kotlin.math.abs(scroll.scrollY - downScroll) <= 8 * dp &&
                    next in SWIPED.indices
                ) {
                    // Whatever was under the finger must not take this as a tap.
                    e.action = android.view.MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(e)
                    show(SWIPED[next])
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    /** True if something that is itself dragged sideways is at this spot. */
    private fun slidesSideways(v: View, x: Int, y: Int): Boolean {
        if (!v.isShown) return false
        val box = android.graphics.Rect()
        if (!v.getGlobalVisibleRect(box)) return false
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        if (x < at[0] || x >= at[0] + v.width || y < at[1] || y >= at[1] + v.height) return false
        if (v is android.widget.SeekBar || v is HexSwitch || v is HorizontalScrollView) return true
        return v is android.view.ViewGroup && (0 until v.childCount).any { slidesSideways(v.getChildAt(it), x, y) }
    }

    private fun styleBanner() {
        val ui = Ui(this, banner)
        banner.background = ui.rounded(Theme.alert, 22, Hex.PLATE).apply { setStroke(ui.dp(3), Theme.alertText) }
    }

    private fun styleAdd(plus: ImageView) {
        val ui = Ui(this, LinearLayout(this))
        plus.setColorFilter(Theme.onAccent)
        plus.background = pressable(ui.rounded(Theme.accent, 32, Hex.REGULAR).apply { setStroke(ui.dp(3), Theme.onAccent) }, Theme.onAccent)
    }

    /** The round "+" in the corner of the alarm list. */
    private fun addButton(): View {
        val plus = ImageView(this)
        styleAdd(plus)
        val ui = Ui(this, LinearLayout(this))
        plus.setImageResource(R.drawable.ic_add)
        val pad = ui.dp(18)
        plus.setPadding(pad, pad, pad, pad)
        plus.elevation = ui.dp(6).toFloat()
        plus.contentDescription = "Add alarm"
        plus.setOnClickListener { AlarmsScreen(this).edit(Ui(this, content), null) }
        return plus
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(EXTRA_TAB, tab)
        outState.putStringArrayList("open", ArrayList(open))
        super.onSaveInstanceState(outState)
    }

    /** True while a screen this app opened (file picker, phone settings) is on top. */
    private var openedOther = false

    override fun startActivityForResult(intent: Intent, requestCode: Int, options: Bundle?) {
        openedOther = true
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onStart() {
        super.onStart()
        showing = true
    }

    override fun onStop() {
        super.onStop()
        showing = false
        val screenOn = getSystemService(android.os.PowerManager::class.java).isInteractive
        closeNote()
        if (!openedOther && !isChangingConfigurations && screenOn && AlarmEngine.ringing(this).isEmpty()) {
            AppIcon.apply(this)
        }
    }

    override fun onResume() {
        super.onResume()
        openedOther = false
        // However he gets here, a ringing alarm comes first.
        if (AlarmEngine.ringing(this).isNotEmpty()) startActivity(Intent(this, AlarmActivity::class.java))
        render()
        refreshAsync()
    }

    override fun onPause() {
        RingTest.stop()
        ClipPlayer.stopTest()
        super.onPause()
    }

    /** New colors or a new pace: the background is made again and the screen redrawn. */
    fun reskin() {
        Theme.load(this)
        Theme.bars(window)
        page.background = Theme.background(resources.displayMetrics.density)
        // The round button and the warning strip are only made once.
        styleAdd(add as ImageView)
        styleBanner()
        render()
    }

    private var note: android.app.Dialog? = null
    private val noteGone = Runnable { closeNote() }

    private fun closeNote() {
        try {
            note?.dismiss()
        } catch (_: Throwable) {
        }
        note = null
    }

    /** A short message in the app's own look. Over the phone's own screens only the phone's kind can be seen. */
    fun toast(msg: String) {
        if (openedOther || !showing || isFinishing || isDestroyed) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }
        closeNote()
        window.decorView.removeCallbacks(noteGone)
        val ui = Ui(this, LinearLayout(this), Theme.accent)
        val words = ui.label2(msg, 16f)
        // Plain words: the colors of AM and PM cannot be read on this fill.
        words.text = msg
        words.setTextColor(Theme.onAccent)
        words.typeface = Fonts.medium
        words.gravity = Gravity.CENTER
        words.setPadding(ui.dp(24), ui.dp(14), ui.dp(24), ui.dp(16))
        words.background = ui.rounded(Theme.accent, 20, Hex.PLATE).apply { setStroke(ui.dp(3), Theme.onAccent) }
        val d = android.app.Dialog(this)
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        d.setContentView(words)
        d.window?.let {
            it.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            it.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // Taps go through to whatever is under it.
            it.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            it.setGravity(Gravity.BOTTOM)
            it.attributes = it.attributes.also { a -> a.y = ui.dp(84) }
        }
        try {
            d.show()
            note = d
        } catch (_: Throwable) {
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        }
        window.decorView.postDelayed(noteGone, 2_500L + msg.length * 35L)
    }

    fun show(name: String) {
        if (name == SETTINGS && tab != SETTINGS) before = tab
        tab = name
        Picking.stop(this)
        render()
        scroll.scrollTo(0, 0)
    }

    /** Settings, opened at one panel. */
    fun settings(panel: String) {
        open.add(panel)
        show(SETTINGS)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (picking) {
            Picking.stop(this)
            render()
            return
        }
        when (tab) {
            SETTINGS -> show(before)
            TONIGHT -> show(ALARMS)
            else -> {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    private fun header(ui: Ui) {
        val r = ui.hrow()
        if (tab == TONIGHT) r.addView(knob(ui, R.drawable.ic_back, "Back to alarms") { show(ALARMS) },
            LinearLayout.LayoutParams(ui.dp(52), ui.dp(56)).also { it.marginEnd = ui.dp(8) })
        val title = ui.label2(if (tab == TONIGHT) prefs.tonightName else tab, 30f, light = true)
        // A plate behind it, so no line of the background runs through the words.
        title.background = ui.rounded((Theme.ink(Theme.ink(Theme.page)) and 0x00FFFFFF) or 0x73000000, 16)
        title.setPadding(ui.dp(14), ui.dp(2), ui.dp(16), ui.dp(4))
        r.addView(title, LinearLayout.LayoutParams(-2, -2))
        val version = ui.label2("v " + packageManager.getPackageInfo(packageName, 0).versionName, 12f, Theme.dim)
        version.background = ui.rounded((Theme.ink(Theme.ink(Theme.page)) and 0x00FFFFFF) or 0x73000000, 10)
        version.setPadding(ui.dp(6), ui.dp(1), ui.dp(6), ui.dp(2))
        r.addView(version, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = ui.dp(6) })
        r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (tab != SETTINGS && Health.problems(this).isNotEmpty()) {
            val warn = ui.label2("\u26A0", 20f, Theme.warn)
            warn.gravity = Gravity.CENTER
            warn.includeFontPadding = false
            warn.contentDescription = "Permissions need attention"
            warn.background = pressable(ui.frame(10, Hex.REGULAR), Theme.ink(Theme.bg))
            warn.setOnClickListener { settings(SettingsScreen.SETUP) }
            r.addView(warn, LinearLayout.LayoutParams(ui.dp(44), ui.dp(48)).also { it.marginEnd = ui.dp(8) })
        }
        val closing = tab == SETTINGS
        r.addView(knob(ui, if (closing) R.drawable.ic_close else R.drawable.ic_gear,
            if (closing) "Close settings" else "Open settings") { show(if (closing) before else SETTINGS) },
            LinearLayout.LayoutParams(ui.dp(52), ui.dp(56)))
    }

    /** A filled hexagon of its own, like a cell of the background that can be pressed. */
    private fun knob(ui: Ui, picture: Int, what: String, onClick: () -> Unit): ImageView {
        val i = ImageView(this)
        i.setImageResource(picture)
        val color = Theme.blend(Theme.accent, Theme.surface, 0.45f)
        i.setColorFilter(Theme.ink(color))
        i.setPadding(ui.dp(14), ui.dp(16), ui.dp(14), ui.dp(16))
        i.background = pressable(ui.rounded(color, 28, Hex.REGULAR).apply { setStroke(ui.dp(3), Theme.accent) }, Theme.ink(color))
        i.contentDescription = what
        i.setOnClickListener { onClick() }
        return i
    }

    fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        val ui = Ui(this, content, Theme.page)
        header(ui)
        renderBanner()
        when (tab) {
            TONIGHT -> TonightScreen(this).render(ui)
            CALENDAR -> CalendarScreen(this).render(ui)
            SETTINGS -> SettingsScreen(this).render(ui)
            TIMER -> TimerScreen(this).render(ui)
            STOPWATCH -> StopwatchScreen(this).render(ui)
            else -> AlarmsScreen(this).render(ui)
        }
        add.visibility = if (tab == ALARMS && !picking) View.VISIBLE else View.GONE
        refreshActions()
        renderTabs()
        Fonts.dress(page)
        scroll.post { scroll.scrollTo(0, y) }
    }

    /** One line along the bottom; more tabs than fit would scroll sideways. */
    private fun renderTabs() {
        tabs.removeAllViews()
        val bar = Ui(this, tabs, Theme.surface)
        val items = listOf(
            ALARMS to R.drawable.ic_tab_alarm, CALENDAR to R.drawable.ic_tab_calendar,
            TIMER to R.drawable.ic_tab_timer, STOPWATCH to R.drawable.ic_tab_stopwatch
        )
        // See-through, so the moving background shows between the tabs.
        strip.background = bar.rounded((Theme.surface and 0x00FFFFFF) or 0x99000000.toInt(), 26, Hex.PLATE).apply { setStroke(bar.dp(3), Theme.line) }
        val rim = bar.dp(5) + (bar.dp(2) * Theme.border).toInt()
        strip.setPadding(rim, rim - bar.dp(2), rim, rim - bar.dp(2))
        val margin = (16 * resources.displayMetrics.density).toInt() / 2
        val width = (resources.displayMetrics.widthPixels - 2 * margin - 2 * rim) / minOf(items.size, 4)
        // Tonight is opened from the alarm list, so that tab stays lit on it.
        val lit = if (tab == TONIGHT) ALARMS else tab
        for ((name, picture) in items) {
            val on = name == lit
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val color = if (on) Theme.accent else Theme.buttonFill(Theme.bg)
            val ink = Theme.ink(color)
            item.background = pressable(bar.rounded(color, 22, Hex.POINTED).apply {
                setStroke(bar.dp(2), if (on) Theme.onAccent else Theme.line)
            }, ink)
            val icon = ImageView(this)
            icon.setImageResource(picture)
            icon.setColorFilter(ink)
            item.addView(icon, LinearLayout.LayoutParams(bar.dp(24), bar.dp(24)))
            val words = TextView(this)
            words.text = name
            words.textSize = 11f
            words.setTextColor(ink)
            words.gravity = Gravity.CENTER
            words.includeFontPadding = false
            words.typeface = Fonts.regular
            // Wide letters get smaller rather than touching the ends.
            val room = (width - bar.dp(6)) * (if (Theme.shape == Shapes.DIAMOND) 0.56f else 0.66f)
            val needs = words.paint.measureText(name)
            if (needs > room) words.textSize = 11f * room / needs
            item.addView(words)
            item.setOnClickListener { show(name) }
            tabs.addView(item, LinearLayout.LayoutParams(width - bar.dp(6), bar.dp(58)).also {
                it.setMargins(bar.dp(3), bar.dp(3), bar.dp(3), bar.dp(3))
            })
        }
    }

    /** Red and pinned above every tab while any phone setting could stop an alarm. */
    private fun renderBanner() {
        banner.removeAllViews()
        val problems = Health.problems(this)
        banner.visibility = if (problems.isEmpty()) View.GONE else View.VISIBLE
        if (problems.isEmpty()) return
        val ui = Ui(this, banner, Theme.alert)
        ui.text("Alarms may not work right", Color.WHITE, 17f, true)
        // The rest move up as these are fixed, so the banner never covers the whole screen.
        for (item in problems.take(3)) ui.fixRow(item.problem) { SettingsScreen(this).fix(item) }
        if (problems.size > 3) ui.text("${problems.size - 3} more after these", Theme.alertText, 13f)
    }

    fun refreshAsync() {
        Thread {
            AlarmEngine.ensureTomorrow(this)
            if (Scheduler.hasCalendarPermission(this)) {
                Scheduler.refresh(this)
                CalendarJobService.arm(this)
            } else {
                AlarmEngine.syncSafely(this)
            }
            Notices.health(this)
            // Screens with something half typed or half picked are not redrawn under his thumb.
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (tab == ALARMS || tab == CALENDAR || tab == SETTINGS) render() else renderBanner()
            }
        }.start()
    }

    /** What to do with the next imported sound; without it, it becomes the usual one. */
    private var onSound: ((String) -> Unit)? = null

    fun pickSound(then: ((String) -> Unit)? = null) {
        onSound = then
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/mp4", "video/*"))
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_PICK)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            importSound(uri)
        }
        if (requestCode == REQ_CLIP && resultCode == RESULT_OK) importClip(data?.data ?: return)
        // Some camera apps save the video in their own place instead and say where.
        if (requestCode == REQ_RECORD && resultCode == RESULT_OK) importClip(if (VideoOut.file(this).length() > 0) null else data?.data)
    }

    /** What to do with the next recording once he has saved it. */
    private var onClip: ((Music) -> Unit)? = null

    /** Opens the phone's own camera to film a short video; only its sound is kept. */
    fun recordClip(then: (Music) -> Unit) {
        onClip = then
        val out = VideoOut.uri(this)
        VideoOut.file(this).delete()
        val i = Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE)
            .putExtra(android.provider.MediaStore.EXTRA_OUTPUT, out)
            .putExtra(android.provider.MediaStore.EXTRA_DURATION_LIMIT, Clips.MAX_SECONDS)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri("", out)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_RECORD)
        } catch (_: Exception) {
            openedOther = false
            toast("The camera could not be opened")
        }
    }

    /** A video or sound file already on the phone. */
    fun pickClip(then: (Music) -> Unit) {
        onClip = then
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "audio/*"))
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_CLIP)
    }

    /** Takes the sound out of the video at [uri], or out of the one just filmed, and opens its editor. */
    private fun importClip(uri: Uri?) {
        toast("Getting the sound...")
        val then = onClip
        onClip = null
        Thread {
            val video = VideoOut.file(this)
            var made: Music? = null
            try {
                if (uri != null) contentResolver.openInputStream(uri)?.use { i -> video.outputStream().use { o -> i.copyTo(o) } }
                val s = Clips.decode(video.absolutePath)
                if (s != null) {
                    val id = java.util.UUID.randomUUID().toString().take(8)
                    Clips.write(Clips.original(this, id), s)
                    made = Music(id, "", "", Clip(0, s.ms))
                }
            } catch (t: Throwable) {
                AlarmLog.add(this, "Recording not read: " + t.javaClass.simpleName)
            }
            video.delete()
            val m = made
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (m == null) toast("No sound found in that video")
                else {
                    closeNote()
                    Ui(this, content).editClip(this, m, true) { if (then != null) then(it) else render() }
                }
            }
        }.start()
    }

    private fun importSound(uri: Uri) {
        toast("Importing...")
        val appContext = applicationContext
        Thread {
            var key: String? = null
            var name = "my sound"
            var tmp: File? = null
            try {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) name = it.getString(0) ?: name
                }
                val part = File(Storage.ctx(appContext).filesDir, "import.tmp")
                tmp = part
                contentResolver.openInputStream(uri)?.use { input ->
                    part.outputStream().use { out -> input.copyTo(out) }
                }
                val info = MediaMetadataRetriever()
                val hasSound = try {
                    info.setDataSource(part.absolutePath)
                    info.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                } finally {
                    info.release()
                }
                val mp = MediaPlayer()
                val plays = try {
                    mp.setDataSource(part.absolutePath)
                    mp.prepare()
                    hasSound && mp.duration > 0
                } finally {
                    mp.release()
                }
                if (plays) {
                    val safe = name.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").replace('~', '_').take(60)
                    val dest = File(Sounds.dir(appContext), "${System.currentTimeMillis()}~$safe")
                    if (part.renameTo(dest)) key = "file:" + dest.name
                }
            } catch (_: Throwable) {
            }
            tmp?.delete()
            val done = key
            runOnUiThread {
                if (done != null) {
                    val then = onSound
                    onSound = null
                    if (then != null) then(done) else prefs.soundKey = done
                    toast("Imported and selected: $name")
                } else {
                    toast("That file has no sound that can be played")
                }
                if (!isDestroyed) render()
            }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshAsync()
        render()
    }

    override fun onDestroy() {
        window.decorView.removeCallbacks(noteGone)
        closeNote()
        super.onDestroy()
    }
}
