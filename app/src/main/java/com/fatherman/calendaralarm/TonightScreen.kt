package com.fatherman.calendaralarm

import android.view.Gravity
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** The nightly job: load a loadout, say when to be ready, look over the list, set it. */
class TonightScreen(private val app: MainActivity) {
    private val prefs = app.prefs
    private val day = SimpleDateFormat("EEE", Locale.getDefault())
    private val time = ClockFormat("h:mm a")

    /**
     * "No wake-up alarm" for the coming morning. It only holds for that one: the next day starts with it off again,
     * as a day whose alarms are simply not set yet.
     */
    private fun skip(ui: Ui, saved: List<Alarm>) {
        // Named by its day: after midnight, "tomorrow" would be unclear.
        val name = day.format(Date(Planner.comingNoon(System.currentTimeMillis())))
        val morning = Planner.comingMorning(System.currentTimeMillis())
        val over = AlarmLogic.finishedNights(saved, System.currentTimeMillis())
        val set = saved.filter { Picking.isPlan(it) && it.group !in over && Planner.sameDay(it.group, morning) && !it.ringing }
        // Off is how it should be on most nights, so not red.
        ui.switch("No wake-up alarm $name", prefs.skipMorning == morning, calm = true) { on ->
            val running = set.filter { it.enabled }
            when {
                !on -> AlarmEngine.alarmTomorrowAfterAll(app)
                running.isEmpty() -> AlarmEngine.noAlarmTomorrow(app)
                else -> ui.confirm("Turn off the ${running.size} wake-up alarms set for $name? Turning this switch off again brings them back.", "Turn off") {
                    AlarmEngine.noAlarmTomorrow(app)
                    app.render()
                }
            }
            app.render()
        }
    }

    /** As wide as the widest time in the chosen font, with a gap before the name. */
    private fun timeColumn(ui: Ui) =
        maxOf(ui.dp(80), ui.label2("", 16f).paint.measureText("12:00 PM").toInt() + ui.dp(12))

    /** The loadout on screen: as he is changing it, or as saved. */
    private fun shown(): Loadout {
        if (template) return app.loadoutDraft ?: Loadouts.fresh(app)
        val saved = Loadouts.current(app)
        return Draft.of(saved) ?: saved
    }

    private fun unsaved(): Boolean = Loadouts.current(app).let { Draft.of(it) ?: it } != Loadouts.current(app)

    /** Changes of "Edit loadout" wait here until he saves them. */
    private fun rework(change: (Loadout) -> Loadout) {
        if (template) {
            app.loadoutDraft = change(shown()).takeIf { it != Loadouts.fresh(app) }
            return
        }
        Draft.keep(change(shown()), Loadouts.current(app))
    }

    private fun changed(change: (Loadout) -> Loadout) {
        rework(change)
        app.render()
    }

    /** What is picked anew each night, at the top, is kept right away and never makes a loadout "Unsaved". */
    private fun pick(change: (Loadout) -> Loadout) {
        val saved = Loadouts.current(app)
        val draft = Draft.of(saved)
        Loadouts.save(app, change(saved))
        if (draft != null) Draft.keep(change(draft), change(saved))
        app.render()
    }

    private fun saveDraft() {
        Loadouts.save(app, shown())
        Draft.clear()
        app.toast("Loadout saved")
    }

    /** "Status: Saved", small, at the left. */
    private fun Ui.status() {
        text("", Theme.text, 12.5f).text = statusWords(back)
    }

