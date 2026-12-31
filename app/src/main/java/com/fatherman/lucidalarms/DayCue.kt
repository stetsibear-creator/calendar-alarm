package com.fatherman.lucidalarms

import com.fatherman.calendaralarm.appIcon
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
import com.fatherman.calendaralarm.Planner
import com.fatherman.calendaralarm.Prefs
import com.fatherman.calendaralarm.RandomSound
import com.fatherman.calendaralarm.Sounds
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// Reality checks: each generated day is a folder of its own on the Alarms tab, with its own times, settings and sound files, so one
// that still runs after midnight and the next day's stand beside each other. One exact alarm at a time: when it fires, the next one is
// set first, then the cue plays (unless a night is running or an alarm is ringing).
object DayCue {
    private val lock = Any()
    private const val MIN = 60000L
    private val NOON get() = JSONObject().put("start", 720).put("end", 780)

    private fun pi(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 7, Intent(c, DayCueReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    // a night (Start until the sleep session ends) pauses daytime cues; a stuck flag expires after 14 hours
    fun held(c: Context): Boolean {
        val p = Store.prefs(c)
        val plan = p.getString("nightPlan", "{}") ?: "{}"
        if (plan == "{}" || plan.isEmpty()) return false
        return System.currentTimeMillis() - p.getLong("nightPlanAt", 0L) < 14 * 3600000L
    }

    // ---------- times ----------

    /** Not inside any quiet time. One from before the generator has the days of the week it counts on (0 = Sunday). */
    fun allowed(cfg: JSONObject, t: Long): Boolean {
        val k = Calendar.getInstance()
        k.timeInMillis = t
        val m = k.get(Calendar.HOUR_OF_DAY) * 60 + k.get(Calendar.MINUTE)
        val d = k.get(Calendar.DAY_OF_WEEK) - 1
        val q = cfg.optJSONArray("quiet") ?: return true
        for (i in 0 until q.length()) {
            val r = q.optJSONObject(i) ?: continue
            val days = r.optJSONArray("days")
            fun on(day: Int) = days == null || (0 until days.length()).any { days.optInt(it, -1) == day }
            val f = r.optInt("from", 0)
            val to = r.optInt("to", 0)
            val hit = if (f == to) on(d) else if (f < to) on(d) && m >= f && m < to
            else on(d) && m >= f || on((d + 6) % 7) && m < to
            if (hit) return false
        }
        return true
    }

    private fun gapMs(cfg: JSONObject): Long {
        val lo = cfg.optInt("lo", 25).coerceIn(1, 600)
        val hi = maxOf(lo, cfg.optInt("hi", 35).coerceIn(1, 600))
        return ((lo + Math.random() * (hi - lo)) * 60000.0).toLong()
    }

    /** A random gap after [from]. If that lands in a quiet time, the gap is counted again from its end. 0 with none before [until]. */
    private fun nextTime(cfg: JSONObject, from: Long, until: Long): Long {
        var t = from + gapMs(cfg)
        while (t < until && !allowed(cfg, t)) {
            var u = (t / MIN + 1) * MIN
            while (u < until && !allowed(cfg, u)) u += MIN
            t = u + gapMs(cfg)
        }
        return if (t < until) t else 0L
    }

    fun times(cfg: JSONObject, from: Long, until: Long): List<Long> {
        val out = ArrayList<Long>()
        var t = nextTime(cfg, from, until)
        while (t > 0L && out.size < 1500) {
            out.add(t)
            t = nextTime(cfg, t, until)
        }
        return out
    }

    /** The day that reality checks and alarms are set for now, as "2027-1-12": today before noon, otherwise tomorrow. */
    fun coming(now: Long = System.currentTimeMillis()) = Planner.comingMorning(now).substringAfter(':')

    /** When the active hours of [day] begin and end. Ending no later than they begin, they end on the day after. */
    fun window(day: String, cfg: JSONObject): Pair<Long, Long> {
        val s = cfg.optInt("start", 540)
        val e = cfg.optInt("end", 1260)
        val (y, m, d) = day.split('-').map { it.toInt() }
        fun at(plus: Int, minutes: Int) = Calendar.getInstance().also {
            it.clear()
            it.set(y, m - 1, d + plus, minutes / 60, minutes % 60)
        }.timeInMillis
        return at(0, s) to at(if (e <= s) 1 else 0, e)
    }

    /** "Tue" */
    fun name(day: String): String = SimpleDateFormat("EEE", Locale.getDefault()).format(Date(window(day, NOON).first))

    // ---------- the folders ----------

    /** One time of a day. [own] has what was changed for this one alone: "vol" and "sound". */
    class Check(val at: Long, val on: Boolean, val own: JSONObject? = null) {
        fun with(at: Long = this.at, on: Boolean = this.on, own: JSONObject? = this.own) = Check(at, on, own)
    }

    /** One generated day. [none] was switched off by "No reality checks". The sound files are "dc" and [slot] times ten plus their place. */
    class Day(val day: String, val slot: Int, val cfg: JSONObject, val zone: String, val paused: Boolean, val none: Boolean, val list: List<Check>, val made: Int = list.size) {
        /** [made] is how many were set for the day at first; the ones that are over or deleted still count in it. */
        fun ahead(now: Long) = list.filter { it.at > now }
        /** All its times are over; it stays [STAYS] longer, like the folder of a finished night. */
        fun over(now: Long) = ahead(now).isEmpty()
        fun gone(now: Long) = over(now) && (list.maxOfOrNull { it.at } ?: 0L) + STAYS <= now
        /** Something of it will still be heard. */
        fun on(now: Long) = !paused && list.any { it.on && it.at > now }
        fun with(cfg: JSONObject = this.cfg, zone: String = this.zone, paused: Boolean = this.paused, none: Boolean = this.none, list: List<Check> = this.list, slot: Int = this.slot, made: Int = this.made) =
            Day(day, slot, cfg, zone, paused, none, list, made)

        fun json(): JSONObject = JSONObject().put("day", day).put("slot", slot).put("cfg", cfg).put("zone", zone).put("paused", paused).put("none", none).put("made", made)
            .put("list", JSONArray().also { a -> for (k in list) a.put(JSONObject().put("at", k.at).put("on", k.on).putOpt("own", k.own)) })
    }

    private fun checksOf(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.map { Check(it.optLong("at"), it.optBoolean("on", true), it.optJSONObject("own")) }

    private fun read(o: JSONObject): Day? {
        if (!o.optString("day").matches(Regex("\\d{4}-\\d{1,2}-\\d{1,2}"))) return null
        val list = checksOf(o.optJSONArray("list"))
        return Day(
            o.getString("day"), o.optInt("slot"), o.optJSONObject("cfg") ?: JSONObject(), o.optString("zone").ifEmpty { TimeZone.getDefault().id },
            o.optBoolean("paused"), o.optBoolean("none"), list, o.optInt("made", list.size)
        )
    }

    private fun stored(c: Context): List<Day> {
        carryOver(c)
        val a = try { JSONArray(Store.prefs(c).getString("dayFolders", "[]") ?: "[]") } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { read(it) }
    }

    private fun save(c: Context, all: List<Day>) =
        Store.prefs(c).edit().putString("dayFolders", JSONArray().also { a -> for (d in all) a.put(d.json()) }.toString()).commit()

    /** The day that was running when the app was still switched on for "today" becomes a folder like any other. */
    private fun carryOver(c: Context) {
        val p = Store.prefs(c)
        if (!p.contains("dayUntil")) return
        val until = p.getLong("dayUntil", 0L)
        val cfg = try { JSONObject(p.getString("dayCfg", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        val list = try { checksOf(JSONArray(p.getString("dayList", "[]") ?: "[]")) } catch (e: Exception) { emptyList() }
        val s = cfg.optInt("start", 540)
        val e = cfg.optInt("end", 1260)
        // The day its hours began on.
        val k = Calendar.getInstance()
        k.timeInMillis = if (s == e) p.getLong("dayStamp", until) else until
        if (s > e) k.add(Calendar.DAY_OF_MONTH, -1)
        val day = "" + k.get(Calendar.YEAR) + "-" + (k.get(Calendar.MONTH) + 1) + "-" + k.get(Calendar.DAY_OF_MONTH)
        val old = Day(day, 0, cfg, p.getString("dayZone", null) ?: TimeZone.getDefault().id, p.getBoolean("dayPaused", false), false, list)
        val edit = p.edit()
        for (key in listOf("dayUntil", "dayCfg", "dayList", "dayPaused", "dayStamp", "daySig", "dayZone")) edit.remove(key)
        if (until > 0L && list.isNotEmpty()) edit.putString("dayFolders", JSONArray().put(old.json()).toString())
        edit.commit()
    }

    private const val STAYS = 60 * MIN

    /** The folders that are there, also those that finished within the hour, the earliest day first. */
    fun days(c: Context, now: Long = System.currentTimeMillis()): List<Day> =
        synchronized(lock) { stored(c).filter { !it.gone(now) }.sortedBy { window(it.day, it.cfg).first } }

    private fun change(c: Context, day: String, edit: (Day) -> Day?) {
        synchronized(lock) {
            save(c, stored(c).mapNotNull { if (it.day == day) edit(it) else it })
            armNext(c)
        }
    }

    private fun arm(c: Context, at: Long): String {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        if (at <= 0L) { am.cancel(pi(c)); return "ok" }
        return try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
            "ok"
        } catch (e: SecurityException) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c)); "ok" } catch (e2: Exception) { "need-exact" }
        }
    }

    /** Has Android wake the app for the next one of all folders. Those that are over are remembered as done, and go an hour later. */
    private fun armNext(c: Context): String {
        val now = System.currentTimeMillis()
        val all = stored(c)
        val (live, over) = all.partition { it.ahead(now).isNotEmpty() }
        if (over.isNotEmpty()) {
            over.filter { !it.paused }.maxByOrNull { window(it.day, it.cfg).first }?.let { Store.prefs(c).edit().putString("dayOver", it.day).apply() }
            if (over.any { it.gone(now) }) save(c, all.filter { !it.gone(now) })
        }
        return arm(c, live.filter { !it.paused }.flatMap { it.list }.filter { it.on && it.at > now }.minOfOrNull { it.at } ?: 0L)
    }

    // ---------- the generator ----------

    /** Makes the folder of the coming day in place of the one it may have: {"n": how many} or {"err": "hours", "over" or "none"}. */
    fun make(c: Context, json: String, now: Long = System.currentTimeMillis()): JSONObject {
        val cfg = JSONObject(json)
        if (cfg.optInt("start", -1) !in 0..1439 || cfg.optInt("end", -1) !in 0..1439) return JSONObject().put("err", "hours")
        val day = coming(now)
        val (from, until) = window(day, cfg)
        if (until <= now) return JSONObject().put("err", "over")
        val ahead = times(cfg, maxOf(from, now), until).map { Check(it, true) }
        // Set after its hours began, the times before now are in it switched off, as in the folder of the alarms.
        val list = (if (from < now) times(cfg, from, now).map { Check(it, false) } else emptyList()) + ahead
        if (ahead.isEmpty()) return JSONObject().put("err", "none")
        val slot = cfg.optInt("slot").coerceIn(0, 9)
        cfg.remove("slot")
        val told = synchronized(lock) {
            save(c, stored(c).filter { it.day != day } + Day(day, slot, cfg, TimeZone.getDefault().id, false, false, list))
            Prefs(c).skipChecks = ""
            armNext(c)
        }
        return JSONObject().put("n", ahead.size).put("arm", told)
    }

    /** Sound files that no folder uses. */
    private fun freeSlot(c: Context): Int = stored(c).map { it.slot }.let { used -> (0..9).first { it !in used } }

    /** What the page shows of the coming day. */
    fun state(c: Context, now: Long = System.currentTimeMillis()): JSONObject = synchronized(lock) {
        val day = coming(now)
        val f = days(c, now).firstOrNull { it.day == day && !it.over(now) }
        JSONObject().put("day", day).put("name", name(day)).put("today", Planner.group(now).substringAfter(':') == day)
            .put("there", f != null).put("set", f?.on(now) == true).put("none", Prefs(c).skipChecks == day).put("slot", freeSlot(c))
    }

    /** True once the coming day has its reality checks, or he said it gets none. */
    fun handled(c: Context, now: Long = System.currentTimeMillis()): Boolean {
        val day = coming(now)
        return Prefs(c).skipChecks == day || Store.prefs(c).getString("dayOver", "") == day || days(c, now).any { it.day == day && it.on(now) }
    }

    /** The coming day has a folder, only it is switched off. */
    fun switchedOff(c: Context, now: Long = System.currentTimeMillis()): Boolean = coming(now).let { day -> days(c, now).any { it.day == day && !it.over(now) && !it.on(now) } }

    /** Everything [handled] goes by, for the log. */
    fun seen(c: Context, now: Long = System.currentTimeMillis()): String = "coming day " + coming(now) + ", none " + Prefs(c).skipChecks.ifEmpty { "-" } +
        ", over " + (Store.prefs(c).getString("dayOver", "") ?: "").ifEmpty { "-" } + ", folders " + days(c, now).joinToString { d ->
            d.day + " " + d.list.count { it.on && it.at > now } + " on of " + d.list.size + (if (d.paused) " paused" else "")
        }.ifEmpty { "none" }

    /** "No reality checks" for the coming day, or that taken back: the ones it switched off are on again. */
    fun none(c: Context, on: Boolean) {
        val day = coming()
        Prefs(c).skipChecks = if (on) day else ""
        change(c, day) { if (on && !it.paused) it.with(paused = true, none = true) else if (!on && it.none) it.with(paused = false, none = false) else it }
    }

    fun setCheck(c: Context, day: String, at: Long, on: Boolean) = change(c, day) { d -> d.with(list = d.list.map { if (it.at == at) it.with(on = on) else it }) }

    // ---------- changes by hand ----------

    /** When the clock shows [minutes] within [day]: after midnight where its hours run past it. */
    fun timeOn(day: String, cfg: JSONObject, minutes: Int): Long {
        val s = cfg.optInt("start", 540)
        val (y, m, d) = day.split('-').map { it.toInt() }
        return Calendar.getInstance().also {
            it.clear()
            it.set(y, m - 1, d + if (cfg.optInt("end", 1260) <= s && minutes < s) 1 else 0, minutes / 60, minutes % 60)
        }.timeInMillis
    }

    private fun owns(old: JSONObject?, vol: Int?, sound: String?): JSONObject? {
        if (vol == null && sound == null) return old
        return JSONObject(old?.toString() ?: "{}").also { o ->
            if (vol != null) o.put("vol", vol)
            if (sound != null) o.put("sound", sound)
        }
    }

    /** One time of [day] moved or given its own volume or sound; null leaves that as it was. */
    fun changeCheck(c: Context, day: String, at: Long, to: Long, vol: Int?, sound: String?) = change(c, day) { d ->
        d.with(list = d.list.map { if (it.at == at) it.with(at = to, on = true, own = owns(it.own, vol, sound)) else it }.sortedBy { it.at })
    }

    fun removeCheck(c: Context, day: String, at: Long) = change(c, day) { d -> d.with(list = d.list.filter { it.at != at }) }

    /**
     * Everything still to come on [day] at once. New hours or gaps plan the rest anew; a volume or sound counts for all
     * of them, over what single ones were given. False, with nothing changed, if the new hours leave no time.
     */
    fun changeRest(c: Context, day: String, start: Int, end: Int, lo: Int, hi: Int, vol: Int?, sound: String?, now: Long = System.currentTimeMillis()): Boolean {
        var fits = true
        change(c, day) { d ->
            val cfg = JSONObject(d.cfg.toString())
            val anew = cfg.optInt("start", 540) != start || cfg.optInt("end", 1260) != end || cfg.optInt("lo", 25) != lo || cfg.optInt("hi", 35) != hi
            cfg.put("start", start).put("end", end).put("lo", lo).put("hi", maxOf(lo, hi))
            if (vol != null) cfg.put("vol", vol)
            if (sound != null) cfg.put("sound", sound)
            val (from, until) = window(day, cfg)
            val list = if (anew) times(cfg, maxOf(now, from), until).map { Check(it, true) } else d.list.filter { it.at > now }.map { k ->
                val own = k.own?.let { JSONObject(it.toString()) }
                if (vol != null) own?.remove("vol")
                if (sound != null) own?.remove("sound")
                k.with(own = own)
            }
            if (list.isEmpty()) {
                fits = false
                d
            } else (d.list.filter { it.at <= now } + list).let { all -> d.with(cfg = cfg, list = all, made = if (anew) all.size else d.made) }
        }
        return fits
    }

    /** The folder's switch. On again, that day has reality checks after all. */
    fun pause(c: Context, day: String, paused: Boolean) {
        if (!paused && Prefs(c).skipChecks == day) Prefs(c).skipChecks = ""
        change(c, day) { it.with(paused = paused, none = false) }
    }

    fun delete(c: Context, day: String) = change(c, day) { null }

    // ---------- backup: the folders travel with the page, which makes their sound files anew ----------

    fun keep(c: Context): String = JSONArray().also { a -> for (d in days(c)) if (!d.over(System.currentTimeMillis())) a.put(d.json()) }.toString()

    /** The page's data was replaced: what was planned goes, and the page puts the folders of the backup back. */
    fun replaced(c: Context) = synchronized(lock) {
        save(c, emptyList())
        Store.prefs(c).edit().putBoolean("dayBack", true).remove("dayOver").apply()
        armNext(c)
    }

    /** True once after [replaced]. */
    fun takeBack(c: Context): Boolean {
        val p = Store.prefs(c)
        return p.getBoolean("dayBack", false).also { if (it) p.edit().remove("dayBack").apply() }
    }

    fun put(c: Context, json: String) {
        val d = read(JSONObject(json)) ?: return
        synchronized(lock) { save(c, stored(c).filter { it.day != d.day } + d) }
        moved(c)
    }

    // ---------- the phone ----------

    /** Another time zone: everything goes by the clock there. A day that has begun is planned anew from now on, the others only move. */
    fun moved(c: Context, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val here = TimeZone.getDefault()
            save(c, stored(c).map { d ->
                val was = TimeZone.getTimeZone(d.zone)
                val last = d.list.lastOrNull()?.at ?: now
                if (was.id == here.id || was.getOffset(now) == here.getOffset(now) && was.getOffset(last) == here.getOffset(last)) return@map d.with(zone = here.id)
                fun shift(t: Long) = t + was.getOffset(t) - here.getOffset(t)
                val (from, until) = window(d.day, d.cfg)
                // When it began by the clock he had before.
                val began = from + here.getOffset(from) - was.getOffset(from)
                if (began > now) return@map d.with(zone = here.id, list = d.list.map { it.with(at = shift(it.at)) })
                d.with(zone = here.id, list = d.list.filter { it.at <= now } + times(d.cfg, maxOf(now, from), until).map { Check(it, true) })
            })
            armNext(c)
        }
    }

