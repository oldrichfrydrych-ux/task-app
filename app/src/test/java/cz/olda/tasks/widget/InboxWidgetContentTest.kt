package cz.olda.tasks.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Inbox widget's words, worked out without a phone.
 *
 * A 2x2 box holds three rows, so the fourth task onwards has to be a number. The count is the
 * whole Inbox and not the three shown: "3" on a widget hiding thirty-seven would be the
 * stale-count anti-goal wearing a different hat.
 */
class InboxWidgetContentTest {

    @Test
    fun anEmptyInboxIsZeroAndNoTitles() {
        assertEquals(
            InboxWidgetContent(count = 0, titles = emptyList(), more = 0),
            inboxWidgetContent(emptyList()),
        )
    }

    @Test
    fun oneTaskIsOneTitle() {
        assertEquals(
            InboxWidgetContent(count = 1, titles = listOf("Zavolat na úřad"), more = 0),
            inboxWidgetContent(listOf("Zavolat na úřad")),
        )
    }

    @Test
    fun threeTasksFillTheRowsExactly() {
        val titles = listOf("Zavolat na úřad", "Koupit mléko", "Vynést koše")
        assertEquals(
            InboxWidgetContent(count = 3, titles = titles, more = 0),
            inboxWidgetContent(titles),
        )
    }

    @Test
    fun aFourthTaskBecomesPlusOne() {
        val titles = listOf("Zavolat na úřad", "Koupit mléko", "Vynést koše", "Zalít kytky")
        assertEquals(
            InboxWidgetContent(count = 4, titles = titles.take(3), more = 1),
            inboxWidgetContent(titles),
        )
    }

    @Test
    fun fortyTasksBecomePlusThirtySeven() {
        val titles = List(40) { "Úkol $it" }
        assertEquals(
            InboxWidgetContent(count = 40, titles = titles.take(3), more = 37),
            inboxWidgetContent(titles),
        )
    }
}
