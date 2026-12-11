package cz.olda.tasks.data.focus

/**
 * What follows a finished Pomodoro round: how long the break is, whether it is the long one, and
 * the round count once this round is counted ([roundsDoneAfter] is 0 when the set is complete, so
 * the next round starts a new set).
 */
data class NextStep(val breakMillis: Long, val longBreak: Boolean, val roundsDoneAfter: Int)

/** The rhythm of a Pomodoro run: short breaks between rounds, a long one after each set. */
object FocusRun {
    const val DEFAULT_POMODORO_MILLIS = 25L * 60 * 1000
    const val DEFAULT_SHORT_BREAK_MILLIS = 5L * 60 * 1000
    const val DEFAULT_LONG_BREAK_MILLIS = 15L * 60 * 1000
    const val DEFAULT_ROUNDS_PER_SET = 4

    /**
     * The step after the round that has just ended, given the rounds completed **before** it
     * ([roundsDone], 0 for the first of a set). The round that ends the set — the [roundsPerSet]th,
     * or any later one when the setting was lowered mid-set — gets the long break and resets the
     * count. The break lengths default to the standard ones; the repository passes Olda's.
     */
    fun next(
        roundsDone: Int,
        roundsPerSet: Int,
        shortBreakMillis: Long = DEFAULT_SHORT_BREAK_MILLIS,
        longBreakMillis: Long = DEFAULT_LONG_BREAK_MILLIS,
    ): NextStep {
        val after = roundsDone.coerceAtLeast(0) + 1
        val endsSet = after >= roundsPerSet.coerceAtLeast(1)
        return NextStep(
            breakMillis = if (endsSet) longBreakMillis else shortBreakMillis,
            longBreak = endsSet,
            roundsDoneAfter = if (endsSet) 0 else after,
        )
    }
}
