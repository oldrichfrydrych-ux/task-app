package cz.olda.tasks.ui.sound

/**
 * How high the second note of Hotovo sits: ticks that land close together climb a step each time,
 * so clearing five things in a row rises instead of repeating.
 *
 * [next] is asked **only when a Hotovo is actually about to be heard**. That is what makes "a tick
 * nobody heard does not advance the streak" true by construction rather than by a flag: a tick
 * silenced by the ringer or by Zvuky never reaches here.
 *
 * The clock is a parameter so the tests do not wait four seconds.
 */
class DoneStreak(private val now: () -> Long = System::currentTimeMillis) {

    private var step = 0
    private var previous: Long? = null

    /** The step for the Hotovo about to play, 0 to [HIGHEST], and the start of the next window. */
    fun next(): Int {
        val at = now()
        val last = previous
        step = if (last != null && at - last <= WINDOW_MILLIS) (step + 1).coerceAtMost(HIGHEST) else 0
        previous = at
        return step
    }

    /** Ends the run: Zpět undoes the completion it was part of, and Den splněn ends the day. */
    fun reset() {
        step = 0
        previous = null
    }

    private companion object {
        /** From the design: each further tick within four seconds climbs. */
        const val WINDOW_MILLIS = 4_000L

        /** Four steps up, and no further - the fifth file is the last one there is. */
        const val HIGHEST = 4
    }
}
