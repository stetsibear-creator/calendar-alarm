package com.fatherman.calendaralarm

import android.view.Gravity
import android.widget.LinearLayout

/** Picking a puzzle for an alarm, with its settings, its reminders and a button to try it. */

private fun summary(ui: Ui, specs: String, lines: List<String>): String {
    val all = Puzzles.split(specs)
    if (all.isEmpty()) return if (lines.isEmpty()) "Off" else "Reminders"
    if (all.size > 2) return "${all.size} puzzles"
    if (all.size == 2) return Puzzles.name(specs)
    val spec = all[0]
    val n = Puzzles.repeats(spec)
    val how = when (Puzzles.type(spec)) {
        Puzzles.TYPE -> Reminders.resolve(Reminders.all(ui.act), lines).size.let {
            if (it == 0) "random one" else it.toString()
        }
        Puzzles.SCAN -> Codes.all(ui.act).filter { it.id in Puzzles.codes(spec) }.let { c ->
            if (c.size == 1) c[0].name else "${c.size} codes"
        }
        Puzzles.SHAKE -> "${Puzzles.shakes(spec)} times"
        else -> Puzzles.levels.first { it.first == Puzzles.level(spec) }.second.lowercase()
    }
    return Puzzles.name(spec) + " \u00B7 " + how + if (n > 1) " \u00B7 $n times" else ""
}

/** What is typed in the reminder box, kept while the settings around it are drawn again. */
private var draft = ""
/** The same in the box of the saved ones. */
private var draftSaved = ""

/**
 * The puzzle setting, opening in place like the others. [onChange] only has to save. [own] holds the settings of puzzles that
 * are not ticked and [onSpare] keeps them; what is not there comes from [defaults]. In a [template] they can be changed too.
 * With [length] it also holds how long a touch keeps every alarm quiet.
 */
