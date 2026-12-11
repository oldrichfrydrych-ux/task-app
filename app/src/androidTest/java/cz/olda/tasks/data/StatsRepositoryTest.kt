package cz.olda.tasks.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.stats.StatsPeriod
import cz.olda.tasks.data.stats.StatsRepository
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The statistics screen's rows, read out of Room.
 *
 * The counting itself is unit-tested in `data/stats`; what needs a database is the queries —
 * which rows they find, which they must not, and that the list's name and colour come from the
 * list **as it is now**.
 */
@RunWith(AndroidJUnit4::class)
class StatsRepositoryTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repo: TaskRepository
    private lateinit var lists: ListRepository
    private lateinit var stats: StatsRepository
    private var inbox = 0L

    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 12, 8)
    private val clock = Clock.fixed(today.atTime(14, 30).atZone(zone).toInstant(), zone)

    @Before
    fun open() = runBlocking<Unit> {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        repo = TaskRepository(db.taskDao(), clock)
        lists = ListRepository(db.listDao(), db.groupDao(), db.headingDao(), clock)
        inbox = lists.inboxId()
        stats = StatsRepository(db.taskDao(), lists, db.focusSessionDao(), clock)
    }

    @After
    fun close() = db.close()

    private suspend fun add(title: String, due: LocalDate? = null, listId: Long = inbox, minutes: Int? = null) =
        repo.add(title, listId, due, null, 4, durationMinutes = minutes)

    /** Completes the task and back-dates the stamp, which is the only way to test a period. */
    private suspend fun completeOn(id: Long, day: LocalDate) {
        repo.setDone(id, true, day.atTime(9, 0).atZone(zone).toInstant().toEpochMilli())
    }

    // --- which rows the queries find ---

    @Test
    fun aCompletionInTheWindowIsReturnedWithItsListsNameAndColour() = runBlocking {
        val work = lists.createList("Práce", colorHex = "#FF8A65")
        completeOn(add("Zavolat na úřad", listId = work), today)

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals(1, summary.doneTotal)
        assertEquals("Práce", summary.shares.single().name)
        assertEquals("#FF8A65", summary.shares.single().colorHex)
    }

    @Test
    fun aCompletionOutsideTheWindowIsNot() = runBlocking {
        completeOn(add("Starý úkol"), today.minusDays(20))
        completeOn(add("Dnešní úkol"), today)

        assertEquals(1, stats.observe(StatsPeriod.Week).first().doneTotal)
        assertEquals(2, stats.observe(StatsPeriod.Month).first().doneTotal)
    }

    @Test
    fun aSoftDeletedCompletionIsNotCounted() = runBlocking {
        val id = add("Vyhozený")
        completeOn(id, today)
        repo.softDelete(id)

        assertEquals(0, stats.observe(StatsPeriod.Week).first().doneTotal)
    }

    @Test
    fun aTaskStillDoneButWithNoStampIsNotCounted() = runBlocking {
        db.taskDao().insert(
            TaskEntity(
                title = "Bez značky",
                titleNormalised = "bez znacky",
                notesNormalised = "",
                listId = inbox,
                done = true,
                completedAt = null,
            ),
        )

        assertEquals("a done task with no stamp belongs to no day", 0, stats.observe(StatsPeriod.Week).first().doneTotal)
    }

    @Test
    fun anOpenTaskIsNotACompletion() = runBlocking {
        add("Ještě ne", due = today)

        assertEquals(0, stats.observe(StatsPeriod.Week).first().doneTotal)
    }

    // --- the All period ---

    @Test
    fun earliestCompletionDrivesTheAllPeriod() = runBlocking {
        completeOn(add("Nejstarší"), today.minusDays(15))
        completeOn(add("Dnešní"), today)

        val summary = stats.observe(StatsPeriod.All).first()

        assertEquals(2, summary.doneTotal)
        assertEquals("sixteen days, both ends included", 16, summary.perDay.size)
    }

    @Test
    fun allWithNothingCompletedIsTodayAlone() = runBlocking {
        add("Nic hotového")

        val summary = stats.observe(StatsPeriod.All).first()

        assertEquals(1, summary.perDay.size)
        assertEquals(0, summary.doneTotal)
    }

    @Test
    fun theSummaryReflectsATickOnTheNextRead() = runBlocking {
        val id = add("Zalít kytky", due = today)
        assertEquals(0, stats.observe(StatsPeriod.Week).first().doneTotal)

        repo.setDone(id, true)

        assertEquals(1, stats.observe(StatsPeriod.Week).first().doneTotal)
    }

    // --- Review Focus 4: the list as it is now ---

    @Test
    fun aCompletionWhoseListWasRecolouredShowsTheColourItHasNow() = runBlocking {
        val work = lists.createList("Práce", colorHex = "#FF8A65")
        completeOn(add("Hotovo", listId = work), today)

        lists.recolourList(work, "#4DB6AC")

        assertEquals("#4DB6AC", stats.observe(StatsPeriod.Week).first().shares.single().colorHex)
    }

    @Test
    fun aCompletionWhoseListWasRenamedShowsTheNameItHasNow() = runBlocking {
        val work = lists.createList("Práce")
        completeOn(add("Hotovo", listId = work), today)

        lists.renameList(work, "Firma")

        assertEquals("Firma", stats.observe(StatsPeriod.Week).first().shares.single().name)
    }

    /**
     * Deleting a list moves its **live** tasks to the Inbox and leaves trashed ones behind, so a
     * task restored afterwards still points at a list that is soft-deleted. The query must not
     * filter the list's own `deletedAt`, or that completion would lose its name.
     */
    @Test
    fun aCompletionWhoseListWasSoftDeletedKeepsItsNameAndCountsInDone() = runBlocking {
        val work = lists.createList("Práce", colorHex = "#FF8A65")
        val id = add("Hotovo", listId = work)
        repo.softDelete(id)
        lists.deleteList(work)
        repo.restore(id)
        completeOn(id, today)
        // Without this the test could pass against a list that is still live, and prove nothing.
        assertNotNull("the list must really be deleted", db.listDao().getList(work)!!.deletedAt)
        assertEquals("and the task must still point at it", work, db.taskDao().getTask(id)!!.listId)

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals(1, summary.doneTotal)
        assertEquals("Práce", summary.shares.single().name)
    }

    // --- the waiting panel ---

    @Test
    fun inboxWithoutADayFindsTheSeededInboxList() = runBlocking {
        add("Bez data")
        add("Taky bez data")
        add("S datem", due = today)
        add("Jinde bez data", listId = lists.createList("Práce"))

        assertEquals(2, stats.observe(StatsPeriod.Week).first().inboxWithoutADay)
    }

    @Test
    fun overdueAndItsOldestComeFromTodayNotFromTheWindow() = runBlocking {
        add("Dávno", due = today.minusDays(40))
        add("Včera", due = today.minusDays(1))
        add("Dnes", due = today)

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals("overdue is the present, not the period", 2, summary.overdueOpen)
        assertEquals(40, summary.oldestOverdueDays)
    }

    @Test
    fun aDoneTaskIsNotOverdue() = runBlocking {
        completeOn(add("Hotovo pozdě", due = today.minusDays(3)), today)

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals(0, summary.overdueOpen)
        assertNull(summary.oldestOverdueDays)
        assertEquals(1, summary.late)
    }

    // --- planned time ---

    @Test
    fun plannedTimeAddsTheOpenWorkStillDueInTheWindow() = runBlocking {
        repeat(5) { completeOn(add("Hotovo $it", due = today, minutes = 30), today) }
        add("Čeká", due = today, minutes = 45)

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals(150, summary.completedPlannedMinutes)
        assertEquals(195, summary.plannedMinutes)
    }

    @Test
    fun plannedTimeStaysQuietUnderFiveLengths() = runBlocking {
        repeat(4) { completeOn(add("Hotovo $it", minutes = 30), today) }

        assertNull(stats.observe(StatsPeriod.Week).first().plannedMinutes)
    }

    // --- focus time ---

    private fun at(day: LocalDate, hour: Int, minute: Int = 0): Long =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private suspend fun session(
        taskId: Long?,
        start: Long,
        end: Long?,
        paused: Long = 0,
    ) = db.focusSessionDao().insert(
        FocusSessionEntity(
            taskId = taskId, startedAt = start, endedAt = end, pausedAt = null,
            pausedMillis = paused, mode = FocusMode.STOPWATCH, plannedMillis = null,
        ),
    )

    @Test
    fun focusTimeIsReadThroughTheTaskToItsListAsItIsNow() = runBlocking {
        val work = lists.createList("Práce", colorHex = "#FF8A65")
        val task = add("Napsat zprávu", listId = work)
        session(task, at(today, 9), at(today, 9, 25), paused = 5 * 60_000L)

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals(20 * 60_000L, summary.focusMillis)
        assertEquals("Práce", summary.focusByList.single().name)
        assertEquals("#FF8A65", summary.focusByList.single().colorHex)
        assertEquals("Napsat zprávu", summary.focusBusiestTasks.single().title)
    }

    @Test
    fun theRunningSessionIsNotFocusTime() = runBlocking {
        val task = add("Napsat zprávu")
        session(task, at(today, 9), at(today, 9, 10))
        session(task, at(today, 13), end = null)

        assertEquals(10 * 60_000L, stats.observe(StatsPeriod.Week).first().focusMillis)
    }

    @Test
    fun aSessionWithNoTaskIsStillCounted() = runBlocking {
        session(null, at(today, 9), at(today, 9, 31))

        val summary = stats.observe(StatsPeriod.Week).first()

        assertEquals(31 * 60_000L, summary.focusMillis)
        assertEquals(emptyList<Any>(), summary.focusByList)
    }

    @Test
    fun aSessionBeforeTheWindowIsNotCounted() = runBlocking {
        session(null, at(today.minusDays(10), 9), at(today.minusDays(10), 10))

        assertEquals(0L, stats.observe(StatsPeriod.Week).first().focusMillis)
        assertEquals(60 * 60_000L, stats.observe(StatsPeriod.Month).first().focusMillis)
    }

    // --- All reaches back to the first focus, not only to the first completion ---

    @Test
    fun allCountsFocusThatStartedBeforeTheFirstCompletionInFull() = runBlocking {
        completeOn(add("Hotovo"), today)
        session(null, at(today.minusDays(20), 9), at(today.minusDays(20), 10))

        val summary = stats.observe(StatsPeriod.All).first()

        assertEquals(60 * 60_000L, summary.focusMillis)
        assertEquals(today.minusDays(20).toEpochDay(), summary.focusFromDay)
        // The Done panel's own window is still the first completion: focus must not stretch its average.
        assertEquals(today.toEpochDay(), summary.fromDay)
    }

    @Test
    fun allCountsFocusWhenNothingWasEverCompleted() = runBlocking {
        session(null, at(today.minusDays(3), 9), at(today.minusDays(3), 9, 45))
        session(null, at(today, 8), at(today, 8, 15))

        val summary = stats.observe(StatsPeriod.All).first()

        assertEquals(60 * 60_000L, summary.focusMillis)
    }
}
