package com.fatherman.calendaralarm

import kotlin.random.Random

/** The rules of the puzzles. The screens are in PuzzleViews. */
object Puzzles {
    const val MATH = "math"
    const val MEMORY = "memory"
    const val TILES = "tiles"
    const val TYPE = "type"
    const val SHAKE = "shake"
    const val SCAN = "scan"

    val names = listOf(
        MATH to "Math", MEMORY to "Memory pattern", TILES to "Sliding tiles", TYPE to "Reminders",
        SHAKE to "Shake phone", SCAN to "Scan barcode or QR code"
    )

    // ---------- several ----------

    /** An alarm can have several puzzles, solved one after another: "math:easy:add:3+shake:medium:30". */
    fun split(specs: String): List<String> = specs.split('+').filter { it.isNotEmpty() }
    fun join(list: List<String>): String = list.joinToString("+")
    fun has(specs: String, type: String) = split(specs).any { type(it) == type }

    /** Ticks or unticks one kind. A new one is asked last. */
    fun toggle(specs: String, type: String, on: Boolean): String =
        join(split(specs).filter { type(it) != type } + if (on) listOf(type) else emptyList())

    /** The one of [type] in [specs], if it is there. */
    fun spare(specs: String, type: String): String? = split(specs).firstOrNull { type(it) == type }

    /** The settings of one of them changed. */
    fun replace(specs: String, new: String): String = join(split(specs).map { if (type(it) == type(new)) new else it })

    /** What an alarm asks, in order. [reading]: it has reminders, read first if there is no reminder puzzle for them. */
    fun steps(specs: String, reading: Boolean): List<String> =
        (if (reading && !has(specs, TYPE)) listOf(typeSpec(FOLLOW, 0)) else emptyList()) + split(specs)

    /** A saved puzzle choice is its type, then its settings: "math:easy:add", "type:all:10". */
    fun type(spec: String): String = spec.substringBefore(':')

    private fun part(spec: String, i: Int) = spec.split(':').getOrNull(i) ?: ""

    fun name(specs: String): String =
        split(specs).mapNotNull { s -> names.firstOrNull { it.first == type(s) }?.second }.joinToString(" + ").ifEmpty { "None" }

    val DEFAULT_SENTENCES = listOf(
        "I am awake and I am getting out of bed.",
        "Feet on the floor, lights on, no going back.",
        "Today starts now, not in five minutes."
    )

    // ---------- math ----------

    val levels = listOf("easy" to "Easy", "medium" to "Medium", "hard" to "Hard")
    val kinds = listOf("add" to "Plus", "sub" to "Minus", "mul" to "Times", "mix" to "Mixed")

    /** Math starts easy; the other two start as they always were. */
    fun level(spec: String): String = part(spec, 1).takeIf { l -> levels.any { it.first == l } }
        ?: if (type(spec) == MATH || spec.isEmpty()) "easy" else "medium"

    const val MOST_REPEATS = 10

    /** How many times in a row it has to be solved. */
    fun repeats(spec: String): Int {
        if (type(spec) == SHAKE || type(spec) == SCAN) return 1
        val saved = when (type(spec)) { MATH, TYPE -> part(spec, 3); else -> part(spec, 2) }.toIntOrNull()
        return (saved ?: when (type(spec)) { MATH, MEMORY -> 3; else -> 1 }).coerceIn(1, MOST_REPEATS)
    }

    /** The same puzzle with another level or number of repeats. */
    fun with(spec: String, level: String = level(spec), repeats: Int = repeats(spec)): String = when (type(spec)) {
        MATH -> mathSpec(level, kind(spec), repeats)
        TYPE -> typeSpec(mode(spec), mistakes(spec), repeats, picks(spec), many(spec), speed(spec), skipped(spec), size(spec), cuts(spec))
        MEMORY, TILES -> type(spec) + ":$level:$repeats"
        SHAKE -> shakeSpec(level, shakes(spec))
        else -> spec
    }

