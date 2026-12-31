package com.fatherman.calendaralarm

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Timers like other clock apps: wheels, saved presets and several at once. A running timer is a real
 * alarm, so it rings with the app closed, through the same path as every other alarm.
 */
class TimerScreen(private val app: MainActivity) {
    private val sp = Storage.ctx(app).getSharedPreferences("timers", Context.MODE_PRIVATE)

    companion object {
        /** The keys of the sound row and the loadouts card, open or closed. */
        const val SOUND = "timerSound"
        const val LOADOUTS = "timerLoadouts"
        private const val MOST_RECENTS = 5
        private const val PRESETS = 8

        /** The time a timer was set to, always as hours, minutes and seconds with two digits each. */
        fun digits(seconds: Int) = String.format(java.util.Locale.US, "%02d %02d %02d", seconds / 3600, seconds / 60 % 60, seconds % 60)

        /** The name of the running timer [id], [name] if it is not known, and the time it was set to in parentheses. */
        fun titleOf(ctx: Context, id: String, name: String): Pair<String, String> {
            val all = try {
                JSONArray(Storage.ctx(ctx).getSharedPreferences("timers", Context.MODE_PRIVATE).getString("running", "[]"))
            } catch (_: Throwable) {
                JSONArray()
            }
            val t = (0 until all.length()).mapNotNull { all.optJSONObject(it) }.firstOrNull { it.optString("id") == id } ?: return name to ""
            return t.optString("name").ifEmpty { "Timer" } to "(" + digits(t.optInt("total")) + ")"
        }

        private fun running(ctx: Context): List<JSONObject> = try {
            val a = JSONArray(Storage.ctx(ctx).getSharedPreferences("timers", Context.MODE_PRIVATE).getString("running", "[]"))
            (0 until a.length()).map { a.getJSONObject(it) }
        } catch (_: Throwable) {
            emptyList()
        }

        private fun keepRunning(ctx: Context, list: List<JSONObject>) {
            val a = JSONArray()
            for (o in list) a.put(o)
            Storage.ctx(ctx).getSharedPreferences("timers", Context.MODE_PRIVATE).edit().putString("running", a.toString()).apply()
        }

        /** The time left of each paused timer. */
        fun paused(ctx: Context): Map<String, Long> =
            running(ctx).filter { it.optLong("left", -1) >= 0 }.associate { it.optString("id") to it.optLong("left") }

        /** Whether the timer [id] has a countdown notice at all. */
        fun counts(ctx: Context, id: String): Boolean =
            running(ctx).firstOrNull { it.optString("id") == id }?.let { RingJson.parse(it.optString("ring"))?.countdown != false } == true

        private fun arm(ctx: Context, id: String, name: String, total: Int, ring: Ring?, ms: Long) {
            val at = System.currentTimeMillis() + ms
            val title = name.ifEmpty { "Timer " + digits(total) }
            AlarmEngine.put(ctx, Alarm(id, Alarm.SOURCE_TIMER, title, "Timer", at, at, snoozeMax = 0, ring = ring))
            if (ring?.countdown != false) Notices.timer(ctx, id, title, at) else Notices.clearTimer(ctx, id)
        }

        fun pause(ctx: Context, id: String) {
            val all = running(ctx)
            val t = all.firstOrNull { it.optString("id") == id } ?: return
            val alarm = AlarmEngine.all(ctx).firstOrNull { it.id == id } ?: return
            if (t.optLong("left", -1) >= 0 || alarm.ringing) return
            val left = maxOf(alarm.fireAt - System.currentTimeMillis(), 1000L)
            keepRunning(ctx, all.onEach { if (it === t) it.put("left", left) })
            AlarmEngine.remove(ctx, setOf(id))
            Notices.clearTimer(ctx, id)
            if (counts(ctx, id)) Notices.timer(ctx, id, alarm.title, 0L, left)
        }

        fun resume(ctx: Context, id: String) {
            val all = running(ctx)
            val t = all.firstOrNull { it.optString("id") == id } ?: return
            val left = t.optLong("left", -1)
            if (left < 0) return
            keepRunning(ctx, all.onEach { if (it === t) it.put("left", -1L) })
            arm(ctx, id, t.optString("name"), t.optInt("total"), RingJson.parse(t.optString("ring")), left)
        }

        fun cancel(ctx: Context, id: String) {
            keepRunning(ctx, running(ctx).filter { it.optString("id") != id })
            AlarmEngine.remove(ctx, setOf(id))
            Notices.clearTimer(ctx, id)
        }
    }

