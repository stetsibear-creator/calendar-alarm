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
        TYPE -> typeSpec(mode(spec), mistakes(spec), repeats, picks(spec))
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
        ALL to "Type all in full", PICK to "Type only the ticked ones", ONE to "Type one random", FOLLOW to "Follow with finger"
    )
    const val MOST_MISTAKES = 50

    /** The first and last word, and three random words, were choices until v 16.9; the nearest to them is following. */
    fun mode(spec: String): String = part(spec, 1).let { m -> if (m == "ends" || m == "words") FOLLOW else m }.takeIf { m -> modes.any { it.first == m } } ?: ALL
    /** Percent of a line's letters that may be wrong or missing. */
    fun mistakes(spec: String): Int = part(spec, 2).toIntOrNull()?.coerceIn(0, MOST_MISTAKES) ?: 10
    /** The reminders ticked to be typed in full, by [mark]. */
    fun picks(spec: String): Set<String> = part(spec, 4).split(',').filter { it.isNotEmpty() }.toSet()
    /** Stands for a reminder in a choice, whatever its place in the list. */
    fun mark(line: String): String = Integer.toHexString(normalize(line).hashCode())
    fun typeSpec(mode: String, mistakes: Int, repeats: Int = 1, picks: Set<String> = emptySet()) =
        "$TYPE:$mode:$mistakes:$repeats" + if (picks.isEmpty()) "" else ":" + picks.sorted().joinToString(",")

    fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { normalize(it).isNotEmpty() }

    /** One reminder of the puzzle: typed in full, or followed with a finger. */
    data class Piece(val text: String, val typed: Boolean)

    /** What has to be done, one reminder at a time, in their order. */
    fun pieces(spec: String, texts: List<String>, r: Random = Random.Default): List<Piece> {
        val lines = texts.filter { normalize(it).isNotEmpty() }
        if (lines.isEmpty()) return emptyList()
        val picks = picks(spec)
        return when (mode(spec)) {
            ONE -> listOf(Piece(lines.random(r), true))
            PICK -> lines.map { Piece(it, mark(it) in picks) }
            FOLLOW -> lines.map { Piece(it, false) }
            else -> lines.map { Piece(it, true) }
        }
    }

    /**
     * Following a line with a finger: a word lights up once the finger is on it, but no sooner than it takes to read,
     * about 240 words a minute. A finger far ahead of the light does not move it.
     */
    class Follow(val text: String) {
        val words: List<IntRange> = Regex("\\S+").findAll(text).map { it.range }.toList()
        /** How many words are behind him. */
        var reached = 0
            private set
        private var due = 0L
        val done get() = reached >= words.size

        private fun ms(word: Int) = 125L + 25L * (words[word].last - words[word].first + 1)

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

    fun progress(typed: String, target: String, percent: Int): Progress {
        val a = plain(typed).first
        val b = plain(target).first
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1, d[i - 1][j] + 1, d[i][j - 1] + 1)
        }
        var reached = 0
        for (j in 0..b.length) {
            val better = d[a.length][j] - d[a.length][reached]
            if (better < 0 || (better == 0 && kotlin.math.abs(j - a.length) < kotlin.math.abs(reached - a.length))) reached = j
        }
        val wrong = HashSet<Int>()
        var i = a.length
        var j = reached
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
        val allowed = b.length * percent / 100
        val full = d[a.length][b.length]
        // Allowed mistakes must not let him stop before the end of the line.
        val atEnd = a.length >= b.length || a.endsWith(b.takeLast(2))
        return Progress(reached, wrong, b.isNotEmpty() && full <= allowed && atEnd, d[a.length][reached], allowed)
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
