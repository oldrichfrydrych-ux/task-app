package cz.olda.tasks.widget

/** The most rows this layout has, whatever the box: `widget_inbox.xml` draws three. */
internal const val RowsShown = 3

/**
 * The layout's own numbers, from `widget_inbox.xml`. They live here so [rowsThatFit] can do its
 * arithmetic without a view to measure - a widget is drawn in the launcher's process, and the
 * provider never holds one.
 */
private const val PaddingDp = 20f // 10 top + 10 bottom
private const val HeaderSp = 13f
private const val RowSp = 13f
private const val MoreSp = 12f
private const val FirstRowMarginDp = 8f
private const val RowMarginDp = 4f
private const val MoreMarginDp = 4f

/**
 * A line of text at this size, in dp, generously: a `TextView`'s line is taller than its text
 * size, by an amount that depends on the font, and a widget that guesses low draws its last row
 * outside the box where the launcher clips it. Guessing high costs a row that would have fitted.
 */
private const val LineFactor = 1.4f

private fun line(sp: Float, fontScale: Float): Float = sp * fontScale * LineFactor

private fun rowCost(index: Int, fontScale: Float): Float =
    (if (index == 0) FirstRowMarginDp else RowMarginDp) + line(RowSp, fontScale)

/**
 * How many titles a box [heightDp] tall has room for at [fontScale].
 *
 * A row that does not fit is not a row that wraps - every row is one ellipsized line - it is a
 * row drawn past the bottom of the widget, where the launcher simply cuts it off. At the top of
 * Android's text-size slider the three rows and the "+N more" line want about 190 dp, and this
 * widget can be resized down to 110; so the widget asks for the rows it can actually show, and
 * says the rest as a number. "Three and a bit cut off" is the worst of the three answers.
 *
 * Pure arithmetic over the layout's own constants, so it runs without a phone - and so the
 * provider can work it out for each instance, which is the only place that knows how big that
 * instance is.
 */
internal fun rowsThatFit(heightDp: Int, fontScale: Float, titles: Int = RowsShown): Int {
    val forRows = heightDp - PaddingDp - line(HeaderSp, fontScale)
    val maxRows = minOf(titles, RowsShown)
    var rows = 0
    var used = 0f
    while (rows < maxRows && used + rowCost(rows, fontScale) <= forRows) {
        used += rowCost(rows, fontScale)
        rows++
    }
    // Whatever is left out is said as "+N more", and that line needs room of its own - which is
    // why the title count is a parameter: with nothing cut off there is no line to pay for. One
    // title fewer beats a count the box cuts off; the count is the reason the widget is there.
    val moreLine = MoreMarginDp + line(MoreSp, fontScale)
    while (rows > 0 && titles > rows && used + moreLine > forRows) {
        rows--
        used -= rowCost(rows, fontScale)
    }
    return rows
}

/** What the Inbox widget draws: the whole count, the rows that fit, and the rest as a number. */
data class InboxWidgetContent(val count: Int, val titles: List<String>, val more: Int)

/**
 * The Inbox, as a 2x2 box can show it.
 *
 * [count] is the whole list, not the part on screen - the number is the reason the widget is
 * there, so it has to be the real one. [shown] is how many rows this instance of the widget has
 * room for, which [rowsThatFit] works out from its height and Olda's text size; the default is
 * the layout's three, for the callers that are only asking what the content looks like.
 */
fun inboxWidgetContent(titles: List<String>, shown: Int = RowsShown): InboxWidgetContent =
    InboxWidgetContent(
        count = titles.size,
        titles = titles.take(shown),
        more = (titles.size - shown).coerceAtLeast(0),
    )
