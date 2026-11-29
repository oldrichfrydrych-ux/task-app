package cz.olda.tasks.data.sync

/**
 * What one sync run did. Settings shows the last one; the tests assert on it.
 *
 * [error] is null for a run that finished. A run that could not start because nobody is signed in
 * is **not** an error — it is [NOTHING], because a signed-out app syncing nothing is correct
 * behaviour rather than a fault to report.
 */
data class SyncOutcome(
    val pushed: Int = 0,
    val pulled: Int = 0,
    val deletedHere: Int = 0,
    val deletedThere: Int = 0,
    val listsCreated: Int = 0,
    val error: String? = null,
) {
    val failed: Boolean get() = error != null

    companion object {
        /** A run that had nothing to do, or nobody to do it for. */
        val NOTHING = SyncOutcome()
    }
}
