package com.fatherman.calendaralarm

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

/**
 * Opens and closes every dropdown in one calm movement: the card slowly grows or folds up, what is in it fades,
 * its arrow turns, and everything below glides along. A dropdown is the view with the tag "fold:" and its name;
 * its first child is the title.
 */
object Folding {
    const val ARROW = "arrow"
    /** A title whose own look only belongs to it while open. */
    const val HEAD = "head"
    private const val OPEN_MS = 480L
    private const val CLOSE_MS = 560L
    private val calm = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private var running: ValueAnimator? = null
    /** A dropdown is on its way: the page must not be drawn anew until it is there. */
    val moving get() = running != null
    private val closedHeights = HashMap<String, Int>()

    /** [turnOver] turns over the dropdown that [inside] is in, and draws the page again. [toTitle] also brings its title into view. */
    fun turn(inside: View, isOpen: Boolean, toTitle: ((View) -> Unit)? = null, turnOver: () -> Unit) {
        // One at a time; the one before is finished at once.
        running?.end()
        if (!inside.isAttachedToWindow) return
        val whole = wholeOf(inside)
        val page = pageOf(inside)
        // What he tries out inside it ends now; its button is only drawn again once nothing moves.
        val told = if (isOpen && whole != null && Testing.inside(whole)) Testing.hush(inside.context, "its drop-down was closed") else null
        val change = {
            told?.invoke()
            turnOver()
        }
        if (whole == null || page == null || whole.height == 0) return change()
        val mark = whole.tag as String
        if (isOpen) close(page, whole, mark, toTitle, change) else open(page, whole, mark, change)
    }

    private fun open(page: ScrollView, before: ViewGroup, mark: String, change: () -> Unit) {
        val small = before.height
        val at = top(page, before) - page.scrollY
        closedHeights[mark] = small
        change()
        page.beforeDraw {
            val whole = page.findViewWithTag<View>(mark) as? ViewGroup ?: return@beforeDraw
            // The title stays under his finger.
            page.scrollTo(0, reach(page, top(page, whole) - at))
            move(page, whole, small, OPEN_MS, { it }) {}
        }
    }

    private fun close(page: ScrollView, whole: ViewGroup, mark: String, toTitle: ((View) -> Unit)?, change: () -> Unit) {
        val gap = (8 * page.resources.displayMetrics.density).toInt()
        val guess = whole.getChildAt(0).bottom + whole.paddingBottom
        val small = closedHeights[mark]?.takeIf { abs(it - guess) < gap * 3 } ?: guess
        // Never further than the page will go once this is closed.
        val most = maxOf(0, page.getChildAt(0).height - (whole.height - small) - page.height)
        val from = page.scrollY
        val to = (if (toTitle != null) top(page, whole) - gap else from).coerceIn(0, most)
        move(page, whole, small, CLOSE_MS, { f ->
            page.scrollTo(0, from + Math.round((to - from) * f))
            1 - f
        }) {
            // The page was drawn again during the movement: what moved is no longer part of it.
            if (!whole.isAttachedToWindow) return@move change()
            val at = top(page, whole) - page.scrollY
            change()
            page.beforeDraw {
                val v = page.findViewWithTag<View>(mark) ?: return@beforeDraw
                page.scrollTo(0, reach(page, top(page, v) - if (toTitle != null) gap else at))
                java.io.File("build/shots").takeIf { it.isDirectory }?.let { d -> java.io.File(d, "dbg.txt").appendText("DBG shut $mark top=${top(page, v)} child=${page.getChildAt(0).height} page=${page.height} y=${page.scrollY} " + (page.getChildAt(0) as ViewGroup).let { l -> List(l.childCount) { l.getChildAt(it).height } } + "\n") }
                toTitle?.invoke(v)
            }
        }
    }

    /** [step] gives how far open it is for how far the movement is. */
    private fun move(page: ScrollView, whole: ViewGroup, small: Int, ms: Long, step: (Float) -> Float, done: () -> Unit) {
        val fades = List(whole.childCount) { whole.getChildAt(it).alpha }
        val a = ValueAnimator.ofFloat(0f, 1f)
        fun lay() {
            // The page may have been drawn again for another reason.
            if (whole.isAttachedToWindow) place(page, whole, small, step(a.animatedValue as Float), fades)
        }
        // A layout in between puts everything at its full size, so it is placed once more before it is seen.
        val again = ViewTreeObserver.OnPreDrawListener {
            lay()
            true
        }
        val watched = page.viewTreeObserver
        watched.addOnPreDrawListener(again)
        a.duration = ms
        a.interpolator = calm
        a.addUpdateListener { lay() }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                (if (watched.isAlive) watched else page.viewTreeObserver).removeOnPreDrawListener(again)
                running = null
                done()
            }
        })
        running = a
        a.start()
        lay()
    }

    private fun place(page: ScrollView, whole: ViewGroup, small: Int, open: Float, fades: List<Float>) {
        val less = Math.round((whole.measuredHeight - small) * (1 - open)).coerceAtLeast(0)
        for (i in 1 until minOf(whole.childCount, fades.size)) whole.getChildAt(i).alpha = fades[i] * open
        val head = whole.getChildAt(0) ?: return
        head.findViewWithTag<View>(ARROW)?.rotation = 90 * open
        if (head.tag == HEAD) head.background?.alpha = Math.round(255 * open)
        // Each card around it is shorter by the same, and what comes after moves up by that.
        val list = page.getChildAt(0)
        var v: View = whole
        while (v !== list) {
            val up = v.parent as? ViewGroup ?: break
            v.bottom = v.top + v.measuredHeight - less
            if ((up as? LinearLayout)?.orientation == LinearLayout.VERTICAL)
                for (i in up.indexOfChild(v) + 1 until up.childCount) up.getChildAt(i).translationY = -less.toFloat()
            v = up
        }
    }

    private fun wholeOf(v: View): ViewGroup? {
        var up: Any? = v
        while (up is View) {
            if ((up.tag as? String)?.startsWith("fold:") == true) return up as? ViewGroup
            up = up.parent
        }
        return null
    }

    private fun pageOf(v: View): ScrollView? {
        var up = v.parent
        while (up != null && up !is ScrollView) up = up.parent
        return up as? ScrollView
    }

    private fun top(page: ScrollView, v: View): Int {
        val at = Rect(0, 0, v.width, v.height)
        page.offsetDescendantRectToMyCoords(v, at)
        return at.top
    }

    /** Never further than the page goes, so nothing empty shows below its end. */
    private fun reach(page: ScrollView, y: Int) = y.coerceIn(0, maxOf(0, page.getChildAt(0).height - page.height))
}
