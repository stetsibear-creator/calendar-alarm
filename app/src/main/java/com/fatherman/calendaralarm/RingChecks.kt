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

/** The six times "Not yet" offers while an alarm rings: a tap changes one. */
fun Ui.notYetTimes(now: List<Int>, save: (List<Int>) -> Unit) = panel("\"Not yet\" times (tap to change)") {
    now.withIndex().chunked(3).forEach { three ->
        row(*three.map { (i, m) ->
            hoursText(m) to { askNumber("Ring again in (minutes)", m, 1, 10_080, listOf(5, 15, 30, 60, 300, 1440)) { n -> save(now.mapIndexed { j, x -> if (i == j) n else x }) } }
        }.toTypedArray())
    }
}
