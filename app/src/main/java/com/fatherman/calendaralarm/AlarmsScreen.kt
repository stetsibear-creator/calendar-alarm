package com.fatherman.calendaralarm

import android.view.ViewGroup
import com.fatherman.lucidalarms.DayCue
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The start screen: the two generators and "Set alarm reminder" on top, then what they made, then his own alarms. */
/** Marks the column with the words of a card. */
private const val WORDS = "words"

class AlarmsScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
    private val time = ClockFormat("h:mm a")

    fun render(ui: Ui) {
        val saved = AlarmEngine.all(app)
        val waiting = saved.filter { !it.ringing }.sortedBy { it.fireAt }
        // Three clusters: what is always on top, what is pinned, and the rest.
        cluster(ui, 12, NEAR) {
            if (prefs.showTonight) generator(this, prefs.tonightName, R.drawable.ic_moon_full, false) { app.show(MainActivity.TONIGHT) }
            if (prefs.showChecks) generator(this, prefs.checkName, R.drawable.ic_eye_full, true) { app.dayChecks() }
            if (prefs.showReminder) tomorrow(this, waiting)
        }
        // What the generators made is always pinned, above what he pinned himself.
        val made = cluster(ui, FAR, NEAR) {
            val nights = waiting.filter { it.source == Alarm.SOURCE_PLAN }.groupBy { it.group }
            val over = AlarmLogic.finishedNights(saved, System.currentTimeMillis())
            for ((group, list) in nights) wakeUps(this, group, list, group in over,
                group !in over && nights.keys.count { it !in over && Planner.sameDay(it, group) } > 1)
            for (d in DayCue.days(app)) dayFolder(this, d)
        }
        lineUp(ui)

        val every = Picking.mine(waiting)
        askedAgain = AlarmLogic.askedAgain(every)
        val tabs = askedAgain.values.flatten().map { it.id }.toSet()
        val mine = every.filter { it.id !in tabs }
            .sortedWith(compareBy({ !it.pinned }, { AlarmLogic.clockMinutes(it) }, { it.fireAt }))
        app.picked.retainAll(Picking.items(waiting).map { it.id }.toSet())
        val folders = Folders.all(app)
        val known = folders.map { it.id }.toSet()
        app.pickedFolders.retainAll(known + waiting.filter { Picking.isPlan(it) }.map { it.group })
        if (mine.isEmpty() && folders.isEmpty()) ui.empty(R.drawable.ic_tab_alarm, "No alarms yet")
        // Alarms and folders may stand between each other, but pinned ones stay above the others.
        for (pinned in listOf(true, false)) section(
            ui, if (pinned && made.childCount > 0) NEAR else FAR, folders.filter { it.pinned == pinned } + mine.filter { it.pinned == pinned && it.folder !in known }
        ) { into, item ->
            if (item is Folder) folder(into, item, mine.filter { it.folder == item.id }) else listed(into, item as Alarm)
        }
    }

    /** The titles of the cards that are always on top, each with what stands beside it and moves along. */
    private val titles = ArrayList<Pair<android.widget.TextView, List<View>>>()

    /** Starts those titles at one point at the left of the cards, where the times start. */
    private fun lineUp(ui: Ui) {
        for ((title, along) in titles) title.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            var x = title.totalPaddingLeft + (title.layout?.getLineLeft(0) ?: 0f)
            var v: View = title
            while (v !is android.widget.ScrollView) {
                x += v.left
                v = v.parent as? View ?: return@addOnLayoutChangeListener
            }
            val to = ui.box.paddingLeft + ui.dp(60) - x
            title.translationX = to
            for (a in along) a.translationX = to
        }
    }

    private val NEAR = 8
    private val FAR = 16

    /** Cards that belong together: [near] each other, and [far] from what is above them. */
    private fun cluster(ui: Ui, far: Int, near: Int, build: Ui.() -> Unit): LinearLayout {
        val list = LinearLayout(ui.act)
        list.orientation = LinearLayout.VERTICAL
        Ui(ui.act, list, ui.back).build()
        for (i in 0 until list.childCount) (list.getChildAt(i).layoutParams as LinearLayout.LayoutParams).topMargin = if (i == 0) 0 else ui.dp(near)
        if (list.childCount > 0) ui.box.addView(list, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(far) })
        return list
    }

    /** Alarms and folders that can be dragged into any order among each other. */
    private fun section(ui: Ui, far: Int, items: List<Any>, draw: (Ui, Any) -> Unit) {
        if (items.isEmpty()) return
        fun key(x: Any) = if (x is Folder) ListOrder.key(x) else ListOrder.key(x as Alarm)
        val sorted = ListOrder.sorted(items, prefs.listOrder, ::key)
        val list = cluster(ui, far, NEAR) { for (x in sorted) draw(this, x) }
        if (!app.picking) ui.sortable(app, list, sorted.map(::key)) { new ->
            val alive = AlarmEngine.all(app).map { ListOrder.key(it) } + Folders.all(app).map { ListOrder.key(it) }
            prefs.listOrder = ListOrder.moved(prefs.listOrder, new, alive.toSet())
            app.render()
        }
    }

    /** The pin at the left of a card. */
    private fun Ui.pin(into: LinearLayout, on: Boolean, name: String, act: () -> Unit) = into.addView(
        iconButton(if (on) R.drawable.ic_pin_on else R.drawable.ic_pin, (if (on) "Unpin " else "Pin ") + name, if (on) Theme.accent else Theme.dim, 36, onClick = act),
        LinearLayout.LayoutParams(dp(32), dp(40)).also { it.marginEnd = dp(8) }
    )

    /** The small line under a title, with the time left after it. */
    private fun Ui.status(col: LinearLayout, under: String, next: Long?, count: Int = -1, lines: List<Pair<String, Long>> = emptyList(), moon: Boolean = false, on: Int = 0, eye: Boolean = false) {
        val r = if (count >= 0) SnugRow(act) else LinearLayout(act)
        r.gravity = android.view.Gravity.CENTER_VERTICAL
        if (count >= 0) {
            // Tonight's groups carry its moon.
            if (moon || eye) r.addView(ImageView(act).also { it.setImageResource(if (eye) R.drawable.ic_eye_full else R.drawable.ic_moon_full) },
                LinearLayout.LayoutParams(dp(26), dp(26)).also { it.marginEnd = dp(7) })
            val icon = ImageView(act)
            icon.setImageResource(R.drawable.ic_folder)
            icon.setColorFilter(Theme.fit(Theme.accent, back))
            r.addView(icon, LinearLayout.LayoutParams(dp(20), dp(20)).also { it.marginEnd = dp(4) })
            // How many are on, out of all in it.
            r.addView(label2(if (count == 0) "0" else "$on/$count", 15f, Theme.accent).also {
                it.typeface = Fonts.bold
                it.contentDescription = "$on of $count on"
                it.maxLines = 1
            }, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(10) })
        }
        // A folder's row is narrow, so its words go under the count rather than squeezing the time left.
        if (count < 0) r.addView(label2(under, 13f, Theme.dim))
        // With its alarms listed below, each line has its own time left.
        if (next != null && lines.isEmpty()) r.addView(badge(next).also { it.maxLines = 1 },
            LinearLayout.LayoutParams(-2, -2).also { if (count < 0) it.marginStart = dp(8) })
        col.addView(r)
        for ((words, at) in lines) {
            val line = SnugRow(act)
            line.gravity = android.view.Gravity.CENTER_VERTICAL
            line.addView(label2(words, 13f, Theme.dim).also { it.maxLines = 1; lastTime(it) })
            line.addView(badge(at), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(8) })
            col.addView(line)
        }
        if (count >= 0 && lines.isEmpty() && under.isNotEmpty()) col.addView(if (moon) fitted(under, 13f, Theme.dim).also { lastTime(it) } else label2(under, 13f, Theme.dim))
    }

    /** The times on a wake-up folder stand out, larger and white; the names and the AM or PM stay as they are. */
    private fun Ui.lastTime(t: android.widget.TextView) {
        val s = android.text.SpannableString(t.text)
        for (m in Regex("(?<= at )\\d{1,2}:\\d{2}(?=(\\s[AP]M)?$)", RegexOption.MULTILINE).findAll(t.text))
            for (span in listOf(android.text.style.RelativeSizeSpan(1.35f), android.text.style.ForegroundColorSpan(Theme.ink(back))))
                s.setSpan(span, m.range.first, m.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        t.text = s
    }

    /**
     * A folder or wake-up group. Closed it is one card with the edge of another under it. Opened, its alarms lie on
     * a backing that starts under the title card, starts further right and is as solid as he sets it.
     */
    private fun group(
        ui: Ui, auto: Boolean, key: String, title: String, under: String, count: Int, active: Int, next: Long?,
        onHold: (() -> Unit)?, ticked: Boolean, end: Ui.(LinearLayout) -> Unit, tools: (Ui.() -> Unit)?, inside: (Ui.() -> Unit)?,
        lines: List<Pair<String, Long>> = emptyList(), start: (Ui.(LinearLayout) -> Unit)? = null, checks: Boolean = false
    ) {
        val isOpen = key in app.open
        // The same border for every folder, Tonight's own too.
        val line = Theme.line
        val wide = ui.dp(2)
        // The reality checks' folder is a hair lower than the night's, with slightly deeper corners.
        fun face(style: Int = Hex.CUT) = ui.rounded(Theme.surface, if (checks) 29 else 24, style).apply {
            if (checks) deep = 0.35f
            // The same slight gradient as the reminder above it.
            if (auto) gradient(Theme.blend(Theme.accent, Theme.surface, 0.3f), Theme.surface)
            setStroke(wide, line)
        }
        fun front() = face().apply { if (ticked) setStroke(ui.dp(4), Theme.accent) }
        val whole = LinearLayout(ui.act)
        whole.orientation = LinearLayout.VERTICAL
        ui.box.addView(whole, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(12) })
        val step = ui.dp(9)
        if (isOpen) {
            val see = ui.rounded(Theme.glass(Theme.surface), 24)
            see.setStroke(wide, line)
            whole.background = android.graphics.drawable.InsetDrawable(see, ui.dp(7), ui.dp(26), ui.dp(7), 0)
            whole.setPadding(0, 0, 0, 0)
        }
        val top = LinearLayout(ui.act)
        top.orientation = LinearLayout.VERTICAL
        top.background = pressable(if (isOpen) front() else Stacked(front(), face(), step), Theme.ink(Theme.surface), face())
        val air = ui.dp(12) - if (checks) ui.dp(3) / 2 else 0
        top.setPadding(ui.dp(12), air, ui.dp(14), air + if (isOpen) 0 else step)
        top.contentDescription = "$title, folder with $count ${if (checks) "reality checks" else "alarms"}, " + if (isOpen) "open" else "closed"
        fun change() {
            if (!app.open.remove(key)) app.open.add(key)
            app.render()
        }
        fun openOrClose() = Folding.turn(top, isOpen) { change() }
        // While selecting, a tap on a folder ticks it; its arrow still opens it.
        top.setOnClickListener { if (app.picking && onHold != null) onHold() else openOrClose() }
        if (onHold != null) top.setOnLongClickListener {
            onHold()
            true
        }
        whole.addView(top, LinearLayout.LayoutParams(-1, -2))
        with(Ui(ui.act, top, if (auto) Theme.blend(Theme.accent, Theme.surface, 0.17f) else Theme.surface)) {
            val r = hrow()
            // Tonight's own stay where they are, so they have no handle.
            if (!auto && !app.picking) {
                top.setPadding(dp(2), top.paddingTop, top.paddingRight, top.paddingBottom)
                r.addView(handle(key.replaceFirst("folder:", "f:")), LinearLayout.LayoutParams(dp(18), dp(48)))
            }
            val arrow = iconButton(
                if (isOpen) R.drawable.ic_down else R.drawable.ic_right, (if (isOpen) "Close " else "Open ") + title,
                size = 44
            ) { openOrClose() }
            arrow.setPadding(dp(11), dp(11), dp(11), dp(11))
            r.addView(arrow, LinearLayout.LayoutParams(dp(40), dp(44)).also {
                it.marginEnd = dp(if (start == null) 8 else 4)
            })
            start?.invoke(this, r)
            val col = vcolumn(r)
            (col.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
            val words = fitted(title, if (auto) 20f else 18f)
            if (auto) {
                words.setTextColor(Theme.ink(back))
                words.typeface = Fonts.medium
                // The name starts where the names of the cards above do.
                words.gravity = android.view.Gravity.CENTER
                titles.add(words to emptyList())
            }
            col.addView(words)
            status(col, under, next, count, lines, auto && !checks, active, checks)
            end(r)
        }
        whole.tag = "fold:$key"
        // At the first named time, what tells about it goes.
        lines.firstOrNull()?.let { whole.postDelayed({ if (whole.isAttachedToWindow && !app.sorting) app.render() }, it.second - System.currentTimeMillis() + 500L) }
        if (!isOpen) return
        val below = LinearLayout(ui.act)
        below.orientation = LinearLayout.VERTICAL
        below.setPadding(ui.dp(28), ui.dp(4), ui.dp(19), ui.dp(18))
        whole.addView(below, LinearLayout.LayoutParams(-1, -2))
        with(Ui(ui.act, below, Theme.surface)) {
            tools?.invoke(this)
            inside?.invoke(this)
            closeTab(whole, key, title, true) { change() }
        }
    }

    /** The small picture buttons of an open group. */
    private fun Ui.small(into: LinearLayout, picture: Int, what: String, told: String = "", asks: Boolean = false, act: () -> Unit) {
        val b = iconButton(picture, what, size = 42, told = told, onClick = act)
        if (asks) {
            b.twice(false)
            b.setOnClickListener { act() }
        }
        into.addView(b,
            LinearLayout.LayoutParams(dp(52), dp(42)).also { it.marginEnd = dp(8) })
    }

    /** One generated day of reality checks: a folder like the night's own, a touch lower and with deeper corners. */
    private fun dayFolder(ui: Ui, d: DayCue.Day) {
        val c: android.content.Context = app
        val now = System.currentTimeMillis()
        val title = "Reality checks " + DayCue.name(d.day)
        val ahead = d.ahead(now)
        // After the last one it stays for an hour, like the folder of a night.
        val over = ahead.isEmpty()
        val next = if (d.paused) null else ahead.firstOrNull { it.on }?.at
        group(ui, true, "day:" + d.day, title, if (over) "Finished" else if (next == null) "Off" else "Next at " + time.format(Date(next)), maxOf(d.made, ahead.size), ahead.size, next, null, false, { r ->
            // Nothing left to switch on once every time has passed.
            if (!app.picking && !over) r.addView(bareSwitch(!d.paused, "$title on or off") {
                DayCue.pause(c, d.day, !it)
                if (it) AlarmEngine.answeredTomorrow(app) else reopened(DayCue.window(d.day, d.cfg).first)
                app.render()
            })
        }, {
            if (!app.picking) {
                val row = hrow(6)
                if (!over) small(row, R.drawable.ic_gear, "Change all of $title") { changeChecks(ui, d) }
                small(row, R.drawable.ic_trash, "Delete folder", "Deletes its ${d.list.size} reality checks") {
                    DayCue.delete(c, d.day)
                    reopened(DayCue.window(d.day, d.cfg).first)
                    app.render()
                }
            }
        }, {
            // What it is: a notification, and looks like one.
            for (k in d.list) {
                // One whose time has passed stays, switched off.
                val waits = k.on && k.at > now
                val on = waits && !d.paused
                val fill = Theme.blend(Theme.accent, Theme.surface, 0.12f)
                fun face(wide: Int, line: Int) = rounded(fill, 24, Hex.POINTED).apply { setStroke(dp(wide), line) }
                val card = LinearLayout(act)
                card.gravity = android.view.Gravity.CENTER_VERTICAL
                card.background = pressable(face(2, Theme.line), Theme.ink(fill), face(2, Theme.line))
                card.setPadding(dp(18), dp(3), dp(10), dp(3))
                box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(7) })
                val at = time.format(Date(k.at))
                card.contentDescription = "Change the reality check at $at"
                card.setOnClickListener { if (!app.picking) changeCheck(ui, d, k) }
                with(Ui(act, card, fill)) {
                    val col = LinearLayout(act)
                    col.orientation = LinearLayout.VERTICAL
                    card.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
                    val head = LinearLayout(act)
                    head.gravity = android.view.Gravity.CENTER_VERTICAL
                    head.addView(label2("Notification", 11.5f, Theme.accent).also { it.typeface = Fonts.bold })
                    if (on) head.addView(badge(k.at), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(8) })
                    col.addView(head)
                    col.addView(label2("$at  Reality check", 14f, if (on) Theme.text else Theme.dim))
                    card.addView(bareSwitch(waits, "Reality check at $at on or off") {
                        if (k.at <= System.currentTimeMillis()) {
                            app.toast("That time is already over")
                            return@bareSwitch app.render()
                        }
                        DayCue.setCheck(c, d.day, k.at, it)
                        // With the last one off nothing is set for that day any more.
                        if (it) AlarmEngine.answeredTomorrow(app) else reopened(DayCue.window(d.day, d.cfg).first)
                        app.render()
                    })
                }
            }
        }, checks = true)
        // Each time that passes goes off in the list; an hour after the last one the folder goes.
        ui.box.postDelayed({ if (ui.box.isAttachedToWindow && !app.sorting && !app.picking) app.render() }, (ahead.firstOrNull()?.at ?: (d.list.maxOf { it.at } + AlarmLogic.HOUR)) - now + 500L)
    }

    /** The orange box on what was made automatically. */
    private fun Ui.warned(words: String) {
        val orange = 0xFFF2993A.toInt()
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.background = rounded(orange, 16).apply { setStroke(dp(2), android.graphics.Color.BLACK) }
        card.setPadding(dp(16), dp(10), dp(16), dp(12))
        box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
        Ui(act, card, orange).run {
            text("Warning", android.graphics.Color.BLACK, 16f, true)
            text(words, android.graphics.Color.BLACK, 14f)
        }
    }

    /** The sound a day's checks have now, as a notification names it: what was picked by hand, else the generator's. */
    private fun checkSound(d: DayCue.Day, own: org.json.JSONObject?): String {
        val set = own?.optString("sound").orEmpty().ifEmpty { d.cfg.optString("sound") }
        if (set.isNotEmpty()) return set
        val ids = d.cfg.optJSONArray("ids")
        val shares = d.cfg.optJSONArray("cw")
        val list = (0 until (ids?.length() ?: 0)).mapNotNull { i ->
            val id = ids!!.optString(i)
            val key = listOf(id, "n_$id").firstOrNull { k -> Sounds.notices.any { it.key == k } } ?: return@mapNotNull null
            RandomSound.Entry(key, Math.round((shares?.optDouble(i, 0.0) ?: 0.0) * 100).toInt().coerceAtLeast(1))
        }
        return when {
            list.isEmpty() -> Sounds.notices[0].key
            list.size == 1 -> list[0].key
            else -> RandomSound.shared(list)
        }
    }

    /** One reality check: its time, volume and sound. */
    private fun changeCheck(ui: Ui, d: DayCue.Day, k: DayCue.Check) {
        val c: android.content.Context = app
        val clock = Calendar.getInstance().also { it.timeInMillis = k.at }
        val was = clock.get(Calendar.HOUR_OF_DAY) * 60 + clock.get(Calendar.MINUTE)
        var minutes = was
        var vol: Int? = null
        var sound: String? = null
        val open = hashSetOf<String>()
        ui.sheet("Change notification") { dialog, redraw ->
            warned("This reality check was made by ${prefs.checkName} and belongs to \"Reality checks ${DayCue.name(d.day)}\". A change here is only for this one on this day.")
            timeWheels(minutes) { minutes = it }
            val now = vol ?: k.own?.optInt("vol", -1)?.takeIf { it > 0 } ?: d.cfg.optInt("vol", 40)
            slider("Volume", now, 1, 100, {}) { vol = it }
            label("SOUND")
            val heard = sound ?: checkSound(d, k.own)
            noticeList(heard, open, { Ring(sound = it, loudness = vol ?: now) }, redraw) {
                sound = it
                redraw()
            }
            pictureRow(
                Choice(R.drawable.ic_close, "", "Cancel") { dialog.dismiss() },
                Choice(R.drawable.ic_trash, "", "Delete reality check") {
                    dialog.dismiss()
                    DayCue.removeCheck(c, d.day, k.at)
                    reopened(DayCue.window(d.day, d.cfg).first)
                    app.render()
                },
                Choice(0, "Save", main = true) {
                    val to = if (minutes == was) k.at else DayCue.timeOn(d.day, d.cfg, minutes)
                    if (to <= System.currentTimeMillis()) app.toast("That time is already past")
                    else {
                        dialog.dismiss()
                        DayCue.changeCheck(c, d.day, k.at, to, vol, sound)
                        AlarmEngine.answeredTomorrow(app)
                        app.render()
                    }
                }, high = 56
            )
        }
    }

    /** Every reality check still to come on one day, at once. */
    private fun changeChecks(ui: Ui, d: DayCue.Day) {
        val c: android.content.Context = app
        var start = d.cfg.optInt("start", 540)
        var end = d.cfg.optInt("end", 1260)
        var lo = d.cfg.optInt("lo", 25)
        var hi = d.cfg.optInt("hi", 35)
        var vol: Int? = null
        var sound: String? = null
        val open = hashSetOf<String>()
        fun words(m: Int) = time.format(Date(DayCue.timeOn(d.day, org.json.JSONObject(), m)))
        ui.sheet("Change reality checks ${DayCue.name(d.day)}") { dialog, redraw ->
            warned("These were made by ${prefs.checkName}. A change here is for every one still to come on ${DayCue.name(d.day)}, only that day. New hours or gaps pick new times.")
            setting("From", words(start)) { askTime(start, "From") { start = it; redraw() } }
            setting("Until", words(end)) { askTime(end, "Until") { end = it; redraw() } }
            slider("Shortest gap", lo, 1, 180, {}, " min") { lo = it; if (hi < lo) hi = lo }
            slider("Longest gap", hi, 1, 180, {}, " min") { hi = it; if (lo > hi) lo = hi }
            val now = vol ?: d.cfg.optInt("vol", 40)
            slider("Volume", now, 1, 100, {}) { vol = it }
            label("SOUND")
            val heard = sound ?: checkSound(d, null)
            noticeList(heard, open, { Ring(sound = it, loudness = vol ?: now) }, redraw) {
                sound = it
                redraw()
            }
            pictureRow(
                Choice(R.drawable.ic_close, "", "Cancel") { dialog.dismiss() },
                Choice(0, "Save", main = true) {
                    if (!DayCue.changeRest(c, d.day, start, end, lo, maxOf(lo, hi), vol, sound)) app.toast("No time left within those hours")
                    else {
                        dialog.dismiss()
                        AlarmEngine.answeredTomorrow(app)
                        app.render()
                    }
                }, high = 56
            )
        }
    }

    /** What was set for a day that has not begun, at [starts], was switched off or deleted: the reminder may have to ask again. */
    private fun reopened(starts: Long) {
        if (starts > System.currentTimeMillis()) AlarmEngine.askStill(app)
    }

    /** One night's alarms from Tonight: a folder like any other, but always pinned right under Tonight and the reminder. */
    private fun wakeUps(ui: Ui, key: String, all: List<Alarm>, over: Boolean, twice: Boolean) {
        val f = Picking.night(app, key, all)
        // Notifications have cards of their own in it, but what is said about the wake-up is only about what rings.
        val list = all.filter { !it.quiet }
        val inside = all.map { it.copy(folder = key) }
        val on = all.any { it.enabled }
        val picked = all.count { it.id in app.picked }
        // The alarms he chose for the folder, by their own names, until each one's time.
        val now = System.currentTimeMillis()
        val named = list.filter { it.shown && it.enabled && it.fireAt > now }.sortedBy { it.fireAt }
        val lines = if (picked > 0 || over || !on) emptyList() else named.map { it.title + " at " + time.format(Date(it.fireAt)) to it.fireAt }
        val under = when {
            picked > 0 -> "$picked of ${all.size} selected"
            over -> "Finished"
            !on -> "Off"
            else -> named.joinToString("\n") { it.title + " at " + time.format(Date(it.fireAt)) }
        }
        val ahead = if (over) null else named.lastOrNull()?.fireAt ?: list.filter { it.enabled }.minOfOrNull { it.fireAt }
        val ticked = app.picking && key in app.pickedFolders
        group(ui, true, key, f.name, under, all.size, all.count { it.enabled }, ahead, { Picking.toggleFolder(app, key) }, ticked, { r ->
            if (app.picking) {
                tick(r, ticked)
                r.contentDescription = f.name + if (ticked) ", selected" else ", not selected"
                return@group
            }
            // Another group is set for the same day.
            if (twice) r.addView(label2("\u26A0", 20f, Theme.bad).also {
                it.contentDescription = "Two groups of wake-up alarms for this day"
            }, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(8) })
            // Nothing left to switch on once every time has passed.
            if (!over) r.addView(bareSwitch(on, f.name + " on or off") {
                AlarmEngine.switchPlan(app, key, it)
                if (it) AlarmEngine.answeredTomorrow(app) else reopened(Planner.mainOf(list)?.fireAt ?: 0L)
                app.render()
            })
        }, {
            if (!app.picking) {
                val r = hrow(6)
                small(r, R.drawable.ic_edit, "Rename folder") {
                    askText("Folder name", f.name) { new ->
                        prefs.namePlan(key, new, AlarmEngine.all(app).map { it.group }.toSet())
                        app.render()
                    }
                }
                small(r, R.drawable.ic_trash, "Delete folder", "Deletes everything in it. Your loadout stays.") {
                    Picking.delete(app, Picking.Chosen(listOf(f), all.map { it.copy(folder = key) }, emptyList()), false)
                }
                val away = check("Away from home", key in prefs.awayGroups) {
                    prefs.allowAway(key, it, AlarmEngine.all(app).map { a -> a.group }.toSet())
                }
                // It was put on a line of its own; it goes beside the trash can.
                (away.parent as android.view.ViewGroup).removeView(away)
                r.addView(away, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }, {
            for (a in inside) listed(this, a, f.name)
        },
            lines)
    }

    /** The folder's name in tiny, faint words, centered at the top of each alarm in it; the time left is at the end of that line. */
    private fun tag(ui: Ui, name: String, a: Alarm) {
        val r = ui.hrow()
        val t = ui.label2(name, 10.8f, Theme.blend(Theme.dim, Theme.surface, 0.7f))
        t.gravity = android.view.Gravity.CENTER
        // The handle has moved the left edge.
        if (!app.picking && !Picking.isPlan(a)) r.setPadding(ui.dp(10), 0, 0, 0)
        // As much room before the name as after it, so it is in the middle of the card.
        r.addView(android.view.View(ui.act), LinearLayout.LayoutParams(0, 1, 3f))
        r.addView(t, LinearLayout.LayoutParams(0, -2, 4f))
        val end = LinearLayout(ui.act)
        end.gravity = android.view.Gravity.END
        if (a.enabled) end.addView(ui.badge(a.fireAt))
        r.addView(end, LinearLayout.LayoutParams(0, -2, 3f))
    }

    /** The time, the main thing on the card: as large as there is room for. */
    private fun clockLine(ui: Ui, col: LinearLayout, minutes: Int, on: Boolean) {
        val t = ClockText(ui.act)
        t.textSize = 46f
        t.show(clockText(minutes), Theme.fit(if (on) Theme.text else Theme.dim, ui.back), ui.back)
        // Fonts leave a lot of empty room around large digits. Only a small gap stays, and the first digit starts where the name does.
        val font = t.paint.fontMetricsInt
        val digits = android.graphics.Rect()
        t.paint.getTextBounds("0123456789", 0, 10, digits)
        val first = android.graphics.Rect()
        t.paint.getTextBounds(t.text.toString(), 0, 1, first)
        val gap = ui.dp(3)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).also {
            it.topMargin = gap - maxOf(0, digits.top - font.ascent)
            it.bottomMargin = gap - maxOf(0, font.descent - digits.bottom)
            it.marginStart = -first.left
        })
    }

    /** The same small room above and below on every card with a large time. */
    private fun slim(ui: Ui) = ui.box.setPadding(ui.box.paddingLeft, ui.dp(9), ui.box.paddingRight, ui.dp(10))

    /** A folder: its master switch and pin, and opened, its alarms under it. */
    private fun folder(ui: Ui, f: Folder, inside: List<Alarm>) {
        val key = "folder:" + f.id
        val on = inside.count { it.enabled }
        val picked = inside.count { it.id in app.picked }
        val under = when {
            inside.isEmpty() -> "Empty"
            picked > 0 -> "$picked of ${inside.size} selected"
            on == 0 -> "Off"
            // The fraction beside the folder says how many are on.
            else -> ""
        }
        val ticked = app.picking && f.id in app.pickedFolders
        val copies = inside.flatMap { askedAgain[it.id.substringBefore('@')].orEmpty() }.distinct()
        group(ui, false, key, f.name, under, inside.size, on, (inside + copies).filter { it.enabled }.let { l -> l.filter { !it.quiet }.ifEmpty { l } }.minOfOrNull { it.fireAt },
            { Picking.toggleFolder(app, f.id) }, ticked, { r ->
            if (app.picking) {
                tick(r, ticked)
                r.contentDescription = f.name + if (ticked) ", selected" else ", not selected"
                return@group
            }
            if (inside.isNotEmpty()) r.addView(bareSwitch(on > 0, f.name + " on or off") {
                AlarmEngine.switchFolder(app, f, it)
                app.render()
            })
        }, {
            if (!app.picking) {
                val r = hrow(6)
                small(r, R.drawable.ic_edit, "Rename folder") {
                    askText("Folder name", f.name) {
                        if (it.isNotEmpty()) Folders.save(app, f.copy(name = it))
                        app.render()
                    }
                }
                // With alarms in it, the first tap asks what goes; there each answer that deletes takes two.
                small(r, R.drawable.ic_trash, "Delete folder", "", inside.isNotEmpty()) { deleteFolder(this, f, inside + copies) }
            }
        }, {
            for (pinned in listOf(true, false)) section(this, if (pinned) NEAR else 2 * NEAR, inside.filter { it.pinned == pinned }) { into, a -> listed(into, a as Alarm, f.name) }
        }, start = if (app.picking) null else ({ r ->
            pin(r, f.pinned, f.name) {
                Folders.save(app, f.copy(pinned = !f.pinned))
                app.render()
            }
        }))
    }

    private fun deleteFolder(ui: Ui, f: Folder, inside: List<Alarm>) {
        val picked = Picking.Chosen(listOf(f), inside, emptyList())
        if (inside.isEmpty()) Picking.delete(app, picked, false)
        else Picking.askDelete(app, ui, picked)
    }

    /** The mark of a row or folder while selecting. */
    private fun Ui.tick(into: LinearLayout, on: Boolean) {
        val mark = ImageView(act)
        mark.setImageDrawable(Tick(on, if (on) Theme.accent else Theme.bg, Theme.fineLine, Theme.onAccent, dp(34)))
        into.addView(mark, LinearLayout.LayoutParams(dp(34), dp(34)).also { it.marginEnd = dp(4) })
    }

    /** The way to one of the two generators: always the same size, whatever is set. The [lower] one has slightly deeper corners. */
    private fun generator(ui: Ui, name: String, picture: Int, lower: Boolean, go: () -> Unit) = ui.heroCard(go, fixed = true, lower = lower) {
        val r = hrow()
        val icon = ImageView(act)
        icon.setImageResource(picture)
        r.addView(icon, LinearLayout.LayoutParams(dp(30), dp(30)).also { it.marginEnd = dp(8) })
        val col = vcolumn(r)
        val title = label2(name, 24f, light = true)
        title.maxLines = 1
        // Both names in one size, the one that the longer of them fits in.
        val room = act.resources.displayMetrics.widthPixels - dp(154)
        val need = listOf(prefs.tonightName, prefs.checkName).maxOf { title.paint.measureText(it) }
        if (need > room) title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, title.textSize * room / need * 0.98f)
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.gravity = android.view.Gravity.CENTER
        col.addView(title)
        titles.add(title to emptyList())
        r.addView(label2("\u203A", 30f, Theme.dim))
        r.contentDescription = name
    }

    /** The snoozed copies of repeating alarms, by their series (see [AlarmLogic.askedAgain]). */
    private var askedAgain: Map<String, List<Alarm>> = emptyMap()

    /** An alarm's card, and under it a small one for each time it was asked to ring again. */
    private fun listed(ui: Ui, a: Alarm, folder: String = "") {
        val later = if (a.repeatDays > 0) askedAgain[a.id.substringBefore('@')].orEmpty() else if (!a.quiet && AlarmLogic.again(a)) listOf(a) else emptyList()
        if (later.isEmpty()) return row(ui, a, folder)
        hanging(ui, if (folder.isEmpty()) 10 else 7, { row(it, a, folder) }) { for (copy in later) again(it, a.title, copy.fireAt) { edit(ui, a) } }
    }

    /** [card], with what [under] adds behind its lower edge. They are one thing, so they are dragged together. */
    private fun hanging(ui: Ui, top: Int, card: (Ui) -> Unit, under: (Ui) -> Unit) {
        val one = Behind(ui.act)
        ui.box.addView(one, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(top) })
        val inner = Ui(ui.act, one, ui.back)
        card(inner)
        (one.getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply { topMargin = 0; bottomMargin = 0 }
        under(inner)
    }

    /** Draws what comes later behind what comes first, and starts the words of the small cards where the big one's start. */
    private class Behind(ctx: android.content.Context) : LinearLayout(ctx) {
        init {
            orientation = VERTICAL
            isChildrenDrawingOrderEnabled = true
        }

        override fun getChildDrawingOrder(count: Int, i: Int) = count - 1 - i

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(changed, l, t, r, b)
            val words = findViewWithTag<View>(WORDS) ?: return
            val at = android.graphics.Rect()
            offsetDescendantRectToMyCoords(words, at)
            for (i in 1 until childCount) (getChildAt(i) as? ViewGroup)?.getChildAt(0)?.let { it.translationX = (at.left - getChildAt(i).left - it.left).toFloat() }
        }
    }

    /**
     * When it rings again: the edge of a second card, as under a closed folder, but smaller, with a hair-thin border
     * and see-through, because it is only there until then.
     */
    private fun again(ui: Ui, title: String, at: Long, onTap: () -> Unit) {
        val now = System.currentTimeMillis()
        val day = if (dayText(at) == "Today") "" else AlarmLogic.tabDay(at, now) + " "
        val words = "Again " + day + "at " + time.format(Date(at))
        val c = LinearLayout(ui.act)
        c.background = ui.rounded(Theme.surface and 0x00FFFFFF or (0x80 shl 24), 18).apply { setStroke(ui.dp(1), Theme.dim, Hex.FINE) }
        val hidden = ui.dp(30)
        c.setPadding(0, hidden + ui.dp(4), 0, ui.dp(5))
        val line = LinearLayout(ui.act)
        line.gravity = android.view.Gravity.CENTER_VERTICAL
        line.addView(ui.label2(words, 13f, Theme.text).also { it.maxLines = 1; it.includeFontPadding = false })
        line.addView(ui.badge(at), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = ui.dp(10) })
        c.addView(line)
        c.contentDescription = "$title rings again $words"
        if (!app.picking) c.setOnClickListener { onTap() }
        ui.box.addView(c, LinearLayout.LayoutParams(-1, -2).also { it.setMargins(ui.dp(24), -hidden, ui.dp(24), 0) })
    }

    /** One alarm: a big time, its switch and its pin. */
    private fun row(ui: Ui, a: Alarm, folder: String = "") = if (a.quiet) noticeRow(ui, a) else ui.card(if (folder.isEmpty()) 12 else 7) {
        slim(this)
        if (folder.isNotEmpty()) tag(this, folder, a)
        val r = hrow(0)
        // A handle or pin would mean nothing inside a night of wake-ups.
        if (!app.picking && !Picking.isPlan(a)) {
            box.setPadding(dp(2), box.paddingTop, box.paddingRight, box.paddingBottom)
            r.addView(handle(ListOrder.key(a)), LinearLayout.LayoutParams(dp(18), dp(56)))
            pin(r, a.pinned, a.title) {
                AlarmEngine.setPinned(app, a.id, !a.pinned)
                app.render()
            }
        }
        val col = vcolumn(r)
        col.tag = WORDS
        // White like the time, or faded with it. On its own the name stands above the time; in a folder that place is taken.
        val ink = if (a.enabled) Theme.text else Theme.dim
        fun words(s: String) = col.addView(label2(s, 14.3f, ink).also { it.includeFontPadding = false })
        val snoozed = AlarmLogic.again(a)
        // When it rings again hangs under the card (see [again]).
        val day = if (snoozed && Picking.isPlan(a)) dayText(a.eventStart) else if (snoozed || a.repeatDays > 0 || !a.enabled && !Picking.isPlan(a)) AlarmLogic.shortRepeat(a) else dayText(a.fireAt)
        if (folder.isEmpty()) words(a.title)
        aheadLine(col, a.ring, a.enabled)
        clockLine(this, col, AlarmLogic.clockMinutes(a), a.enabled)
        // The day is quieter than the name.
        val quiet = Theme.fit(Theme.dim, back)
        if (folder.isNotEmpty()) {
            fun both(days: String) = android.text.SpannableString(a.title + " \u00B7 " + days).also {
                it.setSpan(android.text.style.ForegroundColorSpan(quiet), a.title.length, it.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val line = BriefText(act)
            line.textSize = 14.3f
            line.includeFontPadding = false
            line.setTextColor(ink)
            line.typeface = Fonts.regular
            line.maxLines = 4
            line.ellipsize = android.text.TextUtils.TruncateAt.END
            line.full = both(day)
            if (',' in day) line.short = both(AlarmLogic.brief(day, day))
            line.text = line.full
            col.addView(line)
        }
        else {
            dayLine(this, col, day, if (a.enabled && !snoozed) a.fireAt else null)
        }
        ending(this, r, a) { box.background = rounded(Theme.surface, 24).apply { setStroke(dp(4), Theme.accent) } }
    }

    /** What only notifies: a slim band with pointed ends, narrower than the alarms and under half as high, so the two are never mixed up. */
    private fun noticeRow(ui: Ui, a: Alarm) {
        val inner = LinearLayout(ui.act)
        inner.orientation = LinearLayout.VERTICAL
        // Nearly the alarms' own color, with a little of the highlight, so it reads as the same list.
        val fill = Theme.blend(Theme.accent, Theme.surface, 0.12f)
        fun face(wide: Int, line: Int) = ui.rounded(fill, 24, Hex.POINTED).apply { setStroke(ui.dp(wide), line) }
        inner.background = face(2, Theme.line)
        inner.setPadding(ui.dp(if (Picking.isPlan(a)) 18 else 12), ui.dp(3), ui.dp(10), ui.dp(3))
        // As wide as the alarm cards beside it.
        ui.box.addView(inner, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(7) })
        with(Ui(ui.act, inner, fill)) {
            val r = hrow(0)
            if (!app.picking && !Picking.isPlan(a)) {
                r.addView(handle(ListOrder.key(a)), LinearLayout.LayoutParams(dp(18), dp(40)))
                pin(r, a.pinned, a.title) {
                    AlarmEngine.setPinned(app, a.id, !a.pinned)
                    app.render()
                }
            }
            val col = vcolumn(r)
            val head = LinearLayout(act)
            head.gravity = android.view.Gravity.CENTER_VERTICAL
            head.addView(label2("Notification", 11.5f, Theme.accent).also {
                it.typeface = Fonts.bold
                it.maxLines = 1
            })
            if (a.enabled) head.addView(badge(a.fireAt), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(8) })
            col.addView(head)
            val at = clockText(AlarmLogic.clockMinutes(a))
            // The time left tells the day of one that comes once.
            val day = if (a.repeatDays > 0) " \u00B7 " + AlarmLogic.shortRepeat(a) else ""
            col.addView(label2(at + "  " + a.title + day, 14f, if (a.enabled) Theme.text else Theme.dim).also {
                it.maxLines = 3
                it.ellipsize = android.text.TextUtils.TruncateAt.END
            })
            ending(this, r, a) { box.background = face(4, Theme.accent) }
        }
    }

    /** The end of an alarm's or notification's card, its switch or tick, and what a tap or a hold on the card does. [mark] shows that it is ticked. */
    private fun ending(ui: Ui, r: LinearLayout, a: Alarm, mark: () -> Unit) = with(ui) {
        val picking = app.picking
        fun toggle() = Picking.toggleAlarm(app, a)
        if (picking) {
            val on = a.id in app.picked || a.folder in app.pickedFolders
            tick(r, on)
            if (on) mark()
            r.contentDescription = a.title + if (on) ", selected" else ", not selected"
        } else {
            val switch = bareSwitch(a.enabled, a.title + " on or off") {
                if (it && Picking.isPlan(a) && a.fireAt <= System.currentTimeMillis()) app.toast("That time is already over")
                AlarmEngine.setEnabled(app, a.id, it)
                app.render()
            }
            r.addView(switch)
            // As much smaller as the card is.
            if (a.quiet) {
                switch.scaleX = 0.76f
                switch.scaleY = 0.76f
                (switch.layoutParams as LinearLayout.LayoutParams).let {
                    it.marginStart = -dp(6)
                    it.marginEnd = -dp(8)
                }
            }
        }
        box.setOnClickListener { if (picking) toggle() else edit(this, a) }
        box.setOnLongClickListener {
            toggle()
            true
        }
    }

    /** The day, and beside it the time left, so the clock has a whole line. */
    private fun dayLine(ui: Ui, col: LinearLayout, day: String, next: Long?) {
        val named = ui.label2(day, 14.3f, Theme.fit(Theme.dim, ui.back)).also { it.maxLines = 1; it.includeFontPadding = false }
        val low = DayRow(ui.act, named, day)
        low.gravity = android.view.Gravity.CENTER_VERTICAL
        low.addView(named)
        if (next != null) low.addView(ui.badge(next), LinearLayout.LayoutParams(-2, -2).also { it.marginStart = ui.dp(10) })
        col.addView(low)
    }

    private fun dayText(at: Long): String {
        val name = day.format(Date(at))
        val now = System.currentTimeMillis()
        return when (name) {
            day.format(Date(now)) -> "Today"
            day.format(Date(Planner.nextClock(now, 0))) -> "Tomorrow"
            else -> name
        }
    }

    /** An alarm like his own, in the shape and gradient of the generators above it. A bell stands where the others have handle and pin. */
    private fun tomorrow(ui: Ui, waiting: List<Alarm>) {
        val copy = waiting.firstOrNull { it.role == Planner.TOMORROW && it.repeatDays == 0 }.takeIf { prefs.tomorrowAt >= 0 }
        if (copy == null) reminderCard(ui, waiting)
        else hanging(ui, 10, { reminderCard(it, waiting) }) { again(it, prefs.reminderName, copy.fireAt) { reminderSheet(ui) } }
    }

    private fun reminderCard(ui: Ui, waiting: List<Alarm>) = ui.heroCard({ reminderSheet(ui) }, fixed = true, alarm = true) {
        val on = prefs.tomorrowAt >= 0
        val next = waiting.filter { it.role == Planner.TOMORROW && it.repeatDays > 0 }.minOfOrNull { it.fireAt }
        slim(this)
        val r = hrow(0)
        val bell = ImageView(act)
        bell.setImageResource(R.drawable.ic_bell_full)
        // As wide as handle and pin, so the times of all cards are in line.
        bell.setPadding(dp(14), 0, dp(10), 0)
        r.addView(bell, LinearLayout.LayoutParams(dp(58), dp(56)))
        val col = vcolumn(r)
        val title = label2(prefs.reminderName, 16.4f, if (on) Theme.text else Theme.dim)
        title.includeFontPadding = false
        col.tag = WORDS
        // Only as wide as its words, so its middle is theirs.
        col.addView(title, LinearLayout.LayoutParams(-2, -2))
        titles.add(title to emptyList())
        aheadLine(col, prefs.tomorrowRing, on)
        clockLine(this, col, if (on) prefs.tomorrowAt else prefs.tomorrowLast, on)
        dayLine(this, col, AlarmLogic.shortDays(prefs.tomorrowDays), if (on) next else null)
        r.addView(bareSwitch(on, prefs.reminderName + " on or off") { switchReminder(it) })
    }

    private fun switchReminder(on: Boolean) {
        if (!on && prefs.tomorrowAt >= 0) prefs.tomorrowLast = prefs.tomorrowAt
        // On again at the time it had.
        prefs.tomorrowAt = if (on) prefs.tomorrowLast else -1
        AlarmEngine.ensureTomorrow(app)
        if (on) AlarmEngine.silentReminder(app).let { if (it.isNotEmpty()) app.toast(it) }
        app.render()
    }

    /** The same pop-up as for any alarm, without what this one can't have: a single date, a puzzle, deleting. */
    private fun reminderSheet(ui: Ui) {
        // "Settings" starts open; he can still close it.
        val openRows = hashSetOf("settings")
        var minutes = if (prefs.tomorrowAt >= 0) prefs.tomorrowAt else prefs.tomorrowLast
        var name = prefs.reminderName
        val pick = RepeatPick(false, prefs.tomorrowDays.takeIf { it != 0 } ?: 127)
        var wait = prefs.nagMinutes
        var ring = prefs.tomorrowRing ?: prefs.usualRing().copy(snoozes = 0)
        var changed = false
        ui.sheet("Change alarm") { d, redraw ->
            timeWheels(minutes) { minutes = it }
            field(name, "Alarm title...").addTextChangedListener(afterText { name = it })
            label("REPEAT")
            repeatButtons(pick, once = false, redraw)
            settingsFold(openRows, redraw, { settingsWords(ring) }) { told ->
                special {
                    switch("Keep asking until tomorrow is set", wait > 0) {
                        wait = if (it) 30 else 0
                        redraw()
                    }
                    if (wait > 0) setting("Asks again every", hoursText(wait)) {
                        askNumber("Ask again every (minutes)", wait, 1, 600, listOf(5, 10, 15, 30, 60)) { n ->
                            wait = n
                            redraw()
                        }
                    }
                }
                ringRows(ring, openRows, redraw, preview = { AlarmActivity.preview(app, name.ifBlank { prefs.reminderName }, minutes, "", emptyList(), it) }) {
                    ring = it
                    changed = true
                    told()
                }
                copyTo(CopyTargets.alarms(app), { Twin(name, minutes, pick.repeat, pick.days) }, {
                    CalendarExtras.Extra(ring.copy(up = maxOf(ring.up, 0)))
                }, puzzle = false, up = false) {
                    app.render()
                    ""
                }
            }
            testScreen({
                val at = Planner.nextClock(System.currentTimeMillis(), minutes)
                Alarm("preview", Alarm.SOURCE_REMINDER, name.ifBlank { prefs.reminderName }, "", at, at, role = Planner.TOMORROW)
            }, { ring })
            pictureRow(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) {
                val new = if (pick.days == 127) 0 else pick.days
                if (pick.days == 0) app.toast("Pick at least one day") else {
                    d.dismiss()
                    if (name.trim() != prefs.reminderName) prefs.reminderName = name.trim()
                    prefs.tomorrowDays = new
                    prefs.nagMinutes = wait
                    if (changed) prefs.tomorrowRing = ring
                    // Saved, it is on, like any alarm.
                    prefs.tomorrowAt = minutes
                    AlarmEngine.ensureTomorrow(app)
                    val silent = AlarmEngine.silentReminder(app)
                    if (silent.isNotEmpty()) app.toast(silent) else AlarmEngine.all(app).filter { it.role == Planner.TOMORROW && it.repeatDays > 0 }.minOfOrNull { it.fireAt }
                        ?.let { app.toast("Alarm set for " + dayText(it) + " " + time.format(Date(it))) }
                    app.render()
                }
            }, high = 56)
        }
    }

    /** The one pop-up for a new or changed alarm. */
    fun edit(ui: Ui, tapped: Alarm?) {
        // Snoozed, a repeating alarm has a copy of its own in the list; what is changed is always the alarm itself.
        val series = if (tapped == null || Picking.isPlan(tapped)) emptyList() else
            AlarmEngine.all(app).filter { ListOrder.key(it) == ListOrder.key(tapped) && !it.ringing }
        val old = if (tapped == null || tapped.repeatDays > 0) tapped else series.firstOrNull { it.repeatDays > 0 } ?: tapped
        val all = series.map { it.id }.toSet() + setOfNotNull(old?.id)
        val c = Calendar.getInstance()
        c.timeInMillis = old?.fireAt ?: (System.currentTimeMillis() + AlarmLogic.HOUR)
        var minutes = if (old != null) AlarmLogic.clockMinutes(old) else c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        // Null means "the next time the clock shows this". Only a day he picks himself is kept.
        var date: Long? = old?.eventStart?.takeIf {
            old.enabled && old.repeatDays == 0 && it > Planner.nextClock(System.currentTimeMillis(), minutes)
        }
        var name = old?.title ?: ""
        // An alarm saved as "Weekly" rings on the one day it started on.
        val weekday = old?.takeIf { it.days == 0 && it.repeatDays == 7 }?.let {
            1 shl (Calendar.getInstance().apply { timeInMillis = it.eventStart }.get(Calendar.DAY_OF_WEEK) - 1)
        }
        val pick = RepeatPick(
            old == null || old.days == 0 && old.repeatDays != 1 && weekday == null,
            weekday ?: old?.days?.takeIf { it != 0 } ?: if (old?.repeatDays == 1) 127 else 0
        )
        val start = prefs.alarmDefault
        var puzzle = old?.puzzle ?: start.puzzle
        var read = old?.read ?: start.read
        var ring = old?.let { Ring.of(it, prefs.usualRing()) } ?: start.ring!!
        // Only notifies instead of ringing.
        var quiet = old?.quiet ?: false
        fun kind() = if (quiet) "Notification" else "Alarm"
        // "Settings" starts open; he can still close it.
        val openRows = hashSetOf("settings")

        val plan = old != null && Picking.isPlan(old)
        val night = if (plan) Picking.night(app, old!!.group, AlarmEngine.all(app).filter { it.group == old.group }).name else ""
        ui.sheet(if (old == null) "New alarm" else if (old.quiet) "Change notification" else "Change alarm") { d, redraw ->
            if (plan) {
                val orange = 0xFFF2993A.toInt()
                val card = LinearLayout(act)
                card.orientation = LinearLayout.VERTICAL
                card.background = rounded(orange, 16).apply { setStroke(dp(2), android.graphics.Color.BLACK) }
                card.setPadding(dp(16), dp(10), dp(16), dp(12))
                box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
                Ui(act, card, orange).run {
                    text("Warning", android.graphics.Color.BLACK, 16f, true)
                    text("This ${if (old!!.quiet) "notification" else "alarm"} was made by ${prefs.tonightName} and belongs to \"$night\". A change here is only for this one on this day.", android.graphics.Color.BLACK, 14f)
                }
            }
            val warning = text("", Theme.bad, 16f, true)
            warning.gravity = android.view.Gravity.CENTER
            var dateShown: android.widget.TextView? = null
            // Follows the wheels without redrawing them under his thumb.
            fun told() {
                val now = System.currentTimeMillis()
                val at = AlarmLogic.ringsAt(now, minutes, if (pick.once) date else null)
                val far = at > Planner.nextClock(now, minutes)
                warning.visibility = if (far) android.view.View.VISIBLE else android.view.View.GONE
                warning.text = "This ${kind().lowercase()} is set for ${AlarmLogic.hoursUntil(now, at)} hours from now"
                dateShown?.text = dayText(at)
            }
            timeWheels(minutes) { minutes = it; told() }
            field(name, "Alarm title...").addTextChangedListener(afterText { name = it })
            kindChips(quiet, { name.ifBlank { "Alarm" } }) {
                quiet = it
                // A new one that he has not changed yet takes the defaults of what it now is.
                if (old == null && ring == (if (it) start.ring!! else prefs.noticeDefault)) ring = if (it) prefs.noticeDefault else start.ring!!
                redraw()
            }
            // A wake-up alarm belongs to its one night.
            if (!plan) label("REPEAT")
            if (!plan) repeatButtons(pick, once = true, redraw)
            if (!plan && pick.once) {
                dateShown = setting("Date", "Today") {
                    askDate(AlarmLogic.ringsAt(System.currentTimeMillis(), minutes, date)) {
                        date = it
                        redraw()
                    }
                }
            }
            told()
            val chime = quiet
            val upNow = if (plan) UpCheck.old(prefs, old!!.role) else 0
            settingsFold(openRows, redraw, { settingsWords(ring, chime, puzzle = puzzle, reads = read.isNotEmpty(), up = upNow) }) { line ->
                ringRows(ring, openRows, redraw, chime = chime, upNow = upNow, puzzle = {
                    if (!chime) puzzleRow(puzzle, read, openRows, redraw, ring.quiet, { ring = ring.copy(quiet = it) },
                        ring, { s, l -> ring = ring.copy(spare = s, spareRead = l) }) { p, r ->
                        puzzle = p
                        read = r
                    }
                }, preview = { AlarmActivity.preview(app, name.ifBlank { "Alarm" }, minutes, puzzle, read, it) }) {
                    ring = it
                    line()
                }
                copyTo(
                    CopyTargets.alarms(app, old?.let { ListOrder.key(it) } ?: ""), { Twin(name.ifBlank { "Alarm" }, minutes, pick.repeat, pick.days, date) },
                    { CalendarExtras.Extra(ring.copy(up = if (ring.up >= 0) ring.up else upNow), puzzle, read) }, puzzle = !chime, chime = chime
                ) {
                    app.render()
                    ""
                }
            }
            if (!chime) testScreen({
                val at = AlarmLogic.ringsAt(System.currentTimeMillis(), minutes, date)
                Alarm("preview", Alarm.SOURCE_REMINDER, name.ifBlank { "Alarm" }, "", at, at, puzzle = puzzle, read = read)
            }, { ring })
            fun save() {
                if (plan) {
                    val at = AlarmLogic.ringsAt(System.currentTimeMillis(), minutes, date)
                    d.dismiss()
                    // The same alarm of the same night, only changed.
                    AlarmEngine.put(app, old!!.copy(
                        title = name.ifBlank { old.title }, quiet = quiet, fireAt = at, eventStart = at, puzzle = puzzle, read = read, ring = ring,
                        folder = "", enabled = true, held = false, snoozeCount = 0
                    ))
                    app.toast(kind() + " set for " + dayText(at) + " " + time.format(Date(at)))
                    // Without a wake-up that rings, the reminder may have to ask again.
                    if (quiet && !old.quiet) AlarmEngine.askStill(app)
                    app.render()
                    return
                }
                val alarm = make(name.ifBlank { kind() }, minutes, date, pick.repeat, pick.days, puzzle, read)
                    ?.copy(ring = ring, quiet = quiet, pinned = old?.pinned ?: false, folder = old?.folder ?: "")
                if (alarm == null) app.toast(if (pick.repeat == "days") "Pick at least one day" else "That time is already past")
                else {
                    d.dismiss()
                    AlarmEngine.put(app, alarm, all)
                    if (old != null) prefs.listOrder = ListOrder.renamed(prefs.listOrder, ListOrder.key(old), ListOrder.key(alarm))
                    app.toast(kind() + " set for " + dayText(alarm.fireAt) + " " + time.format(Date(alarm.fireAt)))
                    app.render()
                }
            }
            val buttons = arrayListOf(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() })
            if (old != null) buttons.add(Choice(R.drawable.ic_trash, "", if (old.quiet) "Delete notification" else "Delete alarm", told = if (old.repeatDays > 0) "Its repeats stop too" else "") {
                d.dismiss()
                AlarmEngine.remove(app, all)
                app.render()
            })
            buttons.add(Choice(0, "Save", main = true) { save() })
            pictureRow(*buttons.toTypedArray(), high = 56)
        }
    }

    /** A new alarm of his own beside the one its settings [c] come from. Switched off, so the two never ring together unasked. */
    internal fun addTwin(title: String, t: Twin, c: Copied): Boolean {
        val start = prefs.alarmDefault
        val a = make(title, t.minutes, t.date, t.repeat, t.days and 127, c.puzzle(start.puzzle), c.read(start.read)) ?: return false
        AlarmEngine.put(app, a.copy(ring = c.ring(start.ring!!, up = true), enabled = false))
        return true
    }

    private fun make(
        name: String, minutes: Int, date: Long?, repeat: String, days: Int, puzzle: String, read: List<String>
    ): Alarm? {
        val now = System.currentTimeMillis()
        if (repeat == "days" && days == 0) return null
        val every = when (repeat) { "daily", "days" -> 1; else -> 0 }
        val mask = if (repeat == "days") days else 0
        val at = when (repeat) {
            "daily" -> Planner.nextClock(now, minutes)
            "days" -> AlarmLogic.firstOnDay(now, minutes, days)
            else -> AlarmLogic.ringsAt(now, minutes, date)
        }
        if (at <= now) return null
        return Alarm(
            "rem:" + UUID.randomUUID() + "@" + at, Alarm.SOURCE_REMINDER, name,
            if (mask != 0) AlarmLogic.daysLabel(mask) else AlarmLogic.repeatLabel(every),
            at, at, puzzle = puzzle, repeatDays = every, repeatAt = if (every > 0) minutes else -1,
            read = read, days = mask
        )
    }
}

/** One line that gets smaller as a whole when it would not fit, so nothing in it is cut off. */
private class SnugRow(ctx: android.content.Context) : LinearLayout(ctx) {
    private var share = 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), heightMeasureSpec)
        val need = measuredWidth
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) return
        share = if (need > room) room.toFloat() / need else 1f
        setMeasuredDimension(room, measuredHeight)
    }

    override fun dispatchDraw(canvas: android.graphics.Canvas) {
        if (share == 1f) return super.dispatchDraw(canvas)
        canvas.save()
        canvas.scale(share, share, 0f, height / 2f)
        super.dispatchDraw(canvas)
        canvas.restore()
    }
}
