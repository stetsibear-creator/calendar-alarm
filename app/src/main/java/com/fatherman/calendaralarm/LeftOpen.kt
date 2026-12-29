package com.fatherman.calendaralarm

/** Closes the drop-downs of a tab he left, [AFTER] ms later, unless he is back by then. [open] holds the names of all that are open. */
class LeftOpen(private val open: MutableSet<String>) {
    private class Left(val at: Long, val names: Set<String>)

    private val left = LinkedHashMap<String, Left>()

    /** What is open now belongs to [tab], except what tabs left just before still have open. */
    fun leave(tab: String, now: Long) {
        if (tab in left) return
        val others = left.values.flatMap { it.names }.toSet()
        left[tab] = Left(now, open.filter { it !in others }.toSet())
    }

    fun back(tab: String) {
        left.remove(tab)
    }

    /** Closes what is due and says which tabs that was. */
    fun close(now: Long): List<String> {
        val due = left.filterValues { now - it.at >= AFTER }
        for ((tab, was) in due) {
            open.removeAll(was.names)
            left.remove(tab)
        }
        return due.keys.toList()
    }

    companion object {
        const val AFTER = 3_000L
    }
}
