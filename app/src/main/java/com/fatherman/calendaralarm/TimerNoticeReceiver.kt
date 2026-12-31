package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Puts a running timer's countdown back after it was swiped away. */
class TimerNoticeReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ID = "id"
        const val PAUSE = "pause"
        const val RESUME = "resume"
        const val CANCEL = "cancel"
        /** The X while it is red. It cancels however late the tap arrives. */
        const val SURE = "sure"

        /** Which timer's X was tapped once, and until when a second tap counts. */
        private var asked = ""
        private var until = 0L

        fun asks(id: String) = id == asked && android.os.SystemClock.elapsedRealtime() < until
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_ID) ?: return
        when (intent.action) {
            PAUSE -> return TimerScreen.pause(context, id)
            RESUME -> return TimerScreen.resume(context, id)
            SURE -> return cancel(context, id)
            CANCEL -> {
                // Tapped again before the red one was drawn.
                if (asks(id)) return cancel(context, id)
                asked = id
                until = android.os.SystemClock.elapsedRealtime() + ASKS
                show(context, id)
                // Never goAsync here: Android holds the second tap back until this one is finished, so it always came too late.
                val app = context.applicationContext
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (!asks(id)) show(app, id) }, ASKS + 50L)
                return
            }
        }
        // Swiped away: it is put back.
        show(context, id)
    }

    private fun cancel(context: Context, id: String) {
        asked = ""
        TimerScreen.cancel(context, id)
    }

    private fun show(context: Context, id: String) {
        val held = TimerScreen.paused(context)[id]
        if (held != null) {
            if (TimerScreen.counts(context, id)) Notices.timer(context, id, "", 0L, held)
            return
        }
        val t = AlarmEngine.all(context).firstOrNull { it.id == id } ?: return
        if (!t.ringing && t.ring?.countdown != false && t.fireAt > System.currentTimeMillis() + 500L) Notices.timer(context, id, t.title, t.fireAt)
    }
}
