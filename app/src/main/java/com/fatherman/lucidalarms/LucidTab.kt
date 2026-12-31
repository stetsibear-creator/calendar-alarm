package com.fatherman.lucidalarms

import android.annotation.SuppressLint
import android.app.Activity.RESULT_OK
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import androidx.webkit.WebViewAssetLoader
import com.fatherman.calendaralarm.AlarmEngine
import com.fatherman.calendaralarm.PageLook
import com.fatherman.calendaralarm.MainActivity
import com.fatherman.calendaralarm.Theme
import com.fatherman.calendaralarm.Ui
import com.fatherman.calendaralarm.askWhere

/** What was the Lucid Alarms app: its page, kept running behind Clock's other tabs once it was opened. */
@SuppressLint("SetJavaScriptEnabled")
class LucidTab(val act: MainActivity) {
    companion object {
        @Volatile var visible = false
        /** Its own action, so it is never mixed up with Clock's own ways in. */
        const val ACTION = "com.fatherman.lucidalarms.OPEN"
        private const val HOME = "https://appassets.androidplatform.net/assets/lucid/index.html"
        private const val RESTORE = "https://appassets.androidplatform.net/assets/lucid/restore.html"
        private const val CHOOSER = 4101

        fun intent(c: Context): Intent = Intent(c, MainActivity::class.java).setAction(ACTION)
            .putExtra(MainActivity.EXTRA_TAB, MainActivity.LUCID).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    private var chooser: ValueCallback<Array<Uri>>? = null
    private var pageReady = false
    private var wantNotes = false
    private var wantDay = false
    private var dropHistory = false
    @Volatile var look = PageLook.json(act)
        private set
    val web = WebView(act)

    /** How tall the header over the top of the page is, in dp; the page leaves that much room. */
    @Volatile
    var head = 0f
        private set

    fun room(dp: Float) {
        head = dp
        web.evaluateJavascript("window.ckRoom&&window.ckRoom($dp)", null)
    }

    init {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(act))
            .build()
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            cacheMode = WebSettings.LOAD_DEFAULT
        }
        // Clock's moving background shows between the cards.
        web.setBackgroundColor(Color.TRANSPARENT)
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun onPageCommitVisible(view: WebView, url: String) = act.lucidReady()

            override fun onPageFinished(view: WebView, url: String) {
                if (!url.contains("index.html")) return
                pageReady = true
                act.lucidReady()
                act.asks()
                if (wantDay) { wantDay = false; view.postDelayed({ openDay() }, 1200) }
                if (dropHistory) { dropHistory = false; view.clearHistory() }
                if (wantNotes) { wantNotes = false; view.postDelayed({ openNotes() }, 1200) }
                if (onCollected != null) view.postDelayed({ gather() }, 1500)
            }

