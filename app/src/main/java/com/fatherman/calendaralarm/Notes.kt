package com.fatherman.calendaralarm

/** The words of the notes: bullet points and how long their quiet button lasts. No Android code. */
object Notes {
    const val SIZE = 20
    const val SMALLEST = 12
    const val LARGEST = 40
    const val BULLET = "\u2022 "
    private const val QUIET = 30

    /** The seconds of the quiet button: the alarm's [own], else what the default alarm settings say ([usual]), else 30. */
    fun seconds(own: Int, usual: Int) = if (own > 0) own else if (usual > 0) usual else QUIET

    /** "30 s", "2 min", "1 min 30 s". */
    fun length(seconds: Int) = when {
        seconds < 60 -> "$seconds s"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "${seconds / 60} min ${seconds % 60} s"
    }

    /**
     * A bullet point for the line the cursor is [at]: an empty line gets it, otherwise a new line under that one does.
     * Gives the new words and where the cursor belongs.
     */
    fun bullet(words: String, at: Int): Pair<String, Int> {
        val here = at.coerceIn(0, words.length)
        val start = words.lastIndexOf('\n', here - 1).let { if (here == 0) 0 else it + 1 }
        val end = words.indexOf('\n', here).let { if (it < 0) words.length else it }
        val line = words.substring(start, end)
        if (line.isBlank()) return (words.substring(0, start) + BULLET + words.substring(end)) to start + BULLET.length
        val new = "\n" + BULLET
        return (words.substring(0, end) + new + words.substring(end)) to end + new.length
    }

    /**
     * One backspace takes a whole bullet: when the space after one was just deleted at [at], the point goes too.
     * Null when that is not what happened.
     */
    fun erased(before: String, after: String, at: Int): String? {
        if (before.length != after.length + 1 || at < 1 || at > after.length) return null
        if (at >= before.length || before[at] != ' ' || before.removeRange(at, at + 1) != after) return null
        val point = at - 1
        if (after[point] != '\u2022' || point > 0 && after[point - 1] != '\n') return null
        return after.removeRange(point, at)
    }
}