    private fun statusWords(back: Int): CharSequence {
        val unsaved = unsaved()
        val words = if (unsaved) "Unsaved" else "Saved"
        val t = android.text.SpannableString("Status: $words")
        t.setSpan(
            android.text.style.ForegroundColorSpan(Theme.fit(if (unsaved) Theme.bad else Theme.good, back)), t.length - words.length, t.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        return t
    }

    private companion object {
        const val LOADOUTS = "nightLoadouts"
    }

    /** True while the default loadout in Settings is being changed, not one of his own. */
    private var template = false

    /** Settings: everything a new loadout starts with. */
    fun defaultLoadout(ui: Ui) {
        template = true
        val l = shown()
        settings(ui, l, Planner.nextReady(System.currentTimeMillis(), l))
        ui.defaultBar(app.loadoutDraft == null, save = {
            Loadouts.keepFresh(app, shown())
            app.loadoutDraft = null
            app.toast("Saved as default")
            app.render()
        }) {
            app.loadoutDraft = null
            app.render()
        }
    }

    fun render(ui: Ui) {
        // Catches a changed checkbox.
        Countdown.update(app)
        val all = Loadouts.all(app)
        val l = shown()
        val now = System.currentTimeMillis()
        // After "Start now from", the time at the top is exactly that far away; otherwise it is the next one the clock shows.
        val ready = Draft.ready.takeIf { it > now && Draft.readyFor == l.id } ?: Planner.nextReady(now, l)
        val plan = Planner.build(l, ready)
        val saved = AlarmEngine.all(app)
        val editing = app.editingLoadout == l.id

        skip(ui, saved)

        loadouts(ui, all, l)

        val group = Planner.group(Planner.dayOf(plan))
        // The groups this day already has, by name.
        val over = AlarmLogic.finishedNights(saved, System.currentTimeMillis())
        val there = saved.filter { Picking.isPlan(it) && it.group !in over && Planner.sameDay(it.group, group) && !it.ringing }.groupBy { it.group }
        val names = there.map { (g, list) -> "\"" + Picking.night(app, g, list).name + "\"" }.joinToString(" and ")
        val clash = if (there.size == 1) "There's already a $names alarm group for this day" else "There are already $names alarm groups for this day"
        val rings = plan.filter { !it.quiet }
        val past = rings.count { it.at <= now }
        val asking = Draft.pressed && Draft.readyFor == l.id

        ui.heroCard {
            text(l.name, Theme.text, 18f, true)
            if (l.longestGap() < Planner.SLEEP) text("No gap of 5 hours or more to sleep", Theme.bad, 14f, true)
            // The last alarm of the loadout, which rings at the time below it.
            val last = l.nameOf(l.steps.last())
            box.addView(fitted(last + " " + dayOf(ready), 31f).also { it.gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
            val big = label2(clock(ready), 52f, light = true)
            big.gravity = Gravity.CENTER
            big.contentDescription = last + " " + clock(ready)
            big.background = pressable(frame(20, Hex.POINTED), Theme.ink(back))
            big.setOnClickListener {
                askTime(minutes(ready), last) { m ->
                    Draft.stopNow()
                    pick { it.copy(readyAt = m) }
                }
            }
            box.addView(big)
            // What the button at the bottom does, for the second tap up here.
            var settle = {}
            startNow(this, l, if (asking) "Set these " + count(rings.size) else "") { settle() }
            early(this, l)
            check("Away from home", prefs.awayNext == l.id) { prefs.awayNext = if (it) l.id else "" }
            if (there.isNotEmpty()) text(clash, Theme.bad, 12f, true)
            fold("willset", "What will be set (" + count(rings.size) + (if (past > 0) ", $past off" else "") + ")", "", app.open, app::render) {
                for (p in plan) planned(this, l, p, now)
            }
            fun set(old: Set<String>) {
                app.askedNight = ""
                // The screen stood open past times it shows. The day he picked is never changed: what is still ahead is set, and he is told.
                val late = if (asking) "" else Planner.lateWords(plan, System.currentTimeMillis())
                if (late.isNotEmpty() && plan.none { !it.quiet && it.at > System.currentTimeMillis() }) return app.toast("$late. Nothing was set")
                // Some time after the first tap, "now" is a little later.
                val fresh = if (asking) Planner.build(l, Planner.readyFrom(System.currentTimeMillis(), l)) else plan
                val new = AlarmEngine.addGroup(app, old) { taken ->
                    val free = Planner.freeGroup(group, taken)
                    val alive = taken + free
                    // A deleted group of this day may have left its name behind.
                    prefs.namePlan(free, "", alive)
                    // Ticked above for this set, else a new group starts unticked.
                    prefs.allowAway(free, prefs.awayNext == l.id, alive)
                    prefs.noteNight(free, fresh.first().at, l.id, alive)
                    Planner.toAlarms(fresh, System.currentTimeMillis(), taken = taken)
                }
                if (prefs.skipMorning.isNotEmpty() && Planner.sameDay(group, prefs.skipMorning)) prefs.skipMorning = ""
                // It only stops asking if this was for the coming morning, not for a nap this evening, and the reality checks are set too.
                AlarmEngine.answeredTomorrow(app)
                AlarmEngine.ensureTomorrow(app)
                prefs.awayNext = ""
                prefs.lastLoadout = l.id
                Draft.offer = unsaved()
                Draft.stopNow()
                app.toast(count(new.count { !it.quiet && it.enabled }) + " set" + if (late.isEmpty()) "" else ". $late, so it won't ring")
                app.render()
            }
            // Asked about exactly this; anything changed since then asks anew.
            val night = "$l|$ready|${there.keys}"
            fun question() {
                app.askedNight = night
                app.render()
            }
            settle = {
                if (there.isEmpty()) set(emptySet()) else {
                    question()
                    // The choices are further down.
                    app.toast(clash)
                }
            }
            // "Start now from" leaves the ones before it out on purpose.
            if (!asking) rings.filter { it.at <= now }.maxByOrNull { it.at }?.let {
                val ago = ((now - it.at) / AlarmLogic.MINUTE).toInt()
                text("\"" + l.nameOf(it.step) + "\" will not ring: its time was " + (if (ago < 1) "just now" else hoursText(ago) + " ago"), Theme.bad, 14f, true).gravity = Gravity.CENTER
            }
            // Up there it has been tapped once already, so one more is enough here too.
            if (asking && app.askedNight != night) button("Set these " + count(rings.size), true) { settle() }
            else if (there.isEmpty()) twice(button("Set these " + count(rings.size), true) {}, "Confirm") { set(emptySet()) }
            // Here the first tap asks what to do with the group that is there.
            else if (app.askedNight != night) button("Set these " + count(rings.size), true) { question() }.twice(true)
            else {
                val sure = button("$clash, are you sure?", true) { set(emptySet()) }
                sure.background = pressable(outlined(Theme.bad, 16, style = Hex.POINTED), Theme.ink(Theme.bad))
                sure.setTextColor(Theme.ink(Theme.bad))
                button(if (there.size == 1) "Add it and remove $names" else "Add it and remove the other ${there.size}") { set(there.keys) }
                wideButton(R.drawable.ic_close, "Cancel") {
                    app.askedNight = ""
                    if (asking) unpress() else app.render()
                }
            }
            if (Draft.offer && unsaved()) button("Save loadout") {
                saveDraft()
                app.render()
            }
        }

        ui.card {
            fun toggle() {
                app.editingLoadout = if (editing) null else l.id
                app.render()
            }
            // Closed, the title says whether it is saved; open, the line under "Save loadout" does.
            foldHead("Edit loadout", "", editing, tag = if (editing) null else label2("", 12.5f).also { it.text = statusWords(back) }) { toggle() }
            if (editing) settings(this, l, ready)
            closeTab(box, "loadout:edit", "Edit loadout", editing) { toggle() }
        }
    }

    /** Pick, save, rename and arrange them, the same as everywhere else. "Edit loadout" below changes the alarms in the one on screen. */
    private fun loadouts(ui: Ui, all: List<Loadout>, l: Loadout) = ui.card(slim = LOADOUTS !in app.open) {
        val on = Loadouts.pinned(app)
        val slots = all.map { Slot(it.id, it.name, alarms(it), it.id in on, it.id == l.id, it.id == l.id && unsaved()) }
        val open = LOADOUTS in app.open
        fun toggle() {
            if (!app.open.remove(LOADOUTS)) app.open.add(LOADOUTS)
            app.render()
        }
        foldHead(LoadoutList.title(slots), "", open) { toggle() }
        if (open) {
            loadoutList("night", slots, !unsaved(), false, app::render, object : LoadoutActions() {
                override fun save(name: String): Boolean {
                    val new = shown().copy(id = UUID.randomUUID().toString(), name = name)
                    Loadouts.save(app, new)
                    Draft.clear()
                    prefs.lastLoadout = new.id
                    return true
                }

                override fun load(s: Slot) {
                    fun go() {
                        Draft.clear()
                        prefs.lastLoadout = s.id
                        app.editingLoadout = null
                        app.render()
                    }
                    if (!unsaved()) return go()
                    sheet("\"${l.name}\" is not saved") { d, _ ->
                        button("Save loadout", true) {
                            d.dismiss()
                            saveDraft()
                            go()
                        }
                        button("Don't save") {
                            d.dismiss()
                            go()
                        }
                        closeButton(d)
                    }.setOnDismissListener { app.render() }
                }

                override fun update(s: Slot) {
                    Loadouts.save(app, shown().copy(id = s.id, name = s.name))
                    if (s.id == l.id) Draft.clear()
                    app.toast("Loadout saved")
                    app.render()
                }

                override fun rename(s: Slot, name: String) {
                    Loadouts.all(app).firstOrNull { it.id == s.id }?.let { old ->
                        // What is being changed keeps going under the new name.
                        val draft = Draft.of(old)?.copy(name = name)
                        Loadouts.save(app, old.copy(name = name))
                        if (draft != null) Draft.keep(draft, old.copy(name = name))
                    }
                    app.render()
                }

                override fun delete(s: Slot) {
                    if (Loadouts.all(app).size == 1) return app.toast("Keep at least one loadout")
                    if (s.id == l.id) {
                        Draft.clear()
                        app.editingLoadout = null
                    }
                    Loadouts.pin(app, s.id, false)
                    Loadouts.delete(app, s.id)
                    app.render()
                }

                override fun arrange(ids: List<String>) {
                    Loadouts.arrange(app, ids)
                    app.render()
                }

                override fun pin(s: Slot, on: Boolean) {
                    Loadouts.pin(app, s.id, on)
                    app.render()
                }
            }, hint = "Name these alarms")
            wideButton(R.drawable.ic_add, "New from default", "New loadout") { saveAsNew(this, Loadouts.fresh(app)) }
        }
        closeTab(box, LOADOUTS, "Loadouts", open) { toggle() }
    }

    /** "9 alarms, 6:55 AM". */
    private fun alarms(l: Loadout) = count(l.steps.count { !it.notify }) + ", " + clockText(l.readyAt)

    private fun count(n: Int) = if (n == 1) "1 alarm" else "$n alarms"

    private fun clock(at: Long) = clockText(minutes(at))

    private fun minutes(at: Long): Int = java.util.Calendar.getInstance().let {
        it.timeInMillis = at
        it.get(java.util.Calendar.HOUR_OF_DAY) * 60 + it.get(java.util.Calendar.MINUTE)
    }

    /** "Fri", or "Jan 4" when a weekday alone would be unclear. */
    private fun dayOf(at: Long): String =
        if (at - System.currentTimeMillis() > 7 * 24 * AlarmLogic.HOUR) SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(at)) else day.format(Date(at))

    /**
     * "Start now from ...": the first tap puts the time at the top, so that the picked alarm is now, and turns the button into
     * [ready], "Set these 6 alarms"; the second tap does that with [set]. Only the pencil picks another alarm to start from.
     */
    private fun startNow(ui: Ui, l: Loadout, ready: String, set: () -> Unit) = with(ui) {
        val from = l.step(l.from)
        fun choose() {
            sheet("Start now from") { d, _ ->
                setting("Not picked", "", "") {
                    d.dismiss()
                    Draft.stopNow()
                    pick { it.copy(from = "") }
                }
                for (s in l.steps) if (!s.notify) setting(l.nameOf(s), hoursText(l.toEnd(s.id)), "") {
                    d.dismiss()
                    Draft.stopNow()
                    pick { it.copy(from = s.id) }
                }
                closeButton(d)
            }
        }
        val asking = ready.isNotEmpty()
        val words = when {
            from == null -> "Start now from\u2026"
            asking -> ready
            else -> "Start now from " + l.nameOf(from) + " (" + hoursText(l.toEnd(from.id)).replace(' ', '\u00A0') + ")"
        }
        val start = Choice(0, words, main = asking) {
            when {
                from == null -> choose()
                asking -> set()
                else -> {
                    val at = Planner.readyFrom(System.currentTimeMillis(), l)
                    Draft.before = l.readyAt
                    Draft.ready = at
                    Draft.readyFor = l.id
                    Draft.pressed = true
                    app.askedNight = ""
                    pick { it.copy(readyAt = minutes(at)) }
                    app.window.decorView.postDelayed({
                        // Not while he is choosing what to do with the group that is there.
                        if (Draft.pressed && Draft.ready == at && app.askedNight.isEmpty() && !app.isDestroyed) unpress()
                    }, ASKS)
                }
            }
        }
        val r = if (from == null) pictureRow(start, high = 56)
        else pictureRow(start, Choice(R.drawable.ic_edit, "", "Change the alarm it starts from") {
            // A time that was filled in but not set goes back first.
            unpress()
            choose()
        }, high = 56)
        (r.getChildAt(0) as android.widget.Button).let {
            it.twice(from != null && !asking)
            // Beside the pencil a long name goes onto a second line, a little smaller.
            it.maxLines = 2
            it.setPadding(dp(14), 0, dp(14), 0)
            it.setAutoSizeTextTypeUniformWithConfiguration(11, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
    }

    /** Takes the first tap on "Start now from" back, and the time it put at the top. */
    private fun unpress() {
        val old = Draft.undoFill()
        if (old != null) pick { it.copy(readyAt = old) } else app.render()
    }

    /** "Be early" with its minutes in a box, and its switch. */
    private fun early(ui: Ui, l: Loadout) = with(ui) {
        val r = hrow(8)
        r.addView(label2("Be early", 16f), LinearLayout.LayoutParams(0, -2, 1f))
        val t = label2(hoursText(l.early), 16f, Theme.ink(Theme.field))
        t.setTextColor(Theme.ink(Theme.field))
        t.gravity = Gravity.CENTER
        t.minWidth = dp(84)
        t.setPadding(dp(12), dp(10), dp(12), dp(10))
        t.background = pressable(outlined(Theme.field, 12, fine = true), Theme.ink(Theme.field))
        t.contentDescription = "Minutes to be early, " + hoursText(l.early)
        t.setOnClickListener {
            askNumber("Be early (minutes)", l.early, 1, 240, listOf(5, 10, 15, 30)) { n -> settled { it.copy(early = n, beEarly = true) } }
        }
        r.addView(t, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(12) })
        r.addView(bareSwitch(l.beEarly, "Be early") { on -> settled { it.copy(beEarly = on) } })
    }

    /** A change that keeps the alarms counted from now where they are: only the time at the top moves. */
    private fun settled(change: (Loadout) -> Loadout) {
        val before = shown().lead
        val now = Draft.ready > 0 && Draft.readyFor == shown().id
        if (now) Draft.ready += (change(shown()).lead - before) * AlarmLogic.MINUTE
        pick { x -> change(x).let { if (now) it.copy(readyAt = minutes(Draft.ready)) else it } }
    }

    /** One line of "What will be set". */
    private fun planned(ui: Ui, l: Loadout, p: Planned, now: Long) = with(ui) {
        val gone = p.at <= now
        val extras = ArrayList<String>()
        if (p.quiet) extras.add("notification")
        if (!p.quiet && p.step.puzzle.isNotEmpty()) extras.add("puzzle: " + Puzzles.name(p.step.puzzle))
        val r = hrow(6)
        r.background = rounded(Theme.surface, 12).apply { setStroke(dp(2), android.graphics.Color.BLACK, Hex.FINE) }
        r.setPadding(dp(12), dp(8), dp(10), dp(8))
        val row = Ui(act, r, Theme.surface)
        val at = row.label2(time.format(Date(p.at)), 16f, Theme.accent)
        // An X drawn over just the time, corner to corner.
        if (gone) at.contentDescription = time.format(Date(p.at)) + ", already past"
        if (gone) at.foreground = Cross(Theme.fit(Theme.bad, Theme.surface), dp(2).toFloat())
        val column = LinearLayout(act)
        column.addView(at)
        r.addView(column, LinearLayout.LayoutParams(timeColumn(row), -2))
        val col = row.vcolumn(r)
        col.addView(row.fitted(p.title, 16f, if (gone) Theme.dim else Theme.text))
        if (extras.isNotEmpty()) col.addView(row.label2(extras.joinToString(", "), 13f, Theme.dim))
    }

    /** "New from default" starts from the default loadout as it is. */
    private fun saveAsNew(ui: Ui, from: Loadout) = ui.askText("Name for the new loadout", "") { name ->
        if (name.isEmpty()) return@askText
        if (Loadouts.all(app).any { it.name.equals(name, true) }) return@askText app.toast("That name is used")
        val new = from.copy(id = UUID.randomUUID().toString(), name = name)
        Loadouts.save(app, new)
        Draft.clear()
        prefs.lastLoadout = new.id
        app.editingLoadout = new.id
        app.render()
    }

    /** Everything a loadout holds: its alarms in order, with the time between them. Its name, a copy and deleting are in "Loadouts" above. */
    private fun settings(ui: Ui, l: Loadout, ready: Long) = with(ui) {
        if (template) {
            // What one of his own picks at the top of Tonight.
            val last = l.nameOf(l.steps.last())
            setting("$last time", clock(ready)) { askTime(minutes(ready), last) { m -> changed { it.copy(readyAt = m) } } }
            switch("Be early", l.beEarly) { on -> changed { it.copy(beEarly = on) } }
            if (l.beEarly) setting("Early by", "${l.early} min") {
                askNumber("Be early (minutes)", l.early, 1, 240, listOf(5, 10, 15, 30)) { n -> changed { it.copy(early = n) } }
            }
            setting("Start now from", l.step(l.from)?.let { l.nameOf(it) } ?: "Not picked") {
                sheet("Start now from") { d, _ ->
                    setting("Not picked", "", "") {
                        d.dismiss()
                        changed { it.copy(from = "") }
                    }
                    for (s in l.steps) if (!s.notify) setting(l.nameOf(s), hoursText(l.toEnd(s.id)), "") {
                        d.dismiss()
                        changed { it.copy(from = s.id) }
                    }
                    closeButton(d)
                }
            }
        }
        // One tick does both. Notifications are not alarms, so they are not listed.
        label("COUNTDOWN ON FOLDER AND NOTIFICATION")
        innerCard {
            for (s in l.steps) if (!s.notify) check(l.nameOf(s), s.ticked) { on -> changed { it.change(s.id) { x -> x.copy(count = on, onFolder = on) } } }
        }
        label("THE ALARMS IN ORDER")
        val times = Planner.times(l, ready)
        innerCard {
            if (!template) for ((_, minutes) in Draft.lost) text("The deleted gap was " + hoursText(minutes) + " long", Theme.warn, 14f, true)
            l.steps.forEachIndexed { i, s ->
                step(this, l, s, times.getValue(s.id))
                if (i < l.steps.size - 1) {
                    val next = l.nameOf(l.steps[i + 1])
                    val b = button("\u2193   " + hoursText(s.gap) + " until " + next) {
                        // He has seen it now.
                        if (!template) Draft.lost.removeAll { it.first == s.id || l.step(it.first) == null }
                        askGap("Until $next", s.gap, 0, 960) { n ->
                            changed {
                                // With no time after it, the heads-up has nothing to announce.
                                if (n == 0 && s.id == Planner.LEAVE_SOON) it.gone(s.id) else it.change(s.id) { x -> x.copy(gap = n) }
                            }
                        }
                    }
                    // A little smaller when the name is long, on two lines if it has to be.
                    b.maxLines = 2
                    b.setPadding(dp(14), 0, dp(14), 0)
                    b.setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    b.layoutParams = b.layoutParams.also { it.height = dp(52) }
                    b.minHeight = dp(52)
                    b.minimumHeight = b.minHeight
                }
            }
            wideButton(R.drawable.ic_add, "Add alarm", main = true) { addStep(this) }
        }
        if (template) return@with
        if (unsaved()) wideButton(R.drawable.ic_undo, "Undo changes") {
            Draft.clear()
            app.render()
        }
        button("Save loadout", true) {
            saveDraft()
            app.editingLoadout = null
            app.render()
        }
        status()
    }

    /** One alarm in "Edit loadout". A notification has its switch right here. */
    private fun step(ui: Ui, l: Loadout, s: Step, at: Long) = with(ui) {
        val extras = ArrayList<String>()
        if (s.notify) extras.add("notification")
        s.ring?.takeIf { it.ahead && !s.notify }?.let { extras.add("notify ${spanText(it.aheadMin)} before") }
        if (!s.notify && s.puzzle.isNotEmpty()) extras.add("puzzle: " + Puzzles.name(s.puzzle))
        val r = hrow(8)
        r.background = pressable(frame(14), Theme.ink(back))
        r.minimumHeight = dp(56)
        r.setPadding(dp(12), dp(6), dp(10), dp(6))
        r.addView(label2(time.format(Date(at)), 16f, Theme.accent), LinearLayout.LayoutParams(timeColumn(this), -2))
        val col = vcolumn(r)
        col.addView(label2(l.nameOf(s), 16f))
        if (extras.isNotEmpty()) col.addView(label2(extras.joinToString(" \u00B7 "), 13f, Theme.dim))
        if (s.notify) r.addView(bareSwitch(s.on, l.nameOf(s) + " on or off") { on -> changed { it.change(s.id) { x -> x.copy(on = on) } } })
        else r.addView(label2("\u203A", 22f, Theme.dim))
        r.setOnClickListener { stepSheet(this, s.id) }
    }

    /** What to add, and between which two of the alarms he has now. */
    private fun addStep(ui: Ui) {
        // Normal alarms this loadout does not have, one more warning, or one of his own.
        val l = shown()
        val kinds = listOf(Planner.ADDED, Planner.WAKE) + Planner.stepNames.keys.filter { k -> l.steps.none { it.id == k } }
        fun words(kind: String) = when (kind) {
            Planner.ADDED -> "My own alarm"
            Planner.WAKE -> "Wake-up warning"
            else -> Planner.stepNames.getValue(kind)
        }
        var kind = Planner.ADDED
        var name = ""
        var notify = false
        ui.sheet("Add an alarm") { d, redraw ->
            label("1. WHICH ALARM")
            chips(kinds.map { it to words(it) }, kind) {
                kind = it
                notify = it == Planner.LEAVE_SOON
                redraw()
            }
            if (kind == Planner.ADDED) setting("Name", name.ifEmpty { "My alarm" }) {
                askText("Alarm name", name) {
                    name = it
                    redraw()
                }
            }
            kindChips(notify, { name.ifEmpty { "My alarm" } }) {
                notify = it
                redraw()
            }
            label("2. TAP WHERE IT GOES")
            fun put(at: Int) {
                val id = if (kind == Planner.ADDED || kind == Planner.WAKE) kind + "#" + UUID.randomUUID().toString().take(8) else kind
                val start = prefs.alarmDefault
                val new = Step(id, if (kind == Planner.ADDED) name.ifEmpty { "My alarm" } else "", notify = notify,
                    puzzle = if (kind == Planner.WAKE_FINAL) Puzzles.MATH else if (notify) "" else start.puzzle, read = if (notify || kind == Planner.WAKE_FINAL) emptyList() else start.read,
                    ring = if (notify) app.prefs.noticeDefault else start.ring!!.let { if (kind == Planner.WAKE_FINAL) it.copy(snoozes = 0) else it })
                d.dismiss()
                changed { it.with(new, at) }
            }
            for (i in 0..l.steps.size) {
                button("+   Add here") { put(i) }.let {
                    it.contentDescription = if (i == 0) "Before " + l.nameOf(l.steps[0]) else "After " + l.nameOf(l.steps[i - 1])
                    it.textSize = 15f
                    it.minHeight = dp(44)
                    it.minimumHeight = it.minHeight
                }
                if (i < l.steps.size) text(l.nameOf(l.steps[i]), Theme.text, 16f).gravity = Gravity.CENTER
            }
            closeButton(d)
        }
    }

    /** One alarm of the loadout: its name, whether it rings or only notifies, and its settings. */
    private fun stepSheet(ui: Ui, id: String) {
        // "Settings" starts open; he can still close it.
        val openRows = hashSetOf("settings")
        fun name() = shown().let { l -> l.step(id)?.let { l.nameOf(it) } ?: "" }
        ui.sheet(name()) { d, redraw ->
            val l = shown()
            val s = l.step(id) ?: return@sheet
            fun change(edit: (Step) -> Step) = rework { it.change(id, edit) }
            val usual = prefs.usualRing()
            fun ringOf(x: Step) = x.ring ?: if (x.role == Planner.WAKE_FINAL) usual.copy(snoozes = 0) else usual
            setting("Name", l.nameOf(s)) {
                askText("Alarm name (empty = normal name)", l.nameOf(s)) { new ->
                    // Leaving the normal name as it is must not freeze "1/5" in it.
                    change { it.copy(name = if (new.isEmpty() || new == l.normalName(s)) (if (s.role == Planner.ADDED) s.name else "") else new) }
                    redraw()
                }
            }
            kindChips(s.notify, ::name) { n ->
                change { it.copy(notify = n, on = true) }
                redraw()
            }
            // Read again each time: a volume change saves without drawing this anew.
            fun now() = shown().step(id) ?: s
            val upNow = UpCheck.old(prefs, s.role)
            settingsFold(openRows, redraw, { now().let { x -> settingsWords(ringOf(x), x.notify, puzzle = x.puzzle, reads = x.read.isNotEmpty(), up = upNow) } }) { line ->
                ringRows(ringOf(s), openRows, redraw, chime = s.notify, upNow = upNow, puzzle = {
                    if (!s.notify) puzzleRow(s.puzzle, s.read, openRows, redraw, ringOf(now()).quiet, { q ->
                        change { it.copy(ring = ringOf(now()).copy(quiet = q)) }
                    }, ringOf(s), { x, l -> change { it.copy(ring = ringOf(now()).copy(spare = x, spareRead = l)) } }, template = template) { p, r -> change { it.copy(puzzle = p, read = r) } }
                }, preview = { ring ->
                    val x = now()
                    val minutes = Math.floorMod(shown().let { it.readyAt - it.lead - it.toEnd(id) }, 24 * 60)
                    AlarmActivity.preview(app, name(), minutes, x.puzzle, x.read, ring)
                }, template = template) { r ->
                    change { it.copy(ring = r) }
                    line()
                }
                // In Settings it reaches only the other alarms of the default loadout.
                val targets = if (template) defaultTargets(id) else loadoutTargets(app, id) + CopyTargets.alarms(app)
                if (targets.isNotEmpty()) copyTo(targets, if (template) null else ({
                    Twin(name(), Math.floorMod(shown().let { it.readyAt - it.lead - it.toEnd(id) }, 24 * 60))
                }), {
                    val x = now()
                    CalendarExtras.Extra(ringOf(x).let { it.copy(up = if (it.up >= 0) it.up else upNow) }, x.puzzle, x.read)
                }, puzzle = !s.notify, chime = s.notify) { if (template) "" else unsavedWords(app) }
            }
            if (!s.notify) testScreen({
                val x = now()
                val at = Planner.nextClock(System.currentTimeMillis(), Math.floorMod(shown().let { it.readyAt - it.lead - it.toEnd(id) }, 24 * 60))
                Alarm("preview", Alarm.SOURCE_REMINDER, name(), "", at, at, puzzle = x.puzzle, read = x.read)
            }, { ringOf(now()) })
            val buttons = ArrayList<Choice>()
            if (l.steps.size > 1) buttons.add(Choice(R.drawable.ic_trash, "", "Delete this alarm") {
                d.dismiss()
                changed { it.gone(id) }
            })
            buttons.add(Choice(0, "Done", main = true) { d.dismiss() })
            pictureRow(*buttons.toTypedArray(), high = 56)
        }.setOnDismissListener { app.render() }
    }

    /** The other alarms of the default loadout, to copy settings to. Kept like any change there, with "Save as default". */
    private fun defaultTargets(but: String): List<CopyTarget> {
        val l = shown()
        return l.steps.filter { it.id != but }.map { s ->
            CopyTarget("Default loadout", l.nameOf(s)) { c -> rework { it.change(s.id) { x -> x.given(c, app.prefs.usualRing()) } } }
        }
    }

    /** Deletes an alarm and remembers a long gap that went with it, to say so above the list. */
    private fun Loadout.gone(id: String): Loadout {
        val i = steps.indexOfFirst { it.id == id }
        val near = steps.getOrNull(i - 1)?.id ?: ""
        for (g in gapsAround(id)) if (g > 120 && !template) Draft.lost.add(near to g)
        return without(id)
    }
}

/** What he is changing on the Tonight screen. It lives until the app is closed. */
internal object Draft {
    private var loadout: Loadout? = null
    /** Long gaps that were deleted: the alarm before them and their minutes. */
    val lost = ArrayList<Pair<String, Int>>()
    /** Alarms were set from changes that are not saved. */
    var offer = false

    /** The moment the last alarm is for after "Start now from", or 0, and the loadout that was for. */
    var ready = 0L
    var readyFor = ""
    /** Filled in, waiting for the second tap. */
    var pressed = false
    /** The time that was at the top before the first press. */
    var before = -1

    fun of(saved: Loadout) = loadout?.takeIf { it.id == saved.id }

    fun keep(new: Loadout, saved: Loadout) {
        loadout = new.takeIf { it != saved }
    }

    fun stopNow() {
        ready = 0L
        pressed = false
        before = -1
    }

    fun undoFill(): Int? {
        val old = before.takeIf { it >= 0 }
        stopNow()
        return old
    }

    fun clear() {
        loadout = null
        offer = false
        lost.clear()
        stopNow()
    }
}

/** The alarms of the loadout on screen, to copy settings to. Like any change there, it has to be saved with "Save loadout". */
internal fun loadoutTargets(app: MainActivity, but: String = ""): List<CopyTarget> {
    fun shown() = Loadouts.current(app).let { Draft.of(it) ?: it }
    val l = shown()
    return l.steps.filter { it.id != but }.map { s ->
        CopyTarget("Loadout: " + l.name, l.nameOf(s)) { c ->
            Draft.keep(shown().change(s.id) { x -> x.given(c, app.prefs.usualRing()) }, Loadouts.current(app))
        }
    }
}

/** This alarm of a loadout with the settings copied from another one. */
private fun Step.given(c: Copied, usual: Ring): Step {
    val new = copy(ring = c.ring(ring ?: if (role == Planner.WAKE_FINAL) usual.copy(snoozes = 0) else usual, up = true, toChime = notify))
    return if (notify) new else new.copy(puzzle = c.puzzle(puzzle), read = c.read(read))
}

/** What is still to do after copying to a loadout. */
internal fun unsavedWords(app: MainActivity) =
    if (Draft.of(Loadouts.current(app)) == null) "" else ". Loadout \"${Loadouts.current(app).name}\" has unsaved changes."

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
