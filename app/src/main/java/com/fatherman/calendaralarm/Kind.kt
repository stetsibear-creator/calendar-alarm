package com.fatherman.calendaralarm

import android.view.Gravity

/** "Alarm" or "Notification" for the one called [name]. An alarm only becomes a notification after a warning; back again takes one tap. */
fun Ui.kindChips(quiet: Boolean, name: () -> String, onPick: (Boolean) -> Unit) = special {
    chips(listOf(false to "Alarm", true to "Notification"), quiet) {
        if (it && !quiet) warnQuiet(name()) { onPick(true) } else if (it != quiet) onPick(it)
    }
}

/** Says in red what is lost when [name] no longer rings, and goes on with [go] only after two taps. */
fun Ui.warnQuiet(name: String, go: () -> Unit) {
    sheet("Turn into a notification?") { d, _ ->
        text("\"$name\" will NOT ring and will NOT wake you.", Theme.bad, 19f, true).gravity = Gravity.CENTER
        text("It makes one short sound (${Sounds.NOTICE_MS / 1000} seconds at most), then waits in your notifications.", Theme.text, 15f).gravity = Gravity.CENTER
        val ink = Theme.ink(Theme.bad)
        val yes = button("Make it a notification") {}
        yes.background = pressable(outlined(Theme.bad, 16, style = Hex.POINTED), ink)
        yes.setTextColor(ink)
        twice(yes, "Tap again: it won't ring", Theme.bad) {
            d.dismiss()
            go()
        }
        button("Keep it an alarm", true) { d.dismiss() }
    }
}
