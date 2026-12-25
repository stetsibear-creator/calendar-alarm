package com.fatherman.calendaralarm

import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.View

/** Shows or hides the second border of [this], which says that it also takes a double tap. */
fun View.twice(on: Boolean) {
    val b = background
    if (b is Hex) b.twice = on
    if (b is LayerDrawable) for (i in 0 until b.numberOfLayers) (b.getDrawable(i) as? Hex)?.twice = on
}

/**
 * One tap does [tap] at once, a second one within [WAIT] does [again]. The inner border is there while two taps are needed, and gone
 * for as long as one more is enough; [alone] comes when none followed. [tap] must not build [v] anew, or the second tap would find another button.
 */
class TwoTaps(private val v: View, private val tap: () -> Unit, private val alone: () -> Unit = {}, private val again: () -> Unit) {
    companion object {
        const val WAIT = 1_000L
        /** The one waiting for its second tap. A tap on another ends that. */
        private var waiting: TwoTaps? = null
    }

    private var until = 0L
    private val over = Runnable {
        rest()
        alone()
    }

    init {
        show()
        v.setOnClickListener {
            if (SystemClock.uptimeMillis() < until) {
                rest()
                again()
            } else {
                waiting?.rest()
                waiting = this
                until = SystemClock.uptimeMillis() + WAIT
                v.postDelayed(over, WAIT)
                show()
                tap()
            }
        }
    }

    private fun rest() {
        v.removeCallbacks(over)
        until = 0L
        if (waiting === this) waiting = null
        show()
    }

    /** Call it after giving [v] another background. */
    fun show() = v.twice(SystemClock.uptimeMillis() >= until)
}
