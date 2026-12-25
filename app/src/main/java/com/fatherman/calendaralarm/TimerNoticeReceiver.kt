package com.fatherman.calendaralarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Puts a running timer's countdown back after it was swiped away. */
class TimerNoticeReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_ID = "id"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val id = intent?.getStringExtra(EXTRA_ID) ?: return
        val t = AlarmEngine.all(context).firstOrNull { it.id == id } ?: return
        if (!t.ringing && t.ring?.countdown != false && t.fireAt > System.currentTimeMillis() + 500L) Notices.timer(context, id, t.title, t.fireAt)
    }
}
