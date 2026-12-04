package cz.olda.tasks.data.share

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The whole read half of the shared contract, as statements over the tables this app already has.
 *
 * It is a separate unit from the provider on purpose: the awkward parts of answering a
 * `ContentResolver` — the day window, filtering a projection, a caller's own selection and order —
 * are decisions about text, and testing them here costs milliseconds instead of a phone. What the
 * cursor then actually contains is pinned by `InboxProviderReadTest` on the device.
 */
class InboxQueryTest {

    @Test fun everyContractColumnIsSelectedWhenNothingIsAsked() {
        val sql = InboxQuery.tasks(projection = null).sql

        InboxQuery.TASK_COLUMNS.forEach { column ->
            assertTrue("$column is not selected: $sql", sql.contains("AS `$column`"))
        }
    }

    @Test fun aColumnOutsideTheContractIsNeverSentToSqlite() {
        val sql = InboxQuery.tasks(projection = listOf("title", "nonsense")).sql

        assertTrue("the known column is gone", sql.contains("AS `title`"))
        assertFalse("a column nobody has heard of reached SQLite", sql.contains("nonsense"))
    }

    @Test fun aProjectionOfNothingButUnknownsFallsBackToEveryColumn() {
        val sql = InboxQuery.tasks(projection = listOf("nonsense", "rubbish")).sql

        InboxQuery.TASK_COLUMNS.forEach { column ->
            assertTrue("$column is not selected", sql.contains("AS `$column`"))
        }
    }

    @Test fun aWindowBecomesTwoBoundArguments() {
        val query = InboxQuery.tasks(projection = null, from = 10, to = 20)

        assertTrue("no window in $query", query.sql.contains("tasks.dueDate BETWEEN ? AND ?"))
        assertEquals(listOf<Any?>(10L, 20L), query.args)
    }

    @Test fun anOpenEndedWindowBindsOnlyTheEndItHas() {
        val fromOnly = InboxQuery.tasks(projection = null, from = 10)
        assertTrue(fromOnly.sql.contains("tasks.dueDate >= ?"))
        assertEquals(listOf<Any?>(10L), fromOnly.args)

        val toOnly = InboxQuery.tasks(projection = null, to = 20)
        assertTrue(toOnly.sql.contains("tasks.dueDate <= ?"))
        assertEquals(listOf<Any?>(20L), toOnly.args)
    }

    @Test fun noWindowBindsNothing() {
        val query = InboxQuery.tasks(projection = null)

        assertFalse("a window appeared from nowhere", query.sql.contains("dueDate >="))
        assertFalse(query.sql.contains("BETWEEN"))
        assertEquals(emptyList<Any?>(), query.args)
    }

    @Test fun aRowIdBecomesABoundArgumentOfItsOwn() {
        val query = InboxQuery.items(projection = null, rowId = 7)

        assertTrue(query.sql.contains("tasks.id = ?"))
        assertEquals(listOf<Any?>(7L), query.args)
    }

    @Test fun theDefaultOrderIsTheOneTheTaskAppsOwnDayQueriesUse() {
        val expected =
            "ORDER BY tasks.dueDate, tasks.dueMinute IS NULL, tasks.dueMinute, tasks.position, tasks.id"

        assertTrue(InboxQuery.tasks(projection = null).sql.endsWith(expected))
        assertTrue(InboxQuery.items(projection = null).sql.endsWith(expected))
        assertTrue(InboxQuery.goals(projection = null).sql.endsWith("ORDER BY goals.id"))
    }

    @Test fun aCallersOrderReplacesTheDefault() {
        val sql = InboxQuery.tasks(projection = null, sortOrder = "tasks.title").sql

        assertTrue(sql.endsWith("ORDER BY tasks.title"))
        assertFalse("the default is still there too", sql.contains("tasks.position"))
    }

    @Test fun aCallersSelectionIsBracketedAndItsArgumentsComeLast() {
        val query = InboxQuery.tasks(
            projection = null,
            from = 10,
            to = 20,
            selection = "title LIKE ?",
            selectionArgs = listOf("běh%"),
        )

        assertTrue("the selection is not bracketed: ${query.sql}", query.sql.contains("AND (title LIKE ?)"))
        assertEquals(listOf<Any?>(10L, 20L, "běh%"), query.args)
    }

    @Test fun aTaskKeepsItsRowWhenItsListIsGone() {
        // A left join, so a task whose list row has gone arrives with a null colour instead of
        // being dropped. A task missing from Do-day is the stale-task anti-goal in another hat.
        assertTrue(InboxQuery.tasks(projection = null).sql.contains("LEFT JOIN lists"))
    }

    @Test fun tasksAreTheLiveDatedOnesAndAreNotFilteredByDone() {
        val sql = InboxQuery.tasks(projection = null).sql

        assertTrue(sql.contains("tasks.deletedAt IS NULL"))
        assertTrue(sql.contains("tasks.dueDate IS NOT NULL"))
        assertFalse("a ticked task must still arrive, carrying done = 1", sql.contains("tasks.done = 0"))
    }

    @Test fun itemsAreTheUndatedOpenTopLevelTasksOfTheInboxList() {
        val sql = InboxQuery.items(projection = null).sql

        assertTrue(sql.contains("tasks.deletedAt IS NULL"))
        assertTrue(sql.contains("tasks.done = 0"))
        assertTrue(sql.contains("tasks.dueDate IS NULL"))
        assertTrue(sql.contains("tasks.parentTaskId IS NULL"))
        assertTrue(sql.contains("lists.isInbox = 1"))
    }

    @Test fun goalsLeaveOutTheOnesMarkedDeleted() {
        val sql = InboxQuery.goals(projection = null).sql

        assertTrue(sql.contains("FROM goals"))
        assertTrue(sql.contains("goals.deletedAt IS NULL"))
    }

    @Test fun theWishTravelsWithAnItemAndNotWithATask() {
        assertTrue(InboxQuery.ITEM_COLUMNS.contains(InboxContract.COL_WISHED_FOR_DATE))
        assertTrue(InboxQuery.ITEM_COLUMNS.contains(InboxContract.COL_WISHED_FOR_MINUTE))
        assertFalse(InboxQuery.TASK_COLUMNS.contains(InboxContract.COL_WISHED_FOR_DATE))
    }

    @Test fun theColumnNamesAreTheOnesTheSpecWrote() {
        assertEquals(
            listOf(
                "_id", "title", "due_date", "due_minute", "duration_minutes", "done",
                "goal_id", "list_color", "list_name", "updated_at",
            ),
            InboxQuery.TASK_COLUMNS,
        )
        assertEquals(
            listOf("_id", "title", "duration_minutes", "wished_for_date", "wished_for_minute", "updated_at"),
            InboxQuery.ITEM_COLUMNS,
        )
        assertEquals(
            listOf("_id", "title", "length_minutes", "times_per_period", "period", "updated_at"),
            InboxQuery.GOAL_COLUMNS,
        )
    }
}
