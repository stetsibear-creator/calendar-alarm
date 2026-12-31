package com.fatherman.calendaralarm

/** The checks around the alarms, in the settings under "When an alarm rings". */
fun Ui.ringChecks(app: MainActivity) {
    val prefs = app.prefs
    switch("Low battery warning at bedtime", prefs.batteryWarn) {
        prefs.batteryWarn = it
        BatteryCheck.update(app)
    }
    switch("Light up again after power button", prefs.relight) { prefs.relight = it }
}

/** The five times "Snooze" offers while an alarm rings: a tap changes one. The last button there is always "Custom". */
fun Ui.notYetTimes(now: List<Int>, save: (List<Int>) -> Unit) = panel("Snooze times to pick from (tap to change)") {
    (now.take(5).withIndex().map { (i, m) ->
        hoursText(m) to fun() { askDays("Snooze for", m) { n -> save(now.mapIndexed { j, x -> if (i == j) n else x }) } }
    } + (CUSTOM to {})).chunked(3).forEach { three ->
        row(*three.toTypedArray())
        // Its time is picked on the ringing screen, so there is nothing to change here.
        if (three.any { it.first == CUSTOM }) (box.getChildAt(box.childCount - 1) as android.widget.LinearLayout).let { usable(it.getChildAt(it.childCount - 1) as android.widget.Button, false) }
    }
}
