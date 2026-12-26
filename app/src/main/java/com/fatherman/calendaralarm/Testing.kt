package com.fatherman.calendaralarm

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup

/** Everything he can try out in the app. It ends with the place it was started in, and never outlives the app being open. */
object Testing {
    private val hand = Handler(Looper.getMainLooper())

    /** On the button of a test that is running, so closing a drop-down knows what is inside. */
    fun mark(v: View) = v.setTag(R.id.testing, true)

    fun inside(v: View): Boolean = v.getTag(R.id.testing) != null || v is ViewGroup && (0 until v.childCount).any { inside(v.getChildAt(it)) }

    /** Quiet at once. What it gives back draws the buttons again, for when nothing is moving any more. */
    fun hush(ctx: Context, why: String = ""): (() -> Unit)? {
        LightService.stopTest(ctx, why)
        val told = listOfNotNull(RingTest.hush(), ClipPlayer.hushTest())
        return if (told.isEmpty()) null else ({ for (t in told) t() })
    }

    fun stop(ctx: Context, why: String = "") {
        hush(ctx, why)?.invoke()
    }

    /** False if the app is not in front: then nothing may start. */
    fun allowed(ctx: Context) = ctx !is MainActivity || MainActivity.front

    /** Looks twice a second whether the app is still in front, for as long as something is tried out. The last net under everything else. */
    fun watch(ctx: Context) {
        if (ctx !is Activity) return
        hand.removeCallbacksAndMessages(null)
        hand.postDelayed(object : Runnable {
            override fun run() {
                if (RingTest.what == null && ClipPlayer.testing.isEmpty()) return
                if (MainActivity.front) hand.postDelayed(this, 500L) else stop(ctx)
            }
        }, 500L)
    }
}
