package com.fatherman.calendaralarm

import android.view.Gravity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The nightly job: load a loadout, say when to be ready, look over the list, set it. */
class TonightScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE", Locale.getDefault())
    private val time = SimpleDateFormat("h:mm a", Locale.getDefault())
    private val dayTime = SimpleDateFormat("EEE h:mm a", Locale.getDefault())

    /** As wide as the widest time in the chosen font, with a gap before the name. */
    private fun timeColumn(ui: Ui) =
        maxOf(ui.dp(80), ui.label2("", 16f).paint.measureText("12:00 PM").toInt() + ui.dp(12))

    private fun save(new: Loadout) {
        Loadouts.save(app, new)
        app.render()
    }

    fun render(ui: Ui) {
        // Catches a changed checkbox.
        Countdown.update(app)
        val all = Loadouts.all(app)
        val l = Loadouts.current(app)
        val now = System.currentTimeMillis()
        val somewhere = prefs.somewhere
        val ready = Planner.nextReady(now, l, l.readyAt, somewhere)
        val plan = Planner.build(l, ready, somewhere)
        val saved = AlarmEngine.all(app)
        val editing = app.editingLoadout == l.id

        // On a plate, so it can be read over the moving background.
        ui.label("LOADOUTS").let {
            it.background = ui.rounded(Theme.surface, 10)
            it.setTextColor(Theme.ink(Theme.surface))
            it.setShadowLayer(0f, 0f, 0f, 0)
            it.setPadding(ui.dp(12), ui.dp(5), ui.dp(12), ui.dp(5))
            it.layoutParams = android.widget.LinearLayout.LayoutParams(-2, -2).also { p -> p.topMargin = ui.dp(8) }
        }
        val choices: List<Pair<String, CharSequence>> = all.map { it.id to it.name } +
            ("" to ui.pictured(R.drawable.ic_add, "New", Theme.ink(Theme.raised), 18))
        ui.chips(choices, l.id, { if (it.isEmpty()) "New loadout" else null }) { id ->
            if (id.isEmpty()) saveAsNew(ui, l) else {
                prefs.lastLoadout = id
                app.editingLoadout = null
                app.render()
            }
        }

        val wake = Planner.wakeAt(l, ready, somewhere)
        val group = Planner.group(wake)
        // The groups this day already has, by name.
        val there = saved.filter { Picking.isPlan(it) && Planner.sameDay(it.group, group) && !it.ringing }.groupBy { it.group }
        val names = there.map { (g, list) -> "\"" + Picking.night(app, g, list).name + "\"" }.joinToString(" and ")
        val clash = if (there.size == 1) "There's already a $names alarm group for this day" else "There are already $names alarm groups for this day"
        val future = plan.filter { it.at > now }
        val past = plan.filter { it.at <= now }

        ui.heroCard {
            text(l.name, Theme.text, 18f, true)
            val big = label2(clockText(l.readyAt), 52f, light = true)
            big.gravity = Gravity.CENTER
            big.contentDescription = "Up and ready by " + clockText(l.readyAt)
            big.background = pressable(frame(20, Hex.POINTED), Theme.ink(back))
            big.setOnClickListener { askTime(l.readyAt, "Up and ready by") { save(l.copy(readyAt = it)) } }
            box.addView(big)
            note("Up and ready by " + day.format(Date(ready))).gravity = Gravity.CENTER
            switch("I have to be somewhere (+${hoursText(l.extra)})", somewhere) {
                prefs.somewhere = it
                app.render()
            }
            innerCard {
                if (there.isNotEmpty()) text(clash, Theme.bad, 12f, true)
                text("What will be set (" + future.size + " alarms)", Theme.text, 16f, true)
                // Past ones stay in the list, with a red X over their time.
                for (p in plan) {
                    val gone = p.at <= now
                    val extras = ArrayList<String>()
                    if (p.quiet) extras.add("notification with sound")
                    if (!p.quiet && l.puzzleAt(p.key).isNotEmpty()) extras.add("puzzle: " + Puzzles.name(l.puzzleAt(p.key)))
                    val r = hrow(6)
                    r.background = rounded(Theme.surface, 12).apply { setStroke(dp(2), android.graphics.Color.BLACK, Hex.FINE) }
                    r.setPadding(dp(12), dp(8), dp(10), dp(8))
                    val row = Ui(act, r, Theme.surface)
                    val at = row.label2(time.format(Date(p.at)), 16f, Theme.accent)
                    if (gone) {
                        // An X drawn over just the time, corner to corner.
                        at.foreground = Cross(Theme.fit(Theme.bad, Theme.surface), dp(2).toFloat())
                        at.contentDescription = at.text.toString() + ", past, will not be set"
                    }
                    val column = android.widget.LinearLayout(act)
                    column.addView(at)
                    r.addView(column, android.widget.LinearLayout.LayoutParams(timeColumn(row), -2))
                    val col = row.vcolumn(r)
                    col.addView(row.fitted(p.title, 16f, if (gone) Theme.dim else Theme.text))
                    if (extras.isNotEmpty()) col.addView(row.label2(extras.joinToString(", "), 13f, Theme.dim))
                }
            }
            fun set(old: Set<String>) {
                app.askedNight = ""
                val new = AlarmEngine.addGroup(app, old) { taken ->
                    val free = Planner.freeGroup(group, taken)
                    val alive = taken + free
                    // A deleted group of this day may have left its name behind.
                    prefs.namePlan(free, "", alive)
                    prefs.noteNight(free, Planner.times(l, ready, somewhere).getValue(Planner.BEDTIME), l.id, alive)
                    Planner.toAlarms(l, plan, System.currentTimeMillis(), taken = taken)
                }
                // Tomorrow is now set, so it stops asking.
                AlarmEngine.answeredTomorrow(app)
                if (prefs.skipMorning.isNotEmpty()) prefs.skipMorning = ""
                AlarmEngine.ensureTomorrow(app)
                prefs.lastLoadout = l.id
                app.toast("${new.size} alarms set")
                app.render()
            }
            // Asked about exactly this; anything changed since then asks anew.
            val night = "$l|$ready|$somewhere|${there.keys}"
            if (there.isEmpty() || app.askedNight != night) button("Set these ${future.size} alarms", true) {
                if (there.isEmpty()) set(emptySet()) else {
                    app.askedNight = night
                    app.render()
                }
            } else {
                val sure = button("$clash, are you sure?", true) { set(emptySet()) }
                sure.background = pressable(outlined(Theme.bad, 16, style = Hex.POINTED), Theme.ink(Theme.bad))
                sure.setTextColor(Theme.ink(Theme.bad))
                button(if (there.size == 1) "Add it and remove $names" else "Add it and remove the other ${there.size}") { set(there.keys) }
                wideButton(R.drawable.ic_close, "Cancel") {
                    app.askedNight = ""
                    app.render()
                }
            }
        }

        ui.card {
            fun toggle() {
                app.editingLoadout = if (editing) null else l.id
                app.render()
            }
            foldHead("Edit loadout", "", editing) { toggle() }
            if (editing) settings(this, l, ready, somewhere, all.size)
            closeTab(box, "loadout:edit", "Edit loadout", editing) { toggle() }
        }

        // Named by its day: after midnight, "tomorrow" would be unclear.
        val c = java.util.Calendar.getInstance()
        if (c.get(java.util.Calendar.HOUR_OF_DAY) >= 12) c.add(java.util.Calendar.DAY_OF_MONTH, 1)
        val morningDay = day.format(c.time)
        val morning = Planner.comingMorning(System.currentTimeMillis())
        val hasSet = saved.any { Planner.sameDay(it.group, morning) }
        ui.wideButton(if (hasSet) R.drawable.ic_trash else R.drawable.ic_off,
            if (hasSet) "$morningDay wake-up alarms" else "No wake-up alarm $morningDay",
            if (hasSet) "Delete $morningDay's wake-up alarms" else "No wake-up alarm $morningDay, stop reminding me") {
            val set = AlarmEngine.all(app).filter { Planner.sameDay(it.group, morning) }.map { it.id }.toSet()
            ui.confirm(
                if (set.isEmpty()) "No wake-up alarm on $morningDay? \"${prefs.reminderName}\" stops asking."
                else "Delete the ${set.size} alarms set for $morningDay morning? \"${prefs.reminderName}\" stops asking.",
                if (set.isEmpty()) "No alarm" else "Delete"
            ) {
                if (set.isNotEmpty()) AlarmEngine.remove(app, set)
                AlarmEngine.noAlarmTomorrow(app)
                app.render()
            }
        }
    }

    /** A new loadout starts from the one on screen, with the normal alarm names. */
    private fun saveAsNew(ui: Ui, from: Loadout) = ui.askText("Name for the new loadout", "") { name ->
        if (name.isEmpty()) return@askText
        val new = from.copy(id = UUID.randomUUID().toString(), name = name, names = emptyMap())
        Loadouts.save(app, new)
        prefs.lastLoadout = new.id
        app.editingLoadout = new.id
        app.render()
    }

    /** Everything a loadout holds: its name, its numbers, and the chain from getting ready for bed to leaving. */
    private fun settings(ui: Ui, l: Loadout, ready: Long, somewhere: Boolean, count: Int) = with(ui) {
        setting("Name", l.name) {
            askText("Loadout name", l.name) { if (it.isNotEmpty()) save(l.copy(name = it)) }
        }
        fun Ui.minutes(name: String, value: Int, min: Int, max: Int, presets: List<Int>, set: (Int) -> Loadout) =
            setting(name, if (value == 0) "Off" else hoursText(value)) {
                askNumber("$name (minutes)", value, min, max, presets) { save(set(it)) }
            }
        minutes("Extra when you have to be somewhere", l.extra, 0, 600, listOf(10, 15, 30, 45)) { l.copy(extra = it) }
        minutes("Be early", l.early, 0, 120, listOf(0, 5, 10, 15)) { l.copy(early = it) }
        label("COUNTDOWN NOTIFICATION")
        for (key in Planner.counted) if (key == Planner.WAKE_FINAL || key !in l.removed)
            check("Until " + l.nameOf(key), key in l.countTo) { save(l.copy(countTo = if (it) l.countTo + key else l.countTo - key)) }

        label("THE ALARMS IN ORDER")
        val times = Planner.times(l, ready, somewhere)
        val steps = l.steps()
        val mine = l.added.sortedBy { times.getValue(it.key) }.toMutableList()

        fun Ui.step(key: String) {
            if (key !in steps) return
            val extras = ArrayList<String>()
            l.added.firstOrNull { it.key == key }?.let { extras.add(nearText(l, it)) }
            if (key == Planner.LEAVE_SOON) extras.add("notification with sound")
            l.puzzleAt(key).takeIf { it.isNotEmpty() && key != Planner.LEAVE_SOON }?.let { extras.add("puzzle: " + Puzzles.name(it)) }
            val r = hrow(8)
            r.background = pressable(frame(14), Theme.ink(back))
            r.minimumHeight = dp(56)
            r.setPadding(dp(12), dp(6), dp(10), dp(6))
            r.addView(label2(time.format(Date(times.getValue(key))), 16f, Theme.accent), android.widget.LinearLayout.LayoutParams(timeColumn(this), -2))
            val col = vcolumn(r)
            col.addView(label2(l.nameOf(key), 16f))
            if (extras.isNotEmpty()) col.addView(label2(extras.joinToString(" \u00B7 "), 13f, Theme.dim))
            r.addView(label2("\u203A", 22f, Theme.dim))
            r.setOnClickListener { stepSheet(this, key) }
        }
        /** The time between two alarms. His own alarms that fall before [next] are shown first. */
        fun Ui.gap(next: String, title: String, words: String, kind: String, minutes: Int, min: Int, max: Int, set: (Int) -> Loadout) {
            while (mine.isNotEmpty() && times.getValue(mine[0].key) < times.getValue(next)) step(mine.removeAt(0).key)
            val b = button("\u2193   " + hoursText(minutes) + " " + words) { askGap(title, kind, minutes, min, max) { save(set(it)) } }
            b.textSize = 16f
            b.minHeight = dp(52)
            b.minimumHeight = b.minHeight
        }
        innerCard {
            while (mine.isNotEmpty() && times.getValue(mine[0].key) < times.getValue(Planner.BED_WARN)) step(mine.removeAt(0).key)
            step(Planner.BED_WARN)
            if (Planner.BED_WARN in steps) gap(Planner.BED_WIND, l.nameOf(Planner.BED_WARN), "until " + l.nameOf(Planner.BED_WIND),
                Planner.BED_WARN, l.windWarn, 1, 240) { l.copy(windWarn = it) }
            step(Planner.BED_WIND)
            if (Planner.BED_WARN in steps || Planner.BED_WIND in steps) gap(Planner.BEDTIME, l.nameOf(Planner.BED_WIND),
                "until " + l.nameOf(Planner.BEDTIME), Planner.BED_WIND, l.wind, 0, 240) { l.copy(wind = it) }
            step(Planner.BEDTIME)
            gap(if (l.warnGaps.isEmpty()) Planner.WAKE_FINAL else Planner.warning(0), "Time asleep", "asleep",
                Planner.BEDTIME, l.sleep, 30, 960) { l.copy(sleep = it) }
            l.warnGaps.forEachIndexed { i, g ->
                step(Planner.warning(i))
                val next = if (i + 1 < l.warnGaps.size) Planner.warning(i + 1) else Planner.WAKE_FINAL
                gap(next, l.nameOf(Planner.warning(i)), "until " + l.nameOf(next), Planner.WAKE, g, 1, 240) { n ->
                    l.copy(warnGaps = l.warnGaps.mapIndexed { j, x -> if (i == j) n else x })
                }
            }
            step(Planner.WAKE_FINAL)
            gap(if (Planner.LEAVE_SOON in steps) Planner.LEAVE_SOON else Planner.LEAVE, "Getting ready",
                "getting ready" + (if (somewhere && l.extra > 0) " + ${hoursText(l.extra)} extra" else ""),
                Planner.READY, l.getReady, 0, 480) { l.copy(getReady = it) }
            step(Planner.LEAVE_SOON)
            if (Planner.LEAVE_SOON in steps) gap(Planner.LEAVE, l.nameOf(Planner.LEAVE_SOON), "until " + l.nameOf(Planner.LEAVE),
                Planner.LEAVE_SOON, l.leaveWarn, 1, 240) { l.copy(leaveWarn = it) }
            step(Planner.LEAVE)
            while (mine.isNotEmpty()) step(mine.removeAt(0).key)
            wideButton(R.drawable.ic_add, "Add alarm", main = true) { addStep(this, l) }
        }
        wideButton(R.drawable.ic_copy, "Save as new", "Save as a new loadout") { saveAsNew(this, l) }
        wideButton(R.drawable.ic_trash, "Delete loadout") {
            if (count == 1) app.toast("Keep at least one loadout")
            else confirm("Delete the loadout \"${l.name}\"? Alarms already set stay.", "Delete") {
                Loadouts.delete(app, l.id)
                app.editingLoadout = null
                app.render()
            }
        }
        button("Save loadout", true) {
            app.toast("Loadout saved")
            app.editingLoadout = null
            app.render()
        }
    }

    private fun nearText(l: Loadout, a: Added): String =
        hoursText(kotlin.math.abs(a.minutes)) + (if (a.minutes < 0) " before " else " after ") + l.nameOf(a.near)

    /** Another warning, a deleted alarm put back, or one of his own. */
    private fun addStep(ui: Ui, l: Loadout) = ui.sheet("Add an alarm") { d, _ ->
        wideButton(R.drawable.ic_add, "Wake-up warning") {
            d.dismiss()
            save(l.copy(warnGaps = l.warnGaps + Planner.WARNING_GAP))
        }
        for (key in Planner.stepNames.keys) if (key in l.removed) wideButton(R.drawable.ic_undo, l.nameOf(key), "Put back " + l.nameOf(key)) {
            d.dismiss()
            save(l.copy(removed = l.removed - key))
        }
        wideButton(R.drawable.ic_add, "My own alarm", main = true) {
            d.dismiss()
            val a = Added(UUID.randomUUID().toString().take(8), "My alarm")
            save(l.copy(added = l.added + a))
            stepSheet(ui, a.key)
        }
        closeButton(d)
    }

    /** One alarm of the loadout: its name, its settings, and for his own ones when it rings. */
    private fun stepSheet(ui: Ui, key: String) {
        val chime = key == Planner.LEAVE_SOON
        val openRows = HashSet<String>()
        ui.sheet(Loadouts.current(app).nameOf(key)) { d, redraw ->
            val l = Loadouts.current(app)
            fun change(edit: (Loadout) -> Loadout) = Loadouts.save(app, edit(Loadouts.current(app)))
            val usual = prefs.usualRing()
            fun ringFor(from: Loadout, k: String) =
                from.ringAt(k) ?: if (k == Planner.WAKE_FINAL) usual.copy(snoozes = 0) else usual
            setting("Name", l.nameOf(key)) {
                askText("Alarm name (empty = normal name)", l.nameOf(key)) { name ->
                    change { x ->
                        val own = x.added.any { it.key == key }
                        if (own) x.copy(added = x.added.map { if (it.key == key && name.isNotEmpty()) it.copy(name = name) else it })
                        // Leaving the normal name as it is must not freeze "1/5" in it.
                        else x.copy(names = if (name.isEmpty() || name == x.copy(names = x.names - key).nameOf(key)) x.names - key else x.names + (key to name))
                    }
                    redraw()
                }
            }
            val own = l.added.firstOrNull { it.key == key }
            if (own != null) {
                fun move(new: Added) {
                    change { x -> x.copy(added = x.added.map { if (it.key == key) new else it }) }
                    redraw()
                }
                label("WHEN IT RINGS")
                button(hoursText(kotlin.math.abs(own.minutes))) {
                    askGap("How long", Planner.ADDED, kotlin.math.abs(own.minutes), 1, 960) {
                        move(own.copy(minutes = if (own.minutes < 0) -it else it))
                    }
                }
                chips(listOf(false to "After", true to "Before"), own.minutes < 0) { before ->
                    move(own.copy(minutes = kotlin.math.abs(own.minutes) * if (before) -1 else 1))
                }
                chips(Planner.stepNames.keys.map { it to l.nameOf(it) }, own.near) { move(own.copy(near = it)) }
            }
            // Read again each time: a volume change saves without drawing this anew.
            ringRows(ringFor(l, key), openRows, redraw, chime = chime) { r -> change { it.copy(rings = it.rings + (key to r)) } }
            if (!chime) puzzleRow(l.puzzleAt(key), l.readsAt(key), openRows, redraw, ringFor(l, key).quiet, { q ->
                change { it.copy(rings = it.rings + (key to ringFor(it, key).copy(quiet = q))) }
            }) { p, r ->
                change { it.copy(puzzles = it.puzzles + (key to p), reads = it.reads + (key to r)) }
            }
            wideButton(R.drawable.ic_copy, "Sound settings to all", "Copy sound settings to all alarms here") {
                val now = Loadouts.current(app)
                val from = ringFor(now, key)
                val keys = now.steps()
                Loadouts.save(app, now.copy(rings = now.rings + keys.associateWith { ringFor(now, it).withOutputOf(from) }))
                app.toast("Copied to all ${keys.size} alarms. Snooze and Play after dismiss were not copied.")
            }
            val buttons = ArrayList<Choice>()
            if (key != Planner.WAKE_FINAL) buttons.add(Choice(R.drawable.ic_trash, "", "Delete this alarm") {
                confirm("Delete \"${l.nameOf(key)}\" from this loadout?", "Delete") {
                    d.dismiss()
                    save(Loadouts.current(app).without(key))
                }
            })
            buttons.add(Choice(0, "Save loadout", main = true) { d.dismiss() })
            pictureRow(*buttons.toTypedArray(), high = 56)
        }.setOnDismissListener { app.render() }
    }
}

/** Two thin lines from corner to corner. */
private class Cross(color: Int, width: Float) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).also {
        it.color = color
        it.strokeWidth = width
        it.strokeCap = android.graphics.Paint.Cap.ROUND
    }

    override fun draw(canvas: android.graphics.Canvas) {
        val x = paint.strokeWidth
        // Within the height of the digits.
        val y = bounds.height() * 0.22f
        canvas.drawLine(bounds.left + x, bounds.top + y, bounds.right - x, bounds.bottom - y, paint)
        canvas.drawLine(bounds.left + x, bounds.bottom - y, bounds.right - x, bounds.top + y, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: android.graphics.ColorFilter?) {
        paint.colorFilter = filter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