    /** A timer that can be started again as it was: one of his loadouts, or a recent one. */
    private data class Saved(val id: String, val name: String, val seconds: Int, val ring: Ring, val pinned: Boolean)

    private fun savedOnes(key: String) = read(key, "[]").mapNotNull {
        val ring = RingJson.parse(it.optString("ring")) ?: return@mapNotNull null
        Saved(it.optString("id"), it.optString("name"), it.optInt("s"), ring, it.optBoolean("pin"))
    }

    private fun keep(key: String, list: List<Saved>) = write(key, list.map {
        JSONObject().put("id", it.id).put("name", it.name).put("s", it.seconds).put("ring", RingJson.write(it.ring).toString()).put("pin", it.pinned)
    })

    private fun newId() = UUID.randomUUID().toString().take(8)

    /** [left] is the time left while paused, or -1 while running. */
    private data class Running(val id: String, val name: String, val total: Int, val left: Long, val ring: Ring?)

    private class Preset(val name: String, val seconds: Int)

    private fun read(key: String, fallback: String): List<JSONObject> = try {
        val a = JSONArray(sp.getString(key, fallback))
        (0 until a.length()).map { a.getJSONObject(it) }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun write(key: String, list: List<JSONObject>) {
        val a = JSONArray()
        for (o in list) a.put(o)
        sp.edit().putString(key, a.toString()).apply()
    }

    private fun timers() = read("running", "[]").map {
        Running(it.optString("id"), it.optString("name"), it.optInt("total"), it.optLong("left", -1), RingJson.parse(it.optString("ring")))
    }

    private fun saveTimers(list: List<Running>) = write(
        "running", list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("total", it.total).put("left", it.left)
                .put("ring", it.ring?.let { r -> RingJson.write(r).toString() } ?: "")
        }
    )

    /** Always at least [PRESETS]; what he set before stays in its place. */
    private fun presets(): List<Preset> {
        val own = read("presets", "[]").map { Preset(it.optString("name"), it.optInt("s")) }
        val normal = listOf(60, 120, 180, 300, 600, 900, 1200, 1800)
        // Untouched since there were six, or never set.
        if (own.isEmpty() || own.map { it.seconds } == listOf(60, 180, 300, 600, 900, 1800) && own.all { it.name.isEmpty() }) return normal.map { Preset("", it) }
        val more = normal.filter { n -> own.none { it.seconds == n } }.map { Preset("", it) }
        return own + more.take((PRESETS - own.size).coerceAtLeast(0))
    }

    private fun savePresets(list: List<Preset>) =
        write("presets", list.map { JSONObject().put("name", it.name).put("s", it.seconds) })

    /** The sound every new timer starts with. A timer has no snooze. */
    internal var usual: Ring
        get() = RingJson.parse(sp.getString("ring", "") ?: "") ?: app.prefs.usualRing().copy(snoozes = 0, vibrate = "")
        set(v) = sp.edit().putString("ring", RingJson.write(v).toString()).apply()

    /** Timers always vibrated, without a setting for it. Now that there is one it starts off, like everything he has not chosen. */
    private fun vibrationIsNew() {
        if (sp.getBoolean("ownVibration", false)) return
        RingJson.parse(sp.getString("ring", "") ?: "")?.let { usual = it.copy(vibrate = "") }
        for (key in listOf("loadouts", "recents")) keep(key, savedOnes(key).map { it.copy(ring = it.ring.copy(vibrate = "")) })
        sp.edit().putBoolean("ownVibration", true).apply()
    }

    private fun lengthName(seconds: Int) = Counting.countdown(seconds * 1000L)

