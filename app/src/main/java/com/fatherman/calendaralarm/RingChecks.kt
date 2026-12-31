package com.fatherman.calendaralarm

/** The checks around the alarms, in the settings under "Advanced". */
fun Ui.ringChecks(app: MainActivity) {
    val prefs = app.prefs
    switch("Low battery warning at bedtime", prefs.batteryWarn) {
        prefs.batteryWarn = it
        BatteryCheck.update(app)
    }
    switch("Screen lights up again after power button", prefs.relight) { prefs.relight = it }
}
