package com.fatherman.calendaralarm

import kotlin.random.Random

/** The rules of the four puzzles. The screens are in PuzzleViews. */
object Puzzles {
    const val MATH = "math"
    const val MEMORY = "memory"
    const val TILES = "tiles"
    const val TYPE = "type"

    val names = listOf("" to "None", MATH to "Math", MEMORY to "Memory pattern", TILES to "Sliding tiles", TYPE to "Type a sentence")

    fun name(type: String): String = names.firstOrNull { it.first == type }?.second ?: "None"

    val DEFAULT_SENTENCES = listOf(
        "I am awake and I am getting out of bed.",
        "Feet on the floor, lights on, no going back.",
        "Today starts now, not in five minutes."
    )

    class Question(val text: String, val answer: Int)

    fun math(r: Random = Random.Default): Question {
        val a = r.nextInt(12, 30)
        val b = r.nextInt(3, 10)
        val c = r.nextInt(11, 90)
        return Question("$a x $b + $c", a * b + c)
    }

    /** Squares to remember on a 4 by 4 board. */
    fun pattern(r: Random = Random.Default, size: Int = 5): Set<Int> = (0 until 16).shuffled(r).take(size).toSet()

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

    fun matches(typed: String, sentence: String): Boolean = normalize(typed) == normalize(sentence)
}
