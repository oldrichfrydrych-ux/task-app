package cz.olda.tasks.ui.components

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import cz.olda.tasks.ui.AppIcons

/**
 * What a gesture on a task row can do.
 *
 * Four actions and "nothing", which is a side Olda has switched off. The stored names are what
 * reach the settings table; what they mean is this file's business, the way `SoundLevel`'s are,
 * so `data/` stays free of anything Phase 8 would have to port.
 *
 * Snooze is deliberately absent. It lives on the reminder's notification and means an hour there;
 * as a row gesture it would move the ring while leaving the task overdue, which is not what
 * reaching for a row to push it away means.
 */
enum class SwipeAction(val stored: String) {
    Done("done"),
    Tomorrow("tomorrow"),
    Reschedule("reschedule"),
    Delete("delete"),
    None("none");

    companion object {
        /**
         * Anything that is not one of the stored names reads as [default] — a value a later
         * version wrote in another shape, or a half-finished write. A row with no gesture and no
         * explanation is worse than a row with the gesture it shipped with.
         */
        fun fromStored(value: String?, default: SwipeAction): SwipeAction =
            entries.firstOrNull { it.stored == value } ?: default
    }
}

/** Which side of a row a gesture came from. */
enum class SwipeSide { Right, Left }

/**
 * Which action sits on which side. One mapping for the whole app, not one per screen: Olda never
 * asked to swipe differently on Hledání than on Dnes, and a gesture that changes meaning between
 * screens is worse than no gesture.
 */
data class SwipeMapping(val right: SwipeAction, val left: SwipeAction) {

    fun on(side: SwipeSide): SwipeAction = when (side) {
        SwipeSide.Right -> right
        SwipeSide.Left -> left
    }

    companion object {
        /** A tick goes the way a tick is drawn. */
        val Default = SwipeMapping(right = SwipeAction.Done, left = SwipeAction.Reschedule)
    }
}

/**
 * Puts [action] on [side], **swapping** when the other side already holds it.
 *
 * Olda's call on 4 December. Moving an action across is what he means by picking it on the other
 * side, so the side it came from takes what was there rather than ending up holding the same
 * action twice. [SwipeAction.None] is not an action and never swaps: both sides may be empty.
 */
fun SwipeMapping.withPick(side: SwipeSide, action: SwipeAction): SwipeMapping {
    val displaced = on(side)
    val swap = action != SwipeAction.None && on(other(side)) == action
    return when (side) {
        SwipeSide.Right -> SwipeMapping(right = action, left = if (swap) displaced else left)
        SwipeSide.Left -> SwipeMapping(right = if (swap) displaced else right, left = action)
    }
}

private fun other(side: SwipeSide) = when (side) {
    SwipeSide.Right -> SwipeSide.Left
    SwipeSide.Left -> SwipeSide.Right
}

/**
 * The mapping the rows on screen are reading, provided by the shell.
 *
 * The default is [SwipeMapping.Default] rather than one shared instance for the process, so a
 * screen composed without a shell — which is every screen test — swipes the way a fresh install
 * does instead of inheriting whatever a test elsewhere last wrote.
 *
 * Not `staticCompositionLocalOf`: that one does not track who reads it, so every change to the
 * mapping - the load at startup and each pick in Nastaveni - recomposed everything below the
 * shell rather than the rows that actually read it.
 */
val LocalSwipeMapping: ProvidableCompositionLocal<SwipeMapping> =
    compositionLocalOf { SwipeMapping.Default }

/**
 * The glyph for an action, wherever it is drawn: the swipe pill and the long-press sheet show the
 * same mark for the same thing, which is the whole reason this lives here rather than in either.
 */
internal fun SwipeAction.glyph(): ImageVector = when (this) {
    SwipeAction.Done -> AppIcons.Check
    SwipeAction.Tomorrow -> AppIcons.Forward
    SwipeAction.Reschedule -> AppIcons.Today
    SwipeAction.Delete -> AppIcons.Delete
    // Never drawn: a side set to Nic shows nothing at all.
    SwipeAction.None -> AppIcons.Check
}

/**
 * The mapping two stored rows mean, each falling back to its default when the row is missing or
 * holds a word this version does not know.
 *
 * One function, because two readers would be two chances to disagree: the shell provides what the
 * rows read, and Settings draws what the rows say.
 */
fun swipeMappingFrom(right: String?, left: String?): SwipeMapping = SwipeMapping(
    right = SwipeAction.fromStored(right, SwipeMapping.Default.right),
    left = SwipeAction.fromStored(left, SwipeMapping.Default.left),
)
