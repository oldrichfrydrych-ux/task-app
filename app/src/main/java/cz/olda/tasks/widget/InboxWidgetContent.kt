package cz.olda.tasks.widget

/** How many rows a 2x2 widget has room for. */
private const val RowsShown = 3

/** What the Inbox widget draws: the whole count, the rows that fit, and the rest as a number. */
data class InboxWidgetContent(val count: Int, val titles: List<String>, val more: Int)

/**
 * The Inbox, as a 2x2 box can show it.
 *
 * [count] is the whole list, not the part on screen - the number is the reason the widget is
 * there, so it has to be the real one. [shown] is a parameter rather than a constant only so the
 * test can say three out loud; nothing passes anything else.
 */
fun inboxWidgetContent(titles: List<String>, shown: Int = RowsShown): InboxWidgetContent =
    InboxWidgetContent(
        count = titles.size,
        titles = titles.take(shown),
        more = (titles.size - shown).coerceAtLeast(0),
    )