            // Android took the page's memory back: without this the whole app would close.
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                pageReady = false
                collected(false)
                act.lucidGone()
                return true
            }
        }
        // Without this, tapping a file input in the page does nothing.
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                chooser?.onReceiveValue(null)
                chooser = callback
                return try {
                    val vid = params.acceptTypes.any { it.contains("video") }
                    val img = params.acceptTypes.any { it.contains("image") }
                    val aud = params.acceptTypes.any { it.contains("audio") }
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        if (vid && !aud) type = "video/*" else if (vid) { type = "*/*"; putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*")) } else type = if (img) "image/*" else "audio/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                    }
                    Reopen.grace()
                    @Suppress("DEPRECATION")
                    act.startActivityForResult(Intent.createChooser(intent, if (vid && !aud) "Choose a video" else if (vid) "Choose audio or video" else if (img) "Choose a picture" else "Choose audio"), CHOOSER)
                    true
                } catch (e: Exception) {
                    chooser = null
                    callback.onReceiveValue(null)
                    false
                }
            }
        }
        web.addJavascriptInterface(NativeBridge(this), "LucidNative")
        web.addJavascriptInterface(BackupBridge(this), "LucidBackup")
        web.loadUrl(if (Backup.pending(act)) RESTORE else HOME)
    }

    private fun js(code: String) = try { web.evaluateJavascript(code, null) } catch (e: Exception) { }

    /** Clock's own scroll wheels for a time box of the page, which gets the minutes of the day back. */
    fun pickTime(key: String, minutes: Int, title: String) {
        if (!key.matches(Regex("[a-z]+[0-9]*"))) return
        act.runOnUiThread {
            Ui(act, LinearLayout(act), Theme.accent).askTime(minutes.coerceIn(0, 1439), title) { js("window.lucidTime&&window.lucidTime('$key',$it)") }
        }
    }

    /** Clock's scroll wheel for the number of one quick button; [best] under [min] means none is marked. */
    fun pickNumber(key: String, title: String, v: Int, min: Int, max: Int, best: Int, word: String, unit: String) {
        if (!key.matches(Regex("[A-Za-z]+_[0-9]")) || max <= min) return
        act.runOnUiThread {
            Ui(act, LinearLayout(act), Theme.accent).askNumber(
                title, v, min, max, show = { "$it$unit" }, ok = "Confirm", best = best.takeIf { it >= min }, bestWord = word
            ) { js("window.lucidNum&&window.lucidNum('$key',$it)") }
        }
    }

    /** Hours and minutes after falling asleep, on Clock's scroll wheels. */
    fun pickSpan(key: String, title: String, hours: Int, minutes: Int) {
        if (!key.matches(Regex("[A-Za-z0-9]+"))) return
        act.runOnUiThread {
            Ui(act, LinearLayout(act), Theme.accent).askSpan(title, hours.coerceIn(0, 12), minutes.coerceIn(0, 59)) { h, m ->
                js("window.lucidSpan&&window.lucidSpan('$key',$h,$m)")
            }
        }
    }

    /** Clock's own card that asks where a test is heard. */
    fun askWhere(words: String) = act.runOnUiThread {
        Ui(act, LinearLayout(act), Theme.accent).askWhere { bt -> js("window.lucidWhere&&window.lucidWhere('${if (bt) PageTest.BLUE else PageTest.PHONE}')") }
    }

    /** Clock's scroll wheel with [words], a list in JSON; the page gets the place of the picked one back. */
    fun pickWord(key: String, title: String, words: String, at: Int) {
        if (!key.matches(Regex("[a-z]+"))) return
        val list = org.json.JSONArray(words).let { a -> (0 until a.length()).map { a.getString(it) } }
        if (list.isEmpty()) return
        act.runOnUiThread { Ui(act, LinearLayout(act), Theme.accent).askWords(title, list, at) { js("window.lucidPick&&window.lucidPick('$key',$it)") } }
    }

    /** Clock's Appearance settings changed. */
    fun restyle() {
        look = PageLook.json(act)
        js("window.clockLook&&window.clockLook()")
    }

    fun versionChanged() = js("window.permRepaint&&window.permRepaint()")

    /** Tests started by hand end when he leaves the tab or the app; a night goes on. */
    fun quiet() {
        PageTest.stop()
        js("window.lucidQuiet&&window.lucidQuiet()")
    }

    /** The cue training picture takes the whole screen, sideways. */
    fun stage(on: Boolean) = act.lucidStage(on)

    /** The notes reminder opens Notes; "Turn off alarm" of the WBTB notification stops the ringing. */
    fun arrive(i: Intent) {
        if (i.getBooleanExtra("notes", false)) {
            i.removeExtra("notes")
            if (pageReady) openNotes() else wantNotes = true
        }
        if (i.getBooleanExtra("turnoff", false)) {
            i.removeExtra("turnoff")
            if (AlarmService.ringing) try {
                act.startService(Intent(act, AlarmService::class.java).setAction(AlarmService.ACTION_STOP).putExtra("how", "turnoff"))
            } catch (e: Exception) { }
        }
    }

    /** "No reality checks" for the coming day. Those already set for it are only switched off after a question. */
    fun noChecks(on: Boolean) = act.runOnUiThread {
        val now = System.currentTimeMillis()
        val n = DayCue.days(act, now).firstOrNull { it.day == DayCue.coming(now) && it.on(now) }?.ahead(now)?.size ?: 0
        fun go() {
            AlarmEngine.noChecksTomorrow(act, on)
            act.asks()
            dayCheck()
        }
        if (!on || n == 0) go()
        else Ui(act, LinearLayout(act), Theme.accent).confirm(
            "Turn off the $n reality checks set for ${DayCue.name(DayCue.coming(now))}? Turning this switch off again brings them back.", "Turn off"
        ) { go() }.setOnDismissListener { dayCheck() }
    }

    /** Room at the end of the page for the card that lies over it, in the page's own pixels. */
    fun room(height: Int) = js("document.body.style.paddingBottom='${height}px'")

    fun names() {
        if (pageReady) js("window.lucidNames&&window.lucidNames()")
    }

    /** Opens the reality check generator and brings it into view. */
    fun openDay() {
        if (pageReady) js("window.lucidOpenDay&&window.lucidOpenDay()") else wantDay = true
    }

    /** Closes every drop-down of the page; one that is not loaded yet starts with all of them closed. */
    fun fold() = js("window.lucidFold&&window.lucidFold()")

    fun dayCheck() = js("window.lucidDayCheck&&window.lucidDayCheck()")

    private fun openNotes() = js("window.lucidOpenNotes&&window.lucidOpenNotes()")

    /** Back closes what is open on the page, and with nothing open does what it does everywhere: [leave]. */
    fun back(leave: () -> Unit) {
        if (Backup.pending(act)) return
        if (!pageReady) return leave()
        web.evaluateJavascript("!!(window.lucidBack&&window.lucidBack())") {
            if (it != "true") if (web.canGoBack()) web.goBack() else leave()
        }
    }

    // ---- files ----

    fun restoreDone() = act.runOnUiThread { dropHistory = true }

    /** True if the answer was for this tab. */
    fun result(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode != CHOOSER) return false
        var result: Array<Uri>? = null
        if (resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            result = if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri } else data.data?.let { arrayOf(it) }
        }
        chooser?.onReceiveValue(result)
        chooser = null
        return true
    }

    // ---- the page's part of Clock's backup ----

    private var onCollected: ((Boolean) -> Unit)? = null
    private val late = Runnable { collected(false) }

    /** Gathers everything the page keeps, then says whether that worked. */
    fun collect(then: (Boolean) -> Unit) {
        if (onCollected != null) return then(false)
        onCollected = then
        web.postDelayed(late, 120_000L)
        if (pageReady) gather()
    }

    private fun gather() = js("window.lucidCollect?window.lucidCollect():LucidBackup.collected(false)")

    fun collected(ok: Boolean): Unit = act.runOnUiThread {
        web.removeCallbacks(late)
        val then = onCollected
        onCollected = null
        then?.invoke(ok)
    }

    fun close() {
        chooser?.onReceiveValue(null)
        chooser = null
        PageTest.stop()
        web.removeCallbacks(late)
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.destroy()
    }
}
