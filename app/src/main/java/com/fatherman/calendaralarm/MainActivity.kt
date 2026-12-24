package com.fatherman.calendaralarm

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

/** The app's frame: four tabs and a gear for settings, each drawn by its own screen file. */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_TAB = "tab"
        const val TONIGHT = "Tonight"
        const val ALARMS = "Alarms"
        const val CALENDAR = "Calendar"
        const val LOADOUTS = "Loadouts"
        const val SETTINGS = "Settings"
        const val TIMER = "Timer"
        const val STOPWATCH = "Stopwatch"
        const val REQ_CAL = 1
        const val REQ_NOTIF = 2
        private const val REQ_PICK = 3
    }

    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var tabs: LinearLayout
    private lateinit var banner: LinearLayout
    lateinit var prefs: Prefs
        private set
    private var tab = TONIGHT
    /** The tab to go back to from settings. */
    private var before = TONIGHT
    /** What has been typed on the timer keypad. */
    var timerDigits = ""
    private var previewPlayer: MediaPlayer? = null
    var previewKey: String? = null
        private set

    /** Which folding panels are open. */
    val open = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Theme.load(this)
        Theme.bars(window)
        savedInstanceState?.getStringArrayList("open")?.let { open.addAll(it) }
        tab = savedInstanceState?.getString(EXTRA_TAB) ?: intent.getStringExtra(EXTRA_TAB) ?: TONIGHT
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Theme.bg)
        root.fitsSystemWindows = true
        scroll = ScrollView(this)
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        content.setPadding(pad, pad, pad, pad * 2)
        scroll.addView(content)
        banner = LinearLayout(this)
        banner.orientation = LinearLayout.VERTICAL
        banner.setBackgroundColor(Theme.alert)
        banner.setPadding(pad, pad / 2, pad, pad / 2)
        root.addView(banner)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.VERTICAL
        tabs.setPadding(pad / 2, 0, pad / 2, pad / 2)
        root.addView(tabs)
        setContentView(root)
        CalendarJobService.arm(this)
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

    override fun onStop() {
        super.onStop()
        val screenOn = getSystemService(android.os.PowerManager::class.java).isInteractive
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
        stopPreview()
        super.onPause()
    }

    fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    fun show(name: String) {
        if (name == SETTINGS && tab != SETTINGS) before = tab
        tab = name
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
        if (tab == SETTINGS) show(before) else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun header(ui: Ui) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = android.view.Gravity.CENTER_VERTICAL
        val title = android.widget.TextView(this)
        title.text = tab
        title.textSize = 28f
        title.setTextColor(Theme.ink(Theme.bg))
        title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        r.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val gear = ui.plainButton(if (tab == SETTINGS) "\u2715" else "\u2699", false)
        gear.textSize = 24f
        gear.contentDescription = if (tab == SETTINGS) "Close settings" else "Open settings"
        gear.setOnClickListener { show(if (tab == SETTINGS) before else SETTINGS) }
        r.addView(gear, LinearLayout.LayoutParams(ui.dp(52), ui.dp(48)))
        ui.box.addView(r)
    }

    fun render() {
        val y = scroll.scrollY
        content.removeAllViews()
        val ui = Ui(this, content)
        header(ui)
        renderBanner()
        when (tab) {
            ALARMS -> AlarmsScreen(this).render(ui)
            CALENDAR -> CalendarScreen(this).render(ui)
            LOADOUTS -> LoadoutScreen(this).render(ui)
            SETTINGS -> SettingsScreen(this).render(ui)
            TIMER -> TimerScreen(this).render(ui)
            STOPWATCH -> StopwatchScreen(this).render(ui)
            else -> TonightScreen(this).render(ui)
        }
        tabs.removeAllViews()
        val bar = Ui(this, tabs)
        for (three in listOf(TONIGHT, ALARMS, CALENDAR, LOADOUTS, TIMER, STOPWATCH).chunked(3)) {
            val r = LinearLayout(this)
            three.forEachIndexed { i, name ->
                val b = bar.plainButton(name, false)
                if (name == tab) {
                    b.background = bar.rounded(Theme.accent)
                    b.setTextColor(Theme.onAccent)
                }
                b.setOnClickListener { show(name) }
                r.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).also {
                    if (i > 0) it.marginStart = bar.dp(6)
                })
            }
            tabs.addView(r, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = bar.dp(6) })
        }
        scroll.post { scroll.scrollTo(0, y) }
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

    fun stopPreview() {
        val p = previewPlayer
        previewPlayer = null
        previewKey = null
        if (p != null) {
            try {
                p.stop()
            } catch (_: Throwable) {
            }
            p.release()
        }
    }

    fun togglePreview(key: String) {
        val same = previewKey == key
        stopPreview()
        if (same) {
            render()
            return
        }
        val mp = MediaPlayer()
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            val file = Sounds.fileFor(this, key)
            if (file != null) {
                mp.setDataSource(file.absolutePath)
            } else {
                resources.openRawResourceFd(Sounds.builtinFor(key).resId).use {
                    mp.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
            }
            mp.setOnCompletionListener {
                stopPreview()
                render()
            }
            mp.prepare()
            mp.start()
            previewPlayer = mp
            previewKey = key
        } catch (_: Throwable) {
            mp.release()
            toast("Could not play that sound")
        }
        render()
    }

    fun pickSound() {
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
                    prefs.soundKey = done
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
        stopPreview()
        super.onDestroy()
    }
}
