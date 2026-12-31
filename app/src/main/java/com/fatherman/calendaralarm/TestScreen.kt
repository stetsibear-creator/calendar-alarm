package com.fatherman.calendaralarm

import android.content.Context

/** "Test screen": the ringing screen of an alarm with everything on it that its kind can have. Nothing of it is saved. */
object TestScreen {
    private const val NOTE = "Example note, as long as yours could be.\n\n\u2022 Take the laundry out of the dryer\n\u2022 Bring the charger and the water bottle\n\u2022 Call back before noon\n\u2022 Lock the back door\n\u2022 Feed the cat"
    private val LINES = listOf("Take out the trash", "Call mom before noon", "Take the laundry out of the dryer and fold it")

    /** [a] filled up: what is on stays as he set it, what is off is switched on with the settings it would get. */
    fun filled(ctx: Context, a: Alarm, usual: Ring, defaults: CalendarExtras.Extra): Alarm {
        val now = System.currentTimeMillis()
        val rings = a.copy(id = "preview", ringing = true, ringingSince = now, enabled = true, quiet = false, group = "")
        // A timer has only its name and Dismiss.
        if (a.source == Alarm.SOURCE_TIMER) return rings.copy(ring = usual)
        val base = defaults.ring
        val r = usual.withDefault(true, base).withTwo(true, base).copy(
            choose = true, snoozes = Ring.NO_LIMIT, notesOn = true, notes = usual.notes.ifBlank { NOTE }, notesHush = true, quiet = true
        )
        // "Set alarm reminder" has no puzzle.
        if (a.role == Planner.TOMORROW) return rings.copy(ring = r, puzzle = "", read = emptyList())
        val ticked = Puzzles.split(a.puzzle)
        val rest = Puzzles.names.map { it.first }.filter { type -> ticked.none { Puzzles.type(it) == type } }
            // Without a saved code there is nothing to scan.
            .filter { it != Puzzles.SCAN || Codes.all(ctx).isNotEmpty() }
            .map { type ->
                Puzzles.spare(usual.spare, type) ?: Puzzles.spare(defaults.puzzle, type) ?: base?.let { Puzzles.spare(it.spare, type) }
                    ?: if (type == Puzzles.SCAN) Puzzles.scanSpec(Codes.all(ctx).map { it.id }) else type
            }
        val read = a.read.ifEmpty { usual.spareRead }.ifEmpty { defaults.read }.ifEmpty { LINES }
        return rings.copy(ring = r, puzzle = Puzzles.join(ticked + rest), read = read)
    }
}

/** The button under an alarm's settings that opens [TestScreen]. */
fun Ui.testScreen(alarm: () -> Alarm, ring: () -> Ring, defaults: CalendarExtras.Extra = Prefs(act).alarmDefault) =
    wideButton(R.drawable.ic_play, "Test screen", "Test the screen when it rings") {
        AlarmActivity.test(act, TestScreen.filled(act, alarm(), ring(), defaults))
    }
