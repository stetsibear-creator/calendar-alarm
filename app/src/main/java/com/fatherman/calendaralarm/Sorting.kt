package com.fatherman.calendaralarm

import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

/** The order he dragged alarms and folders into, as one list of keys. What was never dragged keeps its usual order. */
object ListOrder {
    fun key(a: Alarm) = "a:" + a.id.substringBefore('@')
    fun key(f: Folder) = "f:" + f.id

    /** [items] in his order; ones he never moved, such as new ones, come after those. */
    fun <T> sorted(items: List<T>, order: List<String>, key: (T) -> String): List<T> {
        val place = order.withIndex().associate { it.value to it.index }
        return items.sortedBy { place[key(it)] ?: Int.MAX_VALUE }
    }

    /** The whole order after one part of the list was put in the order of [part]. [alive] are the keys still in use. */
    fun moved(order: List<String>, part: List<String>, alive: Set<String>): List<String> {
        val inside = part.toSet()
        return order.filter { it !in inside && it in alive } + part.distinct()
    }

    fun renamed(order: List<String>, old: String, new: String) = order.map { if (it == old) new else it }.distinct()
}

/** The thin handle at the far left of a card. It works once [sortable] knows the cards it lies among. */
fun Ui.handle(key: String): ImageView {
    val h = ImageView(act)
    h.setImageResource(R.drawable.ic_drag)
    h.setColorFilter(Theme.fit(Theme.dim, back))
    h.contentDescription = "Drag to move"
    h.tag = "drag:$key"
    return h
}

/**
 * While one of [list]'s cards is dragged it is drawn whole, also past the end of the list and over what comes after it,
 * up to the edges of the page. What this gives back ends it.
 */
fun Ui.uncut(list: android.view.ViewGroup): () -> Unit {
    class Was(val v: android.view.ViewGroup, val children: Boolean, val padding: Boolean, val z: Float, val outline: android.view.ViewOutlineProvider?)
    val was = ArrayList<Was>()
    var v: Any? = list
    while (v is android.view.ViewGroup && v !is ScrollView) {
        was.add(Was(v, v.clipChildren, v.clipToPadding, v.translationZ, v.outlineProvider))
        v.outlineProvider = null
        v.clipChildren = false
        v.clipToPadding = false
        v.translationZ = dp(8).toFloat()
        v = v.parent
    }
    return {
        for (w in was) {
            w.v.clipChildren = w.children
            w.v.clipToPadding = w.padding
            w.v.translationZ = w.z
            w.v.outlineProvider = w.outline
        }
    }
}

/** How solid a dragged card is: it fades the further it is past the end of the part it can be moved in. */
fun fadeOutside(top: Float, bottom: Float, room: Int): Float {
    val out = maxOf(-top, bottom - room, 0f) / maxOf(1f, bottom - top)
    return 0.92f * (1f - 0.7f * out.coerceAtMost(1f))
}

/**
 * Lets the cards of [list] trade places by their handles; card i has the key [keys] i. They may differ in height.
 * Near the top or bottom of the screen the page moves along.
 */
fun Ui.sortable(app: MainActivity, list: LinearLayout, keys: List<String>, onMove: (List<String>) -> Unit) {
    if (keys.size < 2 || list.childCount != keys.size) return
    keys.forEachIndexed { from, key ->
        val card = list.getChildAt(from)
        val handle = card.findViewWithTag<View>("drag:$key") ?: return@forEachIndexed
        var startY = 0f
        var fingerY = 0f
        var startScroll = 0
        var target = from
        // Where each of the others is or is gliding to, so a glide is started only once.
        val moved = IntArray(keys.size)
        var page: ScrollView? = null
        var whole = {}
        // The first card has no gap above it, so the second one tells how wide it is.
        val gap = (list.getChildAt(1).layoutParams as LinearLayout.LayoutParams).topMargin
        fun step() = card.height + gap

        fun follow() {
            val dy = fingerY - startY + ((page?.scrollY ?: 0) - startScroll)
            card.translationY = dy
            val top = card.top + dy
            val bottom = top + card.height
            card.alpha = fadeOutside(top, bottom, list.height)
            target = from
            for (i in 0 until list.childCount) {
                if (i == from) continue
                val other = list.getChildAt(i)
                val middle = other.top + other.height / 2f
                val shift = when {
                    i > from && bottom > middle -> { target = maxOf(target, i); -step() }
                    i < from && top < middle -> { target = minOf(target, i); step() }
                    else -> 0
                }
                if (moved[i] == shift) continue
                moved[i] = shift
                other.animate().translationY(shift.toFloat()).setDuration(120).start()
            }
        }

        val along = object : Runnable {
            override fun run() {
                val p = page ?: return
                if (!app.sorting) return
                val at = IntArray(2)
                p.getLocationOnScreen(at)
                val edge = dp(80)
                val by = when {
                    fingerY < at[1] + edge -> -dp(9)
                    fingerY > at[1] + p.height - edge -> dp(9)
                    else -> 0
                }
                if (by != 0) {
                    p.scrollBy(0, by)
                    follow()
                }
                p.postDelayed(this, 16L)
            }
        }

        handle.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    list.parent?.requestDisallowInterceptTouchEvent(true)
                    app.sorting = true
                    var up: android.view.ViewParent? = list.parent
                    while (up != null && up !is ScrollView) up = up.parent
                    page = up as? ScrollView
                    startY = e.rawY
                    fingerY = e.rawY
                    startScroll = page?.scrollY ?: 0
                    target = from
                    moved.fill(0)
                    card.elevation = dp(8).toFloat()
                    card.alpha = 0.92f
                    whole()
                    whole = uncut(list)
                    handle.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    page?.postDelayed(along, 16L)
                }
                MotionEvent.ACTION_MOVE -> {
                    fingerY = e.rawY
                    follow()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    app.sorting = false
                    val to = if (e.actionMasked == MotionEvent.ACTION_UP) target else from
                    // It slides into its place, and only then the list is drawn again.
                    var rest = 0
                    for (i in minOf(from, to)..maxOf(from, to)) if (i != from) {
                        rest += list.getChildAt(i).height + gap
                    }
                    if (to < from) rest = -rest
                    if (to == from) for (i in 0 until list.childCount) if (i != from) list.getChildAt(i).animate().translationY(0f).setDuration(120).start()
                    card.animate().translationY(rest.toFloat()).alpha(1f).setDuration(120).withEndAction {
                        card.elevation = 0f
                        whole()
                        whole = {}
                        if (to != from) {
                            val new = keys.toMutableList()
                            new.add(to, new.removeAt(from))
                            onMove(new)
                        }
                    }.start()
                }
            }
            true
        }
    }
}
