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