    /** Board width, squares to remember and how long they show. */
    class Memory(val side: Int, val squares: Int, val showMs: Long)

    fun memory(spec: String): Memory = when (level(spec)) {
        "easy" -> Memory(3, 3, 2_500L)
        "hard" -> Memory(5, 7, 2_500L)
        else -> Memory(4, 5, 2_500L)
    }

    /** Moves the tiles are mixed by. */
    fun mixing(spec: String): Int = when (level(spec)) { "easy" -> 8; "hard" -> 80; else -> 30 }

    fun kind(spec: String): String = part(spec, 2).takeIf { k -> kinds.any { it.first == k } } ?: "add"
    fun mathSpec(level: String, kind: String, repeats: Int = 3) = "$MATH:$level:$kind:$repeats"

    class Question(val text: String, val answer: Int)

    /** Easy is like 7 + 8, medium like 46 + 38, hard like 347 + 485 (mixed hard: 23 x 7 + 45). */
    fun math(spec: String = MATH, r: Random = Random.Default): Question {
        val level = level(spec)
        var kind = kind(spec)
        if (kind == "mix") {
            if (level == "hard") {
                val a = r.nextInt(12, 30)
                val b = r.nextInt(3, 10)
                val c = r.nextInt(11, 90)
                return Question("$a \u00D7 $b + $c", a * b + c)
            }
            kind = listOf("add", "sub", "mul").random(r)
        }
        return when (kind) {
            "add" -> {
                val (lo, hi) = when (level) { "easy" -> 2 to 10; "medium" -> 12 to 90; else -> 120 to 900 }
                val a = r.nextInt(lo, hi)
                val b = r.nextInt(lo, hi)
                Question("$a + $b", a + b)
            }
            "sub" -> {
                val (a, b) = when (level) {
                    "easy" -> r.nextInt(11, 19) to r.nextInt(2, 10)
                    "medium" -> r.nextInt(41, 100) to r.nextInt(12, 40)
                    else -> r.nextInt(400, 1000) to r.nextInt(120, 300)
                }
                Question("$a \u2212 $b", a - b)
            }
            else -> {
                val (a, b) = when (level) {
                    "easy" -> r.nextInt(2, 6) to r.nextInt(2, 6)
                    "medium" -> r.nextInt(3, 10) to r.nextInt(3, 13)
                    else -> r.nextInt(12, 30) to r.nextInt(3, 10)
                }
                Question("$a \u00D7 $b", a * b)
            }
        }
    }

    // ---------- shaking ----------

    const val MOST_SHAKES = 500
    fun shakes(spec: String): Int = part(spec, 2).toIntOrNull()?.coerceIn(5, MOST_SHAKES) ?: 30
    fun shakeSpec(level: String, shakes: Int) = "$SHAKE:$level:$shakes"

    /** How hard one shake has to be, in m/s2. Above what the phone's own vibration does. */
    fun force(spec: String): Float = when (level(spec)) { "easy" -> 11f; "hard" -> 24f; else -> 16f }

    /** Counts shakes out of what the motion sensor says. */
    class Shaking(private val force: Float) {
        private val rest = FloatArray(3)
        private var known = false
        private var ready = true
        private var last = -1_000L

        /** True if this was a new shake. */
        fun add(x: Float, y: Float, z: Float, ms: Long): Boolean {
            val now = floatArrayOf(x, y, z)
            if (!known) {
                now.copyInto(rest)
                known = true
                return false
            }
            var sum = 0f
            for (i in 0..2) {
                // What stays the same is only the pull of the earth.
                rest[i] = rest[i] * 0.9f + now[i] * 0.1f
                sum += (now[i] - rest[i]) * (now[i] - rest[i])
            }
            val size = kotlin.math.sqrt(sum)
            if (size < force * 0.6f) ready = true
            if (!ready || size < force || ms - last < 120) return false
            ready = false
            last = ms
            return true
        }
    }

    // ---------- scanning ----------

