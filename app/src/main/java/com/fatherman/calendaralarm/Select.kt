package com.fatherman.calendaralarm

import android.widget.LinearLayout
import java.util.UUID

/** Tap and hold on the alarm list: several alarms and folders picked and handled together. */
object Picking {
    /** What is picked: whole [folders], what is [inside] them, and the alarms picked on their own that are [loose]. */
    class Chosen(val folders: List<Folder>, val inside: List<Alarm>, val loose: List<Alarm>) {
        /** Every alarm that is meant, each once. */
        val alarms get() = inside + loose
    }

    /** Takes snoozed and repeating copies along, and never an alarm twice. */
    fun chosen(mine: List<Alarm>, folders: List<Folder>, alarms: Set<String>, folderIds: Set<String>): Chosen {
        val whole = folders.filter { it.id in folderIds }
        val ids = whole.map { it.id }.toSet()
        val inside = mine.filter { it.folder in ids }
        val covered = inside.map { series(it) }.toSet()
        val names = mine.filter { it.id in alarms }.map { series(it) }.toSet() - covered
        return Chosen(whole, inside, mine.filter { series(it) in names })
    }

    /** True when every folder and every alarm outside one is picked. */
    fun everything(mine: List<Alarm>, folders: List<Folder>, alarms: Set<String>, folderIds: Set<String>): Boolean {
        val known = folders.map { it.id }.toSet()
        val outside = mine.filter { it.folder !in known }.map { it.id }
        return (known.isNotEmpty() || outside.isNotEmpty()) && folderIds.containsAll(known) && alarms.containsAll(outside)
    }

    /** The folder list after Undo: the [gone] ones are back in their old places. */
    fun putBack(before: List<Folder>, now: List<Folder>, gone: Set<String>): List<Folder> {
        val current = now.associateBy { it.id }
        val old = before.mapNotNull { current[it.id] ?: it.takeIf { f -> f.id in gone } }
        val known = old.map { it.id }.toSet()
        return old + now.filter { it.id !in known }
    }

    /** What the last delete took away. [moved] holds the alarms that stayed but lost their folder, by folder. */
    class Undo(val alarms: List<Alarm>, val before: List<Folder>, val gone: Set<String>, val moved: Map<String, Set<String>>)

    /** His own alarms. "Set alarm reminder" and Tonight's wake-ups are not among them. */
    fun mine(all: List<Alarm>) = all.filter {
        !it.ringing && it.source != Alarm.SOURCE_CALENDAR && it.source != Alarm.SOURCE_PLAN &&
            it.source != Alarm.SOURCE_TIMER && it.role != Planner.TOMORROW
    }

    private fun series(a: Alarm) = a.id.substringBefore('@')

    // One night's wake-up alarms from Tonight behave like a folder that is always pinned. Its id is their group.
    fun isPlan(a: Alarm) = a.source == Alarm.SOURCE_PLAN
    fun isPlan(f: Folder) = f.id.startsWith("plan:")

    /** Everything that can be picked: his own alarms and Tonight's, which lie in the folder of their night. */
    fun items(all: List<Alarm>): List<Alarm> {
        // A snoozed copy has no card to tick; it goes along with its alarm.
        val tabs = AlarmLogic.askedAgain(mine(all)).values.flatten().map { it.id }.toSet()
        return everyOne(all).filter { it.id !in tabs }
    }

    private fun everyOne(all: List<Alarm>) = mine(all) + all.filter { isPlan(it) && !it.ringing }.map { it.copy(folder = it.group) }

    /** One night as a folder: his name for it, or the day of the wake-up. */
    fun night(app: MainActivity, group: String, list: List<Alarm>): Folder {
        val last = list.maxByOrNull { it.eventStart }
        val day = java.text.SimpleDateFormat("EEE MMM d", java.util.Locale.getDefault()).format(java.util.Date(last?.eventStart ?: 0L))
        return Folder(group, app.prefs.planName(group).ifEmpty {
            day + if ('#' in group) " (" + group.substringAfter('#') + ")" else ""
        }, true)
    }

    /** The nights first, as in the list, then his own folders. */
    fun folders(app: MainActivity) = AlarmEngine.all(app).filter { isPlan(it) && !it.ringing }.groupBy { it.group }
        .map { (group, list) -> night(app, group, list) } + Folders.all(app)

    private fun chosen(app: MainActivity) =
        chosen(everyOne(AlarmEngine.all(app)), folders(app), app.picked, app.pickedFolders)