    private fun begin(name: String, seconds: Int, ring: Ring = app.timerRing ?: usual) {
        if (seconds <= 0) return
        RingTest.stop()
        val t = Running("timer:" + UUID.randomUUID(), name, seconds, -1, ring)
        // The next one starts from the default again.
        app.timerRing = null
        app.timerName = ""
        app.open.remove(SOUND)
        saveTimers(timers() + t)
        arm(app, t.id, t.name, t.total, t.ring, seconds * 1000L)
        // The same timer again moves up instead of filling the list.
        val again = savedOnes("recents").filter { it.name != name || it.seconds != seconds || it.ring != ring }
        keep("recents", (listOf(Saved(newId(), name, seconds, ring, false)) + again).take(MOST_RECENTS))
        // Up to where it now runs.
        app.show(MainActivity.TIMER)
    }

    fun render(ui: Ui) {
        vibrationIsNew()
        val alarms = AlarmEngine.all(app).associateBy { it.id }
        // A running timer whose alarm is gone has rung and been turned off.
        val all = timers()
        val live = all.filter { it.left >= 0 || it.id in alarms }
        if (live.size != all.size) {
            for (t in all - live.toSet()) Notices.clearTimer(app, t.id)
            saveTimers(live)
        }
        val first = ui.box.childCount
        for (t in live) card(ui, t, alarms[t.id])
        picker(ui)
        loadouts(ui)
        recents(ui)
        // The cards here stand closer than on other screens.
        for (i in first + 1 until ui.box.childCount) (ui.box.getChildAt(i).layoutParams as LinearLayout.LayoutParams).let { it.topMargin = it.topMargin * 3 / 4 }
    }

    private fun title(t: Saved) = if (t.name.isEmpty()) lengthName(t.seconds) else t.name + "  \u00B7  " + lengthName(t.seconds)

    /** What a tapped timer turns into for a moment: "Load", and three times as wide "Play timer". */
    private fun question(ui: Ui, t: Saved): android.view.View? {
        if (app.timerAsk != t.id) return null
        val r = LinearLayout(app)
        r.isBaselineAligned = false
        fun put(b: android.widget.Button, share: Float) {
            b.minWidth = 0
            b.minimumWidth = 0
            b.maxLines = 1
            r.addView(b, LinearLayout.LayoutParams(0, ui.dp(56), share).also { if (r.childCount > 0) it.marginStart = ui.dp(6) })
        }
        put(ui.plainButton("Load", false).also {
            it.setPadding(ui.dp(4), 0, ui.dp(4), 0)
            it.contentDescription = "Load " + title(t) + " to change it"
            it.setOnClickListener { load(t) }
        }, 1f)
        put(ui.pictureButton(R.drawable.ic_play, "Play timer", main = true) {
            app.timerAsk = ""
            begin(t.name, t.seconds, t.ring)
        }, 3f)
        return r
    }

    /** Puts its time, name and settings on the wheels, to change something before it is started. */
    private fun load(t: Saved) {
        RingTest.stop()
        app.timerAsk = ""
        app.timerSeconds = t.seconds
        app.timerName = t.name
        // Up to where the wheels are. Opening the tab starts from the default settings, so its own come after that.
        app.show(MainActivity.TIMER)
        app.timerRing = t.ring.takeIf { it != usual }
        app.render()
    }

    private fun ask(t: Saved) {
        app.timerAsk = t.id
        app.render()
        app.window.decorView.postDelayed({
            // Left alone, it turns back.
            if (app.timerAsk == t.id && !app.isDestroyed) {
                app.timerAsk = ""
                app.render()
            }
        }, ASKS)
    }

    /** The time large, its name small above it, and fade, volume and song below. */
    private fun describe(ui: Ui, t: Saved, into: LinearLayout) {
        val col = ui.vcolumn(into)
        col.setPadding(ui.dp(8), 0, ui.dp(4), 0)
        val time = ui.label2(digits(t.seconds), 24f)
        time.typeface = Fonts.bold
        val name = if (t.name.isEmpty()) null else ui.label2(t.name, 14f)
        for (line in listOfNotNull(name, time, ui.label2(ui.soundWords(t.ring), 12f, Theme.dim))) {
            // The time stays on one line; names and songs show in full.
            if (line === time) line.maxLines = 1
            line.includeFontPadding = false
            if (line === time) ui.aheadLine(col, t.ring, length = t.seconds)
            col.addView(line)
        }
        into.setOnClickListener { ask(t) }
    }