    /** Asked when the code is out of reach: the memory pattern, hard, 4 times. */
    const val BACKUP = "$MEMORY:hard:4"
    /** Asked away from home when the code was the only puzzle. */
    const val AWAY = "$MEMORY:hard:1"
    const val MOST_WAIT = 60

    /** Ids of the ticked codes, any one of which will do. */
    fun codes(spec: String): List<String> = part(spec, 1).split(',').filter { it.isNotEmpty() }
    /** Minutes until "Can't scan" shows up. */
    fun wait(spec: String): Int = part(spec, 2).toIntOrNull()?.coerceIn(1, MOST_WAIT) ?: 5
    fun backup(spec: String): String = part(spec, 3).replace('/', ':').takeIf { type(it) in backups } ?: BACKUP
    val backups = listOf(MATH, MEMORY, TILES, SHAKE)
    fun scanSpec(codes: List<String>, wait: Int = 5, backup: String = BACKUP) =
        "$SCAN:${codes.joinToString(",")}:$wait:${backup.replace(':', '/')}"

    // ---------- typing ----------

    const val ALL = "all"
    const val PICK = "pick"
    const val ONE = "one"
    const val FOLLOW = "follow"
    val modes = listOf(
        ALL to "Type all", PICK to "Type the ticked ones", ONE to "Type random ones", FOLLOW to "Follow with finger"
    )
    const val MOST_MISTAKES = 50

    /** The first and last word, and three random words, were choices until v 16.9; the nearest to them is following. */
    fun mode(spec: String): String = part(spec, 1).let { m -> if (m == "ends" || m == "words") FOLLOW else m }.takeIf { m -> modes.any { it.first == m } } ?: ALL
    /** Percent of a line's letters that may be wrong or missing. */
    fun mistakes(spec: String): Int = part(spec, 2).toIntOrNull()?.coerceIn(0, MOST_MISTAKES) ?: 10
    /** The reminders ticked to be typed in full, by [mark]. */
    fun picks(spec: String): Set<String> = part(spec, 4).split(',').filter { it.isNotEmpty() }.toSet()
    /** How many random ones are typed. */
    fun many(spec: String): Int = part(spec, 5).toIntOrNull()?.coerceIn(1, MOST_RANDOM) ?: 1
    const val MOST_RANDOM = 99
    /** Stands for a reminder in a choice, whatever its place in the list. */
    fun mark(line: String): String = Integer.toHexString(normalize(line).hashCode())
    fun typeSpec(mode: String, mistakes: Int, repeats: Int = 1, picks: Set<String> = emptySet(), many: Int = 1, speed: Int = READING, skip: Set<String> = emptySet(), size: Int = TEXT, cut: Boolean = false): String {
        val tail = mutableListOf(picks.sorted().joinToString(","), if (many == 1) "" else "$many", if (speed == READING) "" else "$speed", skip.sorted().joinToString(","), if (size == TEXT) "" else "$size", if (cut) "-" else "")
        while (tail.isNotEmpty() && tail.last().isEmpty()) tail.removeAt(tail.size - 1)
        return (listOf("$TYPE:$mode:$mistakes:$repeats") + tail).joinToString(":")
    }

    /** How large the reminders are written, until he picks another size. */
    const val TEXT = 22
    fun size(spec: String): Int = part(spec, 8).toIntOrNull()?.coerceIn(Notes.SMALLEST, Notes.LARGEST) ?: TEXT

    /** What comes after a dash is only shown. */
    fun cuts(spec: String): Boolean = part(spec, 9) == "-"

    /** How many letters of [line] are typed or followed: all, or with [cut] those before its first dash. One inside a word is none. */
    fun until(line: String, cut: Boolean): Int {
        if (!cut) return line.length
        val at = Regex("(?<=\\s)[-\\u2013\\u2014](?!\\d)").findAll(line).firstOrNull { normalize(line.substring(0, it.range.first)).isNotEmpty() } ?: return line.length
        return line.substring(0, at.range.first).trimEnd().length
    }

