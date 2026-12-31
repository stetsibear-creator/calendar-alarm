package com.fatherman.calendaralarm

/** The arithmetic of the stopwatch and timer, free of Android code so it can be tested. */
object Counting {
    private fun two(n: Long) = if (n < 10) "0$n" else n.toString()

    /** Time left, rounded up so it reads 0:01 until it really is over. */
    fun countdown(ms: Long): String {
        val total = (maxOf(ms, 0L) + 999) / 1000
        val h = total / 3600
        val m = total / 60 % 60
        val s = total % 60
        return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
    }

    /** Stopwatch time with hundredths. */
    fun stopwatch(ms: Long): String {
        val h = ms / 3_600_000
        val base = two(ms / 60_000 % 60) + ":" + two(ms / 1000 % 60) + "." + two(ms / 10 % 100)
        return if (h > 0) "$h:$base" else base
    }
}
