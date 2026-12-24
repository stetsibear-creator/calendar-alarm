package com.fatherman.calendaralarm

import android.widget.LinearLayout
import java.util.UUID

/** Tap and hold on the alarm list: several alarms picked and handled together. */
object Picking {
    /** His own alarms. "Set alarm reminder" and Tonight's wake-ups are not among them. */
    fun mine(all: List<Alarm>) = all.filter {
        !it.ringing && it.source != Alarm.SOURCE_CALENDAR && it.source != Alarm.SOURCE_PLAN &&
            it.source != Alarm.SOURCE_TIMER && it.role != Planner.TOMORROW
    }

    private fun series(a: Alarm) = a.id.substringBefore('@')

    /** The picked alarms with their snoozed and repeating copies. */
    private fun chosen(app: MainActivity): List<Alarm> {
        val mine = mine(AlarmEngine.all(app))
        val names = mine.filter { it.id in app.picked }.map { series(it) }.toSet()
        return mine.filter { series(it) in names }
    }

    private fun done(app: MainActivity) {
        app.picked.clear()
        app.render()
    }

    /** The panel above the tabs: the actions while picking, or Undo after deleting. */
    fun bar(app: MainActivity, strip: LinearLayout) {
        strip.removeAllViews()
        val outer = Ui(app, strip, Theme.page)
        strip.setPadding(outer.dp(10), 0, outer.dp(10), outer.dp(4))
        strip.visibility = if (app.picked.isEmpty() && app.removed.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        if (strip.visibility == android.view.View.GONE) return
        val panel = LinearLayout(app)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = outer.rounded(Theme.surface, 26, Hex.PLATE).apply { setStroke(outer.dp(3), Theme.accent) }
        panel.setPadding(outer.dp(16), outer.dp(12), outer.dp(16), outer.dp(14))
        strip.addView(panel, LinearLayout.LayoutParams(-1, -2))
        val ui = Ui(app, panel, Theme.surface)

        /** A picture with its word beside it, all the same size. */
        fun tile(into: LinearLayout, picture: Int, words: String, main: Boolean = false, act: () -> Unit) {
            val fill = if (main) Theme.accent else Theme.buttonFill(Theme.surface)
            val ink = Theme.ink(fill)
            val t = LinearLayout(app)
            t.gravity = android.view.Gravity.CENTER
            t.background = pressable(ui.outlined(fill, 16, style = Hex.POINTED), ink)
            t.setPadding(ui.dp(8), 0, ui.dp(8), 0)
            val icon = android.widget.ImageView(app)
            icon.setImageResource(picture)
            icon.setColorFilter(ink)
            t.addView(icon, LinearLayout.LayoutParams(ui.dp(20), ui.dp(20)).also { it.marginEnd = ui.dp(6) })
            val w = ui.label2(words, 14f)
            w.setTextColor(ink)
            w.maxLines = 1
            t.addView(w)
            t.contentDescription = words
            t.setOnClickListener { act() }
            into.addView(t, LinearLayout.LayoutParams(0, ui.dp(48), 1f).also {
                it.marginStart = ui.dp(3)
                it.marginEnd = ui.dp(3)
            })
        }

        if (app.picked.isEmpty()) {
            val count = app.removed.map { series(it) }.toSet().size
            val r = ui.hrow()
            r.addView(ui.label2("Deleted $count " + if (count == 1) "alarm" else "alarms", 17f), LinearLayout.LayoutParams(0, -2, 1.3f))
            tile(r, R.drawable.ic_undo, "Undo", true) {
                app.removedFolder?.let { Folders.save(app, it) }
                app.removedFolder = null
                AlarmEngine.restore(app, app.removed)
                app.removed = emptyList()
                app.render()
            }
            return
        }
        val head = ui.hrow()
        val title = ui.label2("${app.picked.size} selected", 19f)
        title.typeface = Fonts.bold
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1.1f).also { it.marginStart = ui.dp(6) })
        tile(head, R.drawable.ic_all, "Select all") {
            // Nothing is picked out of sight: every folder opens.
            app.open.addAll(Folders.all(app).map { "folder:" + it.id })
            app.picked.addAll(mine(AlarmEngine.all(app)).map { it.id })
            app.render()
        }
        head.addView(ui.iconButton(R.drawable.ic_close, "Stop selecting", size = 46) { done(app) },
            LinearLayout.LayoutParams(ui.dp(46), ui.dp(48)).also { it.marginStart = ui.dp(6) })
        val pinned = chosen(app).all { it.pinned }
        val first = ui.hrow(8)
        tile(first, R.drawable.ic_on, "Turn on") { switch(app, true) }
        tile(first, R.drawable.ic_off, "Turn off") { switch(app, false) }
        tile(first, if (pinned) R.drawable.ic_pin else R.drawable.ic_pin_on, if (pinned) "Unpin" else "Pin") {
            for (a in chosen(app)) AlarmEngine.setPinned(app, a.id, !pinned)
            done(app)
        }
        val second = ui.hrow(8)
        tile(second, R.drawable.ic_copy, "Copy") {
            for (a in mine(AlarmEngine.all(app)).filter { it.id in app.picked }) {
                val id = "copy" + UUID.randomUUID().toString().take(8) + "@" + a.fireAt
                AlarmEngine.put(app, a.copy(id = id, snoozeCount = 0, ringingSince = 0L))
            }
            done(app)
        }
        tile(second, R.drawable.ic_folder, "Folder") { move(app, ui) }
        tile(second, R.drawable.ic_trash, "Delete") { trash(app, chosen(app), null) }
        Fonts.dress(panel)
    }

    private fun switch(app: MainActivity, on: Boolean) {
        for (id in app.picked.toList()) AlarmEngine.setEnabled(app, id, on)
        done(app)
    }

    /** Into a folder, a new one, or out of the one they are in. */
    private fun move(app: MainActivity, ui: Ui) = ui.sheet("Move to folder") { d, _ ->
        val picked = chosen(app)
        val ids = picked.map { it.id }.toSet()
        val folders = Folders.all(app)
        fun into(id: String) {
            d.dismiss()
            AlarmEngine.setFolder(app, ids, id)
            if (id.isNotEmpty()) app.open.add("folder:$id")
            done(app)
        }
        for (f in folders) button(f.name) { into(f.id) }
        button("+ New folder", true) {
            askText("Folder name", "") { name ->
                if (name.isEmpty()) return@askText
                val f = Folder(UUID.randomUUID().toString().take(8), name)
                Folders.save(app, f)
                into(f.id)
            }
        }
        if (picked.any { a -> folders.any { it.id == a.folder } }) button("Take out of folder") { into("") }
        button("Cancel") { d.dismiss() }
    }

    /** Deletes alarms, and [folder] with them if given; Undo stays for ten seconds. */
    fun trash(app: MainActivity, gone: List<Alarm>, folder: Folder?) {
        AlarmEngine.remove(app, gone.map { it.id }.toSet())
        folder?.let { Folders.delete(app, it.id) }
        app.removed = gone
        app.removedFolder = folder
        done(app)
        app.window.decorView.postDelayed({
            if (app.removed === gone) {
                app.removed = emptyList()
                app.removedFolder = null
                app.refreshActions()
            }
        }, 10_000L)
    }
}