    /** A thin card of its own, without a handle. */
    private fun thin(ui: Ui, t: Saved) = with(ui) {
        val q = question(this, t)
        if (q != null) box.addView(q, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
        else {
            val r = hrow(6)
            r.minimumHeight = dp(56)
            r.background = pressable(frame(14), Theme.ink(back))
            r.twice(true)
            r.setPadding(dp(10), dp(6), dp(10), dp(6))
            describe(this, t, r)
        }
    }

    /** Its title is lower than that of other cards that open. */
    private fun loadouts(ui: Ui) {
        loadoutCard(ui)
        val whole = ui.box.getChildAt(ui.box.childCount - 1) as LinearLayout
        if (LOADOUTS !in app.open) whole.setPadding(whole.paddingLeft, 0, whole.paddingRight, 0)
        whole.getChildAt(0).let {
            it.minimumHeight = ui.dp(45)
            it.setPadding(it.paddingLeft, 0, it.paddingRight, 0)
        }
    }

    private fun loadoutCard(ui: Ui) {
        val all = savedOnes("loadouts")
        val ring = app.timerRing ?: usual
        fun now(t: Saved) = t.seconds == app.timerSeconds && t.ring == ring
        val slots = all.map { Slot(it.id, it.name, pinned = it.pinned, used = it === all.firstOrNull(::now)) }
        fun change(new: List<Saved>) {
            keep("loadouts", new)
            app.render()
        }
        fun one(s: Slot, new: (Saved) -> Saved) = change(savedOnes("loadouts").map { if (it.id == s.id) new(it) else it })
        ui.section(LoadoutList.title(slots), app.open, app::render, LOADOUTS) {
            loadoutList("timer", slots, if (app.timerSeconds <= 0) null else slots.any { it.used }, app.timerRing != null && slots.none { it.used }, app::render,
                object : LoadoutActions() {
                    // The time tells two of the same name apart.
                    override val anyName get() = true

                    override fun save(name: String) = addLoadout(name, app.timerRing ?: usual)
                    override fun load(s: Slot) {
                        all.firstOrNull { it.id == s.id }?.let(::load)
                    }

                    override fun update(s: Slot) =
                        if (app.timerSeconds <= 0) app.toast("Set a time first") else one(s) { it.copy(seconds = app.timerSeconds, ring = app.timerRing ?: usual) }
                    override fun rename(s: Slot, name: String) = one(s) { it.copy(name = name) }
                    override fun delete(s: Slot) = change(savedOnes("loadouts").filter { it.id != s.id })
                    override fun arrange(ids: List<String>) = change(savedOnes("loadouts").sortedBy { ids.indexOf(it.id) })
                    override fun pin(s: Slot, on: Boolean) = one(s) { it.copy(pinned = on) }
                }, app.timerName.trim(), "Name (can be blank)",
                // A tap on the words offers "Load" and "Play timer".
                { s, r -> describe(this, all.first { it.id == s.id }, r) }, { s -> question(this, all.first { it.id == s.id }) })
        }
    }

    private fun recents(ui: Ui) = ui.card {
        text("Recents", Theme.text, 17f)
        val list = savedOnes("recents")
        if (list.isEmpty()) note("None yet")
        for (t in list) thin(this, t)
    }

    /** Keeps the timer as it is set right now: its time and every setting. False if it is there already or has no time. */
    private fun addLoadout(name: String, ring: Ring): Boolean {
        val seconds = app.timerSeconds
        val all = savedOnes("loadouts")
        if (seconds <= 0) app.toast("Set a time first")
        else if (all.any { it.name == name && it.seconds == seconds && it.ring == ring }) app.toast("Already in Loadouts")
        else {
            keep("loadouts", all + Saved(newId(), name, seconds, ring, false))
            app.toast("Added to Loadouts")
            return true
        }
        return false
    }

    /** Asks for a name, then adds it. */
    private fun askLoadout(ui: Ui, ring: Ring) {
        val seconds = app.timerSeconds
        if (seconds <= 0) return app.toast("Set a time first")
        ui.sheet("Save as a new loadout") { d, _ ->
            val time = text(digits(seconds), Theme.text, 34f)
            time.typeface = Fonts.bold
            time.gravity = Gravity.CENTER
            val input = field(app.timerName.trim(), "Name (can be blank)")
            pictureRow(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) {
                if (addLoadout(input.text.toString().trim(), ring)) {
                    d.dismiss()
                    app.render()
                }
            }, high = 56)
        }
    }

