package com.fatherman.lucidalarms

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

// Daytime reality check cues: one exact alarm at a time. When it fires, the next one is set first,
// then the cue plays (unless it is a quiet time, outside the active hours, a night is running, or an alarm is ringing).
object DayCue {
    private fun pi(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 7, Intent(c, DayCueReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun cfg(c: Context): JSONObject = try { JSONObject(Store.prefs(c).getString("dayCfg", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    // a night (Start until the sleep session ends) pauses daytime cues; a stuck flag expires after 14 hours
    fun held(c: Context): Boolean {
        val p = Store.prefs(c)
        val plan = p.getString("nightPlan", "{}") ?: "{}"
        if (plan == "{}" || plan.isEmpty()) return false
        return System.currentTimeMillis() - p.getLong("nightPlanAt", 0L) < 14 * 3600000L
    }

    private fun minuteOf(t: Long): Int { val k = Calendar.getInstance(); k.timeInMillis = t; return k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE) }
    private fun dowOf(t: Long): Int { val k = Calendar.getInstance(); k.timeInMillis = t; return k.get(Calendar.DAY_OF_WEEK) - 1 } // 0 = Sunday

    private fun hasDay(days: org.json.JSONArray, d: Int): Boolean {
        for (k in 0 until days.length()) if (days.optInt(k, -1) == d) return true
        return false
    }

    // inside the daily active hours and not inside any quiet time
    fun allowed(cfg: JSONObject, t: Long): Boolean {
        val m = minuteOf(t); val d = dowOf(t)
        val s = cfg.optInt("start", 540); val e = cfg.optInt("end", 1260)
        val inWin = if (s == e) true else if (s < e) (m >= s && m < e) else (m >= s || m < e)
        if (!inWin) return false
        val q = cfg.optJSONArray("quiet") ?: return true
        for (i in 0 until q.length()) {
            val r = q.optJSONObject(i) ?: continue
            val days = r.optJSONArray("days") ?: continue
            val f = r.optInt("from", 0); val to = r.optInt("to", 0)
            val hit = if (f == to) hasDay(days, d)
            else if (f < to) (hasDay(days, d) && m >= f && m < to)
            else ((hasDay(days, d) && m >= f) || (hasDay(days, (d + 6) % 7) && m < to))
            if (hit) return false
        }
        return true
    }

    private fun gapMs(cfg: JSONObject): Long {
        val lo = cfg.optInt("lo", 25).coerceIn(1, 600)
        val hi = maxOf(lo, cfg.optInt("hi", 35).coerceIn(1, 600))
        return ((lo + Math.random() * (hi - lo)) * 60000.0).toLong()
    }

    // a random gap after "from"; if that lands outside the allowed time, wait for the next allowed minute and add a gap again
    fun nextTime(cfg: JSONObject, from: Long): Long {
        var t = from + gapMs(cfg)
        var n = 0
        while (!allowed(cfg, t) && n < 40) {
            var u = (t / 60000L + 1) * 60000L
            var k = 0
            while (!allowed(cfg, u) && k < 14 * 24 * 60) { u += 60000L; k++ }
            if (k >= 14 * 24 * 60) return 0L
            t = u + gapMs(cfg)
            n++
        }
        return if (allowed(cfg, t)) t else 0L
    }

    private fun arm(c: Context, at: Long): String {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        Store.prefs(c).edit().putLong("dayNext", at).apply()
        if (at <= 0L) { am.cancel(pi(c)); return "ok" }
        return try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
            "ok"
        } catch (e: SecurityException) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c)); "ok" } catch (e2: Exception) { "need-exact" }
        }
    }

    // ---------- one day's list of checks: made when he switches them on, gone when the active hours end ----------
    class Check(val at: Long, val on: Boolean)

    fun checks(c: Context): List<Check> {
        val a = try { JSONArray(Store.prefs(c).getString("dayList", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Check(it.optLong("at"), it.optBoolean("on", true)) }
    }

    fun until(c: Context): Long = Store.prefs(c).getLong("dayUntil", 0L)
    fun live(c: Context, now: Long = System.currentTimeMillis()): Boolean = now < until(c)
    fun paused(c: Context): Boolean = Store.prefs(c).getBoolean("dayPaused", false)

    private fun keep(c: Context, list: List<Check>) {
        val a = JSONArray()
        for (k in list) a.put(JSONObject().put("at", k.at).put("on", k.on))
        Store.prefs(c).edit().putString("dayList", a.toString()).apply()
    }

    /** When the active hours that are running, or come next, are over. */
    fun windowEnd(cfg: JSONObject, from: Long): Long {
        val s = cfg.optInt("start", 540); val e = cfg.optInt("end", 1260)
        if (s == e) return from + 24 * 3600000L
        val k = Calendar.getInstance(); k.timeInMillis = from
        k.set(Calendar.HOUR_OF_DAY, e / 60); k.set(Calendar.MINUTE, e % 60); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0)
        if (k.timeInMillis <= from) k.add(Calendar.DAY_OF_MONTH, 1)
        return k.timeInMillis
    }

    fun times(cfg: JSONObject, from: Long, until: Long): List<Long> {
        val out = ArrayList<Long>()
        var t = nextTime(cfg, from)
        while (t > 0L && t < until && out.size < 1500) { out.add(t); t = nextTime(cfg, t) }
        return out
    }

    private fun schedule(j: JSONObject) = listOf("start", "end", "lo", "hi", "quiet").joinToString("|") { j.opt(it).toString() }

    private fun armNext(c: Context): String {
        val now = System.currentTimeMillis()
        val next = if (paused(c) || !live(c, now)) 0L else checks(c).firstOrNull { it.on && it.at > now }?.at ?: 0L
        return arm(c, next)
    }

    // the page sent its settings. "day" is when he switched the checks on: only a new one makes a new list
    fun set(c: Context, json: String): String {
        val j = JSONObject(json)
        val p = Store.prefs(c)
        p.edit().putString("dayCfg", json).apply()
        val stamp = j.optLong("day", 0L)
        if (!j.optBoolean("on", false) || stamp <= 0L) { clear(c); return "off" }
        val now = System.currentTimeMillis()
        val fresh = stamp != p.getLong("dayStamp", 0L)
        if (!fresh && !live(c, now)) { clear(c); return "off" }
        val sig = schedule(j)
        if (fresh || sig != p.getString("daySig", "")) {
            val end = windowEnd(j, now)
            val past = if (fresh) emptyList() else checks(c).filter { it.at <= now }
            keep(c, past + times(j, now, end).map { Check(it, true) })
            p.edit().putLong("dayStamp", stamp).putLong("dayUntil", end).putString("daySig", sig).putString("dayZone", java.util.TimeZone.getDefault().id).apply()
            if (fresh) p.edit().putBoolean("dayPaused", false).apply()
        }
        return armNext(c)
    }

    fun setCheck(c: Context, at: Long, on: Boolean) {
        keep(c, checks(c).map { if (it.at == at) Check(at, on) else it })
        armNext(c)
    }

    fun pause(c: Context, paused: Boolean) {
        Store.prefs(c).edit().putBoolean("dayPaused", paused).apply()
        armNext(c)
    }

    /** No checks today. The stamp stays, so the page sending the same settings again does not bring them back. */
    fun clear(c: Context) {
        keep(c, emptyList())
        Store.prefs(c).edit().putLong("dayUntil", 0L).apply()
        arm(c, 0L)
    }

    /** Another time zone: the rest of today's checks go by the clock there. */
    fun moved(c: Context, now: Long = System.currentTimeMillis()) {
        val p = Store.prefs(c)
        val end = until(c)
        val here = java.util.TimeZone.getDefault()
        val was = p.getString("dayZone", null)?.let { java.util.TimeZone.getTimeZone(it) } ?: here
        if (end <= 0L || was.getOffset(now) == here.getOffset(now)) { armNext(c); return }
        val j = cfg(c)
        val to = if (j.optInt("start", 540) == j.optInt("end", 1260)) end else end + was.getOffset(end) - here.getOffset(end)
        if (to <= now) { clear(c); return }
        keep(c, checks(c).filter { it.at <= now } + times(j, now, to).map { Check(it, true) })
        p.edit().putLong("dayUntil", to).putString("dayZone", here.id).apply()
        armNext(c)
    }

    // after a restart or app update Android forgets the alarm: set it again
    fun restore(c: Context) { armNext(c) }

    fun fired(c: Context) {
        val j = cfg(c)
        val now = System.currentTimeMillis()
        val due = live(c, now) && !paused(c)
        armNext(c)
        if (!due || !allowed(j, now) || held(c) || AlarmService.ringing || com.fatherman.calendaralarm.AlarmService.running) return
        try {
            val i = Intent(c, DayCueService::class.java)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        } catch (e: Exception) { NightService.err(c, "dayCue", e) }
    }
}

class DayCueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { DayCue.fired(context) } catch (e: Exception) { NightService.err(context, "dayFired", e) }
    }
}

// Plays one cue. If other audio is playing: ask for audio focus 1 s before (apps usually pause or mute), play over
// the same volume the phone has (media volume is NOT raised), give focus back 1 s after. If nothing else is playing,
// media volume goes to max for the cue (like the night cues) and then comes back.
class DayCueService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private var raised = false
    private var busy = false
    private var done = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (busy) return START_NOT_STICKY
        busy = true
        try { play() } catch (e: Exception) { NightService.err(this, "dayCue", e); finish() }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel("daycue") == null) {
            val ch = NotificationChannel("daycue", "Daytime reality check", NotificationManager.IMPORTANCE_MIN)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val n = Notification.Builder(this, "daycue")
            .setSmallIcon(com.fatherman.calendaralarm.R.drawable.ic_lucid)
            .setContentTitle("Reality check")
            .setContentText("Do a reality check now")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(17, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(17, n)
    }

    private fun play() {
        val cfg = DayCue.cfg(this)
        val cw = cfg.optJSONArray("cw")
        var pick = 0
        if (cw != null && cw.length() > 0) {
            var tot = 0.0
            for (i in 0 until cw.length()) tot += cw.optDouble(i, 0.0)
            var r = Math.random() * tot
            pick = cw.length() - 1
            for (i in 0 until cw.length()) { r -= cw.optDouble(i, 0.0); if (r <= 0) { pick = i; break } }
        }
        val f = Store.fileOf(this, "dc$pick")
        if (!f.exists()) { finish(); return }
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // not during a phone call
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION || am.mode == AudioManager.MODE_RINGTONE) { finish(); return }
        val other = am.isMusicActive
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        if (other) {
            try {
                if (Build.VERSION.SDK_INT >= 26) {
                    val rq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attrs).setOnAudioFocusChangeListener { }.build()
                    focus = rq
                    am.requestAudioFocus(rq)
                }
            } catch (e: Exception) { }
        }
        val vol = cfg.optDouble("vol", 40.0).coerceIn(1.0, 100.0) / 100.0
        h.postDelayed({
            if (done) return@postDelayed
            try {
                val g = (vol * vol).toFloat().coerceIn(0f, 1f)
                if (!other) { MediaVol.max(this); raised = true }
                mp = MediaPlayer().apply {
                    setAudioAttributes(attrs)
                    setDataSource(f.absolutePath)
                    prepare()
                    setVolume(g, g)
                    setOnCompletionListener { h.postDelayed({ finish() }, if (other) 1000L else 0L) }
                    start()
                }
            } catch (e: Exception) { NightService.err(this, "dayCue", e); finish() }
        }, if (other) 1000L else MediaVol.btLead(this))
        // never hang around
        h.postDelayed({ finish() }, 40000L)
    }

    private fun finish() {
        if (done) return
        done = true
        h.removeCallbacksAndMessages(null)
        try { mp?.release() } catch (e: Exception) { }
        mp = null
        if (raised) { try { MediaVol.restore(this) } catch (e: Exception) { }; raised = false }
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= 26) focus?.let { am.abandonAudioFocusRequest(it) }
        } catch (e: Exception) { }
        try { stopForeground(true) } catch (e: Exception) { }
        stopSelf()
    }

    override fun onDestroy() {
        if (!done) { done = true; h.removeCallbacksAndMessages(null); try { mp?.release() } catch (e: Exception) { }; if (raised) { try { MediaVol.restore(this) } catch (e: Exception) { } } }
        super.onDestroy()
    }
}
