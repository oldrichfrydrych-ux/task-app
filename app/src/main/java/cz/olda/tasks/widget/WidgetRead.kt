package cz.olda.tasks.widget

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.coroutineContext

/**
 * How long everything one widget refresh has to read may take, all together.
 *
 * A broadcast receiver that has called `goAsync()` still has a deadline of its own, so this is a
 * budget for the whole refresh and not for each query in it: two reads of eight seconds each
 * would be sixteen, which is past the point where Android stops waiting. The first read on a
 * phone that has just booted can be the one that creates the database, which is why it is
 * seconds rather than milliseconds.
 */
internal const val WidgetReadTimeoutMs = 8_000L

/**
 * A widget's read of the database: the answer, or null when there is none to be had.
 *
 * Both widgets do their work in a coroutine launched from `goAsync()`, which belongs to no
 * lifecycle and has no handler. An exception there is not a lost refresh - it is an uncaught
 * throw that takes the process with it, so Olda would see "Tasks keeps stopping" because a
 * widget on his home screen refreshed itself while the database was being restored. A refresh
 * he never asked for must never be able to do that; drawing yesterday's numbers, or the fallback
 * colours, is the smaller failure by far.
 *
 * Only this coroutine's own cancellation is let through, and that is a distinction with teeth: a
 * closed Room database answers a query by cancelling the scope the query was running in, so the
 * most ordinary failure here arrives as a `CancellationException` from somebody else's job.
 * Rethrowing those would be the very crash this function exists to prevent, while swallowing our
 * own would leave this coroutine drawing widgets past the scope that owns it. `ensureActive` asks
 * the only question that tells them apart: is it *us* that is being torn down?
 */
internal suspend fun <T> widgetRead(
    within: Long = WidgetReadTimeoutMs,
    read: suspend () -> T,
): T? = try {
    withTimeoutOrNull(within) { read() }
} catch (failed: Throwable) {
    coroutineContext.ensureActive()
    null
}