    /** Words a minute a finger may go at most, until he picks another. */
    const val READING = 240
    const val SLOWEST_READING = 40
    const val FASTEST_READING = 600
    fun speed(spec: String): Int = part(spec, 6).toIntOrNull()?.coerceIn(SLOWEST_READING, FASTEST_READING) ?: READING
    /** The reminders he unticked for following, by [mark]; they are only shown. */
    fun skipped(spec: String): Set<String> = part(spec, 7).split(',').filter { it.isNotEmpty() }.toSet()

    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { normalize(it).isNotEmpty() }

    /** One reminder of the puzzle: typed in full, followed with a finger, or neither and only shown. */
    data class Piece(val text: String, val typed: Boolean = false, val followed: Boolean = false) {
        val asks get() = typed || followed
    }

    /** Every reminder in its order, and what has to be done with it. */
    fun pieces(spec: String, texts: List<String>, r: Random = Random.Default): List<Piece> {
        val lines = texts.filter { normalize(it).isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val picks = picks(spec)
        val some = lines.indices.shuffled(r).take(many(spec)).toSet()
        val list = when (mode(spec)) {
            ONE -> lines.mapIndexed { i, l -> Piece(l, typed = i in some) }
            PICK -> lines.map { Piece(it, typed = mark(it) in picks) }
            FOLLOW -> skipped(spec).let { skip -> lines.map { Piece(it, followed = mark(it) !in skip) } }
            else -> lines.map { Piece(it, typed = true) }
        }
        // With none ticked there would be nothing to do.
        return if (list.any { it.asks }) list else lines.map { Piece(it, followed = true) }
    }

    /**
     * Following a line with a finger: a word lights up once the finger is on it, but no sooner than it takes to read,
     * about 240 words a minute. A finger far ahead of the light does not move it.
     */
    class Follow(val text: String, private val speed: Int = READING) {
        val words: List<IntRange> = Regex("\\S+").findAll(text).map { it.range }.toList()
        /** How many words are behind him. */
        var reached = 0
            private set
        private var due = 0L
        val done get() = reached >= words.size

        private fun ms(word: Int) = (125L + 25L * (words[word].last - words[word].first + 1)) * READING / speed

        /** The word at the letter [at], or the one before it. */
        fun wordAt(at: Int): Int = words.indexOfLast { it.first <= at }.coerceAtLeast(0)

        /** The finger is on [word]. True if one more word is lit now. */
        fun on(word: Int, now: Long): Boolean {
            if (done || word < reached || ahead(word)) return false
            if (due == 0L) due = now + ms(reached)
            if (now < due) return false
            reached++
            due = if (done) 0L else now + ms(reached)
            return true
        }

        /** Lifted or put down again: the word he is at takes its full time. */
        fun rest() {
            due = 0L
        }

        fun ahead(word: Int) = word > reached + 3
    }

    /** [text] as it is compared, and for each of its letters the place it has in [text]. */
    fun plain(text: String): Pair<String, List<Int>> {
        val out = StringBuilder()
        val at = ArrayList<Int>()
        text.forEachIndexed { i, c ->
            if (c.isLetterOrDigit()) {
                out.append(c.lowercaseChar())
                at.add(i)
            } else if (c.isWhitespace() && out.isNotEmpty() && out.last() != ' ') {
                out.append(' ')
                at.add(i)
            }
        }
        if (out.endsWith(" ")) {
            out.setLength(out.length - 1)
            at.removeAt(at.size - 1)
        }
        return out.toString() to at
    }

    /**
     * How far along he is. [reached] letters of the line are behind him, [wrong] of those were mistyped or
     * skipped, so one missed letter does not turn everything after it wrong.
     */
    class Progress(val reached: Int, val wrong: Set<Int>, val done: Boolean, val mistakes: Int, val allowed: Int)

    /**
     * Compared word by word. A wrong or missing letter is one mistake, a skipped word is one for each of its letters, a
     * word too many is one however long it is, and so is a missing or extra space. A skipped word may still be typed at
     * the very end, spelled right, with or without a space before it, and then is no mistake.
     */
    fun progress(typed: String, target: String, percent: Int): Progress {
        val b = plain(target).first
        val allowed = b.length * percent / 100
        val words = spans(b)
        if (words.isEmpty()) return Progress(0, emptySet(), false, 0, allowed)
        var body = plain(typed).first
        // Without a space after it, the last word is still being typed.
        var open = typed.isNotEmpty() && !typed.last().isWhitespace()
        val late = HashSet<Int>()
        var best = Match(body, open, b, words, late)
        while (true) {
            var better: Match? = null
            var at = -1
            for (k in words.indices) {
                val w = b.substring(words[k].first, words[k].last + 1)
                if (k in late || !body.endsWith(w)) continue
                val m = Match(body.dropLast(w.length).trimEnd(), false, b, words, late + k)
                if (m.all < (better ?: best).all) {
                    better = m
                    at = k
                }
            }
            best = better ?: break
            late.add(at)
            body = best.typed
        }
        return Progress(best.reached, best.wrong, best.all <= allowed && best.toTheEnd, best.mistakes, allowed)
    }

    private fun spans(plain: String): List<IntRange> = Regex("[^ ]+").findAll(plain).map { it.range }.toList()

    /** How many letters differ, for every beginning of [b]. */
    private fun distances(a: String, b: String): Array<IntArray> {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1, d[i - 1][j] + 1, d[i][j - 1] + 1)
        }
        return d
    }

    /** The letters of [b] that are wrong or missing in [a]. */
    private fun wrongIn(a: String, b: String): Set<Int> {
        val d = distances(a, b)
        val wrong = HashSet<Int>()
        var i = a.length
        var j = b.length
        while (j > 0) {
            if (i > 0 && d[i][j] == d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1) {
                if (a[i - 1] != b[j - 1]) wrong.add(j - 1)
                i--
                j--
            } else if (i > 0 && d[i][j] == d[i - 1][j] + 1) {
                i--
            } else {
                wrong.add(j - 1)
                j--
            }
        }
        return wrong
    }

    /** The words of [typed] laid beside those of [line]; the ones in [late] were typed at the end and are not missed. */
    private class Match(val typed: String, open: Boolean, line: String, private val words: List<IntRange>, private val late: Set<Int>) {
        private val a = spans(typed).map { typed.substring(it.first, it.last + 1) }
        private val b = words.map { line.substring(it.first, it.last + 1) }
        private val d = Array(a.size + 1) { IntArray(b.size + 1) }
        // How each place was reached: typed words and words of the line used.
        private val step = Array(a.size + 1) { Array(b.size + 1) { 0 to 0 } }

        /** Mistakes so far, letters of the line behind him, and which of those are wrong. */
        val mistakes: Int
        val reached: Int
        val wrong = HashSet<Int>()
        /** Mistakes if he stopped here. */
        val all: Int
        /** The last word was typed, not only begun. */
        val toTheEnd: Boolean

        private fun missed(j: Int) = if (j in late) 0 else b[j].length

        init {
            for (i in 0..a.size) for (j in 0..b.size) {
                if (i == 0 && j == 0) continue
                var best = Int.MAX_VALUE
                fun way(ti: Int, tj: Int, cost: () -> Int) {
                    if (i < ti || j < tj) return
                    val c = d[i - ti][j - tj] + cost()
                    if (c < best) {
                        best = c
                        step[i][j] = ti to tj
                    }
                }
                way(1, 1) { far(a[i - 1], b[j - 1]) }
                way(0, 1) { missed(j - 1) }
                way(1, 0) { 1 }
                way(1, 2) { far(a[i - 1], b[j - 2] + b[j - 1]) + 1 }
                way(2, 1) { far(a[i - 2] + a[i - 1], b[j - 1]) + 1 }
                d[i][j] = best
            }
            all = d[a.size][b.size]
            // Where he is: the place in the line with the fewest mistakes behind it, the likeliest one if several.
            var cost = Int.MAX_VALUE
            var count = 0
            var place = 0
            var at = a.size to 0
            var begun = 0
            fun spot(real: Int, letters: Int, i: Int, j: Int, part: Int) {
                // Words after the place weigh all their letters here, so skipping one does not leave him standing before it.
                var c = real
                var k = i
                while (k > 0 && step[k][j] == 1 to 0) c += a[--k].length - 1
                if (c > cost || c == cost && kotlin.math.abs(letters - typed.length) >= kotlin.math.abs(place - typed.length)) return
                cost = c
                count = real
                place = letters
                at = i to j
                begun = part
            }
            for (j in 0..b.size) spot(d[a.size][j], if (j == 0) 0 else words[j - 1].last + 1, a.size, j, 0)
            if (open && a.isNotEmpty()) for (j in b.indices) {
                val last = distances(a.last(), b[j]).last()
                for (k in 1 until b[j].length) spot(d[a.size - 1][j] + last[k], words[j].first + k, a.size - 1, j, k)
            }
            mistakes = count
            reached = place
            if (begun > 0) wrongIn(a.last(), b[at.second].take(begun)).forEach { wrong.add(words[at.second].first + it) }
            walk(at.first, at.second) { mine, from, to ->
                val letters = (from until to).flatMap { words[it] }
                if (mine != null) wrongIn(mine, b.subList(from, to).joinToString("")).forEach { wrong.add(letters[it]) }
                else if (from !in late) wrong.addAll(letters)
            }
            var end = b.size - 1 in late
            walk(a.size, b.size) { mine, _, to ->
                if (mine != null && to == b.size && (mine.length >= b.last().length || mine.endsWith(b.last().takeLast(2)))) end = true
            }
            toTheEnd = end
        }

        private fun far(x: String, y: String) = distances(x, y)[x.length][y.length]

        /** Back from a place to the start: what was typed for each stretch of the line's words, null if nothing was. */
        private fun walk(i0: Int, j0: Int, each: (mine: String?, from: Int, to: Int) -> Unit) {
            var i = i0
            var j = j0
            while (i > 0 || j > 0) {
                val (ti, tj) = step[i][j]
                if (tj > 0) each(if (ti == 0) null else a.subList(i - ti, i).joinToString(""), j - tj, j)
                i -= ti
                j -= tj
            }
        }
    }

    /** Squares to remember on a board of [cells]. */
    fun pattern(r: Random = Random.Default, size: Int = 5, cells: Int = 16): Set<Int> = (0 until cells).shuffled(r).take(size).toSet()

    // Sliding tiles: a 3 by 3 board, 0 is the gap.
    val SOLVED = listOf(1, 2, 3, 4, 5, 6, 7, 8, 0)

    private fun neighbours(i: Int): List<Int> = buildList {
        if (i % 3 > 0) add(i - 1)
        if (i % 3 < 2) add(i + 1)
        if (i >= 3) add(i - 3)
        if (i < 6) add(i + 3)
    }

    /** The board after tapping square [i]; unchanged if that tile cannot move. */
    fun slide(board: List<Int>, i: Int): List<Int> {
        val gap = board.indexOf(0)
        if (gap !in neighbours(i)) return board
        return board.toMutableList().also {
            it[gap] = board[i]
            it[i] = 0
        }
    }

    /** Mixed by real moves from the solved board, so it can always be solved. */
    fun shuffled(r: Random = Random.Default, moves: Int = 30): List<Int> {
        var board = SOLVED
        var last = -1
        var done = 0
        while (done < moves || board == SOLVED) {
            val gap = board.indexOf(0)
            val pick = neighbours(gap).filter { it != last }.random(r)
            board = slide(board, pick)
            last = gap
            done++
        }
        return board
    }

    /** Capitals, punctuation and extra spaces do not matter. */
    fun normalize(s: String): String = s.lowercase()
        .filter { it.isLetterOrDigit() || it.isWhitespace() }
        .trim().replace(Regex("\\s+"), " ")
}