    /** One line, as high as a closed drop-down: name over the time left, pause and cancel. */
    private fun card(ui: Ui, t: Running, alarm: Alarm?) = ui.card {
        box.setPadding(dp(26), 0, dp(20), 0)
        val r = hrow(0)
        r.layoutParams.height = dp(72)
        fun now() = if (t.left >= 0) t.left else (alarm?.fireAt ?: 0L) - System.currentTimeMillis()
        val col = vcolumn(r)
        col.addView(label2(t.name.ifEmpty { "Timer" } + "  " + digits(t.total) + if (t.left >= 0) " \u00B7 paused" else "", 13f, Theme.dim).also {
            it.maxLines = 2
            it.includeFontPadding = false
        })
        aheadLine(col, t.ring, length = t.total)
        val time = label2(Counting.countdown(now()), 28f)
        time.typeface = Fonts.bold
        time.includeFontPadding = false
        time.maxLines = 1
        col.addView(time)
        val tick = object : Runnable {
            override fun run() {
                // Coming back to the app draws this anew, which starts it again.
                if (!time.isAttachedToWindow || !MainActivity.showing) return
                // Paused, resumed or cancelled from its notice.
                if (timers().firstOrNull { it.id == t.id }?.left != t.left) return app.render()
                if (t.left < 0) {
                    val ms = now()
                    time.text = Counting.countdown(ms)
                    if (ms <= 0) return Notices.clearTimer(app, t.id)
                }
                time.postDelayed(this, 200)
            }
        }
        time.post(tick)
        fun put(v: android.view.View) = r.addView(v, LinearLayout.LayoutParams(dp(46), dp(46)).also { it.marginStart = dp(8) })
        put(iconButton(if (t.left < 0) R.drawable.ic_pause else R.drawable.ic_play, if (t.left < 0) "Pause" else "Resume") {
            if (t.left < 0) pause(app, t.id) else resume(app, t.id)
            app.render()
        })
        val x = iconButton(R.drawable.ic_close, "Cancel timer") {}
        twiceTrash(x) {
            cancel(app, t.id)
            app.render()
        }
        put(x)
    }

    /** Everything the timer being set does when it is over, and the way to and from the default. */
    private fun settingsRow(ui: Ui) {
        var r = app.timerRing ?: usual
        ui.expander(SOUND, "Settings", ui.settingsWords(r, timer = true), app.open, { RingTest.stop(); app.render() }, brief = true) { line ->
            ringRows(r, app.timerRows, app::render, timer = true, defaults = usual) {
                val same = r == usual
                r = it
                app.timerRing = it
                line.text = ui.settingsWords(it, timer = true)
                if ((it == usual) != same) app.renderSoon()
            }
            wideButton(R.drawable.ic_add, "Add to loadouts") { askLoadout(ui, r) }
            defaultBar(r == usual, save = {
                usual = r
                app.timerRing = null
                app.toast("Saved as default")
                app.render()
            }) {
                app.timerRing = null
                app.render()
            }
        }
    }

    /** The same settings under the gear. */
    internal fun defaults(ui: Ui) {
        vibrationIsNew()
        ui.ringRows(app.timerDraft ?: usual, app.timerDefaultRows, app::render, timer = true, template = true) { new ->
            val same = app.timerDraft == null
            app.timerDraft = new.takeIf { it != usual }
            if ((app.timerDraft == null) != same) app.renderSoon()
        }
        ui.defaultBar(app.timerDraft == null, save = {
            app.timerDraft?.let { usual = it }
            app.timerDraft = null
            app.toast("Saved as default")
            app.render()
        }) {
            app.timerDraft = null
            app.render()
        }
    }