    /** Leaves selecting. */
    fun stop(app: MainActivity) {
        app.picking = false
        app.picked.clear()
        app.pickedFolders.clear()
    }

    private fun done(app: MainActivity) {
        stop(app)
        app.render()
    }

    /** Ticks or unticks a whole folder; what was ticked inside it is then part of it. */
    fun toggleFolder(app: MainActivity, id: String) {
        app.picking = true
        if (!app.pickedFolders.remove(id)) {
            app.pickedFolders.add(id)
            app.picked.removeAll(items(AlarmEngine.all(app)).filter { it.folder == id }.map { it.id }.toSet())
        }
        app.render()
    }

    /** Ticks or unticks one alarm. Unticking one of a ticked folder leaves the others in it ticked. */
    fun toggleAlarm(app: MainActivity, a: Alarm) {
        app.picking = true
        if (app.pickedFolders.remove(a.folder)) {
            app.picked.addAll(items(AlarmEngine.all(app)).filter { it.folder == a.folder && it.id != a.id }.map { it.id })
        } else if (!app.picked.remove(a.id)) app.picked.add(a.id)
        app.render()
    }

    /** The panel above the tabs: the actions while picking, or Undo after deleting. */
    fun bar(app: MainActivity, strip: LinearLayout) {
        strip.removeAllViews()
        val outer = Ui(app, strip, Theme.page)
        strip.setPadding(outer.dp(10), 0, outer.dp(10), outer.dp(4))
        strip.visibility = if (!app.picking && app.undo == null) android.view.View.GONE else android.view.View.VISIBLE
        if (strip.visibility == android.view.View.GONE) return
        val panel = LinearLayout(app)
        panel.orientation = LinearLayout.VERTICAL
        // See-through like his other such cards, as solid as "See-through cards" says.
        panel.background = outer.rounded(Theme.glass(Theme.surface), 22, Hex.PLATE).apply { setStroke(outer.dp(3), Theme.thickLine) }
        panel.setPadding(outer.dp(10), outer.dp(8), outer.dp(10), outer.dp(8))
        // A tap between its buttons must not reach the list under it.
        panel.isClickable = true
        strip.addView(panel, LinearLayout.LayoutParams(-1, -2))
        val ui = Ui(app, panel, Theme.surface)

        /** A picture over its word, all the same size. Without a word the picture is larger. Faded, it does nothing. */
        fun tile(
            into: LinearLayout, picture: Int, words: String, what: String = words, on: Boolean = true,
            beside: Boolean = true, main: Boolean = false, told: String? = null, act: () -> Unit
        ) {
            val fill = if (main) Theme.accent else Theme.buttonFill(Theme.surface)
            val ink = Theme.ink(fill)
            val t = LinearLayout(app)
            t.orientation = if (beside) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            t.gravity = android.view.Gravity.CENTER
            t.background = pressable(ui.outlined(fill, 16, style = Hex.CUT), ink)
            t.setPadding(ui.dp(4), 0, ui.dp(4), 0)
            val icon = android.widget.ImageView(app)
            icon.setImageResource(picture)
            icon.setColorFilter(ink)
            val size = ui.dp(if (words.isEmpty()) 24 else 19)
            t.addView(icon, LinearLayout.LayoutParams(size, size).also { if (beside && words.isNotEmpty()) it.marginEnd = ui.dp(8) })
            if (words.isNotEmpty()) {
                val w = ui.label2(words, 13f)
                w.setTextColor(ink)
                w.maxLines = 1
                w.gravity = android.view.Gravity.CENTER
                t.addView(w, LinearLayout.LayoutParams(-2, -2))
            }
            t.contentDescription = what
            t.isEnabled = on
            t.alpha = if (on) 1f else 0.35f
            if (on && told != null) ui.twiceTrash(t, told, run = act) else if (on) t.setOnClickListener { act() }
            into.addView(t, LinearLayout.LayoutParams(0, ui.dp(if (into.childCount > 0 && into.getChildAt(0) is android.widget.ImageButton) 38 else 40), 1f).also {
                it.marginStart = ui.dp(3)
                it.marginEnd = ui.dp(3)
            })
        }

        if (!app.picking) {
            val last = app.undo ?: return
            val alarms = last.alarms.map { series(it) }.toSet().size
            val words = listOfNotNull(
                count(last.gone.size, "folder").takeIf { last.gone.isNotEmpty() },
                count(alarms, "alarm").takeIf { alarms > 0 }
            ).joinToString(", ")
            val r = ui.hrow()
            val told = ui.fitted("Deleted $words", 17f)
            r.addView(told, LinearLayout.LayoutParams(0, -2, 1.3f).also { it.marginStart = ui.dp(6) })
            tile(r, R.drawable.ic_undo, "Undo", beside = true, main = true) { undo(app, last) }
            Fonts.dress(panel)
            return
        }
        val mine = items(AlarmEngine.all(app))
        val folders = folders(app)
        val picked = chosen(app)
        val all = everything(mine, folders, app.picked, app.pickedFolders)
        val head = ui.hrow()
        head.addView(ui.iconButton(R.drawable.ic_close, "Stop selecting", size = 38) { done(app) },
            LinearLayout.LayoutParams(ui.dp(38), ui.dp(38)).also { it.marginStart = ui.dp(3) })
        val title = ui.label2("${app.picked.size + app.pickedFolders.size} selected", 17f)
        title.typeface = Fonts.bold
        head.addView(title, LinearLayout.LayoutParams(0, -2, 0.8f).also { it.marginStart = ui.dp(10) })
        tile(head, R.drawable.ic_all, if (all) "Unselect all" else "Select all", on = mine.isNotEmpty() || folders.isNotEmpty(), beside = true) {
            app.picked.clear()
            app.pickedFolders.clear()
            if (!all) {
                val known = folders.map { it.id }.toSet()
                app.pickedFolders.addAll(known)
                app.picked.addAll(mine.filter { it.folder !in known }.map { it.id })
            }
            app.render()
        }
        val some = app.picked.isNotEmpty() || app.pickedFolders.isNotEmpty()
        // A night of wake-ups is always pinned.
        val pinFolders = picked.folders.filter { !isPlan(it) }
        val pinAlarms = picked.loose.filter { !isPlan(it) }
        val canPin = pinFolders.isNotEmpty() || pinAlarms.isNotEmpty()
        val pinned = canPin && pinFolders.all { it.pinned } && pinAlarms.all { it.pinned }
        val first = ui.hrow(5)
        tile(first, R.drawable.ic_on, "Turn on", on = some) { switch(app, true) }
        tile(first, R.drawable.ic_off, "Turn off", on = some) { switch(app, false) }
        tile(first, if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_on, if (pinned) "Unpin" else "Pin", on = canPin) {
            for (folder in pinFolders) Folders.save(app, folder.copy(pinned = !pinned))
            for (a in pinAlarms) AlarmEngine.setPinned(app, a.id, !pinned)
            done(app)
        }
        val second = ui.hrow(4)
        tile(second, R.drawable.ic_copy, "Copy", on = some) { copy(app, picked) }
        // A folder cannot go into a folder.
        tile(second, R.drawable.ic_folder, "Folder", "Move to folder", on = some && app.pickedFolders.isEmpty() && picked.loose.none { isPlan(it) }) { move(app, ui) }
        // Folders with his own alarms in them: the first tap asks what goes, so there it takes only one.
        val nights = picked.inside.count { isPlan(it) }
        val asks = nights != picked.inside.size
        tile(second, R.drawable.ic_trash, "", "Delete", on = some, told = if (asks) null else if (nights > 0) "Your loadout stays" else "") {
            if (asks) askDelete(app, ui, picked) else delete(app, picked, false)
        }
        Fonts.dress(panel)
    }

