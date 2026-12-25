package com.fatherman.calendaralarm

/** "Play after dismiss" of one alarm, and the same files in the settings. */

fun Ui.echoRow(r: Ring, open: MutableSet<String>, redraw: () -> Unit, set: (Echo) -> Unit) {
    val e = r.echo
    val files = Alexa.files(act)
    val drawn = files.filter { it.id in e.lists }
    val random = e.on && e.pick.isEmpty()
    val short = when {
        !e.on -> "Off"
        random -> if (drawn.isEmpty()) "Nothing picked" else "Random of ${drawn.size}"
        else -> files.firstOrNull { it.id == e.pick }?.name ?: "Nothing picked"
    }
    // It can only be heard once the alarm is quiet.
    fun put(new: Echo) = set(new.copy(after = true))
    expander("echo", SettingsScreen.ECHO, short, open, redraw) {
        wider(SOUND_ROOM) { soundCells(hrow(6), "Off", !e.on, null, {}, { put(e.copy(on = false)) }, null, false, null) }
        if (files.isNotEmpty()) {
            val shown = random && RANDOM in open
            wider(SOUND_ROOM) { soundCells(hrow(6), (if (drawn.isEmpty()) "Random" else "Random of ${drawn.size}") + if (shown) "  \u25BE" else "  \u25B8", random, null, {}, {
                // The first tap picks it and opens it; after that a tap opens and closes it.
                if (random && shown) open.remove(RANDOM) else open.add(RANDOM)
                if (random) redraw() else put(e.copy(on = true, pick = ""))
            }, null, false, null) }
            if (shown) for (m in files) check(m.name, m in drawn) { on ->
                // Deleted ones go by themselves.
                put(e.copy(lists = files.filter { if (it.id == m.id) on else it in drawn }.map { it.id }))
            }
        }
        fileList(files, if (e.on) e.pick else "", redraw) { put(e.copy(on = true, pick = it.id)) }
        chooseFile(redraw) { put(e.copy(on = true, pick = it.id)) }
    }
}

private const val RANDOM = "echoRandom"

private fun Ui.chooseFile(redraw: () -> Unit, done: (Music) -> Unit) {
    wideButton(R.drawable.ic_folder, "Choose files") { (act as? MainActivity)?.pickClip(redraw, done) }
}

/** His files, laid out like the alarm sounds. The gear holds name, volume, cut and trash. */
private fun Ui.fileList(files: List<Music>, picked: String, redraw: () -> Unit, onPick: (Music) -> Unit) {
    val app = act as? MainActivity ?: return
    val (starred, others) = files.partition { it.star }
    fun Ui.part(list: List<Music>, all: (List<Music>) -> List<Music>) = dragList(list, {
        Alexa.arrange(app, all(it))
        redraw()
    }, SmallCell().high, small = SmallCell()) { m, r ->
        val playing = ClipPlayer.testing == m.id
        soundCells(r, m.name, m.id == picked, m.star, {
            Alexa.save(app, m.copy(star = !m.star))
            redraw()
        }, { onPick(m) }, { editClip(app, m, redraw) }, playing) {
            if (playing) ClipPlayer.stopTest() else {
                ClipPlayer.play(app, Clips.file(app, m.id), m.id) { if (!app.isDestroyed) redraw() }
                if (ClipPlayer.testing.isNotEmpty()) redraw()
            }
        }
    }
    wider(SOUND_ROOM) {
        if (starred.isNotEmpty()) part(starred) { it + others }
        if (others.isNotEmpty()) part(others) { starred + it }
    }
}

/** Every file: tap or gear to change it. */
fun Ui.echoSettings(app: MainActivity) {
    fileList(Alexa.files(app), "", app::render) { editClip(app, it, app::render) }
    chooseFile(app::render) { app.render() }
}
