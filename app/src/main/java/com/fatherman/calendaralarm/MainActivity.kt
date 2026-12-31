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
import com.fatherman.lucidalarms.LucidTab
import com.fatherman.lucidalarms.Reopen
import java.io.File

/** The app's frame: the tabs along the bottom and a gear for settings, each drawn by its own screen file. */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_TAB = "tab"
        /** A settings panel to open. */
        const val EXTRA_PANEL = "panel"
        /** Go to the reality check generator there. */
        const val EXTRA_DAY = "day"
        /** From "Set alarm" on the reminder: with the alarms decided it goes on to the reality checks by itself. */
        const val EXTRA_GUIDE = "guide"
        /** The tabs by their names. The first one was called Lucid; see [named]. */
        const val LUCID = "Sleep"
        const val TONIGHT = "Tonight"
        const val ALARMS = "Alarms"
        const val CALENDAR = "Calendar"
        const val SETTINGS = "Settings"
        const val TIMER = "Timer"
        const val STOPWATCH = "Stopwatch"
        const val REQ_CAL = 1
        const val REQ_NOTIF = 2
        const val REQ_NEARBY = 7
        const val REQ_MIC = 9
        private const val REQ_CAMERA = 8
        private const val REQ_PICK = 3
        private const val REQ_CLIP = 5
        private const val REQ_SAVE_ALL = 21
        private const val REQ_LOAD_ALL = 22
        /** The bottom tabs, in the order they are shown and swiped through. */
        private val SWIPED = listOf(LUCID, ALARMS, CALENDAR, TIMER, STOPWATCH)

        /** A tab as an older notification or a screen kept from before an update calls it. */
        private fun named(tab: String?) = if (tab == "Lucid") LUCID else tab

        /** True while the app is in front, when it may open the alarm screen itself. */
        @Volatile
        var showing = false
            private set

        /** The one that is on screen: another one may still be on its way out. */
        private var shown: MainActivity? = null

        /**
         * Opens the app where it already is. A second one beside it would mean a second Lucid page too, both looking after
         * the same night. With [tab] it goes there, else it stays where he left it.
         */
        fun open(ctx: android.content.Context, tab: String = "", panel: String = ""): Intent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).also {
                if (tab.isNotEmpty()) it.putExtra(EXTRA_TAB, tab)
                if (panel.isNotEmpty()) it.putExtra(EXTRA_PANEL, panel)
            }

        /** The same for a notification; each place in the app has a [code] of its own. */
        fun opening(ctx: android.content.Context, code: Int = 60, tab: String = "", panel: String = ""): android.app.PendingIntent =
            android.app.PendingIntent.getActivity(
                ctx, code, open(ctx, tab, panel), android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )

        /** The same, but false already once anything else comes over it. */
        @Volatile
        var front = false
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
    /** The saved or recent timer that shows "Play timer?", or "". */
    var timerAsk = ""
    /** The loadout whose settings are showing on the Tonight screen. */
    var editingLoadout: String? = null
    /** Changes to the default loadout that are not saved yet. */
    var loadoutDraft: Loadout? = null

    /** The night he was told already has alarms, waiting for his second tap. */
    var askedNight = ""

    /** A card of the alarm list is being dragged by its handle. */
    var sorting = false

    /** True while alarms are being selected, even with none ticked. */
    var picking = false
    /** Alarms and whole folders picked by tap and hold, and what was just deleted, for Undo. */
    val picked = LinkedHashSet<String>()
    val pickedFolders = LinkedHashSet<String>()
    var undo: Picking.Undo? = null
    private lateinit var actions: LinearLayout

    fun refreshActions() {
        Picking.bar(this, actions)
        clearOfPanel()
    }

    /** How far the panel of selecting has pushed the start of the list down. */
    private var pushed = 0

    /** The list gets room at its start for the panel over it, without anything on screen moving. */
    private fun clearOfPanel() {
        val width = resources.displayMetrics.widthPixels
        if (actions.visibility == View.VISIBLE) actions.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val need = if (actions.visibility == View.VISIBLE) actions.measuredHeight else 0
        val side = content.paddingLeft
        content.setPadding(side, side + need, content.paddingRight, content.paddingBottom)
        val by = need - pushed
        pushed = need
        if (by != 0) scroll.beforeDraw { scroll.scrollBy(0, by) }
    }

    /** Which folding panels are open. */
    val open = HashSet<String>()
    private val leftOpen = LeftOpen(open)
    private val folder = android.os.Handler(android.os.Looper.getMainLooper())

    private fun closeLeft() {
        val gone = leftOpen.close(android.os.SystemClock.elapsedRealtime())
        gone.forEach(::clearRows)
        if (LUCID in gone) lucidTab?.fold()
    }

    /** The drop-downs inside a tab's settings are kept apart from [open]. */
    private fun clearRows(name: String) {
        if (name == SETTINGS) for (rows in listOf(alarmRows, calendarRows, noticeRows, timerDefaultRows)) rows.clear()
        if (name == TIMER) timerRows.clear()
    }

    /** The drop-downs of the tab he leaves close soon. The alarm generator is part of the Alarms tab. */
    private fun leaving(to: String) {
        fun whole(name: String) = if (name == TONIGHT) ALARMS else name
        if (to != TONIGHT) guided = false
        closeLeft()
        leftOpen.back(whole(to))
        if (whole(tab) != whole(to)) foldNow(whole(tab))
    }

    /** Another tab: all he had open on this one is closed when he comes back. */
    private fun foldNow(name: String) {
        open.removeAll(drawn)
        drawn.clear()
        clearRows(name)
        leftOpen.back(name)
        if (name == LUCID) lucidTab?.fold()
    }

    /** What was open when the page was last drawn. */
    private val drawn = HashSet<String>()

    private fun foldLater(name: String) {
        leftOpen.leave(name, android.os.SystemClock.elapsedRealtime())
        folder.postDelayed({ if (!isDestroyed) closeLeft() }, LeftOpen.AFTER + 20L)
    }

    /** Open rows of the default settings, for alarms and for calendar alarms. */
    val alarmRows = Rows("default:")
    val calendarRows = Rows("calendar default:")
    val timerRows = Rows("timer:")
    /** Changed default settings that are not saved yet; null while they are as saved. */
    var alarmDraft: CalendarExtras.Extra? = null
    var noticeDraft: Ring? = null
    val noticeRows = hashSetOf<String>()
    var calendarDraft: CalendarExtras.Extra? = null
    var timerDraft: Ring? = null
    val timerDefaultRows = Rows("timer default:")

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        Fonts.size(this, base)
    }

    /** Another size of words needs every screen made anew; he stays where he was. */
    fun resize() = recreate()

    /** Where the screen was scrolled to before it was made anew. */
    private var startAt = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        Theme.load(this)
        Theme.bars(window)
        AppIcon.inRecents(this)
        savedInstanceState?.let {
            // After longer than that they are closed, like in an app that stayed alive.
            val away = android.os.SystemClock.elapsedRealtime() - it.getLong("openAt")
            if (it.getBoolean("openStays") || away in 0 until LeftOpen.AFTER) it.getStringArrayList("open")?.let { was -> open.addAll(was) }
        }
        forNotice = savedInstanceState?.getBoolean("forNotice") ?: false
        tab = named(savedInstanceState?.getString(EXTRA_TAB)) ?: named(intent.getStringExtra(EXTRA_TAB)) ?: ALARMS
        savedInstanceState?.let {
            colorKey = it.getString("colorKey") ?: ""
            before = named(it.getString("before")) ?: ALARMS
            startAt = it.getInt("scroll")
        }
        toDay = savedInstanceState == null && intent.getBooleanExtra(EXTRA_DAY, false)
        guided = tab == TONIGHT && (savedInstanceState?.getBoolean(EXTRA_GUIDE) ?: intent.getBooleanExtra(EXTRA_GUIDE, false))
        if (savedInstanceState == null) intent.getStringExtra(EXTRA_PANEL)?.let { SettingsScreen.uncover(open, it) }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.background = Theme.background(resources.displayMetrics.density)
        page = root
        root.fitsSystemWindows = true
        scroll = newPage()
        content = scroll.getChildAt(0) as LinearLayout
        val pad = (16 * resources.displayMetrics.density).toInt()
        banner = LinearLayout(this)
        banner.orientation = LinearLayout.VERTICAL
        banner.setPadding(pad * 5 / 4, pad * 3 / 4, pad * 5 / 4, pad)
        root.addView(banner, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(pad / 2, pad / 2, pad / 2, 0) })
        styleBanner()
        middle = FrameLayout(this)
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
        // The panel of selecting lies over the top of the list.
        middle.addView(actions, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        ask = LinearLayout(this)
        ask.orientation = LinearLayout.VERTICAL
        ask.visibility = View.GONE
        middle.addView(ask, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        tabs = LinearLayout(this)
        strip = HorizontalScrollView(this)
        strip.isHorizontalScrollBarEnabled = false
        strip.addView(tabs)
        root.addView(strip, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(pad / 2, pad / 4, pad / 2, pad / 2) })
        setContentView(root)
        Fonts.keep(root)
        try {
            CalendarJobService.arm(this)
        } catch (t: Throwable) {
            AlarmLog.add(this, "Calendar check not planned: " + t.javaClass.simpleName)
        }
        if (intent.action == LucidTab.ACTION) lucid().arrive(intent)
        // A restore that is waiting for its page is finished at once, whatever tab shows.
        else if (com.fatherman.lucidalarms.Backup.pending(this) || SleepSounds.unknown(this)) lucid()
        if (guided) guide()
    }

    // ---------- the Lucid tab ----------

    private var lucidTab: LucidTab? = null

    /** Made when it is first needed, then kept running until the app closes. */
    private fun lucid(): LucidTab = lucidTab ?: LucidTab(this).also {
        lucidTab = it
        it.web.visibility = View.GONE
        val soft = SoftFrame(this, it.web)
        it.web.setOnScrollChangeListener { _, _, y, _, _ ->
            soft.invalidate()
            // The gear scrolls away with the top of the page, like on the other tabs.
            lucidTop?.translationY = -y.toFloat()
        }
        // Under the card of the two generators.
        middle.addView(soft, middle.indexOfChild(ask), FrameLayout.LayoutParams(-1, -1))
        val top = LinearLayout(this)
        top.orientation = LinearLayout.VERTICAL
        lucidTop = top
        middle.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val side = (56 * resources.displayMetrics.density).toInt()
        wait = android.widget.ProgressBar(this).also { w ->
            w.indeterminateTintList = android.content.res.ColorStateList.valueOf(Theme.accent)
            w.visibility = View.GONE
            middle.addView(w, FrameLayout.LayoutParams(side, side, Gravity.CENTER))
        }
    }

    /** The warning and the gear over the top right of the Lucid page. */
    private var lucidTop: LinearLayout? = null
    /** Off while the page covers its own top: a night, a ringing alarm, a full-screen question. */
    private var lucidTopOk = true

    fun lucidGear(show: Boolean) {
        lucidTopOk = show
        lucidButtons()
        asks()
    }

    private fun lucidButtons() {
        val top = lucidTop ?: return
        top.removeAllViews()
        top.visibility = if ((tab == LUCID || besideTab == LUCID) && lucidTopOk && !staged) View.VISIBLE else View.GONE
        if (top.visibility != View.VISIBLE) return
        val pad = (16 * resources.displayMetrics.density).toInt()
        top.setPadding(pad, pad, pad, 0)
        header(Ui(this, top, Theme.page), LUCID)
        // The page leaves as much room at its top as the header takes.
        top.post { lucidTab?.room(top.height / resources.displayMetrics.density) }
    }

    /** Turns while the page is not there yet. */
    private var wait: View? = null

    /** Sleep sounds was switched on or off there: the banner may need its two permissions, or no longer. */
    fun recheck() {
        val found = Health.problems(this)
        if (found == problems) return
        problems = found
        freshen()
    }

    fun lucidReady() {
        wait?.let { middle.removeView(it) }
        wait = null
    }

    /** Its page was closed by Android; a new one is made. */
    fun lucidGone() {
        lucidReady()
        (lucidTab?.web?.parent as? View)?.let { middle.removeView(it) }
        lucidTop?.let { middle.removeView(it) }
        lucidTop = null
        lucidTopOk = true
        lucidTab?.close()
        lucidTab = null
        if (!isDestroyed) window.decorView.post { if (!isDestroyed) around() }
    }

    private var staged = false

    /** A picture over the whole screen: the tabs and the warning step aside. */
    fun lucidStage(on: Boolean) {
        staged = on
        lucidButtons()
        asks()
        strip.visibility = if (on) View.GONE else View.VISIBLE
        page.background = if (on) android.graphics.drawable.ColorDrawable(Color.BLACK) else Theme.background(resources.displayMetrics.density)
        if (on) banner.visibility = View.GONE else {
            Theme.bars(window)
            renderBanner()
        }
        page.requestApplyInsets()
    }

    /** Puts the page in front on its own tab and hides it on the others. */
    private fun aroundLucid() {
        val on = tab == LUCID
        val page = if (on) lucid() else lucidTab ?: return
        val was = page.web.visibility == View.VISIBLE
        page.web.visibility = if (on) View.VISIBLE else View.GONE
        wait?.visibility = page.web.visibility
        lucidButtons()
        scroll.visibility = if (on) View.GONE else View.VISIBLE
        if (was && !on) page.quiet()
        // The keyboard must not cover what he types there.
        @Suppress("DEPRECATION")
        window.setSoftInputMode(if (on) android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE else android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_UNSPECIFIED)
        if (!on && was) (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(page.web.windowToken, 0)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action != LucidTab.ACTION) {
            val to = named(intent.getStringExtra(EXTRA_TAB)) ?: return
            if (intent.getBooleanExtra(EXTRA_DAY, false)) return dayChecks()
            leaving(to)
            intent.getStringExtra(EXTRA_PANEL)?.let { SettingsScreen.uncover(open, it) }
            show(to)
            if (to == TONIGHT && intent.getBooleanExtra(EXTRA_GUIDE, false)) guide()
            return
        }
        show(LUCID)
        lucid().arrive(intent)
    }

    /** An empty page that scrolls. */
    private fun newPage(): ScrollView {
        val s = ScrollView(this)
        s.softEdges()
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        val pad = (16 * resources.displayMetrics.density).toInt()
        // Room at the end so the round add button never covers the last row.
        c.setPadding(pad, pad, pad, pad * 7)
        s.addView(c)
        return s
    }

    // ---------- swiping between tabs ----------

    private var downX = 0f
    private var downY = 0f
    private var mayswipe = false
    private var speed: android.view.VelocityTracker? = null
    private lateinit var middle: FrameLayout
    /** The screen being dragged in beside this one, its tab, and the side it comes from (1 is the right). */
    private var beside: View? = null
    private var besideTab = ""
    private var side = 0
    private var dragging = false
    private var gliding: android.animation.ValueAnimator? = null
    /** The Lucid page has said that this touch lies on nothing that is dragged sideways itself. */
    private var lucidFree = false

    /** The page answers a moment after the touch; until then nothing is dragged. */
    fun lucidSide(free: Boolean) {
        lucidFree = free
    }

    /** The view that moves for the open tab. */
    private val sliding: View get() = (if (tab == LUCID) lucidTab?.web?.parent as? View else null) ?: scroll

    /**
     * The screens move with the finger, like the pages of a home screen: let go past a third of the way, or with a
     * flick, and the next one glides in; otherwise it glides back. Up and down stays scrolling.
     */
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        val dp = resources.displayMetrics.density
        finger = e.actionMasked != android.view.MotionEvent.ACTION_UP && e.actionMasked != android.view.MotionEvent.ACTION_CANCEL
        // While a screen glides into place, touches wait.
        if (gliding != null) return true
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                speed?.recycle()
                speed = android.view.VelocityTracker.obtain()
                lucidFree = false
                // During a night or under a full-screen question the Lucid page stays put.
                mayswipe = tab in SWIPED && !picking && !staged && (tab != LUCID || lucidTopOk) && !slidesSideways(window.decorView, e.rawX.toInt(), e.rawY.toInt())
            }
            android.view.MotionEvent.ACTION_POINTER_DOWN -> if (!dragging) mayswipe = false
        }
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        // The finger's place on the screen, not in the view, which itself is moving.
        val seen = android.view.MotionEvent.obtain(e)
        seen.setLocation(e.rawX, e.rawY)
        speed?.addMovement(seen)
        seen.recycle()
        if (!dragging && mayswipe && !sorting &&
            // Held first, he is marking words on the page.
            (tab != LUCID || lucidFree && e.eventTime - e.downTime < 450) && e.actionMasked == android.view.MotionEvent.ACTION_MOVE) {
            if (kotlin.math.abs(dy) > 14 * dp && kotlin.math.abs(dy) >= kotlin.math.abs(dx) * 0.8f) mayswipe = false
            else if (kotlin.math.abs(dx) > 14 * dp && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.4f) {
                dragging = true
                // It starts moving from here, without a jump.
                downX = e.rawX
                // Whatever was under the finger must not take this as a tap.
                val stop = android.view.MotionEvent.obtain(e)
                stop.action = android.view.MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(stop)
                stop.recycle()
                return true
            }
        }
        if (!dragging) return super.dispatchTouchEvent(e)
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_MOVE -> drag(dx)
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                speed?.computeCurrentVelocity(1000)
                val fast = speed?.xVelocity ?: 0f
                val far = middle.translationOfPage()
                val on = beside != null && e.actionMasked == android.view.MotionEvent.ACTION_UP &&
                    (if (kotlin.math.abs(fast) > 500 * dp) fast * side < 0 else kotlin.math.abs(far) > middle.width / 3f)
                glide(on)
            }
        }
        return true
    }

    private fun View.translationOfPage() = sliding.translationX

    /** Moves both screens [dx] from where they rest. */
    private fun drag(dx: Float) {
        val to = if (dx < 0) 1 else -1
        if (dx != 0f && to != side) {
            dropBeside()
            side = to
            val next = SWIPED.getOrNull(SWIPED.indexOf(tab) + to)
            if (next != null) {
                besideTab = next
                entering(next)
                if (next == LUCID) {
                    // Its page is kept running, so it only has to be shown.
                    val web = lucid().web
                    beside = web.parent as View
                    web.visibility = View.VISIBLE
                    wait?.visibility = View.VISIBLE
                    lucidButtons()
                    lucidTab?.dayCheck()
                } else {
                    val p = newPage()
                    beside = p
                    // Under the round add button.
                    middle.addView(p, 0)
                    draw(next, p.getChildAt(0) as LinearLayout)
                    Fonts.dress(p)
                }
            }
        }
        // At either end it only gives a little.
        place(if (beside == null) dx / 5 else dx)
    }

    private fun place(x: Float) {
        sliding.translationX = x
        beside?.translationX = x + side * middle.width
        // The gear and the waiting circle belong to the Lucid page.
        val lucidAt = if (tab == LUCID) x else x + side * middle.width
        lucidTop?.translationX = lucidAt
        wait?.translationX = lucidAt
        // The add button belongs to the alarm list and travels with it.
        if (besideTab == ALARMS && beside != null) {
            add.visibility = View.VISIBLE
            add.translationX = x + side * middle.width
        } else if (tab == ALARMS) add.translationX = x
    }

    private fun glide(on: Boolean) {
        val from = sliding.translationX
        val to = if (on) -side * middle.width.toFloat() else 0f
        val a = android.animation.ValueAnimator.ofFloat(from, to)
        gliding = a
        a.duration = (120 + 160 * kotlin.math.abs(to - from) / maxOf(1, middle.width)).toLong()
        a.interpolator = android.view.animation.DecelerateInterpolator()
        a.addUpdateListener { place(it.animatedValue as Float) }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = settle(on)
        })
        a.start()
    }

    /** The dragged-in screen becomes the screen, or goes away again. */
    private fun settle(on: Boolean) {
        gliding = null
        dragging = false
        // The rest of a touch that came during the glide belongs to nothing.
        mayswipe = false
        if (isDestroyed) return
        val p = beside
        sliding.translationX = 0f
        if (on && p != null) {
            if (p is ScrollView) {
                middle.removeView(scroll)
                scroll = p
                content = p.getChildAt(0) as LinearLayout
                pushed = 0
            }
            leaving(besideTab)
            tab = besideTab
            beside = null
            p.translationX = 0f
        }
        dropBeside()
        scroll.translationX = 0f
        lucidTop?.translationX = 0f
        wait?.translationX = 0f
        add.translationX = 0f
        // The screen itself was drawn when it came in; drawing it again here would make the landing stutter.
        around()
    }

    private fun dropBeside() {
        beside?.let {
            if (it is ScrollView) middle.removeView(it) else {
                it.translationX = 0f
                lucidTab?.web?.visibility = View.GONE
                wait?.visibility = View.GONE
            }
        }
        beside = null
        besideTab = ""
        if (tab != LUCID) lucidTop?.visibility = View.GONE
        side = 0
        add.translationX = 0f
        if (tab != ALARMS) add.visibility = View.GONE
    }

    /** True if something that is itself dragged sideways is at this spot. */
    private fun slidesSideways(v: View, x: Int, y: Int): Boolean {
        if (!v.isShown) return false
        val box = android.graphics.Rect()
        if (!v.getGlobalVisibleRect(box)) return false
        val at = IntArray(2)
        v.getLocationOnScreen(at)
        if (x < at[0] || x >= at[0] + v.width || y < at[1] || y >= at[1] + v.height) return false
        if (v is android.widget.SeekBar || v is HorizontalScrollView) return true
        return v is android.view.ViewGroup && (0 until v.childCount).any { slidesSideways(v.getChildAt(it), x, y) }
    }

    private fun styleBanner() {
        val ui = Ui(this, banner)
        banner.background = ui.rounded(Theme.alert, 22, Hex.PLATE).apply { setStroke(ui.dp(3), Theme.alertText) }
    }

    private fun styleAdd(plus: ImageView) {
        val ui = Ui(this, LinearLayout(this))
        plus.setColorFilter(Theme.onAccent)
        plus.background = pressable(ui.rounded(Theme.accent, 32, Hex.REGULAR).apply { setStroke(ui.dp(3), Theme.thickLine, Hex.ROUND) }, Theme.onAccent)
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

    public override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(EXTRA_TAB, tab)
        outState.putBoolean("forNotice", forNotice)
        outState.putStringArrayList("open", ArrayList(open))
        outState.putLong("openAt", android.os.SystemClock.elapsedRealtime())
        outState.putBoolean("openStays", openedOther)
        outState.putString("colorKey", colorKey)
        outState.putString("before", before)
        outState.putBoolean(EXTRA_GUIDE, guided)
        outState.putInt("scroll", scroll.scrollY)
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
        middle.animate().cancel()
        middle.alpha = 1f
        closeLeft()
        leftOpen.back(if (tab == TONIGHT) ALARMS else tab)
        shown = this
        showing = true
        LucidTab.visible = true
        Reopen.shown()
        com.fatherman.lucidalarms.SleepRecService.quiet(10000)
        finger = false
        val rang = android.content.IntentFilter(AlarmService.ACTION_UPDATE)
        rang.addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
        rang.addAction(Intent.ACTION_TIMEZONE_CHANGED)
        rang.addAction(Intent.ACTION_TIME_CHANGED)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(changed, rang, android.content.Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(changed, rang)
        }
        Countdown.update(this)
    }

    override fun onStop() {
        super.onStop()
        // He left without deciding. Under the lock screen he has not even been here yet.
        if (seen && !openedOther && !isChangingConfigurations) guided = false
        // Not for a file or a permission he is picking, or a look at the ringing screen: he comes back to where he was.
        if (!openedOther && !isChangingConfigurations && !AlarmActivity.visible) foldLater(if (tab == TONIGHT) ALARMS else tab)
        if (!isChangingConfigurations) lucidTab?.quiet()
        if (shown === this) {
            shown = null
            showing = false
            LucidTab.visible = false
            if (!isChangingConfigurations) Reopen.hidden(this)
        }
        try {
            unregisterReceiver(changed)
        } catch (_: Throwable) {
        }
        val screenOn = getSystemService(android.os.PowerManager::class.java).isInteractive
        closeNote()
        if (!openedOther && !isChangingConfigurations && screenOn && AlarmEngine.ringing(this).isEmpty()) {
            AppIcon.apply(this)
        }
    }

    override fun onResume() {
        super.onResume()
        front = true
        openedOther = false
        problems = Health.problems(this)
        Update.check(this) { runOnUiThread { if (!isDestroyed) { renderSoon(); lucidTab?.versionChanged() } } }
        // However he gets here, a ringing alarm comes first.
        if (AlarmEngine.ringing(this).isNotEmpty()) startActivity(Intent(this, AlarmActivity::class.java))
        render()
        if (toDay) {
            toDay = false
            dayChecks()
        }
        refreshAsync()
    }

    override fun onPause() {
        front = false
        val screenOn = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        Testing.stop(this, if (screenOn) "the app was left" else "the screen turned off")
        super.onPause()
    }

    /** Only the background's colors, at once, while a finger is still on the slider. */
    fun light(value: Int) {
        (page.background as? Honeycomb)?.recolor(Theme.lit(Theme.gradientOf(this), value))
    }

    /** The background with shapes of [size] percent, while a finger is still on the slider. Its movement goes on. */
    fun shapeSize(size: Int) {
        page.background = Theme.background(resources.displayMetrics.density, size)
    }

    /** The same with a gradient of [size] percent. */
    fun gradientSize(size: Int) {
        page.background = Theme.background(resources.displayMetrics.density, spread = size)
    }

    /** The same with a gradient that swirls by [swirl]. */
    fun gradientSwirl(swirl: Int) {
        page.background = Theme.background(resources.displayMetrics.density, swirl = swirl)
    }

    /** New colors or a new pace: the background is made again and the screen redrawn. */
    fun reskin() {
        Theme.load(this)
        Theme.bars(window)
        page.background = Theme.background(resources.displayMetrics.density)
        // The round button and the warning strip are only made once.
        styleAdd(add as ImageView)
        styleBanner()
        lucidTab?.restyle()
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

    /** After the tap or slide that is being handled. */
    fun renderSoon() {
        window.decorView.post { if (!isDestroyed) render() }
    }

    /** The timer screen always starts closed, with the default sound. */
    private fun entering(name: String) {
        // What he tried out belongs to the page he leaves.
        Testing.hush(this, "another page was opened")?.let { told ->
            val hand = window.decorView
            hand.postDelayed(object : Runnable {
                override fun run() {
                    if (isDestroyed) return
                    if (finger || Folding.moving) hand.postDelayed(this, 300L) else told()
                }
            }, 300L)
        }
        if (name != TIMER) return
        open.remove(TimerScreen.SOUND)
        timerRing = null
        timerAsk = ""
    }

    fun show(name: String) {
        if (name == SETTINGS && tab != SETTINGS) before = tab
        leaving(name)
        tab = name
        entering(name)
        if (name == LUCID) lucidTab?.dayCheck()
        Picking.stop(this)
        // Before drawing, which keeps the place it finds.
        scroll.scrollTo(0, 0)
        render()
    }

    /** He came from the reminder's "Set alarm" and has not left the alarm generator or the app since. */
    private var guided = false
    /** The app has been in front of him since then. */
    private var seen = false

    private fun guide() {
        guided = true
        seen = hasWindowFocus()
        // Its page takes a moment to load, so it is ready by the time it is needed.
        window.decorView.post { if (!isDestroyed) lucid() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) seen = true
    }

    /** The alarms are decided: this page fades out and the reality check generator fades in, open. */
    private fun fadeToChecks() {
        guided = false
        middle.animate().alpha(0f).setDuration(380L).withEndAction {
            if (isDestroyed) return@withEndAction
            if (tab == TONIGHT) dayChecks()
            middle.animate().alpha(1f).setDuration(480L).start()
        }.start()
    }

    /** Opened to go to the reality check generator, once the screen is there. */
    private var toDay = false

    // ---------- the card of the two generators ----------

    /** After "Set alarm" on the reminder it lies over the end of every page until both generators are set or marked as none. */
    private lateinit var ask: LinearLayout

    /** Draws that card, or takes it away: for another day, on another page, or with nothing left to set. */
    fun asks() {
        val now = System.currentTimeMillis()
        val left = if (prefs.askCard == Planner.comingMorning(now) && prefs.reminderAt >= 0) AlarmEngine.open(this, now = now) else null
        val on = left != null && left.any && !staged && (tab != LUCID || lucidTopOk)
        val came = on && ask.visibility != View.VISIBLE
        ask.removeAllViews()
        ask.visibility = if (on) View.VISIBLE else View.GONE
        if (on) askCard(left!!)
        val dp = resources.displayMetrics.density
        if (on) ask.measure(
            View.MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val high = if (on) ask.measuredHeight else 0
        // What it covers can be scrolled out from under it.
        content.setPadding(content.paddingLeft, content.paddingTop, content.paddingRight, content.paddingLeft * (if (tab == TONIGHT) 1 else 7) + high)
        add.translationY = -high.toFloat()
        if (tab == LUCID) lucidTab?.room((high / dp).toInt())
        if (guided && tab == TONIGHT && left != null && !left.alarms) {
            if (left.checks) fadeToChecks() else guided = false
        }
        if (!came) return
        ask.translationY = high.toFloat()
        ask.animate().translationY(0f).setDuration(320L).start()
    }

    private fun askCard(left: AlarmEngine.Open) {
        val outer = Ui(this, ask, Theme.page)
        ask.setPadding(outer.dp(12), 0, outer.dp(12), outer.dp(8))
        val card = LinearLayout(this)
        // Faded, as see-through as the tabs under it.
        card.background = outer.rounded(Theme.glass(Theme.surface), 22, Hex.PLATE).apply { setStroke(outer.dp(3), Theme.thickLine) }
        card.setPadding(outer.dp(12), outer.dp(9), outer.dp(12), outer.dp(9))
        // A tap between its buttons must not reach the page under it.
        card.isClickable = true
        ask.addView(card, LinearLayout.LayoutParams(-1, -2))
        val ui = Ui(this, card, Theme.surface)
        val now = System.currentTimeMillis()
        val day = java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(Planner.comingNoon(now)))
        fun half(name: String, open: Boolean, none: Boolean, what: String, go: () -> Unit) {
            val fill = Theme.buttonFill(Theme.surface)
            val b = LinearLayout(this)
            b.orientation = LinearLayout.VERTICAL
            b.gravity = Gravity.CENTER
            b.background = pressable(ui.outlined(fill, 16, style = Hex.POINTED), Theme.ink(fill))
            b.setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
            val on = Ui(this, b, fill)
            b.addView(on.fitted(name, 15f).also { it.gravity = Gravity.CENTER; it.typeface = Fonts.medium }, LinearLayout.LayoutParams(-1, -2))
            val said = if (open) "Not set for $day" else (if (none) "None for $day" else "Set for $day") + " \u2713"
            b.addView(on.fitted(said, 12f, if (open) Theme.bad else Theme.good).also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2))
            b.contentDescription = "$what, $said"
            b.setOnClickListener { go() }
            card.addView(b, LinearLayout.LayoutParams(0, ui.dp(50), 1f).also { if (card.childCount > 0) it.marginStart = ui.dp(8) })
        }
        // A generator he hid has no part in it.
        if (prefs.showTonight) half("Wake-up alarms", left.alarms, prefs.skipMorning == Planner.comingMorning(now), prefs.tonightName) {
            if (tab == TONIGHT) scroll.smoothScrollTo(0, 0) else show(TONIGHT)
        }
        if (prefs.showChecks) half("Reality checks", left.checks, prefs.skipChecks == com.fatherman.lucidalarms.DayCue.coming(now), prefs.checkName) { dayChecks() }
        Fonts.dress(ask)
    }

    /** The Sleep tab's generator goes by the same name as its card. */
    fun checkRenamed() {
        lucidTab?.names()
    }

    /** The Sleep tab, at its reality check generator. */
    fun dayChecks() {
        if (tab != LUCID) show(LUCID)
        lucid().openDay()
    }

    /** Settings, opened at one panel. */
    fun settings(panel: String) {
        leaving(SETTINGS)
        SettingsScreen.uncover(open, panel)
        if (panel == SettingsScreen.ECHO) alarmRows.add("echo")
        show(SETTINGS)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (picking) {
            Picking.stop(this)
            render()
            return
        }
        @Suppress("DEPRECATION")
        if (tab == LUCID) return lucid().back { if (!isDestroyed) super@MainActivity.onBackPressed() }
        when (tab) {
            SETTINGS -> show(before)
            TONIGHT -> show(ALARMS)
            else -> {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    private fun header(ui: Ui, tab: String) {
        val line = ui.hrow()
        val r = ui.hrow()
        (r.layoutParams as? LinearLayout.LayoutParams)?.topMargin = ui.dp(6)
        if (tab == TONIGHT) r.addView(knob(ui, R.drawable.ic_back, "Back to alarms") { show(ALARMS) },
            LinearLayout.LayoutParams(ui.dp(52), ui.dp(56)).also { it.marginEnd = ui.dp(8) })
        val title = ui.label2(if (tab == TONIGHT) prefs.tonightName else if (tab == LUCID) "Lucidity alarms\n& Sleep stats" else tab, 30f, light = true)
        // A plate behind it, so no line of the background runs through the words.
        title.background = ui.rounded(Theme.glass(Theme.ink(Theme.ink(Theme.page))), 16)
        title.setPadding(ui.dp(14), ui.dp(2), ui.dp(16), ui.dp(4))
        if (tab == TONIGHT) {
            // Beside the two buttons and maybe the warning, on one line; the version goes under it.
            val room = resources.displayMetrics.widthPixels - 2 * ui.box.paddingLeft - ui.dp(if (problems.isEmpty()) 116 else 176)
            title.maxWidth = room
            title.maxLines = 1
            val inside = room - ui.dp(32).toFloat()
            val need = title.paint.measureText(title.text.toString())
            if (need > inside) title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, title.textSize * inside / need * 0.98f)
        }
        r.addView(title, LinearLayout.LayoutParams(-2, -2))
        val version = ui.label2(Update.text(this), 12f, Theme.dim)
        version.background = ui.rounded(Theme.glass(Theme.ink(Theme.ink(Theme.page))), 10)
        version.setPadding(ui.dp(6), ui.dp(1), ui.dp(6), ui.dp(2))
        line.addView(version, LinearLayout.LayoutParams(-2, -2))
        if (version.text.endsWith("(Old version)")) {
            val update = ui.label2("Update", 12f)
            val fill = Theme.buttonFill(ui.back)
            update.setTextColor(Theme.ink(fill))
            update.background = pressable(ui.outlined(fill, 10), Theme.ink(fill))
            update.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(5))
            update.setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Update.download(Update.newest(this)))))
                } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(this, "No browser found to download with", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            line.addView(update, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = ui.dp(6) })
            // Beside it, the way to the phone's security page, where Auto Blocker is.
            val security = ui.label2("Security", 12f)
            security.setTextColor(Theme.ink(fill))
            security.background = pressable(ui.outlined(fill, 10), Theme.ink(fill))
            security.setPadding(ui.dp(10), ui.dp(4), ui.dp(10), ui.dp(5))
            security.setOnClickListener {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))
                } catch (_: android.content.ActivityNotFoundException) {
                    android.widget.Toast.makeText(this, "Open Settings, then Security and privacy", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            line.addView(security, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = ui.dp(6) })
        }
        r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        warnKnob(ui, r)
        val closing = tab == SETTINGS
        r.addView(knob(ui, if (closing) R.drawable.ic_close else R.drawable.ic_gear,
            if (closing) "Close settings" else "Open settings") { show(if (closing) before else SETTINGS) },
            LinearLayout.LayoutParams(ui.dp(52), ui.dp(56)))
    }

    /** The warning beside the gear while a phone setting is off, with how many. A tap puts the banner away or brings it back. */
    private fun warnKnob(ui: Ui, r: LinearLayout) {
        if (problems.isEmpty()) return
        val warn = ui.label2("\u26A0\u200A${problems.size}", 18f, Theme.warn)
        // It lies on its own dark or light button, not on the background.
        warn.setTextColor(Theme.fit(Theme.warn, Theme.under))
        warn.setShadowLayer(0f, 0f, 0f, 0)
        warn.gravity = Gravity.CENTER
        warn.includeFontPadding = false
        warn.maxLines = 1
        warn.typeface = Fonts.bold
        warn.contentDescription = "${problems.size} to fix, " + if (bannerHidden()) "show them" else "hide them"
        warn.background = pressable(ui.frame(10, Hex.REGULAR).apply { setStroke(ui.dp(3), Theme.thickLine, Hex.ROUND) }, Theme.ink(Theme.under))
        warn.setOnClickListener {
            prefs.hiddenProblems = if (bannerHidden()) emptySet() else problems.map { it.name }.toSet()
            warn.contentDescription = "${problems.size} to fix, " + if (bannerHidden()) "show them" else "hide them"
            renderBanner()
        }
        r.addView(warn, LinearLayout.LayoutParams(ui.dp(52), ui.dp(48)).also { it.marginEnd = ui.dp(8) })
    }

    /** A filled hexagon of its own, like a cell of the background that can be pressed. */
    private fun knob(ui: Ui, picture: Int, what: String, onClick: () -> Unit): ImageView {
        val i = ImageView(this)
        i.setImageResource(picture)
        val color = Theme.blend(Theme.accent, Theme.surface, 0.45f)
        i.setColorFilter(Theme.ink(color))
        i.setPadding(ui.dp(14), ui.dp(16), ui.dp(14), ui.dp(16))
        i.background = pressable(ui.rounded(color, 28, Hex.REGULAR).apply { setStroke(ui.dp(3), Theme.thickLine, Hex.ROUND) }, Theme.ink(color))
        i.contentDescription = what
        i.setOnClickListener { onClick() }
        return i
    }

    fun render() {
        val y = if (startAt > 0) startAt else scroll.scrollY
        startAt = 0
        content.removeAllViews()
        draw(tab, content)
        drawn.clear()
        drawn.addAll(open)
        around()
        // Before anything of it is seen, so nothing jumps.
        scroll.beforeDraw { scroll.scrollTo(0, y) }
    }

    /** Everything around the screen itself: the warning, the round button, the bar of selecting and the tabs. */
    private fun around() {
        renderBanner()
        add.visibility = if (tab == ALARMS && !picking) View.VISIBLE else View.GONE
        refreshActions()
        aroundLucid()
        asks()
        renderTabs()
        Fonts.dress(page)
    }

    /** A finger is on the screen. */
    private var finger = false

    /** Draws again because something changed by itself: never under a finger, or while something is moving. */
    private fun freshen() {
        if (isDestroyed) return
        if (finger || sorting || dragging || gliding != null || Folding.moving) {
            page.removeCallbacks(later)
            page.postDelayed(later, 300L)
            return
        }
        // Screens with something half typed or half picked are not redrawn under his thumb.
        if (tab == ALARMS || tab == CALENDAR || tab == SETTINGS) render() else renderBanner()
    }

    private val later = Runnable { freshen() }

    /** An alarm rang, was turned off or was only a notification: the list is not what it was. */
    private val changed = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            if (intent?.action == android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED) {
                val found = Health.problems(this@MainActivity)
                if (found == problems) return
                problems = found
            }
            // Another time zone while the app is open: alarms move along and are drawn at their new times.
            if (intent?.action == Intent.ACTION_TIMEZONE_CHANGED || intent?.action == Intent.ACTION_TIME_CHANGED) {
                problems = Health.problems(this@MainActivity)
                refreshAsync()
            }
            freshen()
        }
    }

    /** What is wrong in the phone's settings. Asking Android takes a moment, so not every drawing does it. */
    var problems: List<Health.Item> = emptyList()
        internal set(v) {
            field = v
            // Fixed ones are forgotten, so the banner is back should they come back.
            val hidden = prefs.hiddenProblems
            val still = hidden.filter { name -> v.any { it.name == name } }.toSet()
            if (still != hidden) prefs.hiddenProblems = still
        }

    /** He put the banner away, and nothing new is wrong since. */
    private fun bannerHidden() = problems.all { it.name in prefs.hiddenProblems }

    /** Fills [into] with the screen called [name]. */
    private fun draw(name: String, into: LinearLayout) {
        // The Lucid tab is a page of its own over this one.
        if (name == LUCID) return
        // Room below only where the round button would cover the last row.
        into.setPadding(into.paddingLeft, into.paddingTop, into.paddingRight, into.paddingLeft * if (name == ALARMS) 7 else 1)
        val ui = Ui(this, into, Theme.page)
        header(ui, name)
        when (name) {
            TONIGHT -> TonightScreen(this).render(ui)
            CALENDAR -> CalendarScreen(this).render(ui)
            SETTINGS -> SettingsScreen(this).render(ui)
            TIMER -> TimerScreen(this).render(ui)
            STOPWATCH -> StopwatchScreen(this).render(ui)
            else -> AlarmsScreen(this).render(ui)
        }
    }

    /** One line along the bottom; more tabs than fit would scroll sideways. */
    private fun renderTabs() {
        tabs.removeAllViews()
        val bar = Ui(this, tabs, Theme.surface)
        val items = listOf(
            LUCID to R.drawable.ic_tab_lucid, ALARMS to R.drawable.ic_tab_alarm, CALENDAR to R.drawable.ic_tab_calendar,
            TIMER to R.drawable.ic_tab_timer, STOPWATCH to R.drawable.ic_tab_stopwatch
        )
        // See-through, so the moving background shows between the tabs.
        strip.background = bar.rounded(Theme.glass(Theme.surface), 26, Hex.PLATE).apply { setStroke(bar.dp(3), Theme.thickLine) }
        val rim = bar.dp(4) + (bar.dp(3) * Theme.thickBorder).toInt()
        strip.setPadding(rim, rim - bar.dp(2), rim, rim - bar.dp(2))
        val margin = (16 * resources.displayMetrics.density).toInt() / 2
        val width = (resources.displayMetrics.widthPixels - 2 * margin - 2 * rim) / items.size
        // Tonight is opened from the alarm list, so that tab stays lit on it.
        val lit = if (tab == TONIGHT) ALARMS else tab
        for ((name, picture) in items) {
            val on = name == lit
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            val color = if (on) Theme.accent else Theme.buttonFill(Theme.under)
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
        val gone = problems.isEmpty() || staged || bannerHidden()
        banner.visibility = if (gone) View.GONE else View.VISIBLE
        if (gone) return
        val ui = Ui(this, banner, Theme.alert)
        ui.text(Health.title(problems), Color.WHITE, 17f, true)
        // The rest move up as these are fixed, so the banner never covers the whole screen.
        for (item in problems.take(3)) ui.fixRow(item.problem) { SettingsScreen(this).fix(item) }
        if (problems.size > 3) ui.text("${problems.size - 3} more after these", Theme.alertText, 13f)
    }

    fun refreshAsync() {
        Thread {
            // An error here must not close the app.
            try {
                refreshNow()
            } catch (t: Throwable) {
                AlarmLog.add(this, "Error while checking: " + t.javaClass.simpleName + ": " + t.message)
            }
        }.start()
    }

    private fun refreshNow() {
        AlarmEngine.ensureTomorrow(this)
        if (Scheduler.hasCalendarPermission(this)) {
            Scheduler.refresh(this)
            CalendarJobService.arm(this)
        } else {
            AlarmEngine.syncSafely(this)
        }
        fun show(first: Boolean) {
            val found = Health.problems(this)
            runOnUiThread {
                if (problems == found && !first) return@runOnUiThread
                problems = found
                freshen()
            }
        }
        show(true)
        // Takes a few seconds if something is wrong.
        Notices.health(this)
        show(false)
    }

    /** What to do with the next imported sound; without it, it becomes the usual one. */
    private var onSound: ((String) -> Unit)? = null
    private var onSeveral: (() -> Unit)? = null
    /** The files being picked are for the notification list. */
    private var forNotice = false

    /** One file goes to [then]; with several at once nothing is chosen and [redraw] shows them. */
    fun pickSound(then: ((String) -> Unit)? = null, redraw: () -> Unit = this::render, notice: Boolean = false) {
        forNotice = notice
        onSound = then
        onSeveral = redraw
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/mp4", "video/*"))
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_PICK)
    }

    /** Where the backup goes, or which one to read (see Backup). */
    fun pickBackup(save: Boolean) = try {
        @Suppress("DEPRECATION")
        startActivityForResult(backupIntent(save), if (save) REQ_SAVE_ALL else REQ_LOAD_ALL)
    } catch (_: android.content.ActivityNotFoundException) {
        openedOther = false
        toast("This phone has no app for files")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode >= 4000) {
            lucid().result(requestCode, resultCode, data)
            return
        }
        if (resultCode != RESULT_OK || data == null) return
        // Several come as a list, a single one mostly by itself.
        val list = data.clipData
        val files = if (list != null) (0 until list.itemCount).mapNotNull { list.getItemAt(it).uri } else listOfNotNull(data.data)
        if (files.isEmpty()) return
        if (requestCode == REQ_PICK) importAll(files, "Importing", this::readSound) { key ->
            val then = onSound
            if (then != null) then(key) else render()
        }
        if (requestCode == REQ_SAVE_ALL) withLucid { Backup.save(this, files[0], it) }
        if (requestCode == REQ_LOAD_ALL) Backup.open(this, files[0])
        if (requestCode == REQ_CLIP) importAll(files, "Adding", this::readClip) { m ->
            if (m.clip.to >= Clips.MAX_SECONDS * 1000) toast("Added the first 5 minutes of " + m.name)
            val then = onClip
            if (then != null) then(m) else render()
        }
    }

    /** Has the Lucid page gather its part of the backup first; [then] hears whether that worked. */
    fun withLucid(then: (Boolean) -> Unit) = lucid().collect(then)

    /** What to do with the next file for "Play after dismiss". */
    private var onClip: ((Music) -> Unit)? = null

    /** A sound or video file from the phone; only its sound is kept. */
    fun pickClip(redraw: () -> Unit, then: (Music) -> Unit) {
        onClip = then
        onSeveral = redraw
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "video/*"))
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_CLIP)
    }

    /** Adds the sound of the file at [uri] to the list, whole and under its own name. */
    /** Reads the files one after another. One that cannot be read never stops the others. */
    private fun <T : Any> importAll(files: List<Uri>, words: String, read: (Uri) -> T?, one: (T) -> Unit) {
        toast(if (files.size == 1) "$words..." else "$words ${files.size} files...")
        Thread {
            val made = files.mapNotNull(read)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                val lost = files.size - made.size
                if (files.size == 1) {
                    if (made.isEmpty()) toast("That file has no sound that can be played")
                    else {
                        toast("Added")
                        one(made[0])
                    }
                } else {
                    toast("Added ${made.size} of ${files.size} files" + if (lost > 0) ". The others have no sound that can be played" else "")
                    onSeveral?.invoke() ?: render()
                }
                onSound = null
                onClip = null
                onSeveral = null
            }
        }.start()
    }

    /** The file's own name. */
    private fun nameOf(uri: Uri, usual: String): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: usual

    private fun readClip(uri: Uri): Music? {
        val copy = File(cacheDir, "import.tmp")
        return try {
            contentResolver.openInputStream(uri)?.use { i -> copy.outputStream().use { o -> i.copyTo(o) } }
            Clips.decode(copy.absolutePath)?.let { s ->
                val m = Music(java.util.UUID.randomUUID().toString().take(8), Sounds.plain(nameOf(uri, "My file")), Clip(0, s.ms))
                Clips.write(Clips.original(this, m.id), s)
                Clips.save(this, m.id, s, m.clip)
                PlayFiles.save(this, m)
                m
            }
        } catch (t: Throwable) {
            AlarmLog.add(this, "File not read: " + t.javaClass.simpleName)
            null
        } finally {
            copy.delete()
        }
    }

    /** Copies a sound into the app and gives its key, or null if it cannot be played. */
    private fun readSound(uri: Uri): String? {
        val part = File(Storage.ctx(applicationContext).filesDir, "import.tmp")
        return try {
            contentResolver.openInputStream(uri)?.use { input -> part.outputStream().use { out -> input.copyTo(out) } }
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
            val safe = nameOf(uri, "my sound").replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").replace('~', '_').take(60)
            val folder = if (forNotice) Sounds.noticeDir(applicationContext) else Sounds.dir(applicationContext)
            var at = System.currentTimeMillis()
            // Two files may be done within the same moment.
            while (File(folder, "$at~$safe").exists()) at++
            val dest = File(folder, "$at~$safe")
            if (plays && part.renameTo(dest)) (if (forNotice) Sounds.NOTE else "file:") + dest.name else null
        } catch (_: Throwable) {
            null
        } finally {
            part.delete()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        problems = Health.problems(this)
        refreshAsync()
        render()
        if (requestCode == REQ_CAMERA) {
            if (Codes.allowed(this)) withCameraNow?.invoke()
            withCameraNow = null
        }
    }

    private var withCameraNow: (() -> Unit)? = null

    /** Does [run] once the camera is allowed, and asks for that first if needed. */
    fun withCamera(run: () -> Unit) {
        val name = android.Manifest.permission.CAMERA
        when {
            Codes.allowed(this) -> run()
            // After two refusals Android ignores the question, so only the settings page helps.
            prefs.askedCamera && !shouldShowRequestPermissionRationale(name) -> {
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                toast("Tap Permissions, then Camera, then Allow")
            }
            else -> {
                prefs.askedCamera = true
                withCameraNow = run
                requestPermissions(arrayOf(name), REQ_CAMERA)
            }
        }
    }

    override fun onDestroy() {
        lucidTab?.close()
        lucidTab = null
        page.removeCallbacks(later)
        window.decorView.removeCallbacks(noteGone)
        closeNote()
        // Closed by him, not only turned or made anew: what he did not save goes.
        if (isFinishing) Draft.clear()
        super.onDestroy()
    }
}