    private fun count(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

    private fun copy(app: MainActivity, picked: Chosen) {
        // A copy of a wake-up alarm is an ordinary alarm.
        fun twin(a: Alarm, folder: String) = (if (isPlan(a)) a.copy(source = Alarm.SOURCE_REMINDER, role = "", group = "", label = "Reminder") else a).copy(
            id = "copy" + UUID.randomUUID().toString().take(8) + "@" + a.fireAt, folder = folder, snoozeCount = 0, ringingSince = 0L
        )
        for (f in picked.folders) {
            val new = f.copy(id = UUID.randomUUID().toString().take(8), name = f.name + " copy", pinned = f.pinned && !isPlan(f))
            Folders.save(app, new)
            for (a in picked.inside.filter { it.folder == f.id }) AlarmEngine.put(app, twin(a, new.id))
        }
        // Only the rows he ticked, not every snoozed copy of them.
        for (a in picked.loose.filter { it.id in app.picked }) AlarmEngine.put(app, twin(a, if (isPlan(a)) "" else a.folder))
        done(app)
    }

    /** With alarms in a picked folder: keep them or delete them too? */
    fun askDelete(app: MainActivity, ui: Ui, picked: Chosen) {
        val one = picked.folders.size == 1
        val what = if (one) "the folder" else "the folders"
        val title = if (one) "Delete the folder \"${picked.folders[0].name}\"?" else "Delete ${picked.folders.size} folders?"
        ui.sheet(title) { d, _ ->
            val inside = picked.inside.filter { !isPlan(it) }.map { series(it) }.toSet().size
            val its = if (inside == 1) "the alarm" else "the $inside alarms"
            button("Keep $its", true) {
                d.dismiss()
                delete(app, picked, true)
            }
            // Red: this one takes alarms away.
            val ink = Theme.ink(Theme.bad)
            val all = button(pictured(R.drawable.ic_trash, "Delete $its too", ink, 20)) {}
            all.contentDescription = "Delete $what and $its"
            all.background = pressable(outlined(Theme.bad, 16, style = Hex.POINTED), ink)
            all.setTextColor(ink)
            twice(all, "Confirm", Theme.bad) {
                d.dismiss()
                delete(app, picked, false)
            }
            closeButton(d)
        }
    }

    /** Deletes what is picked, wake-up alarms always with their night; with [keep] the alarms of the picked folders stay, outside any folder. Undo stays for ten seconds. */
    fun delete(app: MainActivity, picked: Chosen, keep: Boolean) {
        val own = picked.inside.filter { !isPlan(it) }
        val gone = (if (keep) picked.loose + (picked.inside - own.toSet()) else picked.alarms).map { if (isPlan(it)) it.copy(folder = "") else it }
        val ids = picked.folders.map { it.id }.toSet()
        val moved = if (keep) own.groupBy { it.folder }.mapValues { (_, l) -> l.map { it.id }.toSet() } else emptyMap()
        val last = Undo(gone, Folders.all(app), ids, moved)
        if (keep) AlarmEngine.setFolder(app, own.map { it.id }.toSet(), "")
        AlarmEngine.remove(app, gone.map { it.id }.toSet())
        for (id in ids) Folders.delete(app, id)
        // Alarms of the coming morning that had not rung: the reminder may have to ask again.
        if (gone.filter { isPlan(it) }.groupBy { it.group }.values.any { (Planner.mainOf(it)?.fireAt ?: 0L) > System.currentTimeMillis() }) AlarmEngine.askStill(app)
        app.undo = last
        done(app)
        app.window.decorView.postDelayed({
            if (app.undo === last) {
                app.undo = null
                app.refreshActions()
            }
        }, 10_000L)
    }

    private fun undo(app: MainActivity, last: Undo) {
        Folders.replace(app, putBack(last.before, Folders.all(app), last.gone))
        AlarmEngine.restore(app, last.alarms)
        AlarmEngine.answeredTomorrow(app)
        // The ones that stayed only go back in, so what has happened to them since is kept.
        for ((folder, ids) in last.moved) AlarmEngine.setFolder(app, ids, folder)
        app.undo = null
        app.render()
    }

    private fun switch(app: MainActivity, on: Boolean) {
        val picked = chosen(app)
        for (f in picked.folders) if (isPlan(f)) AlarmEngine.switchPlan(app, f.id, on) else AlarmEngine.switchFolder(app, f, on)
        for (a in picked.loose.filter { it.id in app.picked }) AlarmEngine.setEnabled(app, a.id, on)
        done(app)
    }

    /** Into a folder, a new one, or out of the one they are in. */
    private fun move(app: MainActivity, ui: Ui) = ui.sheet("Move to folder") { d, _ ->
        val picked = chosen(app).alarms
        val ids = picked.map { it.id }.toSet()
        val folders = Folders.all(app)
        fun into(id: String) {
            d.dismiss()
            AlarmEngine.setFolder(app, ids, id)
            if (id.isNotEmpty()) app.open.add("folder:$id")
            done(app)
        }
        for (f in folders) button(f.name) { into(f.id) }
        wideButton(R.drawable.ic_add, "New folder", main = true) {
            askText("Folder name", "") { name ->
                if (name.isEmpty()) return@askText
                val f = Folder(UUID.randomUUID().toString().take(8), name)
                Folders.save(app, f)
                into(f.id)
            }
        }
        if (picked.any { a -> folders.any { it.id == a.folder } }) wideButton(R.drawable.ic_folder, "Take out of folder") { into("") }
        closeButton(d)
    }
}
