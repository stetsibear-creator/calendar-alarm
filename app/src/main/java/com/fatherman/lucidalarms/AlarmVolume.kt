package com.fatherman.lucidalarms

import android.content.Context
import android.media.AudioManager
import com.fatherman.calendaralarm.AlarmStore

// Clock's alarms and the ones of this tab both raise the phone's alarm volume and put it back. When the two ring at the
// same time, the volume from before the first of them is the one that comes back, and only once the last one is over.
object AlarmVolume {
    /** What to put back later, if the volume is [now] at this moment. */
    fun before(c: Context, now: Int): Int = AlarmStore(c).savedVolume.takeIf { it >= 0 } ?: held(c) ?: now

    /** The volume from before an alarm or test of this tab that has not ended yet. */
    private fun held(c: Context): Int? = Store.prefs(c).let { p -> listOf("savedVol", "savedVolT").map { p.getInt(it, -1) }.firstOrNull { it >= 0 } }

    /** One of Clock's alarms still needs the volume, and puts it back itself. */
    fun clockHolds(c: Context) = AlarmStore(c).savedVolume >= 0

    /** An app that was closed by the phone while something played could not put the volume back: done at the next start. */
    fun afterCutOff(c: Context) {
        MediaVol.restore(c)
        val was = held(c) ?: return
        if (!clockHolds(c)) try {
            (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).setStreamVolume(AudioManager.STREAM_ALARM, was, 0)
        } catch (e: Exception) { }
        Store.prefs(c).edit().putInt("savedVol", -1).putInt("savedVolT", -1).apply()
    }
}