fun Ui.puzzleRow(
    current: String, currentLines: List<String>, open: MutableSet<String>, redraw: () -> Unit,
    quiet: Boolean, onQuiet: (Boolean) -> Unit,
    own: Ring? = null, onSpare: ((String, List<String>) -> Unit)? = null, defaults: CalendarExtras.Extra = Prefs(act).alarmDefault, template: Boolean = false, length: Boolean = false,
    onChange: (String, List<String>) -> Unit
) = expander(
    "puzzle", "Puzzle to turn it off", summary(this, current, currentLines), open, redraw,
    warn = when {
        Puzzles.has(current, Puzzles.SCAN) && Codes.all(act).isEmpty() -> "No code added"
        !quiet && (current.isNotEmpty() || currentLines.isNotEmpty()) -> "Quiet button off"
        else -> ""
    }
) {
    val lines = Reminders.resolve(Reminders.all(act), currentLines)
    fun set(new: String, texts: List<String> = lines) {
        // Turning a puzzle on turns the quiet button on with it.
        if (current.isEmpty() && new.isNotEmpty() && !quiet) onQuiet(true)
        onChange(new, if (Puzzles.has(new, Puzzles.TYPE)) texts else emptyList())
        redraw()
    }
    fun change(new: String, texts: List<String> = lines) = set(Puzzles.replace(current, new), texts)
    val all = Puzzles.split(current)
    /** Keeps the settings of one that is not ticked. */
    fun keep(spec: String, texts: List<String>) {
        val type = Puzzles.type(spec)
        val others = Puzzles.split(own?.spare ?: "").filter { Puzzles.type(it) != type }
        onSpare?.invoke(Puzzles.join(others + spec), if (type == Puzzles.TYPE) texts else own?.spareRead ?: emptyList())
    }
    /** What one that is not ticked starts with: how it was here, else how it is in the default settings. */
    fun start(type: String): Pair<String, List<String>> {
        val texts = Reminders.all(act)
        Puzzles.spare(own?.spare ?: "", type)?.let { return it to Reminders.resolve(texts, own?.spareRead ?: emptyList()) }
        if (!template) {
            Puzzles.spare(defaults.puzzle, type)?.let { return it to Reminders.resolve(texts, defaults.read) }
            defaults.ring?.let { d -> Puzzles.spare(d.spare, type)?.let { return it to Reminders.resolve(texts, d.spareRead) } }
        }
        return type to emptyList()
    }
    if (all.size > 1) {
        // Dragged into the order they come in when it rings; the ones below follow it.
        label("ORDER (FIRST AT THE TOP)")
        dragList(all, { set(Puzzles.join(it)) }) { spec, r ->
            r.addView(label2("${all.indexOf(spec) + 1}. ${Puzzles.name(spec)}", 16f).also { it.setPadding(dp(10), dp(8), dp(4), dp(8)) }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        label("PUZZLES")
    }
    // The ticked ones come first, in their order.
    val kinds = all.mapNotNull { spec -> Puzzles.names.firstOrNull { it.first == Puzzles.type(spec) } }.let { ticked -> ticked + (Puzzles.names - ticked.toSet()) }
    for ((type, name) in if (all.size > 1) kinds else Puzzles.names) {
        val spec = all.firstOrNull { Puzzles.type(it) == type }
        val place = if (spec != null && all.size > 1) "${all.indexOf(spec) + 1}. " else ""
        check(place + name, spec != null) { on ->
            if (!on && spec != null) keep(spec, lines)
            val (first, texts) = if (on) start(type) else "" to emptyList()
            // The codes there are now; one added later for another alarm does not count here.
            val new = if (type == Puzzles.SCAN && on && Codes.of(Codes.all(act), first).isEmpty())
                Puzzles.scanSpec(Codes.all(act).map { it.id }, Puzzles.wait(first), Puzzles.backup(first)) else first
            val ticked = Puzzles.toggle(current, type, on).let { if (on) Puzzles.replace(it, new) else it }
            set(ticked, if (on && type == Puzzles.TYPE && lines.isEmpty()) texts else lines)
        }
        if (spec == null && template) expander("spare:$type", "$name settings", "", open, redraw) {
            val (was, texts) = start(type)
            fun put(new: String, l: List<String> = texts) {
                keep(new, l)
                redraw()
            }
            when (type) {
                Puzzles.TYPE -> typeOptions(was, texts, open, redraw, ::put)
                Puzzles.SCAN -> scanOptions(was, redraw) { put(it) }
                else -> options(was) { put(it) }
            }
        }
        if (spec != null) innerCard {
            when (type) {
                Puzzles.TYPE -> typeOptions(spec, lines, open, redraw, ::change)
                Puzzles.SCAN -> scanOptions(spec, redraw) { change(it) }
                else -> options(spec) { change(it) }
            }
            wideButton(R.drawable.ic_play, "Test", "Test $name") { tryPuzzle(listOf(spec), lines) }
        }
    }
    // Reminders attached before they became a puzzle are still read first.
    if (lines.isNotEmpty() && !Puzzles.has(current, Puzzles.TYPE))
        wideButton(R.drawable.ic_trash, "${lines.size} reminders", "Remove the ${lines.size} reminders") { set(current, emptyList()) }
    if (all.size > 1) wideButton(R.drawable.ic_play, "Test all ${all.size}") { tryPuzzle(all, lines) }
    if (all.isNotEmpty()) switch("Quiet while I touch the screen", quiet) {
        onQuiet(it)
        redraw()
    }
    if (length) quietTimes(redraw)
}

/** How long a touch keeps it quiet, the same for every alarm. Five quick buttons: a tap loads one, a double tap changes it. */
private fun Ui.quietTimes(redraw: () -> Unit) {
    val prefs = Prefs(act)
    val times = prefs.quietButtons
    val shown = text("", Theme.text, 16f)
    val r = hrow(6)
    val buttons = times.map { n ->
        val b = plainButton("$n s", false)
        b.setPadding(0, 0, 0, 0)
        b.minWidth = 0
        b.minimumWidth = 0
        r.addView(b, android.widget.LinearLayout.LayoutParams(0, dp(56), 1f).also {
            it.marginStart = dp(3)
            it.marginEnd = dp(3)
        })
        b
    }
    val taps = ArrayList<TwoTaps>()
    fun paint() {
        shown.text = "A touch keeps it quiet for ${prefs.quietSeconds} seconds"
        buttons.forEachIndexed { i, b ->
            val on = times[i] == prefs.quietSeconds
            val fill = if (on) Theme.accent else Theme.buttonFill(back)
            b.background = outlined(fill, 16, style = Hex.POINTED)
            b.setTextColor(if (on) Theme.onAccent else Theme.ink(fill))
        }
        for (t in taps) t.show()
    }
    paint()
    buttons.forEachIndexed { i, b ->
        taps.add(TwoTaps(b, {
            prefs.quietSeconds = times[i]
            paint()
        }) {
            askNumber("Quiet for (seconds)", times[i], 5, 120) { n ->
                prefs.quietButtons = times.mapIndexed { j, x -> if (i == j) n else x }
                prefs.quietSeconds = n
                redraw()
            }
        })
    }
}

/** Difficulty and length of the ones that need nothing else. Also used for the backup of the scanning puzzle. */
private fun Ui.options(spec: String, set: (String) -> Unit) {
    val type = Puzzles.type(spec)
    val level = Puzzles.level(spec)
    val times = Puzzles.repeats(spec)
    label(if (type == Puzzles.SHAKE) "HOW HARD TO SHAKE" else "DIFFICULTY")
    chips(Puzzles.levels, level) { set(Puzzles.with(spec, level = it)) }
    if (type == Puzzles.SHAKE) {
        setting("Number of shakes", Puzzles.shakes(spec).toString()) {
            askNumber("Number of shakes", Puzzles.shakes(spec), 5, Puzzles.MOST_SHAKES, listOf(20, 30, 50, 100, 200)) { set(Puzzles.shakeSpec(level, it)) }
        }
        return
    }
    if (type == Puzzles.MATH) {
        label("TYPE OF MATH")
        chips(Puzzles.kinds, Puzzles.kind(spec)) { set(Puzzles.mathSpec(level, it, times)) }
        note("For example: " + Puzzles.math(spec).text)
    }
    stepper("Times to solve it", times, 1, Puzzles.MOST_REPEATS) { set(Puzzles.with(spec, repeats = it)) }
}

private fun Ui.typeOptions(spec: String, lines: List<String>, open: MutableSet<String>, redraw: () -> Unit, set: (String, List<String>) -> Unit) {
    // Typing all is the same as every one ticked.
    val typesAll = Puzzles.mode(spec) == Puzzles.ALL
    val mode = if (typesAll) Puzzles.PICK else Puzzles.mode(spec)
    val percent = Puzzles.mistakes(spec)
    val times = Puzzles.repeats(spec)
    val many = Puzzles.many(spec)
    val every = lines.map(Puzzles::mark).toSet()
    val picks = if (typesAll) every else Puzzles.picks(spec)
    val speed = Puzzles.speed(spec)
    val skip = Puzzles.skipped(spec)
    fun made(
        mode: String = Puzzles.mode(spec), percent: Int = Puzzles.mistakes(spec), picks: Set<String> = Puzzles.picks(spec), many: Int = Puzzles.many(spec),
        speed: Int = Puzzles.speed(spec), skip: Set<String> = Puzzles.skipped(spec),
        size: Int = Puzzles.size(spec), cut: Boolean = Puzzles.cuts(spec)
    ) = Puzzles.typeSpec(mode, percent, times, picks, many, speed, skip, size, cut)
    /** The ticks for [texts]; all of them, or none there to tick yet, is typing all. */
    fun ticked(new: Set<String>, texts: List<String> = lines) = texts.map(Puzzles::mark).toSet().let { all ->
        if (new.containsAll(all)) made(Puzzles.ALL, picks = emptySet()) else made(Puzzles.PICK, picks = new intersect all)
    }
    label("HOW YOU READ THEM")
    chips(listOf(Puzzles.PICK to "Type the ticked ones", Puzzles.ONE to "Type $many random", Puzzles.FOLLOW to "Follow with finger"), mode) {
        // The ticks start with every reminder ticked.
        set(if (it == Puzzles.PICK) ticked(picks.ifEmpty { every }) else made(it, picks = picks), lines)
    }
    if (mode == Puzzles.ONE) setting("How many random ones", many.toString()) {
        val most = (if (lines.isEmpty()) Reminders.all(act).size else lines.size).coerceIn(1, Puzzles.MOST_RANDOM)
        askNumber("How many random ones", many, 1, most) { set(made(many = it), lines) }
    }
    if (mode != Puzzles.FOLLOW) setting("Spelling mistakes allowed", "$percent%") {
        askNumber("Spelling mistakes allowed", percent, 0, Puzzles.MOST_MISTAKES, show = { "$it%" }) { set(made(percent = it), lines) }
    }
    if (mode != Puzzles.ONE) setting("Fastest reading speed", "$speed words/min") {
        askNumber("Fastest reading speed (words a minute)", speed, Puzzles.SLOWEST_READING, Puzzles.FASTEST_READING, listOf(60, 120, 180, 240)) { set(made(speed = it), lines) }
    }
    val size = Puzzles.size(spec)
    setting("Text size", "$size") { askSize(size, lines.firstOrNull() ?: "Take out the trash") { set(made(size = it), lines) } }
    fun add(l: String) {
        val all = Reminders.mergeLines(lines, listOf(l))
        set(if (mode == Puzzles.PICK) ticked(picks + Puzzles.mark(l), all) else spec, all)
    }
    val none = lines.isNotEmpty() && picks.none { it in every }
    // What this alarm asks for stands on a card of its own.
    innerCard(wide = true) {
        label("IN THIS ALARM" + when {
            lines.isEmpty() || mode == Puzzles.ONE -> ""
            mode == Puzzles.FOLLOW -> if (every.all { it in skip }) " (NONE TICKED: ALL ARE FOLLOWED)" else " (TICKED ONES ARE FOLLOWED)"
            none -> " (NONE TICKED: FOLLOW WITH FINGER)"
            else -> " (TICKED ONES ARE TYPED)"
        })
        val top = LinearLayout(act)
        top.gravity = Gravity.CENTER_VERTICAL
        fun small(name: String, run: () -> Unit) = plainButton(name, false).also { b ->
            b.textSize = 12f
            b.minHeight = dp(32)
            b.minimumHeight = dp(32)
            b.minWidth = 0
            b.minimumWidth = 0
            b.setPadding(dp(16), dp(2), dp(16), dp(2))
            b.setOnClickListener { run() }
            top.addView(b, LinearLayout.LayoutParams(-2, dp(32)).also { if (top.childCount > 0) it.marginStart = dp(8) })
        }
        if (mode != Puzzles.ONE && lines.isNotEmpty()) {
            val all = if (mode == Puzzles.PICK) picks.containsAll(every) else every.none { it in skip }
            small(if (all) "Unselect all" else "Select all") {
                if (mode == Puzzles.PICK) set(ticked(if (all) emptySet() else every), lines) else set(made(skip = if (all) skip + every else skip - every), lines)
            }
        }
        val cut = Puzzles.cuts(spec)
        small("Skip after -") { set(made(cut = !cut), lines) }.also { b ->
            val fill = Theme.buttonFill(back)
            val mark = Tick(cut, if (cut) Theme.accent else Theme.bg, Theme.fineLine, Theme.onAccent, dp(18))
            mark.setBounds(0, 0, dp(18), dp(18))
            b.setCompoundDrawablesRelative(mark, null, null, null)
            b.compoundDrawablePadding = dp(6)
            b.setTextColor(Theme.ink(fill))
            b.contentDescription = "Skip what comes after a dash, " + if (cut) "on" else "off"
        }
        box.addView(top, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(4) })
        if (lines.isEmpty()) text("None yet, so it asks a random saved one", Theme.dim, 14f)
        val many = shownOf("alarm", lines.size, open)
        dragList(lines.take(many), { set(spec, it + lines.drop(many)) }, slim = true) { l, r ->
            val name = LinearLayout(act)
            name.orientation = LinearLayout.VERTICAL
            if (mode == Puzzles.PICK) Ui(act, name, back).check(Rich.clean(l), Puzzles.mark(l) in picks, slim = true) { on ->
                set(ticked(if (on) picks + Puzzles.mark(l) else picks - Puzzles.mark(l)), lines)
            }.styled(l) else if (mode == Puzzles.FOLLOW) Ui(act, name, back).check(Rich.clean(l), Puzzles.mark(l) !in skip, slim = true) { on ->
                set(made(skip = if (on) skip - Puzzles.mark(l) else skip + Puzzles.mark(l)), lines)
            }.styled(l) else name.addView(label2(Rich.clean(l), 15f).also {
                it.text = Rich.dotted(l, dp(8), Theme.dim)
                it.minHeight = dp(36)
                it.gravity = Gravity.CENTER_VERTICAL
                it.setPadding(dp(10), dp(4), dp(8), dp(4))
                it.background = frame(8)
            }, LinearLayout.LayoutParams(-1, -2))
            r.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(iconButton(R.drawable.ic_trash, "Remove " + Rich.clean(l), Theme.dim, size = 36) { set(if (mode == Puzzles.PICK) ticked(picks - Puzzles.mark(l), lines - l) else spec, lines - l) },
                LinearLayout.LayoutParams(dp(34), dp(36)).also { it.marginStart = dp(4) })
        }
        showMore("alarm", lines.size, open, redraw)
    }
    val input = field(draft, "Type a reminder", rich = true)
    input.addTextChangedListener(afterRich { draft = it })
    input.textSize = size.toFloat()
    row(
        "Add to alarm" to {
            val l = draft.trim()
            if (Puzzles.normalize(l).isNotEmpty()) {
                draft = ""
                add(l)
            }
        }
    )
    // Everything about the ones he keeps for any alarm is in here.
    expander("savedReminders", "Reminders", "${Reminders.all(act).size}", open, redraw, plain = true, wide = true) {
        val new = field(draftSaved, "Type one to save", rich = true)
        new.addTextChangedListener(afterRich { draftSaved = it })
        row(
            "Save for later" to {
                val l = draftSaved.trim()
                if (Puzzles.normalize(l).isNotEmpty()) {
                    val old = Reminders.all(act)
                    val now = Reminders.mergeSaved(old, listOf(l))
                    Reminders.save(act, now)
                    draftSaved = ""
                    (act as? MainActivity)?.toast(if (now.size > old.size) "Saved" else "Already saved")
                    redraw()
                }
            }
        )
        pasteList(later = { pasted ->
            val old = Reminders.all(act)
            val now = Reminders.mergeSaved(old, pasted)
            Reminders.save(act, now)
            val more = now.size - old.size
            (act as? MainActivity)?.toast("$more saved" + if (more < pasted.size) ", ${pasted.size - more} already there" else "")
            redraw()
        }) { pasted ->
            val all = Reminders.mergeLines(lines, pasted)
            set(if (mode == Puzzles.PICK) ticked(picks + pasted.map(Puzzles::mark), all) else spec, all)
        }
        savedReminders(open, redraw, onTap = {
            input.setText(Rich.show(it.text))
            input.setSelection(input.text.length)
        }) {
            draft = ""
            if (it.text in lines || Reminders.mergeLines(lines, listOf(it.text)) == lines) {
                input.setText("")
                (act as? MainActivity)?.toast("Already in this alarm")
            } else add(it.text)
        }
    }
    stepper("Times to solve it", times, 1, Puzzles.MOST_REPEATS) { set(Puzzles.with(spec, repeats = it), lines) }
}

private fun Ui.scanOptions(spec: String, redraw: () -> Unit, set: (String) -> Unit) {
    val saved = Codes.all(act)
    val ticked = Codes.of(saved, spec).map { it.id }
    val wait = Puzzles.wait(spec)
    val backup = Puzzles.backup(spec)
    if (saved.isNotEmpty()) label("ANY TICKED CODE TURNS IT OFF")
    for (c in saved) {
        val r = hrow(2)
        val name = LinearLayout(act)
        name.orientation = LinearLayout.VERTICAL
        Ui(act, name, back).check(c.name, c.id in ticked) { on ->
            val now = saved.map { it.id }.filter { if (it == c.id) on else it in ticked }
            if (now.isEmpty()) {
                (act as? MainActivity)?.toast("Tick at least one code")
                redraw()
            } else set(Puzzles.scanSpec(now, wait, backup))
        }
        r.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        fun icon(res: Int, what: String, told: String = "", run: () -> Unit) = r.addView(iconButton(res, what + c.name, told = told, onClick = run),
            LinearLayout.LayoutParams(dp(44), dp(44)).also { it.marginStart = dp(4); it.topMargin = dp(3) })
        icon(R.drawable.ic_edit, "Rename ") {
            askText("Name", c.name) { new ->
                if (new.isNotBlank()) Codes.save(act, Codes.all(act).map { if (it.id == c.id) it.copy(name = new.trim()) else it })
                redraw()
            }
        }
        icon(R.drawable.ic_trash, "Delete ", "It goes from every alarm that uses it") {
            Codes.save(act, Codes.all(act).filter { it.id != c.id })
            redraw()
        }
    }
    wideButton(R.drawable.ic_add, "Add a code") {
        newCode { set(Puzzles.scanSpec((ticked + it.id).distinct(), wait, backup)) }
    }
    label("BACKUP PUZZLE IF YOU CAN'T SCAN")
    chips(Puzzles.names.filter { it.first in Puzzles.backups }, Puzzles.type(backup)) {
        if (it != Puzzles.type(backup)) set(Puzzles.scanSpec(Puzzles.codes(spec), wait, if (it == Puzzles.MEMORY) Puzzles.BACKUP else it))
    }
    options(backup) { set(Puzzles.scanSpec(Puzzles.codes(spec), wait, it)) }
    stepper("\"Can't scan\" shows after (min)", wait, 1, Puzzles.MOST_WAIT) { set(Puzzles.scanSpec(Puzzles.codes(spec), it, backup)) }
}

/** Scans a code, asks for its name and saves it. */
private fun Ui.newCode(done: (Code) -> Unit) {
    val app = act as? MainActivity ?: return
    app.withCamera {
        var view: ScanView? = null
        sheet("Scan the code to save") { d, _ ->
            var found = false
            val v = ScanView(act, { act.resources.displayMetrics.heightPixels * 55 / 100 }, { value ->
                if (!found) {
                    found = true
                    view?.end()
                    d.dismiss()
                    val old = Codes.all(act).firstOrNull { Codes.same(it.value, value) }
                    if (old != null) {
                        app.toast("Already saved as " + old.name)
                        done(old)
                    } else askText("Name, like \"Toothpaste\"", "") { name ->
                        val all = Codes.all(act)
                        val new = Code(Codes.newId(), name.trim().ifEmpty { "Code ${all.size + 1}" }, value)
                        Codes.save(act, all + new)
                        done(new)
                    }
                }
            }) { app.toast("The camera does not work right now") }
            view = v
            val edge = scanFrame(this)
            edge.addView(v)
            box.addView(edge, LinearLayout.LayoutParams(-2, -2).also { it.gravity = Gravity.CENTER_HORIZONTAL; it.topMargin = dp(10) })
            lightButton(this, v)
            closeButton(d)
        }.setOnDismissListener { view?.end() }
    }
}

/** The puzzles as the alarm will show them, without anything ringing. */
private fun Ui.tryPuzzle(specs: List<String>, lines: List<String>) {
    var views: PuzzleViews? = null
    var at = 0
    sheet("Try it") { d, redraw ->
        views?.stop()
        if (specs.size > 1) label("PUZZLE ${at + 1} OF ${specs.size}").gravity = Gravity.CENTER
        val holder = LinearLayout(act)
        holder.orientation = LinearLayout.VERTICAL
        box.addView(holder, LinearLayout.LayoutParams(-1, -2))
        views = PuzzleViews(act, holder, Theme.surface) {
            if (at < specs.size - 1) {
                at++
                redraw()
            } else {
                d.dismiss()
                (act as? MainActivity)?.toast("Solved. This would turn the alarm off.")
            }
        }.also {
            if (at < specs.size - 1) it.lastLabel = "Next"
            it.show(specs[at], lines)
        }
        closeButton(d, "Close")
    }.setOnDismissListener { views?.stop() }
}

/** Many reminders from one pasted text. What was copied last is already in the box. */
fun Ui.pasteList(later: (List<String>) -> Unit, done: (List<String>) -> Unit) = wideButton(R.drawable.ic_copy, "Paste a list") {
    val clip = Rich.clipboard(act, outline = true)
    sheet("Paste a list") { d, _ ->
        var out = 0
        // The box shows the reminders themselves, so he sees what comes in.
        fun list(copied: String): String {
            val t = Rich.fromSigns(copied)
            out = Reminders.leftOut(t)
            return Reminders.spaced(Reminders.fromText(t))
        }
        val input = field(clip?.let(::list) ?: "", "One reminder on each line", lines = true, rich = true)
        (input as? RichText)?.listed = ::list
        input.minLines = 4
        input.maxLines = 10
        val count = text("", Theme.text, 15f, true)
        count.gravity = Gravity.CENTER
        var found = emptyList<String>()
        lateinit var both: List<android.widget.Button>
        fun read() {
            // A keyboard's own paste may leave signs like **bold**.
            found = Reminders.fromText(Rich.fromSigns(Rich.of(input.text)))
            count.text = (if (found.size == 1) "1 reminder" else "${found.size} reminders") + when (out) {
                0 -> ""
                1 -> ", 1 heading left out"
                else -> ", $out headings and titles left out"
            }
            for (b in both) usable(b, found.isNotEmpty())
        }
        both = listOf("Add to alarm" to done, "Save for later" to later).map { (name, run) ->
            button(name, run === done) {
                read()
                if (found.isNotEmpty()) {
                    d.dismiss()
                    run(found)
                }
            }
        }
        // A whole page is long: it is read again once he stops typing.
        val again = Runnable { read() }
        input.addTextChangedListener(afterRich {
            input.removeCallbacks(again)
            input.postDelayed(again, 250)
        })
        read()
        wideButton(R.drawable.ic_close, "Cancel") { d.dismiss() }
    }
}

/** The words of a reminder grow and shrink under his finger. */
private fun Ui.askSize(now: Int, words: String, onOk: (Int) -> Unit) = sheet("Text size") { d, _ ->
    var size = now
    lateinit var shown: android.widget.TextView
    innerCard {
        shown = text(Rich.clean(words), Theme.text, now.toFloat())
        shown.styled(words)
    }
    slider("Text size", now, Notes.SMALLEST, Notes.LARGEST, {}, "") {
        size = it
        shown.textSize = it.toFloat()
    }
    buttonsUnder(d, "Save") { onOk(size) }
}

/** One saved reminder: its words, its star, or away with it. */
private fun Ui.editSaved(item: Reminder, redraw: () -> Unit) = sheet("Reminder") { d, _ ->
    val words = field(item.text, lines = true, rich = true)
    var star = item.star
    check("Star (stays at the top)", star) { star = it }
    fun keep(list: List<Reminder>) {
        d.dismiss()
        Reminders.save(act, list)
        redraw()
    }
    pictureRow(
        Choice(R.drawable.ic_close, "", "Cancel") { d.dismiss() },
        Choice(R.drawable.ic_trash, "", "Delete reminder", told = "It goes from your saved list") { keep(Reminders.all(act).filter { it.id != item.id }) },
        Choice(0, "Save", main = true) {
            val new = Rich.of(words.text).trim()
            keep(Reminders.all(act).map { if (it.id == item.id) it.copy(text = new.ifEmpty { it.text }, star = star) else it })
        }, high = 56
    )
}

/**
 * The saved reminders, starred first; each part can be dragged into order. One tap puts the words in the box, a second one
 * adds them to the alarm. The words get the room; star and trash can are behind the pencil.
 */
private fun Ui.savedReminders(open: MutableSet<String>, redraw: () -> Unit, onTap: (Reminder) -> Unit, onAdd: (Reminder) -> Unit) {
    val all = Reminders.all(act)
    if (all.isEmpty()) {
        note("None yet")
        return
    }
    val (starred, others) = all.partition { it.star }
    fun Ui.part(list: List<Reminder>, whole: (List<Reminder>) -> List<Reminder>) =
        dragList(list, { Reminders.save(act, whole(it)); redraw() }, slim = true) { item, r ->
            val words = label2(Rich.clean(item.text), 15f)
            if (item.star) {
                words.styled(item.text)
                val star = act.getDrawable(R.drawable.ic_star)!!.mutate()
                star.setTint(Theme.fit(Theme.accent, Theme.buttonFill(back)))
                star.setBounds(0, 0, dp(16), dp(16))
                words.setCompoundDrawablesRelative(star, null, null, null)
                words.compoundDrawablePadding = dp(6)
            } else words.text = Rich.dotted(item.text, dp(8), Theme.dim)
            words.minHeight = dp(36)
            words.gravity = Gravity.CENTER_VERTICAL
            words.setPadding(dp(10), dp(5), dp(10), dp(5))
            words.background = pressable(frame(8), Theme.ink(back))
            TwoTaps(words, { onTap(item) }) { onAdd(item) }
            r.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(iconButton(R.drawable.ic_edit, "Change " + Rich.clean(item.text), Theme.dim, size = 36) { editSaved(item, redraw) }, LinearLayout.LayoutParams(dp(34), dp(36)).also { it.marginStart = dp(4) })
        }
    space(4)
    if (starred.isNotEmpty()) part(starred) { it + others }
    val many = shownOf("saved", others.size, open)
    if (others.isNotEmpty()) part(others.take(many)) { starred + it + others.drop(many) }
    showMore("saved", others.size, open, redraw)
}

/** A list of hundreds is drawn [PAGE] at a time, so the page stays quick. */
private const val PAGE = 40

private fun shownOf(name: String, all: Int, open: Set<String>) = minOf(all, PAGE * (1 + open.count { it.startsWith("more:$name:") }))

private fun Ui.showMore(name: String, all: Int, open: MutableSet<String>, redraw: () -> Unit) {
    val left = all - shownOf(name, all, open)
    if (left > 0) plainButton("Show ${minOf(left, PAGE)} more of $left", false).also { b ->
        b.setOnClickListener {
            open.add("more:$name:" + open.count { it.startsWith("more:$name:") })
            redraw()
        }
        box.addView(b, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = dp(6) })
    }
}

/** Shows [s] with its bold, italics and underlining, if it has any. */
fun android.widget.TextView.styled(s: String) {
    if (Rich.has(s)) text = Rich.show(s)
}
