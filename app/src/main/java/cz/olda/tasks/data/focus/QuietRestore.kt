package cz.olda.tasks.data.focus

/**
 * What quiet mode does with the phone's do-not-disturb filter, as two pure rules.
 *
 * The numbers are Android's `INTERRUPTION_FILTER_*` constants, copied here because `data/` may not
 * import `android.*`; `QuietMode` (in `platform/`) is the one place that talks to the system.
 * Nothing in the app compares these against the real constants - it cannot, from here - so
 * `QuietFiltersTest`, a device test, is what holds them to it.
 */
object QuietRestore {
    const val FILTER_ALL = 1
    const val FILTER_PRIORITY = 2

    /**
     * Whether quiet mode may take over, given the filter that is on now. Only when nothing is
     * filtered: if Do Not Disturb is already on, he turned it on, the app does not own it and must
     * not switch it off at the end as though it had.
     */
    fun mayEngage(current: Int): Boolean = current == FILTER_ALL

    /**
     * The filter to put back, or null for "leave the phone alone".
     *
     * Nothing is restored while a session is running **or a break is open**: a break is still
     * focusing, and putting the sound back in the middle of it is the bug this rule exists for. And
     * nothing is restored if the filter is no longer the one the app set: he changed it by hand
     * since, and the app does not undo his choice.
     *
     * [hasRunning] is `runHoldsTheQuiet`'s answer, so a **paused** session is not running for this
     * purpose and its filter does go back - pause means he has stepped out. This used to say "paused
     * counts", which left a session paused and never resumed holding his phone quiet for good, since
     * a paused session's elapsed time is frozen and no threshold could ever free it.
     */
    fun decide(stored: Int?, current: Int, hasRunning: Boolean, hasOpenBreak: Boolean): Int? {
        if (hasRunning || hasOpenBreak) return null
        if (stored == null) return null
        if (current != FILTER_PRIORITY) return null
        return stored
    }
}
