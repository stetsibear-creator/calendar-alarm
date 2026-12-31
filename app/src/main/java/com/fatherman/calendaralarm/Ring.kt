package com.fatherman.calendaralarm

/** What one alarm plays after it is dismissed. */
data class Echo(
    val on: Boolean = false,
    /** Ids of the files ticked for "Random" (see PlayFiles); one of them is picked each time. */
    val lists: List<String> = emptyList(),
    /** Waits until the alarm is dismissed. */
    val after: Boolean = true,
    /** The one file it always plays, or "" for "Random". */
    val pick: String = ""
) {
    /** Every file it may play. */
    val ids get() = if (pick.isEmpty()) lists else listOf(pick)
    val ready get() = on && ids.isNotEmpty()

    companion object {
        /** The music that starts together with [a]. Snoozed or put off, it was already started the first time. */
        fun atRing(a: Alarm): Echo? = a.ring?.echo?.takeIf {
            it.ready && !it.after && a.snoozeCount == 0 && a.label !in AlarmLogic.NOT_YET && !a.id.startsWith("nag:")
        }

        /** The music that starts when these are dismissed. Only the last one's: the Echo plays one thing at a time. */
        fun atDismiss(list: List<Alarm>): Echo? =
            list.filter { it.ring?.echo?.let { e -> e.ready && e.after } == true }.maxByOrNull { it.ringingSince }?.ring?.echo
    }
}

