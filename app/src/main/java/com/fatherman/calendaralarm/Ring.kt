package com.fatherman.calendaralarm

/** How one alarm sounds, shakes, flashes and snoozes. No Android code, so the rules can be tested. */
data class Ring(
    /** Sound key, or "" for the sound ticked in settings. */
    val sound: String = "",
    /** Percent of the phone's highest alarm volume. */
    val loudness: Int = 100,
    /** Pushes the sound past the phone's normal highest volume. */
    val boost: Boolean = true,
    /** Seconds from quiet to full loudness; 0 is off. */
    val fade: Int = 20,
    val snoozeMinutes: Int = 5,
    /** Snoozes allowed; 0 is off. */
    val snoozes: Int = 3,
    /** Rings again this many minutes after "Not done yet", without limit; 0 is off. */
    val again: Int = 0,
    val vibrate: String = PULSE,
    val strobe: String = "",
    /** Id of the light scene set when it goes off; "" is none. */
    val scene: String = ""
) {
    companion object {
        const val PULSE = "pulse"
        val vibrations = listOf(
            "" to "Off", PULSE to "Pulse", "heartbeat" to "Heartbeat", "rapid" to "Rapid buzz",
            "long" to "Long buzz", "nonstop" to "Nonstop"
        )

        /** Never more than 3 flashes a second: faster ones can trigger seizures. */
        val strobes = listOf("" to "Off", "slow" to "Slow blink", "fast" to "Fast blink", "on" to "Stays on")

        fun name(list: List<Pair<String, String>>, key: String) = list.firstOrNull { it.first == key }?.second ?: "Off"

        /** The settings an alarm really uses: its own, or [d] with the limits of its kind. */
        fun of(a: Alarm, d: Ring): Ring = a.ring ?: d.copy(
            snoozes = when {
                a.snoozeMax >= 0 -> a.snoozeMax
                // These have their own "later" buttons.
                a.source == Alarm.SOURCE_CALENDAR || a.role == Planner.TOMORROW -> 0
                else -> d.snoozes
            }
        )
    }

    /** Everything that is heard, felt or seen from [o]; snoozing stays as it is here. */
    fun withOutputOf(o: Ring) = copy(
        sound = o.sound, loudness = o.loudness, boost = o.boost, fade = o.fade, vibrate = o.vibrate, strobe = o.strobe, scene = o.scene
    )
}
