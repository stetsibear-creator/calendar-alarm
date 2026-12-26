package com.fatherman.calendaralarm

/** What the repeat buttons of an alarm say. [days] has bit 0 for Sunday. No Android code. */
class RepeatPick(once: Boolean, days: Int) {
    var once = once
        private set
    var days = days and 127
        private set
    /** His own days, for when he comes back to "Chosen". */
    private var own = if (named(this.days) == CHOSEN) this.days else 0

    val selected get() = if (once) ONCE else named(days)

    fun pick(what: String) {
        once = what == ONCE
        days = when (what) {
            WEEKDAYS -> 0b0111110
            WEEKENDS -> 0b1000001
            DAILY -> 127
            CHOSEN -> own
            else -> days
        }
    }

    fun toggle(bit: Int) {
        days = days xor bit and 127
        if (named(days) == CHOSEN) own = days
    }

    /** The word an alarm is made with. */
    val repeat get() = if (once) ONCE else if (days == 127) DAILY else "days"

    companion object {
        const val ONCE = "once"
        const val WEEKDAYS = "weekdays"
        const val WEEKENDS = "weekends"
        const val DAILY = "daily"
        const val CHOSEN = "chosen"

        private fun named(days: Int) = when (days) {
            0b0111110 -> WEEKDAYS
            0b1000001 -> WEEKENDS
            127 -> DAILY
            else -> CHOSEN
        }
    }
}
