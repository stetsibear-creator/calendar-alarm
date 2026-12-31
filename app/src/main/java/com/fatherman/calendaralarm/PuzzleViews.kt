package com.fatherman.calendaralarm

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Builds one puzzle into [box] and calls [solved] once it is done. */
class PuzzleViews(
    private val act: Activity, private val box: LinearLayout,
    private val back: Int = Theme.bg, private val solved: () -> Unit
) {
    private val ui = Ui(act, box, back)
    /** How long a finished line stays before the next one starts. */
    private val ONWARD = 500L
    private val handler = Handler(Looper.getMainLooper())

    /** Lets go of the camera or the motion sensor. */
    private var release: (() -> Unit)? = null

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        release?.invoke()
        release = null
        card = null
    }

    /** Which ringing this is, so leaving the screen does not start the wait for "Can't scan" again. */
    var ringing = ""

    private companion object {
        var waitingFor = ""
        var waitingSince = 0L
    }

    /** Where the typing puzzle's finishing button lives, when the screen has its own place for it. */
    var gate: ((label: String, ready: Boolean, onTap: () -> Unit) -> Unit)? = null
    /** What that button says on the last line. */
    var lastLabel = "Dismiss"

    /** [spec] is the puzzle with its settings; [lines] are the reminders for the typing one. */
    fun show(spec: String, lines: List<String> = emptyList()) {
        stop()
        box.removeAllViews()
        when (Puzzles.type(spec)) {
            Puzzles.MEMORY -> memory(spec)
            Puzzles.TILES -> tiles(spec)
            Puzzles.TYPE -> typing(spec, lines)
            Puzzles.SHAKE -> shake(spec)
            Puzzles.SCAN -> scan(spec)
            else -> math(spec)
        }
    }

    private val GAP = ui.dp(2)

    /** The puzzle's heading, on a small plate so it never lies on the background. */
    private fun title(s: String): TextView = Ui(act, box, Theme.surface).text(s, Theme.text, 22f, true).also {
        it.gravity = Gravity.CENTER
        it.background = ui.outlined(Theme.surface, 18, fine = false)
        it.setPadding(ui.dp(18), ui.dp(8), ui.dp(18), ui.dp(10))
        it.layoutParams = LinearLayout.LayoutParams(-2, -2).also { p ->
            p.gravity = Gravity.CENTER_HORIZONTAL
            p.bottomMargin = ui.dp(4)
        }
    }

    /** The height of all the room there is for [box], when the screen gives the puzzle everything it has left. */
    var room: (() -> Int)? = null

    /** What the other parts of the puzzle leave of the height for [v]. */
    private fun most(v: View): Int {
        val screen = act.resources.displayMetrics.heightPixels
        val all = room?.invoke() ?: return screen * 50 / 100
        var left = all - box.paddingTop - box.paddingBottom
        for (i in 0 until box.childCount) {
            val c = box.getChildAt(i)
            if (c.visibility == View.GONE) continue
            val lp = c.layoutParams as LinearLayout.LayoutParams
            left -= lp.topMargin + lp.bottomMargin
            if (c === v) continue
            // The ones below it have not been measured yet.
            if (c.measuredHeight == 0) c.measure(
                View.MeasureSpec.makeMeasureSpec(act.resources.displayMetrics.widthPixels - box.paddingLeft - box.paddingRight, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            left -= c.measuredHeight
        }
        return left.coerceAtLeast(screen * 30 / 100)
    }

    /** Puts a board or a grid in the middle; with the screen to itself it goes nearly to the edges. */
    private fun place(v: View, width: Int) {
        val lp = LinearLayout.LayoutParams(width, -2)
        lp.gravity = Gravity.CENTER_HORIZONTAL
        lp.topMargin = ui.dp(8)
        lp.bottomMargin = ui.dp(4)
        if (room != null) {
            box.clipToPadding = false
            lp.marginStart = -ui.dp(12)
            lp.marginEnd = -ui.dp(12)
        }
        box.addView(v, lp)
    }

    private fun grid(columns: Int, square: Boolean): KeyGrid {
        val g = KeyGrid(act, columns, GAP, square, ::most)
        g.background = ui.outlined(Theme.surface, 28, fine = false)
        g.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
        place(g, -2)
        return g
    }

    private fun cellShape(color: Int, style: Int) =
        ui.rounded(color, 18, style).apply { setStroke(ui.dp(3), Theme.blend(Theme.ink(color), color, 0.55f)) }

    private fun square(g: KeyGrid, text: String, style: Int = Hex.REGULAR): Button {
        val b = ui.plainButton(text, false)
        b.background = pressable(cellShape(Theme.raised, style), Theme.ink(Theme.raised))
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        b.setPadding(0, 0, 0, 0)
        g.addView(b)
        return b
    }

    /** Shapes that touch, together making one big shape of the kind he picked. */
    private fun board(size: Int): TileBoard {
        val b = TileBoard(act, Theme.shape, Shapes.board(Theme.shape, size), Shapes.wave(Theme.shape), ::most)
        place(b, -1)
        return b
    }

    private fun math(spec: String) {
        val total = Puzzles.repeats(spec)
        var done = 0
        var q = Puzzles.math(spec)
        var typed = ""
        val head = title("")
        val panel = LinearLayout(act)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = ui.outlined(Theme.surface, 28, fine = false)
        panel.setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
        box.addView(panel, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(6) })
        val inside = Ui(act, panel, Theme.surface)
        val question = inside.text("", Theme.text, 42f, true)
        question.gravity = Gravity.CENTER
        val answer = inside.text("", Theme.accent, 34f, true)
        answer.gravity = Gravity.CENTER
        var missed = false
        fun draw() {
            head.text = if (missed) "Wrong, new one" else "Math ${done + 1} of $total"
            question.text = q.text + " = ?"
            answer.text = typed.ifEmpty { "_" }
        }
        val g = grid(3, false)
        for (key in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL", "0", "OK")) {
            val b = square(g, key, Hex.POINTED)
            // Backspace and the check mark, as on a number pad.
            if (key == "DEL" || key == "OK") {
                val picture = if (key == "DEL") R.drawable.ic_backspace else R.drawable.ic_check
                b.text = ui.pictured(picture, "", Theme.ink(Theme.raised), 34)
                b.contentDescription = if (key == "DEL") "Delete last digit" else "Check answer"
            }
            b.setOnClickListener {
                when (key) {
                    "DEL" -> typed = typed.dropLast(1)
                    "OK" -> {
                        missed = typed.toIntOrNull() != q.answer
                        if (!missed) done++
                        typed = ""
                        q = Puzzles.math(spec)
                        if (done == total) {
                            solved()
                            return@setOnClickListener
                        }
                    }
                    else -> {
                        missed = false
                        if (typed.length < 5) typed += key
                    }
                }
                draw()
            }
        }
        draw()
    }

    private fun memory(spec: String) {
        val total = Puzzles.repeats(spec)
        val board = Puzzles.memory(spec)
        val head = title("")
        val cells = board(board.side - 3).tiles
        val count = cells.size
        fun fresh() = Puzzles.pattern(size = board.squares, cells = count)
        var round = 1
        var target = fresh()
        val picked = HashSet<Int>()
        var showing = true
        fun paint() {
            cells.forEachIndexed { i, b ->
                val lit = if (showing) i in target else i in picked
                b.fill = if (lit) Theme.accent else Theme.raised
                b.contentDescription = if (lit) "lit $i" else "square $i"
            }
        }
        fun startRound(note: String) {
            target = fresh()
            picked.clear()
            showing = true
            head.text = note + "Round $round of $total\nRemember these"
            paint()
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                showing = false
                head.text = "Round $round of $total\nTap those ${target.size}"
                paint()
            }, board.showMs)
        }
        cells.forEachIndexed { i, b ->
            b.setOnClickListener {
                if (showing) return@setOnClickListener
                if (i !in target) {
                    startRound("Wrong. ")
                    return@setOnClickListener
                }
                picked.add(i)
                paint()
                if (picked.size == target.size) {
                    if (round == total) solved() else {
                        round++
                        startRound("")
                    }
                }
            }
        }
        startRound("")
    }

    private fun tiles(spec: String) {
        val total = Puzzles.repeats(spec)
        fun mixed() = Puzzles.shuffled(moves = Puzzles.mixing(spec))
        var round = 1
        var board = mixed()
        var done = false
        val head = title("")
        fun name() {
            head.text = (if (total > 1) "Round $round of $total\n" else "") + if (Theme.shape == Shapes.DIAMOND) "1 at top, gap at bottom" else "Put 1 to 8 in order, gap last"
        }
        name()
        // Shapes that sit in straight rows can touch; the others keep their corners on squares that do.
        val joined = Theme.shape in listOf(Shapes.SQUARE, Shapes.WAVY, Shapes.DIAMOND)
        val tiles = if (joined) board(0).tiles else emptyList()
        val cells = tiles.ifEmpty {
            val g = grid(3, true)
            (0 until 9).map { square(g, "", Hex.CUT) }
        }
        fun paint() {
            cells.forEachIndexed { i, b ->
                val words = if (board[i] == 0) "" else board[i].toString()
                val color = if (board[i] == 0) Theme.bg else Theme.raised
                if (b is TileBoard.Tile) {
                    b.label = words
                    b.fill = color
                    b.contentDescription = words
                } else if (b is Button) {
                    b.text = words
                    b.background = cellShape(color, Hex.CUT)
                }
            }
        }
        cells.forEachIndexed { i, b ->
            b.setOnClickListener {
                if (done) return@setOnClickListener
                board = Puzzles.slide(board, i)
                paint()
                if (board == Puzzles.SOLVED) {
                    if (round == total) {
                        done = true
                        solved()
                    } else {
                        round++
                        board = mixed()
                        name()
                        paint()
                    }
                }
            }
        }
        paint()
        ui.wideButton(R.drawable.ic_shuffle, "Mix again") {
            board = mixed()
            paint()
        }
    }

    private fun shake(spec: String) {
        val sensors = act.getSystemService(android.hardware.SensorManager::class.java)
        val sensor = sensors?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) ?: return math(Puzzles.MATH)
        val total = Puzzles.shakes(spec)
        var done = 0
        title("Shake the phone")
        val count = Ui(act, box, Theme.surface).text("$total", Theme.accent, 110f, true)
        count.gravity = Gravity.CENTER
        count.background = ui.outlined(Theme.surface, 28, fine = false)
        count.setPadding(ui.dp(12), ui.dp(28), ui.dp(12), ui.dp(28))
        val shaking = Puzzles.Shaking(Puzzles.force(spec))
        val listener = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                if (done >= total || !shaking.add(e.values[0], e.values[1], e.values[2], e.timestamp / 1_000_000)) return
                done++
                count.text = "${total - done}"
                (act as? AlarmActivity)?.touched()
                if (done == total) {
                    stop()
                    solved()
                }
            }

            override fun onAccuracyChanged(s: android.hardware.Sensor?, accuracy: Int) {}
        }
        sensors.registerListener(listener, sensor, android.hardware.SensorManager.SENSOR_DELAY_GAME, handler)
        release = { sensors.unregisterListener(listener) }
    }

    private fun scan(spec: String) {
        val codes = Codes.of(Codes.all(act), spec)
        val names = codes.joinToString(" or ") { it.name }
        val ask = "Scan $names"
        val head = title(ask)
        var help: Button? = null
        var camera: ScanView? = null
        fun offer() {
            if (help != null) return
            help = ui.button("Can't scan") { unreachable(spec, names) }
            // It has to make room.
            camera?.requestLayout()
        }
        if (codes.isEmpty() || !Codes.allowed(act)) {
            head.text = if (codes.isEmpty()) "No code added" else "$ask\nCamera is off"
            return offer()
        }
        val key = "$ringing|$spec"
        val now = android.os.SystemClock.elapsedRealtime()
        if (ringing.isEmpty() || waitingFor != key) {
            waitingFor = key
            waitingSince = now
        }
        val wrong = Runnable { head.text = ask }
        var done = false
        val edge = scanFrame(ui)
        val v = ScanView(act, { most(edge) - 2 * edge.paddingTop }, { found ->
            if (!done) {
                if (codes.any { Codes.same(it.value, found) }) {
                    done = true
                    stop()
                    solved()
                } else {
                    head.text = "Wrong code"
                    handler.removeCallbacks(wrong)
                    handler.postDelayed(wrong, 1_500L)
                }
            }
        }) {
            head.text = "$ask\nCamera does not work"
            offer()
        }
        camera = v
        release = { v.end() }
        edge.addView(v)
        place(edge, -2)
        lightButton(ui, v)
        handler.postDelayed({ offer() }, (waitingSince + Puzzles.wait(spec) * 60_000L - now).coerceAtLeast(0L))
    }

    /** He has to say that he really can't get to it before the backup puzzle opens. */
    private fun unreachable(spec: String, names: String) {
        stop()
        box.removeAllViews()
        title(if (names.isEmpty()) "Use the backup puzzle?" else "Are you unable to reach $names?")
        ui.button("Yes, use the backup puzzle", true) { show(Puzzles.backup(spec)) }
        if (names.isNotEmpty()) ui.button("No, go back to scanning") { show(spec) }
    }

    private fun typing(spec: String, lines: List<String>) {
        // The keyboard may not be available before the first unlock after a restart.
        if (!Storage.isUnlocked(act) && (lines.isEmpty() || Puzzles.pieces(spec, lines).any { it.typed })) {
            if (lines.isEmpty()) return math(Puzzles.MATH)
            list(lines)
            ui.button("I read it", true) { solved() }
            return
        }
        // With nothing added to the alarm, saved ones are asked for: one, or as many random ones as he set.
        val from = lines.ifEmpty {
            Reminders.all(act).map { it.text }.ifEmpty { Puzzles.DEFAULT_SENTENCES }.shuffled().take(if (Puzzles.mode(spec) == Puzzles.ONE) Puzzles.many(spec) else 1)
        }
        val mode = Puzzles.mode(spec)
        val percent = Puzzles.mistakes(spec)
        val once = Puzzles.pieces(spec, from)
        if (once.isEmpty()) return math(Puzzles.MATH)
        val targets = (1..Puzzles.repeats(spec)).flatMap { if (mode == Puzzles.ONE) Puzzles.pieces(spec, from) else once }
        val asking = targets.indices.filter { targets[it].asks }
        var index = asking[0]
        var done = false
        var ready = false
        var own: Button? = null
        val head = title("")
        // Every reminder is on the card, whatever has to be done with it; the current one stands out.
        val card = Card()
        val cut = Puzzles.cuts(spec)
        card.fill(targets, Puzzles.size(spec), cut)
        var line = card.rows[0]
        val input = EditText(act)
        input.setTextColor(Theme.ink(Theme.field))
        input.setHintTextColor(Theme.fit(Theme.dim, Theme.field))
        input.background = ui.outlined(Theme.field, 16, true)
        input.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14))
        input.hint = "Type here"
        input.textSize = Puzzles.size(spec).toFloat()
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        // Long lines still wrap, but the Enter key is "Next" and not a new line.
        input.setHorizontallyScrolling(false)
        input.maxLines = Int.MAX_VALUE
        input.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_NEXT
        // No pasting the line in.
        input.isLongClickable = false
        input.setTextIsSelectable(false)
        input.customSelectionActionModeCallback = NoMenu
        input.customInsertionActionModeCallback = NoMenu
        box.addView(input, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(10) })
        // Only shown once there is a mistake to tell about.
        val status = Ui(act, box, Theme.surface).text("", Theme.dim, 15f, true)
        status.gravity = Gravity.CENTER
        status.background = ui.outlined(Theme.surface, 16, fine = false)
        status.setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8))

        var begin = {}
        fun advance() {
            if (!ready || done) return
            if (index == asking.last()) {
                done = true
                solved()
            } else {
                card.after(index)
                index = asking.first { it > index }
                begin()
            }
        }
        if (gate == null) own = ui.button(lastLabel, true) { advance() }
        // Enter does what "Next" does, once that can be tapped. Turning the alarm off stays with the button.
        input.setOnEditorActionListener { _, _, e ->
            if ((e == null || e.action == android.view.KeyEvent.ACTION_DOWN) && (index != asking.last() || lastLabel == "Next")) advance()
            true
        }

        // There is no "Next" button: a line that is done gives way to the next one by itself.
        val onward = Runnable { advance() }
        fun offer() {
            val label = if (index == asking.last()) lastLabel else "Next"
            handler.removeCallbacks(onward)
            if (label == "Next" && ready && !done) handler.postDelayed(onward, ONWARD)
            gate?.invoke(label, ready) { advance() }
            own?.let {
                it.text = label
                it.visibility = if (label == "Next") View.GONE else View.VISIBLE
                ui.usable(it, ready)
            }
        }

        fun heading(many: String, one: String) = if (asking.size > 1) "$many: ${asking.indexOf(index) + 1} of ${asking.size}" else one

        // ---------- followed with a finger ----------

        var follow = Puzzles.Follow("")
        var word = -1

        fun light() {
            val shown = SpannableString(quietly(targets[index].text, cut))
            if (follow.reached > 0) {
                val end = follow.words[follow.reached - 1].last + 1
                shown.setSpan(BackgroundColorSpan(Theme.accent), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                shown.setSpan(ForegroundColorSpan(Theme.onAccent), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            // The next word is underlined.
            follow.words.getOrNull(follow.reached)?.let { shown.setSpan(UnderlineSpan(), it.first, it.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            line.text = shown
            head.text = heading("Follow with your finger", "Follow with your finger")
            ready = follow.done
            offer()
        }

        fun tooFast(on: Boolean) {
            val want = if (on) View.VISIBLE else View.INVISIBLE
            if (status.visibility != want) status.visibility = want
            status.text = "Too fast, go back to the underlined word"
            status.setTextColor(Theme.fit(Theme.warn, Theme.surface))
        }

        // While the finger is down the light follows it at reading speed, also when it rests.
        val pace = object : Runnable {
            override fun run() {
                if (word < 0 || done || follow.done) return
                if (follow.on(word, android.os.SystemClock.uptimeMillis())) {
                    (act as? AlarmActivity)?.touched()
                    light()
                }
                tooFast(!follow.done && follow.ahead(word))
                handler.postDelayed(this, 30L)
            }
        }

        @Suppress("ClickableViewAccessibility")
        val finger = View.OnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                    // The page must not scroll away under the finger.
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    val before = word
                    word = follow.wordAt(line.getOffsetForPosition(e.x, e.y))
                    if (before < 0) {
                        handler.removeCallbacks(pace)
                        pace.run()
                    }
                }
                else -> {
                    word = -1
                    follow.rest()
                    tooFast(false)
                    // A long one: the next lines come into view.
                    val at = follow.words.getOrNull(follow.reached)
                    val l = line.layout
                    if (at != null && l != null) {
                        val row = l.getLineForOffset(at.first)
                        val top = l.getLineTop(row) + line.paddingTop
                        line.requestRectangleOnScreen(android.graphics.Rect(0, top, line.width, top + 4 * line.lineHeight))
                    }
                }
            }
            true
        }

        fun paint(typed: String) {
            val target = Rich.clean(targets[index].text).let { it.substring(0, Puzzles.until(it, cut)) }
            val p = Puzzles.progress(typed, target, percent)
            val places = Puzzles.plain(target).second
            val shown = SpannableString(quietly(targets[index].text, cut))
            var from0 = 0
            for (k in 0 until p.reached) {
                val end = places[k] + 1
                val wrong = k in p.wrong
                val color = if (wrong) Theme.alert else Theme.accent
                shown.setSpan(BackgroundColorSpan(color), from0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                shown.setSpan(ForegroundColorSpan(if (wrong) Theme.alertText else Theme.onAccent), from0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                from0 = end
            }
            // The next letter to type is underlined.
            places.getOrNull(p.reached)?.let { shown.setSpan(UnderlineSpan(), it, it + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            line.text = shown
            head.text = heading("Type it", "Type this")
            val over = p.mistakes > p.allowed
            status.visibility = if (p.mistakes == 0) android.view.View.GONE else android.view.View.VISIBLE
            status.text = "Mistakes: ${p.mistakes} of ${p.allowed} allowed"
            status.setTextColor(Theme.fit(if (over) Theme.warn else Theme.dim, Theme.surface))
            // As many letters as the line has, with no more mistakes than allowed.
            fun letters(t: String) = Puzzles.plain(t).first.count { it != ' ' }
            ready = p.done && letters(typed) >= letters(target)
            offer()
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                (act as? AlarmActivity)?.touched()
                val typed = s?.toString() ?: ""
                if (done || !targets[index].typed) return
                paint(typed)
            }
        })
        val keys = act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        begin = {
            val piece = targets[index]
            ready = false
            word = -1
            line = card.now(index, asking.filter { it >= index }, if (piece.typed) "type" else "follow")
            input.visibility = if (piece.typed) View.VISIBLE else View.GONE
            // Lines further apart, so the finger does not cover the next one.
            line.setLineSpacing(0f, if (piece.typed) 1f else 1.45f)
            line.setOnTouchListener(if (piece.typed) null else finger)
            if (piece.typed) {
                input.text.clear()
                paint("")
                input.requestFocus()
                if (index != asking[0]) keys.showSoftInput(input, 0)
            } else {
                keys.hideSoftInputFromWindow(box.windowToken, 0)
                follow = Puzzles.Follow(Rich.clean(piece.text).let { it.substring(0, Puzzles.until(it, cut)) }, Puzzles.speed(spec))
                tooFast(false)
                light()
            }
        }
        begin()
    }

    /** The words with their styles; with [cut], what comes after a dash is faded, because nothing has to be done with it. */
    private fun quietly(line: String, cut: Boolean): CharSequence {
        val words = Rich.clean(line)
        val from = Puzzles.until(words, cut)
        if (from >= words.length) return Rich.show(line)
        return SpannableString(Rich.show(line)).also { it.setSpan(ForegroundColorSpan(Theme.fit(Theme.dim, Theme.surface)), from, words.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** The panel the notes of a ringing alarm are on. */
    private fun panel() = ui.rounded(Theme.surface, 20).apply { setStroke(ui.dp(3), Theme.thickLine) }

    private var card: Card? = null

    /** Before each layout: the card finds its height anew. False without one. */
    fun anew(): Boolean {
        val c = card ?: return false
        c.frame.forceLayout()
        c.scroll.forceLayout()
        return true
    }

    /** All reminders one under the other: as tall as there is room for without the page scrolling, past that it scrolls inside itself. */
    private inner class Card {
        val rows = ArrayList<TextView>()
        private val column = LinearLayout(act)
        private var at = 0
        private var ahead = emptyList<Int>()

        val scroll = object : android.widget.ScrollView(act) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(tallest(), View.MeasureSpec.AT_MOST))

            override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean {
                // The page under it stays where it is.
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN && (canScrollVertically(1) || canScrollVertically(-1))) parent.requestDisallowInterceptTouchEvent(true)
                return super.onInterceptTouchEvent(e)
            }

            override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
                super.onSizeChanged(w, h, ow, oh)
                // The keyboard came up: what he sees of the current one stays in view.
                val row = rows.getOrNull(at) ?: return
                if (oh in (h + 1)..Int.MAX_VALUE && row.top < scrollY + oh && row.bottom > scrollY + h) post { scrollTo(0, minOf(row.top, row.bottom - height)) }
            }
        }
        val frame = android.widget.FrameLayout(act)
        /** Shown while something to type or follow lies under what can be seen; a tap goes there. */
        private val more = TextView(act)

        private fun tallest(): Int {
            val screen = act.resources.displayMetrics.heightPixels
            val all = room?.invoke() ?: return screen * 35 / 100
            var left = all - box.paddingTop - box.paddingBottom - frame.paddingTop - frame.paddingBottom
            for (i in 0 until box.childCount) {
                val c = box.getChildAt(i)
                if (c.visibility == View.GONE) continue
                val lp = c.layoutParams as LinearLayout.LayoutParams
                left -= lp.topMargin + lp.bottomMargin
                if (c === frame) continue
                if (c.measuredHeight == 0) c.measure(
                    View.MeasureSpec.makeMeasureSpec(act.resources.displayMetrics.widthPixels - box.paddingLeft - box.paddingRight, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                )
                left -= c.measuredHeight
            }
            return left.coerceAtLeast(ui.dp(96))
        }

        fun fill(pieces: List<Puzzles.Piece>, size: Int, cut: Boolean) {
            this@PuzzleViews.card = this
            frame.background = panel()
            frame.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8))
            column.orientation = LinearLayout.VERTICAL
            val on = Ui(act, column, Theme.surface)
            for (p in pieces) {
                // On words that are all bold his own bold would not show.
                val t = on.text(Rich.clean(p.text), Theme.text, size.toFloat(), !Rich.has(p.text))
                t.text = quietly(p.text, cut && p.asks)
                t.setPadding(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8))
                // A pencil marks the ones to type, a dot the others.
                val mark = act.getDrawable(if (p.typed) R.drawable.ic_edit else R.drawable.notes_dot)!!.mutate()
                mark.setTint(if (p.typed) Theme.fit(Theme.accent, Theme.surface) else Theme.dim)
                mark.setBounds(0, 0, ui.dp(18), ui.dp(18))
                t.setCompoundDrawablesRelative(mark, null, null, null)
                t.compoundDrawablePadding = ui.dp(10)
                rows.add(t)
            }
            scroll.isScrollbarFadingEnabled = false
            scroll.softEdges()
            scroll.addView(column, android.widget.FrameLayout.LayoutParams(-1, -2))
            frame.addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -2))
            more.textSize = 14f
            more.typeface = Fonts.bold
            more.setTextColor(Theme.ink(Theme.surface))
            more.gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
            more.setPadding(0, 0, 0, ui.dp(1))
            more.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Theme.surface and 0x00FFFFFF, Theme.surface, Theme.surface)
            )
            more.visibility = View.INVISIBLE
            more.setOnClickListener { under()?.let { scroll.smoothScrollTo(0, rows[it].top) } }
            frame.addView(more, android.widget.FrameLayout.LayoutParams(-1, ui.dp(28), Gravity.BOTTOM))
            box.addView(frame, LinearLayout.LayoutParams(-1, -2).also { it.topMargin = ui.dp(8) })
            scroll.setOnScrollChangeListener { _, _, _, _, _ -> sign() }
            scroll.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> sign() }
        }

        /** The next one with something to do that begins below what can be seen. */
        private fun under(): Int? = ahead.firstOrNull { rows[it].top + rows[it].paddingTop >= scroll.scrollY + scroll.height - ui.dp(12) }

        private fun sign() {
            val want = if (scroll.height > 0 && under() != null) View.VISIBLE else View.INVISIBLE
            // Not while it is being laid out.
            if (more.visibility != want) more.post { more.visibility = want }
        }

        /** The one after [index] comes to the top, whether it asks for anything or not. */
        fun after(index: Int) {
            val next = rows.getOrNull(index + 1) ?: return
            scroll.post { scroll.smoothScrollTo(0, next.top) }
        }

        /** The row he is at now; [ahead] are those that still ask for something, this one too. */
        fun now(index: Int, ahead: List<Int>, verb: String): TextView {
            at = index
            this.ahead = ahead
            more.text = "\u25bc  More to $verb below"
            rows.forEachIndexed { i, t ->
                t.background = if (i == index) ui.rounded(Theme.blend(Theme.accent, Theme.surface, 0.16f), 14).apply { setStroke(ui.dp(2), Theme.accent) } else null
            }
            sign()
            return rows[index]
        }
    }

    /** The reminders as bullets. */
    private fun list(lines: List<String>) {
        val card = LinearLayout(act)
        card.orientation = LinearLayout.VERTICAL
        card.background = panel()
        card.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12))
        box.addView(card, LinearLayout.LayoutParams(-1, -2).also { it.bottomMargin = ui.dp(8) })
        for (r in lines) Ui(act, card, Theme.surface).text("\u2022  " + r, Theme.text, 22f, true)
    }

    private object NoMenu : ActionMode.Callback {
        override fun onCreateActionMode(mode: ActionMode?, menu: Menu?) = false
        override fun onPrepareActionMode(mode: ActionMode?, menu: Menu?) = false
        override fun onActionItemClicked(mode: ActionMode?, item: MenuItem?) = false
        override fun onDestroyActionMode(mode: ActionMode?) {}
    }
}

/** The border round what the camera sees. */
fun scanFrame(ui: Ui) = android.widget.FrameLayout(ui.act).also {
    it.background = ui.outlined(Theme.surface, 28, fine = false)
    val p = ui.dp(10)
    it.setPadding(p, p, p, p)
}

/** Turns the phone's light on or off while scanning. */
fun lightButton(ui: Ui, v: ScanView) {
    var b: Button? = null
    b = ui.button("Light on") {
        v.lit = !v.lit
        b?.text = if (v.lit) "Light off" else "Light on"
    }
}
