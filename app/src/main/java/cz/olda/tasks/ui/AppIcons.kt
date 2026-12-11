package cz.olda.tasks.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The handful of icons this app needs, drawn here rather than pulled from an icon
 * library, so the build keeps its short dependency list. Paths are filled 24x24
 * shapes; `Icon` tints them with the current content colour.
 */
object AppIcons {

    /** Calendar: the Today tab. */
    val Today: ImageVector = filledIcon(
        name = "Today",
        pathData = "M9 11H7v2h2v-2zm4 0h-2v2h2v-2zm4 0h-2v2h2v-2zm2-7h-1V2h-2v2H8V2H6v2H5" +
            "c-1.11 0-1.99.9-1.99 2L3 20c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2z" +
            "m0 16H5V9h14v11z",
    )

    /**
     * The calendar without its dots: everything that stays put while a page turns. Together with
     * [CalendarDots] it draws exactly [Today], split so the page can move on its own.
     */
    val CalendarFrame: ImageVector = filledIcon(
        name = "CalendarFrame",
        pathData = "M19 4h-1V2h-2v2H8V2H6v2H5c-1.11 0-1.99.9-1.99 2L3 20c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2" +
            "V6c0-1.1-.9-2-2-2zm0 16H5V9h14v11z",
    )

    /** The three dots inside the calendar: the page that turns. */
    val CalendarDots: ImageVector = filledIcon(
        name = "CalendarDots",
        pathData = "M9 11H7v2h2v-2zm4 0h-2v2h2v-2zm4 0h-2v2h2v-2z",
    )

    /** Clock: the Upcoming tab. */
    val Upcoming: ImageVector = filledIcon(
        name = "Upcoming",
        pathData = "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12" +
            "S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8z" +
            "m.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z",
    )

    /** Tray: the Inbox tab. */
    val Inbox: ImageVector = filledIcon(
        name = "Inbox",
        pathData = "M19 3H4.99c-1.11 0-1.98.89-1.98 2L3 19c0 1.1.88 2 1.99 2H19c1.1 0 2-.9 2-2" +
            "V5c0-1.1-.9-2-2-2zm0 12h-4c0 1.66-1.35 3-3 3s-3-1.34-3-3H4.99V5H19v10z",
    )

    /**
     * Four tiles: the Lists tab. The mockups' own glyph for it, and the one thing on the bar that
     * is not a row of text - which is the point, since every other screen in the app is rows.
     * The bar draws it as four separate tiles so the wave can run through them; this is the
     * whole shape, for anything that needs one.
     */
    val Lists: ImageVector = filledIcon(
        name = "Lists",
        pathData = "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z",
    )

    private const val StopwatchButtonPath = "M15 1H9v2h6V1z"
    private const val StopwatchHandPath = "M11 14h2V8h-2v6z"
    private const val StopwatchRingPath =
        "M19.03 7.39l1.42-1.42c-.43-.51-.9-.99-1.41-1.41l-1.42 1.42C16.07 4.74 14.12 4 12 4" +
            "c-4.97 0-9 4.03-9 9s4.02 9 9 9 9-4.03 9-9c0-2.12-.74-4.07-1.97-5.61z" +
            "M12 20c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z"

    /**
     * Stopwatch: the Focus tab. A ring with a button on top and one hand, which is what the screen
     * it opens counts and a shape no other tab on the bar resembles. The bar draws it in three
     * pieces so the hand can sweep and the button can be pressed; this is the whole shape, built
     * from the same three paths so the two can never differ.
     */
    val Focus: ImageVector = filledIcon(
        name = "Focus",
        pathData = StopwatchButtonPath + StopwatchHandPath + StopwatchRingPath,
    )

    /** The stopwatch's button: the part that is pressed to start it. */
    val StopwatchButton: ImageVector = filledIcon(name = "StopwatchButton", pathData = StopwatchButtonPath)

    /** The stopwatch's hand: the part that sweeps. Drawn upright, pivoting on the ring's centre. */
    val StopwatchHand: ImageVector = filledIcon(name = "StopwatchHand", pathData = StopwatchHandPath)

    /** The stopwatch's ring, with the small tick at its shoulder: what stays put. */
    val StopwatchRing: ImageVector = filledIcon(name = "StopwatchRing", pathData = StopwatchRingPath)

    /** Plus: the add button. */
    val Add: ImageVector = filledIcon(
        name = "Add",
        pathData = "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z",
    )

    /** Tick: a completed task, inside its ring. */
    val Check: ImageVector = filledIcon(
        name = "Check",
        pathData = "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z",
    )

    /** Chevron: a row that leads somewhere, such as Today's row for tomorrow. */
    val Chevron: ImageVector = filledIcon(
        name = "Chevron",
        pathData = "M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z",
    )

    /** Magnifying glass: opens search. */
    val Search: ImageVector = filledIcon(
        name = "Search",
        pathData = "M15.5 14h-.79l-.28-.27C15.41 12.59 16 11.11 16 9.5 16 5.91 13.09 3 9.5 3S3 5.91 3 9.5 5.91 16 9.5 16" +
            "c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z",
    )

    /** Cross: clears the search field. */
    val Clear: ImageVector = filledIcon(
        name = "Clear",
        pathData = "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z",
    )

    /** Arrow pointing left: back from a detail screen. */
    val Back: ImageVector = filledIcon(
        name = "Back",
        pathData = "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z",
    )

    /** Arrow pointing right: the swipe pill for *Zítra*, a task pushed one day on. */
    val Forward: ImageVector = filledIcon(
        name = "Forward",
        pathData = "M12 4l-1.41 1.41L16.17 11H4v2h12.17l-5.58 5.59L12 20l8-8z",
    )

    /** Bin: the swipe pill and the row sheet's *Smazat*. */
    val Delete: ImageVector = filledIcon(
        name = "Delete",
        pathData = "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z",
    )

    /**
     * Two arrows round a loop: the mark every repeating task carries, on every screen that lists
     * tasks. Small and in the secondary text colour, so it never competes with the title.
     */
    val Repeat: ImageVector = filledIcon(
        name = "Repeat",
        pathData = "M7 7h10v3l4-4-4-4v3H5v6h2V7zm10 10H7v-3l-4 4 4 4v-3h12v-6h-2v4z",
    )
}

private fun filledIcon(name: String, pathData: String): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        addPath(pathData = addPathNodes(pathData), fill = SolidColor(Color.Black))
    }.build()