    /** Hour, minute and second wheels. */
    private fun durationWheels(ui: Ui, seconds: Int, onChange: (Int) -> Unit): Unit = with(ui) {
        var h = seconds / 3600
        var m = seconds / 60 % 60
        var s = seconds % 60
        val names = hrow()
        for (name in listOf("Hours", "Minutes", "Seconds")) {
            val t = label2(name, 13f, Theme.dim)
            t.gravity = Gravity.CENTER
            names.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val r = columns()
        val two = { n: Int -> (if (n < 10) "0" else "") + n }
        fun told() = onChange(h * 3600 + m * 60 + s)
        wheel(r, 100, h, true, "Hours", two) { h = it; told() }
        wheel(r, 60, m, true, "Minutes", two) { m = it; told() }
        wheel(r, 60, s, true, "Seconds", two) { s = it; told() }
        Unit
    }

    private fun picker(ui: Ui) = ui.card {
        // When it would go off if started now.
        val ends = label2("", 15f, Theme.dim)
        ends.gravity = Gravity.CENTER
        ends.includeFontPadding = false
        fun told() {
            val s = app.timerSeconds
            ends.text = if (s > 0) "Goes off at " + ClockFormat("h:mm a").format(java.util.Date(System.currentTimeMillis() + s * 1000L)) else " "
        }
        val tick = object : Runnable {
            override fun run() {
                told()
                if (ends.isAttachedToWindow) ends.postDelayed(this, 1000L)
            }
        }
        ends.post(tick)
        val wheels = LinearLayout(act)
        wheels.orientation = LinearLayout.VERTICAL
        box.addView(wheels, LinearLayout.LayoutParams(-1, -2))
        // Under all three wheels, so it belongs to none of them.
        box.addView(ends, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
        fun turn() {
            wheels.removeAllViews()
            durationWheels(Ui(act, wheels, back), app.timerSeconds) { app.timerSeconds = it; told() }
            told()
        }
        turn()
        var name: android.widget.EditText? = null
        presetRows(this) { p ->
            app.timerSeconds = p.seconds
            turn()
            Fonts.dress(wheels)
            if (p.name.isNotEmpty()) name?.setText(p.name)
        }
        name = field(app.timerName, "Timer name...").also { it.addTextChangedListener(afterText { t -> app.timerName = t }) }
        settingsRow(this)
        testScreen({ System.currentTimeMillis().let { Alarm("preview", Alarm.SOURCE_TIMER, app.timerName.ifBlank { "Timer" }, "Timer", it, it) } }, { app.timerRing ?: usual })
        wideButton(R.drawable.ic_play, "", "Start", true) {
            if (app.timerSeconds <= 0) app.toast("Set a time first")
            else begin(app.timerName.trim(), app.timerSeconds)
        }
    }

    /** Small buttons under the wheels: a tap puts one on them, a double tap changes it. */
    private fun presetRows(ui: Ui, load: (Preset) -> Unit) = with(ui) {
        val all = presets()
        all.chunked(4).forEachIndexed { line, four ->
            val r = hrow(if (line == 0) 6 else 4)
            for (i in 0 until 4) {
                val p = four.getOrNull(i)
                val b = plainButton(if (p == null) "" else (if (p.name.isEmpty()) "" else p.name + " ") + lengthName(p.seconds), false)
                b.setPadding(dp(6), 0, dp(6), 0)
                b.minWidth = 0
                b.minimumWidth = 0
                b.minHeight = 0
                b.minimumHeight = 0
                b.maxLines = 1
                b.setAutoSizeTextTypeUniformWithConfiguration(8, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                r.addView(b, LinearLayout.LayoutParams(0, dp(36), 1f).also { if (i > 0) it.marginStart = dp(4) })
                if (p == null) b.visibility = android.view.View.INVISIBLE
                else {
                    b.contentDescription = p.name.ifEmpty { "Timer" } + " " + lengthName(p.seconds) + ", double tap to change"
                    TwoTaps(b, { load(p) }) { changePreset(ui, line * 4 + i, p) }
                }
            }
        }
    }

    private fun changePreset(ui: Ui, at: Int, old: Preset) {
        var seconds = old.seconds
        var name = old.name
        ui.sheet("Change preset") { d, _ ->
            durationWheels(this, seconds) { seconds = it }
            field(name, "Name (can be blank)").addTextChangedListener(afterText { name = it })
            pictureRow(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) {
                if (seconds <= 0) app.toast("Set a time first")
                else {
                    savePresets(presets().mapIndexed { i, p -> if (i == at) Preset(name.trim(), seconds) else p })
                    d.dismiss()
                    app.render()
                }
            }, high = 56)
        }
    }
}