/** How one alarm sounds, shakes, flashes and snoozes. No Android code, so the rules can be tested. */
data class Ring(
    /** Sound key, or "" for the sound ticked in settings. */
    val sound: String = "",
    /** Percent of the phone's highest alarm volume. */
    val loudness: Int = 100,
    /** Seconds from quiet to full loudness; 0 starts at full. */
    val fade: Int = 0,
    /** The length of a snooze; 0 for none, when it is picked while it rings (see [choose]). */
    val snoozeMinutes: Int = 5,
    /** Snoozes allowed; 0 is off, [NO_LIMIT] as many as he likes. */
    val snoozes: Int = 3,
    /** "Snooze" opens five times and "Custom" while it rings (until v 16.9 a setting of its own, "Not yet"). */
    val choose: Boolean = false,
    val vibrate: String = PULSE,
    /** Vibration strength in percent of the most the phone itself allows. */
    val power: Int = 100,
    val strobe: String = "",
    /** Id of the light scene set when it goes off; "" is none. */
    val scene: String = "",
    /** Seconds the lights take to fade in; -1 means the length once saved with the scene (builds up to 24). */
    val lightFade: Int = 0,
    /** A touch on the puzzle screen keeps it quiet for a while. */
    val quiet: Boolean = true,
    /** Brightness of the flashlight in percent, on phones that can dim it. */
    val flash: Int = 100,
    val echo: Echo = Echo(),
    /** Minutes until "Are you up?" after it is turned off, 0 is off; -1 is an alarm from before each had its own (see UpCheck). */
    val up: Int = -1,
    /** When the lights change: "" starts with the alarm, or one of [lightTimes]. */
    val lightWhen: String = "",
    /** For [LIGHTS_LATER]: minutes after the alarm at which the lights are done. */
    val lightEnd: Int = 10,
    /** Only for timers: a countdown in the notifications while it runs. */
    val countdown: Boolean = true,
    /** Vibration speed in percent: at 200 its buzzes and pauses are half as long. */
    val pace: Int = 100,
    /** Words of his own on the ringing screen, only while [notesOn]. */
    val notesOn: Boolean = false,
    val notes: String = "",
    /** A button under the notes that keeps it quiet for [notesSec] seconds. */
    val notesHush: Boolean = false,
    /** How long that button keeps it quiet; 0 is what the default alarm settings say. */
    val notesSec: Int = 0,
    /** How large the notes are written. */
    val notesSize: Int = Notes.SIZE,
    /** Seconds of ringing without Dismiss or Snooze after which [stepTwo] takes over; 0 is off. */
    val twoAfter: Int = 0,
    /** Step two. Only its sound, loudness, fade in, flashlight and lights count. */
    val stepTwo: Ring? = null,
    /** The alarm turns itself off after [twoAfter] instead of switching to [stepTwo]. */
    val twoStop: Boolean = false,
    /** Flashlight speed in percent, never past [fastest] for its pattern. */
    val blink: Int = 100,
    /** "Notify before": a notification [aheadMin] minutes before it goes off. */
    val ahead: Boolean = false,
    val aheadMin: Int = AHEAD_MIN,
    /** Its sound, volume and fade in; null until it was first switched on. */
    val aheadRing: Ring? = null,
    /** The buttons "Snooze" opens, in minutes, sorted; [ASK] is "Custom" and always last. Empty: the times from before each alarm had its own. */
    val times: List<Int> = emptyList(),
    // What a switched-off setting goes back to when it is switched on; 0 is what the default settings say.
    val snoozeSet: Int = 0,
    val twoSet: Int = 0,
    val upSet: Int = 0,
    /** The settings of puzzles that are not ticked, and the reminders of theirs. */
    val spare: String = "",
    val spareRead: List<String> = emptyList(),
    /** Each one's own fade in seconds, used while they don't share [fade] (see [shared]). */
    val soundFade: Int = 0,
    val buzzFade: Int = 0,
    val flashFade: Int = 0,
    /** "Fade in" is switched on: sound, vibration and flashlight all take [fade]. */
    val synced: Boolean = false,
    /** The sound of "Are you up?": its sound, volume and fade in. Null is what the default notification settings say. */
    val upRing: Ring? = null
) {
    /** How long the sound, the vibration and the flashlight each take to come up. */
    val soundIn: Int get() = if (shared) fade else soundFade
    val buzzIn: Int get() = if (shared) fade else buzzFade
    val flashIn: Int get() = if (shared) fade else flashFade
    /** The longest of those that are on. */
    val slowest: Int get() = maxOf(if (silent) 0 else soundIn, if (vibrate.isEmpty()) 0 else buzzIn, if (strobe.isEmpty()) 0 else flashIn)

    /** Whether the three share [fade]. Alarms from before the switch share it when it is above 0. */
    val shared: Boolean get() = synced || fade > 0

    /** Shared or not. Switched on, it starts from the longest of the three; off again, each has what it had, or else what they shared. */
    fun share(on: Boolean): Ring = when {
        on == shared -> this
        on -> copy(synced = true, fade = maxOf(soundFade, buzzFade, flashFade))
        soundFade == 0 && buzzFade == 0 && flashFade == 0 -> copy(synced = false, fade = 0, soundFade = fade, buzzFade = fade, flashFade = fade)
        else -> copy(synced = false, fade = 0)
    }

    /** Vibration or light only. */
    val silent get() = sound == Sounds.OFF

    /** What the ringing screen says of step two: it is quieter than now, else it is there to wake him harder. */
    val twoWord: String get() {
        val then = stepTwo ?: return ""
        fun loud(r: Ring) = if (r.silent) 0 else r.loudness
        return if (twoStop) "Turns off" else if (loud(then) < loud(this)) "Softens" else "Amplifies"
    }

    /** Switched on for the first time, "Notify before" starts as [from] says: the default settings of its kind, best first. */
    fun withAhead(on: Boolean, vararg from: Ring): Ring {
        if (!on || aheadRing != null) return copy(ahead = on)
        val d = from.firstOrNull { it.aheadRing != null } ?: return copy(ahead = true, aheadRing = Ring(sound = "n_chime", loudness = loudness.coerceAtLeast(1), vibrate = "", snoozes = 0))
        return copy(ahead = true, aheadMin = d.aheadMin, aheadRing = d.aheadRing)
    }

    /** The default time of "Snooze" switched on or off, or for one without buttons its length. */
    fun withDefault(on: Boolean, base: Ring?): Ring =
        if (on) copy(snoozeMinutes = snoozeMinutes.takeIf { it > 0 } ?: defaultLength(base))
        else copy(snoozeMinutes = 0, snoozeSet = if (snoozeMinutes > 0) snoozeMinutes else snoozeSet)

    /** The default time that is on, or that comes back when it is switched on. */
    fun defaultLength(base: Ring?): Int = listOfNotNull(snoozeMinutes, snoozeSet, base?.snoozeMinutes, base?.snoozeSet).firstOrNull { it > 0 } ?: 5

    /** Step two switched on or off. The first time it is what [base] has, else a copy of step one. */
    fun withTwo(on: Boolean, base: Ring?): Ring =
        if (!on) copy(twoAfter = 0, twoSet = if (twoAfter > 0) twoAfter else twoSet)
        else copy(twoAfter = twoLength(base), stepTwo = stepTwo ?: base?.stepTwo ?: copy(twoAfter = 0, stepTwo = null), twoStop = if (stepTwo == null && base != null) twoStop || base.twoStop else twoStop)

    fun twoLength(base: Ring?): Int = listOfNotNull(twoAfter, twoSet, base?.twoAfter, base?.twoSet).firstOrNull { it > 0 } ?: 120

    fun upLength(base: Ring?, usual: Int): Int = listOfNotNull(up, upSet, base?.up, base?.upSet).firstOrNull { it > 0 } ?: usual

    /** What plays once step two has begun: these settings with step two's sound, light and lights. */
    fun stepped(): Ring {
        val t = stepTwo ?: return this
        return copy(
            sound = t.sound, loudness = t.loudness, fade = t.fade, synced = t.synced, soundFade = t.soundFade, buzzFade = buzzIn, flashFade = t.flashFade, strobe = t.strobe, flash = t.flash, blink = t.blink,
            scene = t.scene, lightFade = t.lightFade, lightWhen = "", twoAfter = 0, stepTwo = null, twoStop = false
        )
    }

    companion object {
        const val NO_LIMIT = 1_000
        const val AHEAD_MIN = 5
        /** Among [times]: the button "Custom". */
        const val ASK = 0

        /** The buttons from the shortest to the longest, with "Custom" as if it were the longest. */
        fun ordered(times: List<Int>): List<Int> = times.filter { it > 0 }.sorted() + times.filter { it == ASK }.take(1)

        const val PULSE = "pulse"
        const val LIGHTS_END = "end"
        const val LIGHTS_LATER = "later"
        const val LIGHTS_DISMISS = "dismiss"
        val lightTimes = listOf(
            "" to "Starts at alarm", LIGHTS_END to "Ends at alarm", LIGHTS_LATER to "Ends after alarm", LIGHTS_DISMISS to "Starts at dismiss"
        )

        val vibrations = listOf(
            "" to "Off", PULSE to "Pulse", "heartbeat" to "Heartbeat", "rapid" to "Rapid buzz",
            "long" to "Long buzz", "nonstop" to "Nonstop"
        )

        /** Never more than 3 flashes a second: faster ones can trigger seizures. */
        val strobes = listOf(
            "" to "Off", "slow" to "Slow blink", "fast" to "Fast blink", "double" to "Double blink", "beacon" to "Beacon",
            "sos" to "SOS", "breathe" to "Breathe", "random" to "Random", "on" to "Stays on"
        )

        /** One step of a flash pattern: how bright, from 0 to 1, and for how long. */
        class Beat(val level: Float, val ms: Long)

        const val SLOWEST_BLINK = 30

        /** How fast a pattern may be made, in percent, and still never pass 3 flashes a second. */
        fun fastest(type: String): Int = when (type) {
            "slow", "beacon", "breathe" -> 300
            "sos" -> 110
            else -> 100
        }

        /** [beats] at [speed] percent. */
        fun beats(type: String, speed: Int, r: kotlin.random.Random = kotlin.random.Random.Default): List<Beat> {
            val s = speed.coerceIn(SLOWEST_BLINK, fastest(type))
            return beats(type, r).map { Beat(it.level, it.ms * 100 / s) }
        }

        /** One round of a pattern; an empty list is a light that just stays on. */
        fun beats(type: String, r: kotlin.random.Random = kotlin.random.Random.Default): List<Beat> {
            fun blink(on: Long, off: Long) = listOf(Beat(1f, on), Beat(0f, off))
            return when (type) {
                "slow" -> blink(500, 500)
                "fast" -> blink(170, 170)
                "double" -> blink(170, 170) + blink(170, 900)
                // Swells up and dies down in 0.2 s each instead of jumping. Squared, because an eye sees the first bit of light most.
                "beacon" -> (1..4).map { it / 5f * it / 5f }.let { up ->
                    up.map { Beat(it, 50) } + Beat(1f, 200) + up.reversed().map { Beat(it, 50) } + Beat(0f, 1400)
                }
                // Three short, three long, three short.
                "sos" -> List(3) { blink(170, 200) }.flatten() + Beat(0f, 250) + List(3) { blink(520, 200) }.flatten() +
                    Beat(0f, 250) + List(3) { blink(170, 200) }.flatten() + Beat(0f, 1300)
                "breathe" -> (0 until 40).map { Beat(((1 - kotlin.math.cos(it / 40.0 * 2 * Math.PI)) / 2).toFloat(), 90) }
                "random" -> List(8) { blink(r.nextLong(170, 700), r.nextLong(170, 900)) }.flatten()
                else -> emptyList()
            }
        }

        fun name(list: List<Pair<String, String>>, key: String) = list.firstOrNull { it.first == key }?.second ?: "Off"

        /** The settings an alarm really uses: its own, or [d] with the limits of its kind. */
        fun of(a: Alarm, d: Ring): Ring = a.ring ?: if (a.source == Alarm.SOURCE_CALENDAR) d.choosing() else d.copy(
            snoozes = when {
                a.snoozeMax >= 0 -> a.snoozeMax
                // This one has "Ask me again".
                a.role == Planner.TOMORROW -> 0
                else -> d.snoozes
            }
        )
    }

    /**
     * This alarm with the settings of [o], as far as both kinds have them: a notification ([chime]) only gives what is heard
     * and felt, and "Are you up?" ([up]) stays as it is here if one of the two can't show it.
     */
    fun given(o: Ring, chime: Boolean, up: Boolean, toChime: Boolean = false): Ring =
        if (toChime) copy(sound = if (chime) o.sound else sound, loudness = o.loudness, fade = minOf(o.soundIn, ChimeService.MOST_FADE), soundFade = 0)
        else if (chime) copy(sound = if (o.sound.isEmpty() || o.sound.startsWith("n_") || o.sound.startsWith(Sounds.NOTE)) sound else o.sound, loudness = o.loudness, fade = o.fade, soundFade = 0)
        else o.copy(up = if (up) o.up else this.up, upRing = if (up) o.upRing else this.upRing).let {
            // Copied settings without notes never wipe the notes written here.
            if (o.notesOn) it else it.copy(notesOn = notesOn, notes = notes, notesHush = notesHush, notesSec = notesSec, notesSize = notesSize)
        }

    /** Snoozed as often as he likes, for a time picked while it rings: how calendar alarms start. */
    fun choosing(minutes: Int = 0) = copy(choose = true, snoozes = NO_LIMIT, snoozeMinutes = minutes)

    /** Everything that is heard, felt or seen from [o]; snoozing stays as it is here. */
    fun withOutputOf(o: Ring) = copy(
        sound = o.sound, loudness = o.loudness, fade = o.fade, synced = o.synced, soundFade = o.soundFade, buzzFade = o.buzzFade, flashFade = o.flashFade, vibrate = o.vibrate, power = o.power, pace = o.pace,
        strobe = o.strobe, flash = o.flash, blink = o.blink, scene = o.scene, lightFade = o.lightFade, lightWhen = o.lightWhen, lightEnd = o.lightEnd,
        twoAfter = o.twoAfter, stepTwo = o.stepTwo, twoStop = o.twoStop
    )
}
