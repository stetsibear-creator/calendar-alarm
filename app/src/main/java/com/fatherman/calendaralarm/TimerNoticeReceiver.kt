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
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_ID) ?: return
        when (intent.action) {
            PAUSE -> return TimerScreen.pause(context, id)
            RESUME -> return TimerScreen.resume(context, id)
            CANCEL -> return TimerScreen.cancel(context, id)
        }
        // Swiped away: it is put back.
        val held = TimerScreen.paused(context)[id]
        if (held != null) {
            if (TimerScreen.counts(context, id)) Notices.timer(context, id, "", 0L, held)
            return
        }
        val t = AlarmEngine.all(context).firstOrNull { it.id == id } ?: return
        if (!t.ringing && t.ring?.countdown != false && t.fireAt > System.currentTimeMillis() + 500L) Notices.timer(context, id, t.title, t.fireAt)
    }
}
