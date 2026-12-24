package com.fatherman.calendaralarm

import android.widget.CheckBox

/** The Echo music setting of one alarm, and the Spotify part of the settings. */

private fun listName(all: List<Playlist>, uri: String) = all.firstOrNull { it.uri == uri }?.name ?: "Playlist"

private fun length(seconds: Int) = Counting.countdown(seconds * 1000L)

fun Ui.echoRow(r: Ring, open: MutableSet<String>, redraw: () -> Unit, set: (Echo) -> Unit, save: (Echo) -> Unit) {
    var e = r.echo
    val all = Spotify.playlists(act)
    val short = when {
        !e.ready -> "Off"
        e.lists.size == 1 -> listName(all, e.lists[0]) + if (e.shuffle) " \u00B7 shuffle" else ""
        else -> "Random, 1 of ${e.lists.size}" + if (e.shuffle) " \u00B7 shuffle" else ""
    }
    expander("echo", "Echo music", short, open, redraw) {
        if (!Spotify.signedIn(act) || Spotify.speaker(act) == null) {
            note("Not set up yet (gear, ${SettingsScreen.SPOTIFY})")
            return@expander
        }
        switch("Play Spotify on ${Spotify.speaker(act)?.name}", e.on) {
            set(e.copy(on = it))
            if (it && e.lists.isEmpty()) choosePlaylists(e.lists) { new -> set(e.copy(on = true, lists = new)) }
        }
        if (!e.on) return@expander
        setting(if (e.lists.size > 1) "Picks one at random" else "Playlist",
            when (e.lists.size) { 0 -> "Choose"; 1 -> listName(all, e.lists[0]); else -> "${e.lists.size} playlists" }) {
            choosePlaylists(e.lists) { set(e.copy(lists = it)) }
        }
        switch("Shuffle", e.shuffle) { set(e.copy(shuffle = it)) }
        check("Start only after the alarm is dismissed", e.after) { set(e.copy(after = it)) }
        slider("Echo volume", e.volume, 1, 100, { save(e) }) { e = e.copy(volume = it) }
        setting("Volume fade in time", length(e.fade)) {
            askLength("Volume fade in time", e.fade, 60) { set(e.copy(fade = it)) }
        }
        setting("Stop music after", if (e.stop == 0) "Never" else hoursText(e.stop)) {
            askNumber("Stop music after (minutes)", e.stop, 0, 720, listOf(0, 15, 30, 45, 60), { if (it == 0) "Never" else hoursText(it) }) { set(e.copy(stop = it)) }
        }
        row(
            "\u25B6  Test on Echo" to {
                if (!e.ready) (act as? MainActivity)?.toast("Choose a playlist first")
                else {
                    (act as? MainActivity)?.toast("Asking the Echo. It can take a few seconds.")
                    EchoService.play(act, e)
                }
            },
            "\u25A0  Stop Echo" to { EchoService.pause(act) }
        )
    }
}

/** His playlists with a check mark each. More than one means a random pick. */
private fun Ui.choosePlaylists(chosen: List<String>, onOk: (List<String>) -> Unit) {
    val picked = LinkedHashSet(chosen)
    sheet("Playlists") { d, redraw ->
        val all = Spotify.playlists(act)
        if (all.isEmpty()) note("No playlists loaded yet")
        val boxes = ArrayList<Pair<String, CheckBox>>()
        if (all.size > 8) field("", "Search").addTextChangedListener(afterText { typed ->
            for ((name, b) in boxes) b.visibility = if (name.contains(typed.trim(), true)) android.view.View.VISIBLE else android.view.View.GONE
        })
        button("Save", true) {
            d.dismiss()
            onOk(picked.toList())
        }
        for (p in all) boxes.add(p.name to check(p.name + if (p.count > 0) "  (${p.count})" else "", p.uri in picked) {
            if (it) picked.add(p.uri) else picked.remove(p.uri)
        })
        row("Load again" to { spotifyJob(act as MainActivity, { Spotify.loadPlaylists(it); "Playlists loaded" }) { redraw() } }, "Cancel" to { d.dismiss() })
    }
}

/** Something online, with its result said in a short message. */
private fun spotifyJob(app: MainActivity, work: (MainActivity) -> String, done: () -> Unit = { app.render() }) {
    app.toast("Asking Spotify...")
    Thread {
        val said = try {
            work(app)
        } catch (_: java.io.IOException) {
            "No internet, or Spotify did not answer"
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
        app.runOnUiThread {
            if (app.isDestroyed) return@runOnUiThread
            app.toast(said)
            done()
        }
    }.start()
}

/** The speakers Spotify can see right now, for picking the Echo. */
private var found: List<Speaker> = emptyList()

fun Ui.spotifySettings(app: MainActivity) {
    if (!Spotify.signedIn(app)) {
        var id = Spotify.clientId(app)
        field(id, "Spotify Client ID").addTextChangedListener(afterText { id = it })
        button("Sign in to Spotify", true) {
            val clean = id.trim()
            if (!clean.matches(Regex("[0-9a-fA-F]{32}"))) app.toast("The Client ID has 32 letters and numbers")
            else {
                Spotify.setClientId(app, clean)
                try {
                    app.startActivity(Spotify.signInPage(app))
                } catch (_: Throwable) {
                    app.toast("No web browser found")
                }
            }
        }
        return
    }
    if (Spotify.signInRunsOut(app)) button("Sign in again (needed every 6 months)", true) { app.startActivity(Spotify.signInPage(app)) }
    val mine = Spotify.speaker(app)
    text("Signed in", Theme.good)
    label("ECHO")
    val shown = (listOfNotNull(mine) + found.filter { it.id != mine?.id && it.name != mine?.name })
    if (shown.isEmpty()) note("None picked yet") else chips<Speaker?>(shown.map { it to it.name }, mine) { s ->
        val it = s ?: return@chips
        if (it.id.isEmpty()) app.toast("${it.name} does not let other apps control it")
        else {
            Spotify.setSpeaker(app, it)
            app.render()
        }
    }
    button(if (mine == null) "Find my Echo" else "Find speakers again", mine == null) {
        spotifyJob(app, {
            found = Spotify.speakers(it)
            if (found.isEmpty()) "Nothing found. Say \"Alexa, Spotify Connect\", then try again." else "Found ${found.size}"
        })
    }
    label("PLAYLISTS")
    val lists = Spotify.playlists(app)
    note(if (lists.isEmpty()) "None loaded yet" else "${lists.size} loaded")
    row("Load again" to { spotifyJob(app, { "Loaded ${Spotify.loadPlaylists(it).size} playlists" }) }, "Sign out" to {
        confirm("Sign out of Spotify? Alarms keep their settings, but the Echo stays silent.", "Sign out") {
            Spotify.signOut(app)
            app.render()
        }
    })
}