    // after a restart or app update Android forgets the alarm: set it again
    fun restore(c: Context) { synchronized(lock) { armNext(c) } }

    /** The folder whose time this is, a little late at most. */
    fun due(c: Context, now: Long): Day? = stored(c).filter { !it.paused }.mapNotNull { d ->
        d.list.filter { it.on && it.at in now - 10 * MIN..now + 1500L }.maxOfOrNull { it.at }?.let { d to it }
    }.maxByOrNull { it.second }?.first

    fun fired(c: Context) {
        val now = System.currentTimeMillis()
        val d = synchronized(lock) { due(c, now).also { armNext(c) } } ?: return
        val own = d.list.filter { it.on && it.at in now - 10 * MIN..now + 1500L }.maxByOrNull { it.at }?.own
        val cfg = JSONObject(d.cfg.toString())
        for (key in listOf("vol", "sound")) own?.opt(key)?.let { cfg.put(key, it) }
        if (held(c) || AlarmService.ringing || com.fatherman.calendaralarm.AlarmService.running) return
        try {
            val i = Intent(c, DayCueService::class.java).putExtra("slot", d.slot).putExtra("cfg", cfg.toString())
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        } catch (e: Exception) { NightService.err(c, "dayCue", e) }
    }
}

class DayCueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The phone stays awake until the service holds its own lock.
        try { context.getSystemService(android.os.PowerManager::class.java)?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "lucid:day")?.acquire(10_000L) } catch (e: Exception) { }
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
    private var wake: android.os.PowerManager.WakeLock? = null
    private var busy = false
    private var done = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (busy) return START_NOT_STICKY
        busy = true
        // With the screen off the phone would fall asleep before or during the cue.
        try { wake = getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "lucid:daycue").also { it.acquire(45_000L) } } catch (e: Exception) { }
        try { play(intent) } catch (e: Exception) { NightService.err(this, "dayCue", e); finish() }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel("daycue") == null) {
            val ch = NotificationChannel("daycue", "Reality checks", NotificationManager.IMPORTANCE_MIN)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val n = Notification.Builder(this, "daycue")
            .appIcon(this)
            .setContentTitle("Reality check")
            .setContentText("Do a reality check now")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(17, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(17, n)
    }

    private fun play(intent: Intent?) {
        val cfg = JSONObject(intent?.getStringExtra("cfg") ?: "{}")
        val cw = cfg.optJSONArray("cw")
        var pick = 0
        if (cw != null && cw.length() > 0) {
            var tot = 0.0
            for (i in 0 until cw.length()) tot += cw.optDouble(i, 0.0)
            var r = Math.random() * tot
            pick = cw.length() - 1
            for (i in 0 until cw.length()) { r -= cw.optDouble(i, 0.0); if (r <= 0) { pick = i; break } }
        }
        // A sound picked by hand on the Alarms tab takes the place of the ones the page made.
        val key = cfg.optString("sound").takeIf { it.isNotEmpty() }?.let { Sounds.notice(this, RandomSound.pick(this, it)) }
        val f = Store.fileOf(this, "dc" + ((intent?.getIntExtra("slot", 0) ?: 0) * 10 + pick))
        if (key == null && !f.exists()) { finish(); return }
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
                    if (key == null) setDataSource(f.absolutePath)
                    else Sounds.fileFor(this@DayCueService, key)?.let { setDataSource(it.absolutePath) }
                        ?: resources.openRawResourceFd(Sounds.builtinFor(key).resId).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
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
        try { if (wake?.isHeld == true) wake?.release() } catch (e: Exception) { }
        if (!done) { done = true; h.removeCallbacksAndMessages(null); try { mp?.release() } catch (e: Exception) { }; if (raised) { try { MediaVol.restore(this) } catch (e: Exception) { } } }
        super.onDestroy()
    }
}
