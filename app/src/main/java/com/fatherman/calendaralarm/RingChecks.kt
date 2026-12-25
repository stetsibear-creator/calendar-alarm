package com.fatherman.calendaralarm

/** The checks around the alarms, in the settings under "When an alarm rings". */
fun Ui.ringChecks(app: MainActivity) {
    val prefs = app.prefs
    panel("\"Are you up?\" check") {
        switch("Ask after the last wake-up alarm", prefs.upCheck) {
            prefs.upCheck = it
            // One already under way goes with it.
            if (!it) AlarmEngine.imUp(app, all = true)
            app.render()
        }
        if (prefs.upCheck) setting("Time until it asks", hoursText(prefs.upMinutes)) {
            askNumber("Time until it asks (minutes)", prefs.upMinutes, 1, 60, listOf(3, 5, 10, 15, 30)) {
                prefs.upMinutes = it
                app.render()
            }
        }
    }
    switch("Low battery warning at bedtime", prefs.batteryWarn) {
        prefs.batteryWarn = it
        BatteryCheck.update(app)
    }
    switch("Light the screen again after the power button", prefs.relight) { prefs.relight = it }
}
