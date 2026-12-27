package com.fatherman.calendaralarm

import com.fatherman.lucidalarms.DayCue
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The start screen: Tonight pinned on top, "Set alarm reminder", his own alarms and the wake-ups waiting to ring. */
class AlarmsScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE MMM d", Locale.getDefault())
    private val time = ClockFormat("h:mm a")

    fun render(ui: Ui) {
        val saved = AlarmEngine.all(app)
        val waiting = saved.filter { !it.ringing }.sortedBy { it.fireAt }
        // Three clusters: what is always on top, what he pinned, and the rest.
        cluster(ui, 12, NEAR) {
            if (prefs.showTonight) tonight(this, saved)
            if (prefs.showReminder) tomorrow(this, waiting)
            dayGroup(this)
            val nights = waiting.filter { it.source == Alarm.SOURCE_PLAN }.groupBy { it.group }
            val over = AlarmLogic.finishedNights(saved, System.currentTimeMillis())
            for ((group, list) in nights) wakeUps(this, group, list, group in over,
                group !in over && nights.keys.count { it !in over && Planner.sameDay(it, group) } > 1)
        }
        lineUp(ui)

        val mine = Picking.mine(waiting)
            .sortedWith(compareBy({ !it.pinned }, { AlarmLogic.clockMinutes(it) }, { it.fireAt }))
        app.picked.retainAll(Picking.items(waiting).map { it.id }.toSet())
        val folders = Folders.all(app)
        val known = folders.map { it.id }.toSet()
        app.pickedFolders.retainAll(known + waiting.filter { Picking.isPlan(it) }.map { it.group })
        if (mine.isEmpty() && folders.isEmpty()) ui.empty(R.drawable.ic_tab_alarm, "No alarms yet")
        // Alarms and folders may stand between each other, but pinned ones stay above the others.
        for (pinned in listOf(true, false)) section(
            ui, FAR, folders.filter { it.pinned == pinned } + mine.filter { it.pinned == pinned && it.folder !in known }
        ) { into, item ->
            if (item is Folder) folder(into, item, mine.filter { it.folder == item.id }) else row(into, item as Alarm)
        }
    }

    /** The titles of the cards that are always on top, each with what stands beside it and moves along. */
    private val titles = ArrayList<Pair<android.widget.TextView, List<View>>>()

    /** Centers those titles on one line at the left of the cards: under the middle of the widest one, which starts where the times do. */
    private fun lineUp(ui: Ui) {
        fun wide(t: android.widget.TextView) = t.paint.measureText(t.text.toString())
        val half = (titles.maxOfOrNull { wide(it.first) } ?: return).coerceAtMost(ui.dp(200).toFloat()) / 2
        for ((title, along) in titles) title.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            var x = title.width / 2f
            var v: View = title
            while (v !is android.widget.ScrollView) {
                x += v.left
                v = v.parent as? View ?: return@addOnLayoutChangeListener
            }
            val to = ui.box.paddingLeft + ui.dp(60) + half - x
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
        iconButton(if (on) R.drawable.ic_pin_on else R.drawable.ic_pin, (if (on) "Unpin " else "Pin ") + name, if (on) Theme.accent else Theme.dim, 36, act),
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
                it.contentDescription = "$on of $count alarms on"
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
        lines: List<Pair<String, Long>> = emptyList(), start: (Ui.(LinearLayout) -> Unit)? = null
    ) {
        val isOpen = key in app.open
        // The same border for every folder, Tonight's own too.
        val line = Theme.line
        val wide = ui.dp(2)
        fun face(style: Int = Hex.CUT) = ui.rounded(Theme.surface, 24, style).apply {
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
        top.setPadding(ui.dp(12), ui.dp(12), ui.dp(14), ui.dp(12) + if (isOpen) 0 else step)
        top.contentDescription = "$title, folder with $count alarms, " + if (isOpen) "open" else "closed"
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
                // Only the name is in the middle; the lines under it start at the left.
                words.gravity = android.view.Gravity.CENTER
                titles.add(words to emptyList())
            }
            col.addView(words)
            status(col, under, next, count, lines, auto && key != DAY, active, key == DAY)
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
    private fun Ui.small(into: LinearLayout, picture: Int, what: String, act: () -> Unit) {
        into.addView(iconButton(picture, what, size = 42, onClick = act),
            LinearLayout.LayoutParams(dp(52), dp(42)).also { it.marginEnd = dp(8) })
    }

    private val DAY = "day:checks"

    /** Today's reality checks: a group like Tonight's own when switched on, else a thin card that leads to where that is done. */
    private fun dayGroup(ui: Ui) {
        val c: android.content.Context = app
        val now = System.currentTimeMillis()
        val title = "Reality checks"
        if (!DayCue.live(c, now)) {
            val card = LinearLayout(ui.act)
            card.gravity = android.view.Gravity.CENTER_VERTICAL
            card.background = ui.rounded(Theme.surface, 24, Hex.CUT).apply {
                gradient(Theme.blend(Theme.accent, Theme.surface, 0.3f), Theme.surface)
                setStroke(ui.dp(2), Theme.line)
            }
            // Room around the button, so its border never touches the card's.
            card.setPadding(ui.dp(12), ui.dp(10), ui.dp(18), ui.dp(10))
            ui.box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(12) })
            with(Ui(ui.act, card, Theme.blend(Theme.accent, Theme.surface, 0.17f))) {
                val words = label2(title, 16.4f, Theme.dim)
                val eye = ImageView(act)
                eye.setImageResource(R.drawable.ic_eye_full)
                card.addView(eye, LinearLayout.LayoutParams(dp(30), dp(30)).also { it.marginStart = dp(4) })
                card.addView(words, LinearLayout.LayoutParams(-2, -2))
                titles.add(words to emptyList())
                card.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f))
                val b = plainButton("Set up", false)
                b.setOnClickListener { app.dayChecks() }
                b.contentDescription = "Set up today's reality checks"
                card.addView(b, LinearLayout.LayoutParams(-2, ui.dp(36)))
            }
            return
        }
        val all = DayCue.checks(c)
        val ahead = all.filter { it.at > now }
        val paused = DayCue.paused(c)
        val on = if (paused) 0 else ahead.count { it.on }
        val next = if (paused) null else ahead.firstOrNull { it.on }?.at
        val under = when {
            paused -> "Off"
            next != null -> "Next at " + time.format(Date(next))
            else -> "No more today"
        }
        group(ui, true, DAY, title, under, ahead.size, on, next, null, false, { r ->
            if (!app.picking) r.addView(bareSwitch(!paused, "$title on or off") {
                DayCue.pause(c, !it)
                app.render()
            })
        }, {
            if (!app.picking) {
                val r = hrow(6)
                small(r, R.drawable.ic_gear, "Reality check settings") { app.dayChecks() }
                small(r, R.drawable.ic_trash, "Delete today's reality checks") {
                    confirm("Delete today's reality checks? Your settings stay.", "Delete") {
                        DayCue.clear(c)
                        app.render()
                    }
                }
            }
        }, {
            for (k in ahead) {
                val card = LinearLayout(act)
                card.gravity = android.view.Gravity.CENTER_VERTICAL
                card.background = rounded(Theme.surface, 18).apply { setStroke(dp(1), Theme.line) }
                card.setPadding(dp(16), dp(6), dp(10), dp(6))
                box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(8) })
                val live = k.on && !paused
                val at = time.format(Date(k.at))
                card.addView(label2(at, 24f, if (live) Theme.text else Theme.dim), LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(bareSwitch(k.on, "Reality check at $at on or off") {
                    DayCue.setCheck(c, k.at, it)
                    app.render()
                })
            }
        })
        // Each time that passes leaves the list.
        val soon = ahead.firstOrNull()?.at ?: DayCue.until(c)
        ui.box.postDelayed({ if (ui.box.isAttachedToWindow && !app.sorting && !app.picking) app.render() }, soon - now + 500L)
    }

    /** One night's alarms from Tonight: a folder like any other, but always pinned right under Tonight and the reminder. */
    private fun wakeUps(ui: Ui, key: String, all: List<Alarm>, over: Boolean, twice: Boolean) {
        val f = Picking.night(app, key, all)
        // Notifications are no alarms: the last alarm only mentions them.
        val list = all.filter { !it.quiet }
        if (list.isEmpty()) return
        val inside = list.map { it.copy(folder = key) }
        val on = list.any { it.enabled }
        val picked = list.count { it.id in app.picked }
        // The alarms he chose for the folder, by their own names, until each one's time.
        val now = System.currentTimeMillis()
        val named = list.filter { it.shown && it.enabled && it.fireAt > now }.sortedBy { it.fireAt }
        val lines = if (picked > 0 || over || !on) emptyList() else named.map { it.title + " at " + time.format(Date(it.fireAt)) to it.fireAt }
        val under = when {
            picked > 0 -> "$picked of ${list.size} selected"
            over -> "Finished"
            !on -> "Off"
            else -> named.joinToString("\n") { it.title + " at " + time.format(Date(it.fireAt)) }
        }
        val ahead = if (over) null else named.lastOrNull()?.fireAt ?: list.filter { it.enabled }.minOfOrNull { it.fireAt }
        val ticked = app.picking && key in app.pickedFolders
        group(ui, true, key, f.name, under, list.size, list.count { it.enabled }, ahead, { Picking.toggleFolder(app, key) }, ticked, { r ->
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
                small(r, R.drawable.ic_trash, "Delete folder") {
                    confirm("Delete the ${list.size} alarms of this wake-up? Your saved loadout stays.", "Delete") {
                        Picking.delete(app, Picking.Chosen(listOf(f), all.map { it.copy(folder = key) }, emptyList()), false)
                    }
                }
                val away = check("Away from home", key in prefs.awayGroups) {
                    prefs.allowAway(key, it, AlarmEngine.all(app).map { a -> a.group }.toSet())
                }
                // It was put on a line of its own; it goes beside the trash can.
                (away.parent as android.view.ViewGroup).removeView(away)
                r.addView(away, LinearLayout.LayoutParams(0, -2, 1f))
            }
        }, {
            val last = inside.maxByOrNull { it.eventStart }
            for (a in inside) row(this, a, f.name, if (a === last) notices(all, a) else "")
        },
            lines)
    }

    /** "Notifies 5 min before", for the card of the last alarm. */
    private fun notices(all: List<Alarm>, last: Alarm): String {
        val to = all.filter { it.quiet && it.enabled && it.eventStart <= last.eventStart }.sortedBy { it.eventStart }
        return if (to.isEmpty()) "" else "Notifies " + to.joinToString(", ") { hoursText(((last.eventStart - it.eventStart) / AlarmLogic.MINUTE).toInt()) } + " before"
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
        // A little toward the middle, the same in every card so the times stay in line.
        t.setPadding(ui.dp(16), 0, 0, 0)
        t.show(clockText(minutes), Theme.fit(if (on) Theme.text else Theme.dim, ui.back), ui.back)
        col.addView(t, LinearLayout.LayoutParams(-1, -2))
    }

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
        group(ui, false, key, f.name, under, inside.size, on, inside.filter { it.enabled }.minOfOrNull { it.fireAt },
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
                small(r, R.drawable.ic_trash, "Delete folder") { deleteFolder(this, f, inside) }
            }
        }, {
            for (pinned in listOf(true, false)) section(this, if (pinned) NEAR else 2 * NEAR, inside.filter { it.pinned == pinned }) { into, a -> row(into, a as Alarm, f.name) }
        }, start = if (app.picking) null else ({ r ->
            pin(r, f.pinned, f.name) {
                Folders.save(app, f.copy(pinned = !f.pinned))
                app.render()
            }
        }))
    }

    private fun deleteFolder(ui: Ui, f: Folder, inside: List<Alarm>) {
        val picked = Picking.Chosen(listOf(f), inside, emptyList())
        if (inside.isEmpty()) ui.confirm("Delete the folder \"${f.name}\"?", "Delete") { Picking.delete(app, picked, false) }
        else Picking.askDelete(app, ui, picked)
    }

    /** The mark of a row or folder while selecting. */
    private fun Ui.tick(into: LinearLayout, on: Boolean) {
        val mark = ImageView(act)
        mark.setImageDrawable(Tick(on, if (on) Theme.accent else Theme.bg, Theme.fineLine, Theme.onAccent, dp(34)))
        into.addView(mark, LinearLayout.LayoutParams(dp(34), dp(34)).also { it.marginEnd = dp(4) })
    }

    private fun tonight(ui: Ui, saved: List<Alarm>) {
        val next = saved.filter { Picking.isPlan(it) }.groupBy { it.group }.values.mapNotNull { Planner.nightEnd(it) }.minOfOrNull { it.fireAt }
        ui.heroCard({ app.show(MainActivity.TONIGHT) }, fixed = true) {
            val r = hrow()
            val moon = ImageView(act)
            moon.setImageResource(R.drawable.ic_moon_full)
            r.addView(moon, LinearLayout.LayoutParams(dp(30), dp(30)).also { it.marginEnd = dp(14) })
            val col = vcolumn(r)
            val name = LinearLayout(act)
            name.gravity = android.view.Gravity.CENTER_VERTICAL
            val title = label2(prefs.tonightName, 24f, light = true)
            name.addView(title)
            val left = next?.let { badge(it) }
            if (left != null) name.addView(left, LinearLayout.LayoutParams(-2, -2).also { it.marginStart = dp(12) })
            titles.add(title to listOfNotNull(left))
            col.addView(name)
            val status = when {
                next != null -> "Next wake-up " + ClockFormat("EEE h:mm a").format(Date(next))
                AlarmEngine.covered(app, saved, System.currentTimeMillis()) -> ""
                else -> "No wake-up alarm is set"
            }
            if (status.isNotEmpty()) col.addView(label2(status, 14f, if (next == null) Theme.warn else Theme.dim))
            r.addView(label2("\u203A", 30f, Theme.dim))
            r.contentDescription = prefs.tonightName
        }
    }

    /** One alarm: a big time, its switch and its pin. */
    private fun row(ui: Ui, a: Alarm, folder: String = "", under: String = "") = ui.card(if (folder.isEmpty()) 12 else 7) {
        if (folder.isNotEmpty()) tag(this, folder, a)
        val r = hrow()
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
        // White like the time, or faded with it. On its own the name stands above the time; in a folder that place is taken.
        val ink = if (a.enabled) Theme.text else Theme.dim
        fun words(s: String) = col.addView(label2(s, 14.3f, ink))
        val day = if (AlarmLogic.again(a)) "Again at " + time.format(Date(a.fireAt)) else if (a.repeatDays > 0 || !a.enabled && !Picking.isPlan(a)) AlarmLogic.shortRepeat(a) else dayText(a.fireAt)
        if (folder.isEmpty()) words(a.title)
        clockLine(this, col, AlarmLogic.clockMinutes(a), a.enabled)
        // The day is quieter than the name.
        val quiet = Theme.fit(Theme.dim, back)
        if (folder.isNotEmpty()) {
            fun both(days: String) = android.text.SpannableString(a.title + " \u00B7 " + days).also {
                it.setSpan(android.text.style.ForegroundColorSpan(quiet), a.title.length, it.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val line = BriefText(act)
            line.textSize = 14.3f
            line.setTextColor(ink)
            line.typeface = Fonts.regular
            line.maxLines = 4
            line.ellipsize = android.text.TextUtils.TruncateAt.END
            line.full = both(day)
            if (',' in day) line.short = both(AlarmLogic.brief(day, day))
            line.text = line.full
            col.addView(line)
            if (under.isNotEmpty()) col.addView(label2(under, 11f, quiet))
        }
        else {
            dayLine(this, col, day, if (a.enabled) a.fireAt else null)
        }
        val picking = app.picking
        fun toggle() = Picking.toggleAlarm(app, a)
        if (picking) {
            val on = a.id in app.picked || a.folder in app.pickedFolders
            tick(r, on)
            if (on) box.background = rounded(Theme.surface, 24).apply { setStroke(dp(4), Theme.accent) }
            r.contentDescription = a.title + if (on) ", selected" else ", not selected"
        } else {
            r.addView(bareSwitch(a.enabled, a.title + " on or off") {
                if (it && Picking.isPlan(a) && a.fireAt <= System.currentTimeMillis()) app.toast("That time is already over")
                AlarmEngine.setEnabled(app, a.id, it)
                app.render()
            })
        }
        box.setOnClickListener { if (picking) toggle() else edit(this, a) }
        box.setOnLongClickListener {
            toggle()
            true
        }
    }

    /** The day, and beside it the time left, so the clock has a whole line. */
    private fun dayLine(ui: Ui, col: LinearLayout, day: String, next: Long?) {
        val named = ui.label2(day, 14.3f, Theme.fit(Theme.dim, ui.back)).also { it.maxLines = 1 }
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

    /** An alarm like his own, in the shape and gradient of Tonight above it. A bell stands where the others have handle and pin. */
    private fun tomorrow(ui: Ui, waiting: List<Alarm>) = ui.heroCard({ reminderSheet(ui) }, fixed = true, alarm = true) {
        val on = prefs.tomorrowAt >= 0
        val again = waiting.firstOrNull { it.role == Planner.TOMORROW && it.repeatDays == 0 }
        val next = waiting.filter { it.role == Planner.TOMORROW }.minOfOrNull { it.fireAt }
        val r = hrow()
        val bell = ImageView(act)
        bell.setImageResource(R.drawable.ic_bell_full)
        // As wide as handle and pin, so the times of all cards are in line.
        bell.setPadding(dp(14), 0, dp(10), 0)
        r.addView(bell, LinearLayout.LayoutParams(dp(58), dp(56)))
        val col = vcolumn(r)
        val title = label2(prefs.reminderName, 16.4f, if (on) Theme.text else Theme.dim)
        // Only as wide as its words, so its middle is theirs.
        col.addView(title, LinearLayout.LayoutParams(-2, -2))
        titles.add(title to emptyList())
        clockLine(this, col, if (on) prefs.tomorrowAt else prefs.tomorrowLast, on)
        dayLine(this, col, if (on && again != null) "Again at " + time.format(Date(again.fireAt)) else AlarmLogic.shortDays(prefs.tomorrowDays), if (on) next else null)
        r.addView(bareSwitch(on, prefs.reminderName + " on or off") { switchReminder(it) })
    }

    private fun switchReminder(on: Boolean) {
        if (!on && prefs.tomorrowAt >= 0) prefs.tomorrowLast = prefs.tomorrowAt
        // On again at the time it had.
        prefs.tomorrowAt = if (on) prefs.tomorrowLast else -1
        AlarmEngine.ensureTomorrow(app)
        AlarmEngine.ringNextReminder(app)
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
            subfold("settings", "Settings", openRows, redraw) {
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
                }
                copyTo(CopyTargets.alarms(app), { Twin(name, minutes, pick.repeat, pick.days) }, {
                    CalendarExtras.Extra(ring.copy(up = maxOf(ring.up, 0)))
                }, puzzle = false, up = false) {
                    app.render()
                    ""
                }
            }
            pictureRow(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() }, Choice(0, "Save", main = true) {
                val new = if (pick.days == 127) 0 else pick.days
                if (pick.days == 0) app.toast("Pick at least one day") else {
                    d.dismiss()
                    val moved = prefs.tomorrowAt != minutes
                    if (name.trim() != prefs.reminderName) prefs.reminderName = name.trim()
                    prefs.tomorrowDays = new
                    prefs.nagMinutes = wait
                    if (changed) prefs.tomorrowRing = ring
                    // Saved, it is on, like any alarm.
                    prefs.tomorrowAt = minutes
                    AlarmEngine.ensureTomorrow(app)
                    if (moved) AlarmEngine.ringNextReminder(app)
                    AlarmEngine.all(app).filter { it.role == Planner.TOMORROW && it.repeatDays > 0 }.minOfOrNull { it.fireAt }
                        ?.let { app.toast("Alarm set for " + dayText(it) + " " + time.format(Date(it))) }
                    app.render()
                }
            }, high = 56)
        }
    }

    private fun askDelete(ui: Ui, a: Alarm) =
        ui.confirm("Delete \"${a.title}\" at ${time.format(Date(a.fireAt))}?", "Delete") {
            AlarmEngine.remove(app, setOf(a.id))
            app.render()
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
        // "Settings" starts open; he can still close it.
        val openRows = hashSetOf("settings")

        val plan = old != null && Picking.isPlan(old)
        val night = if (plan) Picking.night(app, old!!.group, AlarmEngine.all(app).filter { it.group == old.group }).name else ""
        ui.sheet(if (old == null) "New alarm" else "Change alarm") { d, redraw ->
            if (plan) {
                val orange = 0xFFF2993A.toInt()
                val card = LinearLayout(act)
                card.orientation = LinearLayout.VERTICAL
                card.background = rounded(orange, 16).apply { setStroke(dp(2), android.graphics.Color.BLACK) }
                card.setPadding(dp(16), dp(10), dp(16), dp(12))
                box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(10) })
                Ui(act, card, orange).run {
                    text("Warning", android.graphics.Color.BLACK, 16f, true)
                    text("This alarm was made by Tonight and belongs to \"$night\". A change here is only for this alarm on this day.", android.graphics.Color.BLACK, 14f)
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
                warning.text = "This alarm is set for ${AlarmLogic.hoursUntil(now, at)} hours from now"
                dateShown?.text = dayText(at)
            }
            timeWheels(minutes) { minutes = it; told() }
            field(name, "Alarm title...").addTextChangedListener(afterText { name = it })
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
            // The heads-up before leaving is only a notification with sound.
            val chime = plan && old!!.quiet
            val upNow = if (plan) UpCheck.old(prefs, old!!.role) else 0
            subfold("settings", "Settings", openRows, redraw) {
                ringRows(ring, openRows, redraw, canAgain = !plan, chime = chime, upNow = upNow, puzzle = {
                    if (!chime) puzzleRow(puzzle, read, openRows, redraw, ring.quiet, { ring = ring.copy(quiet = it) }) { p, r ->
                        puzzle = p
                        read = r
                    }
                }, preview = { AlarmActivity.preview(app, name.ifBlank { "Alarm" }, minutes, puzzle, read, it) }) { ring = it }
                copyTo(
                    CopyTargets.alarms(app, old?.let { ListOrder.key(it) } ?: ""), { Twin(name.ifBlank { "Alarm" }, minutes, pick.repeat, pick.days, date) },
                    { CalendarExtras.Extra(ring.copy(up = if (ring.up >= 0) ring.up else upNow), puzzle, read) }, puzzle = !chime, again = !plan, chime = chime
                ) {
                    app.render()
                    ""
                }
            }
            fun save() {
                if (plan) {
                    confirm("Are you sure? Changing \"${old!!.title}\" changes the steps of \"$night\". Your saved loadout stays the same.", "Save") {
                        val at = AlarmLogic.ringsAt(System.currentTimeMillis(), minutes, date)
                        d.dismiss()
                        // The same alarm of the same night, only changed.
                        AlarmEngine.put(app, old.copy(
                            title = name.ifBlank { old.title }, fireAt = at, eventStart = at, puzzle = puzzle, read = read, ring = ring,
                            folder = "", enabled = true, held = false, snoozeCount = 0
                        ))
                        app.toast("Alarm set for " + dayText(at) + " " + time.format(Date(at)))
                        app.render()
                    }
                    return
                }
                val alarm = make(name.ifBlank { "Alarm" }, minutes, date, pick.repeat, pick.days, puzzle, read)
                    ?.copy(ring = ring, pinned = old?.pinned ?: false, folder = old?.folder ?: "")
                if (alarm == null) app.toast(if (pick.repeat == "days") "Pick at least one day" else "That time is already past")
                else {
                    d.dismiss()
                    if (old != null) AlarmEngine.remove(app, all)
                    AlarmEngine.put(app, alarm)
                    if (old != null) prefs.listOrder = ListOrder.renamed(prefs.listOrder, ListOrder.key(old), ListOrder.key(alarm))
                    app.toast("Alarm set for " + dayText(alarm.fireAt) + " " + time.format(Date(alarm.fireAt)))
                    app.render()
                }
            }
            val buttons = arrayListOf(Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() })
            if (old != null) buttons.add(Choice(R.drawable.ic_trash, "", "Delete alarm") {
                confirm("Delete \"${old.title}\"?" + if (old.repeatDays > 0) " This also stops the repeats." else "", "Delete") {
                    d.dismiss()
                    AlarmEngine.remove(app, all)
                    app.render()
                }
            })
            buttons.add(Choice(0, "Save", main = true) { save() })
            pictureRow(*buttons.toTypedArray(), high = 56)
        }
    }

    /** A new alarm of his own beside the one its settings [c] come from. Switched off, so the two never ring together unasked. */
    internal fun addTwin(title: String, t: Twin, c: Copied): Boolean {
        val start = prefs.alarmDefault
        val a = make(title, t.minutes, t.date, t.repeat, t.days and 127, c.puzzle(start.puzzle), c.read(start.read)) ?: return false
        AlarmEngine.put(app, a.copy(ring = c.ring(start.ring!!, again = true, up = true), enabled = false))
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
