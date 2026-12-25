package com.fatherman.calendaralarm

import android.widget.CheckBox

/** The Echo music setting of one alarm, and the Spotify part of the settings. */

private fun listName(all: List<Playlist>, uri: String) = all.firstOrNull { it.uri == uri }?.name ?: "Playlist"

private fun length(seconds: Int) = Counting.countdown(seconds * 1000L)

fun Ui.echoRow(r: Ring, open: MutableSet<String>, redraw: () -> Unit, set: (Echo) -> Unit, save: (Echo) -> Unit) {
    var e = r.echo
    val all = Spotify.playlists(act)
    val speaker = Spotify.speaker(act)
    val works = speaker != null && Spotify.signedIn(act)
    val short = when {
        !e.on -> "Off"
        e.lists.isEmpty() -> "No playlist"
        else -> (if (e.lists.size == 1) listName(all, e.lists[0]) else "Random of ${e.lists.size}") + if (e.shuffle) " \u00B7 shuffle" else ""
    }
    val warn = when {
        !e.on || works -> ""
        speaker == null -> "No Echo picked"
        else -> "Signed out of Spotify"
    }
    expander("echo", "Echo music", short, open, redraw, warn) {
        if (!works) {
            button(if (speaker == null) "Set up Spotify" else "Sign in to Spotify", true) { setUp(redraw) }
            if (!e.on) return@expander
        }
        switch("Play Spotify on ${speaker?.name ?: "Echo"}", e.on) {
            set(e.copy(on = it))
            if (it && e.lists.isEmpty()) choosePlaylists(e.lists) { new -> set(e.copy(on = true, lists = new)) }
        }
        if (!e.on) return@expander
        setting(if (e.lists.size > 1) "Random playlist from" else "Playlist",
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
            askNumber("Stop music after", e.stop, 0, 720, listOf(0, 15, 30, 45, 60), { if (it == 0) "Never" else hoursText(it) }) { set(e.copy(stop = it)) }
        }
        if (works) pictureRow(
            Choice(R.drawable.ic_play, "Test on Echo") {
                if (!e.ready) (act as? MainActivity)?.toast("Choose a playlist first")
                else {
                    (act as? MainActivity)?.toast("Asking the Echo...")
                    EchoService.play(act, e)
                }
            },
            Choice(R.drawable.ic_stop, "", "Stop Echo") { EchoService.pause(act) }
        )
    }
}

/** The Spotify settings over the alarm he is changing, so nothing he set there is lost. */
private fun Ui.setUp(done: () -> Unit) {
    sheet(SettingsScreen.SPOTIFY) { d, redraw ->
        Spotify.onSheet = redraw
        spotifySettings(act as MainActivity, redraw)
        button("Done") { d.dismiss() }
    }.setOnDismissListener {
        Spotify.onSheet = null
        done()
    }
}

/** His playlists with a check mark each. More than one means a random pick. */
private fun Ui.choosePlaylists(chosen: List<String>, onOk: (List<String>) -> Unit) {
    val app = act as MainActivity
    val picked = LinkedHashSet(chosen)
    var search = ""
    var again = {}
    val shown = sheet("Playlists") { d, redraw ->
        again = redraw
        // The ticked ones first, as they were when it opened.
        val all = Spotify.playlists(act).sortedBy { it.uri !in chosen }
        val boxes = ArrayList<Pair<String, CheckBox>>()
        fun filter() {
            for ((name, b) in boxes) b.visibility = if (name.contains(search.trim(), true)) android.view.View.VISIBLE else android.view.View.GONE
        }
        fun Ui.ok() = button("Save", true) {
            d.dismiss()
            // One that no longer exists cannot be unticked, so it goes by itself.
            onOk(picked.filter { p -> all.isEmpty() || all.any { it.uri == p } })
        }
        // A long list keeps its button in reach at the top.
        val long = all.size > 8
        if (long) {
            field(search, "Search").addTextChangedListener(afterText {
                search = it
                filter()
            })
            ok()
        }
        if (all.isEmpty()) note("No playlists yet").gravity = android.view.Gravity.CENTER
        for (p in all) boxes.add(p.name to check(p.name + if (p.count > 0) "  (${p.count})" else "", p.uri in picked) {
            if (it) picked.add(p.uri) else picked.remove(p.uri)
        })
        filter()
        if (!long && all.isNotEmpty()) ok()
        pictureRow(
            Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
            Choice(R.drawable.ic_refresh, "Load again") { spotifyJob(app, { Spotify.loadPlaylists(it); "Playlists loaded" }) { redraw() } }
        )
    }
    // Playlists he made since the last time turn up by themselves.
    Thread {
        val before = Spotify.playlists(app)
        val now = try { Spotify.loadPlaylists(app) } catch (_: Throwable) { before }
        if (now != before) app.runOnUiThread { if (shown.isShowing && search.isEmpty()) again() }
    }.start()
}

/** Something online, with its result said in a short message. */
private fun spotifyJob(app: MainActivity, work: (MainActivity) -> String, done: () -> Unit) {
    app.toast("Asking Spotify...")
    Thread {
        val said = try {
            work(app)
        } catch (t: Throwable) {
            Spotify.why(t)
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

/** [redraw] draws whatever this is shown in again. */
fun Ui.spotifySettings(app: MainActivity, redraw: () -> Unit = { app.render() }) {
    fun signIn() = try {
        app.startActivity(Spotify.signInPage(app))
    } catch (_: Throwable) {
        app.toast("No web browser found")
    }
    if (!Spotify.signedIn(app)) {
        var id = Spotify.clientId(app)
        val box = field(id, "Spotify Client ID")
        // No keyboard corrections or capitals in a code.
        box.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        box.addTextChangedListener(afterText { id = it })
        button("Sign in to Spotify", true) {
            val clean = id.trim()
            if (!clean.matches(Regex("[0-9a-fA-F]{32}"))) app.toast("The Client ID has 32 letters and numbers")
            else {
                Spotify.setClientId(app, clean)
                signIn()
            }
        }
        return
    }
    if (Spotify.signInRunsOut(app)) button("Sign in again", true) { signIn() }
    val mine = Spotify.speaker(app)
    text("Signed in", Theme.good)
    label("ECHO")
    val shown = (listOfNotNull(mine) + found.filter { it.id != mine?.id && it.name != mine?.name })
    if (shown.isEmpty()) note("None picked") else chips<Speaker?>(shown.map { it to it.name }, mine) { s ->
        val it = s ?: return@chips
        if (it.id.isEmpty()) app.toast("${it.name} does not let other apps control it")
        else {
            Spotify.setSpeaker(app, it)
            redraw()
        }
    }
    button(if (mine == null) "Find my Echo" else "Find speakers again", mine == null) {
        spotifyJob(app, {
            found = Spotify.speakers(it)
            if (found.isEmpty()) "Nothing found. Say \"Alexa, Spotify Connect\", then try again." else "Found ${found.size}"
        }, redraw)
    }
    label("PLAYLISTS")
    val lists = Spotify.playlists(app)
    note(if (lists.isEmpty()) "None loaded" else "${lists.size} loaded")
    row((if (lists.isEmpty()) "Load playlists" else "Load again") to { spotifyJob(app, { "Loaded ${Spotify.loadPlaylists(it).size} playlists" }, redraw) }, "Sign out" to {
        confirm("Sign out of Spotify? No alarm will play on the Echo.", "Sign out") {
            Spotify.signOut(app)
            redraw()
        }
    })
}
