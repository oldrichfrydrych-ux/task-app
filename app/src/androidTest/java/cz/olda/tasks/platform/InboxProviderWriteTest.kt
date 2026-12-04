package cz.olda.tasks.platform

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.GoalEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.share.InboxContract
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/**
 * The five writes the contract allows, and the refusal for everything else.
 *
 * The one that matters most is the tick: it goes through `TaskRepository.setDone`, the one door
 * every completion in this app already goes through, so a repeat ticked from Do-day rolls to its
 * next occurrence here without the provider knowing that repeats exist. A test that wrote straight
 * at the table would pass while that was quietly broken, which is why
 * [tickingATaskGoesThroughTheDoorEveryCompletionUses] looks for the occurrence and not for a flag.
 *
 * Refusals are exceptions and not a zero count. Do-day never sends one — an unwritable column is
 * a bug on its side — and its `ProviderInbox` wraps every write in `runCatching`, so a refusal
 * cannot reach Olda's screen as a crash. What must never happen is a **half-applied** write, so
 * every refusal here also asserts that nothing changed.
 */
@RunWith(AndroidJUnit4::class)
class InboxProviderWriteTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var tasks: TaskRepository

    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(Instant.parse("2026-12-04T10:00:00Z"), zone)

    /** 2026-12-04, the day the fixed clock is on. */
    private val today = 20791L

    @Before fun open() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        tasks = TaskRepository(db.taskDao(), clock)
        InboxProvider.testParts = InboxProvider.Parts(db, tasks, clock)
    }

    @After fun close() {
        InboxProvider.testParts = null
        db.close()
    }

    // --- items ---------------------------------------------------------------------------------

    @Test fun anItemInsertedByDoDayLandsInTheInboxWithItsWish() {
        val values = ContentValues().apply {
            put(InboxContract.COL_TITLE, "Někdy koupit kolo")
            put(InboxContract.COL_DURATION_MINUTES, 90)
            put(InboxContract.COL_WISHED_FOR_DATE, 20795L)
            put(InboxContract.COL_WISHED_FOR_MINUTE, 540)
        }

        val row = context.contentResolver.insert(uri(InboxContract.PATH_ITEMS), values)

        assertNotNull("insert answered no address", row)
        val id = ContentUris.parseId(row!!)
        read(uri(InboxContract.PATH_ITEMS))!!.use { answer ->
            assertEquals(1, answer.count)
            assertTrue(answer.moveToFirst())
            assertEquals(id, answer.long(InboxContract.COL_ID))
            assertEquals("Někdy koupit kolo", answer.text(InboxContract.COL_TITLE))
            assertEquals(90L, answer.long(InboxContract.COL_DURATION_MINUTES))
            assertEquals(20795L, answer.long(InboxContract.COL_WISHED_FOR_DATE))
            assertEquals(540L, answer.long(InboxContract.COL_WISHED_FOR_MINUTE))
        }
        val stored = runBlocking { tasks.getTask(id) }!!
        assertEquals("it belongs to the Inbox", runBlocking { db.listDao().inboxId() }, stored.listId)
        assertNull("an item is undated, whatever day his line mentioned", stored.dueDate)
    }

    @Test fun anItemWithOnlyATitleIsEnough() {
        val values = ContentValues().apply { put(InboxContract.COL_TITLE, "Zavolat Petrovi") }

        val row = context.contentResolver.insert(uri(InboxContract.PATH_ITEMS), values)

        assertNotNull(row)
        val stored = runBlocking { tasks.getTask(ContentUris.parseId(row!!)) }!!
        assertNull(stored.wishedForDate)
        assertNull(stored.durationMinutes)
    }

    @Test fun anItemWithNoTitleIsRefusedAndNothingIsWritten() {
        val values = ContentValues().apply { put(InboxContract.COL_DURATION_MINUTES, 30) }

        assertThrows(IllegalArgumentException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_ITEMS), values)
        }

        assertEquals("a refused insert left a row behind", 0, count(uri(InboxContract.PATH_ITEMS)))
    }

    @Test fun aColumnThatIsNotTheContractsIsRefused() {
        val values = ContentValues().apply {
            put(InboxContract.COL_TITLE, "Někdy")
            put(InboxContract.COL_DONE, 1)
        }

        assertThrows(UnsupportedOperationException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_ITEMS), values)
        }

        assertEquals("a refused insert left a row behind", 0, count(uri(InboxContract.PATH_ITEMS)))
    }

    @Test fun deletingAnItemTakesItOutOfTheItemsAnswer() {
        val id = item("Někdy koupit kolo")

        val gone = context.contentResolver.delete(itemUri(id), null, null)

        assertEquals(1, gone)
        assertEquals(0, count(uri(InboxContract.PATH_ITEMS)))
    }

    @Test fun deletingAnItemThatIsAlreadyGoneAnswersZero() {
        val id = item("Někdy koupit kolo")
        context.contentResolver.delete(itemUri(id), null, null)

        assertEquals(
            "a row the task app has already taken is nobody's error",
            0,
            context.contentResolver.delete(itemUri(id), null, null),
        )
    }

    /**
     * **`…/items/<id>` deletes an Inbox item, never any task that happens to carry that id.**
     *
     * The read side is narrow — an item is a live, open, top-level task of the Inbox list with no
     * day — but the delete only asked whether a task with that id exists. One off-by-one in a
     * later Do-day, and a dated task of his would be soft-deleted through an address whose whole
     * meaning is "a line I captured and have not planned yet". The spec's non-goals put creating,
     * editing and deleting tasks outside this contract, and there is no cloud copy to get one
     * back from.
     */
    @Test fun deletingThroughTheItemsAddressCannotTouchADatedTask() {
        val id = dated("Zubař", dueDate = today)

        val gone = context.contentResolver.delete(itemUri(id), null, null)

        assertEquals("a dated task is not an Inbox item", 0, gone)
        assertEquals("and it is still there", 1, count(taskUri(id)))
    }

    // --- ticking -------------------------------------------------------------------------------

    @Test fun tickingATaskGoesThroughTheDoorEveryCompletionUses() {
        val id = dated("Běhat", dueDate = today, recurrence = "FREQ=DAILY")

        val touched = context.contentResolver.update(
            taskUri(id),
            ContentValues().apply { put(InboxContract.COL_DONE, 1) },
            null,
            null,
        )

        assertEquals(1, touched)
        assertTrue("the task was not ticked", runBlocking { tasks.getTask(id) }!!.done)
        // The occurrence the completion created, found among the dated tasks rather than at a
        // guessed id: what proves the write went through the repository is that it exists at all.
        val next = read(uri(InboxContract.PATH_TASKS))!!.use { answer ->
            generateSequence { if (answer.moveToNext()) answer else null }
                .map { Triple(it.long(InboxContract.COL_ID), it.long(InboxContract.COL_DONE), it.long(InboxContract.COL_DUE_DATE)) }
                .firstOrNull { (row, done, _) -> row != id && done == 0L }
        }
        assertNotNull("a repeat ticked through the provider must roll to its next day", next)
        assertTrue("and land later than the occurrence that was ticked", next!!.third > today)
    }

    @Test fun untickingATaskReopensIt() {
        val id = dated("Umyté nádobí", dueDate = today, done = true)

        val touched = context.contentResolver.update(
            taskUri(id),
            ContentValues().apply { put(InboxContract.COL_DONE, 0) },
            null,
            null,
        )

        assertEquals(1, touched)
        assertTrue("the task is still done", !runBlocking { tasks.getTask(id) }!!.done)
    }

    @Test fun tickingATaskThatIsNotThereAnswersZero() {
        assertEquals(
            0,
            context.contentResolver.update(
                taskUri(999),
                ContentValues().apply { put(InboxContract.COL_DONE, 1) },
                null,
                null,
            ),
        )
    }

    @Test fun anUpdateCarryingAnythingButDoneIsRefusedAndTheTaskIsUntouched() {
        val id = dated("Zavolat Petrovi", dueDate = today)
        val values = ContentValues().apply {
            put(InboxContract.COL_DONE, 1)
            put(InboxContract.COL_TITLE, "Něco jiného")
        }

        assertThrows(UnsupportedOperationException::class.java) {
            context.contentResolver.update(taskUri(id), values, null, null)
        }

        val stored = runBlocking { tasks.getTask(id) }!!
        assertEquals("the title was changed anyway", "Zavolat Petrovi", stored.title)
        assertTrue("and it was ticked anyway", !stored.done)
    }

    // --- goals ---------------------------------------------------------------------------------

    @Test fun aGoalInsertedComesBackFromTheGoalsAddress() {
        val row = context.contentResolver.insert(uri(InboxContract.PATH_GOALS), goalValues())

        assertNotNull(row)
        read(uri(InboxContract.PATH_GOALS))!!.use { answer ->
            assertEquals(1, answer.count)
            assertTrue(answer.moveToFirst())
            assertEquals(ContentUris.parseId(row!!), answer.long(InboxContract.COL_ID))
            assertEquals("Běh", answer.text(InboxContract.COL_TITLE))
            assertEquals(45L, answer.long(InboxContract.COL_LENGTH_MINUTES))
            assertEquals(2L, answer.long(InboxContract.COL_TIMES_PER_PERIOD))
            assertEquals("WEEK", answer.text(InboxContract.COL_PERIOD))
            assertEquals("stamped with the clock", clock.millis(), answer.long(InboxContract.COL_UPDATED_AT))
        }
    }

    @Test fun aGoalWithAPeriodNobodyKnowsIsRefusedAndNoRowIsWritten() {
        val values = goalValues().apply { put(InboxContract.COL_PERIOD, "FORTNIGHT") }

        assertThrows(IllegalArgumentException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_GOALS), values)
        }

        assertEquals(0, count(uri(InboxContract.PATH_GOALS)))
    }

    @Test fun aGoalInsertMissingAColumnIsRefused() {
        val values = goalValues().apply { remove(InboxContract.COL_TIMES_PER_PERIOD) }

        assertThrows(IllegalArgumentException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_GOALS), values)
        }

        assertEquals(0, count(uri(InboxContract.PATH_GOALS)))
    }

    @Test fun updatingAndDeletingAGoalAnswerTheRowsTheyTouched() {
        val id = runBlocking {
            db.goalDao().insert(
                GoalEntity(title = "Běh", lengthMinutes = 45, timesPerPeriod = 2, period = "WEEK"),
            )
        }
        val changed = goalValues().apply {
            put(InboxContract.COL_TITLE, "Běh delší")
            put(InboxContract.COL_LENGTH_MINUTES, 60)
            put(InboxContract.COL_PERIOD, "MONTH")
        }

        assertEquals(1, context.contentResolver.update(goalUri(id), changed, null, null))
        read(goalUri(id))!!.use { answer ->
            assertTrue(answer.moveToFirst())
            assertEquals("Běh delší", answer.text(InboxContract.COL_TITLE))
            assertEquals(60L, answer.long(InboxContract.COL_LENGTH_MINUTES))
            assertEquals("MONTH", answer.text(InboxContract.COL_PERIOD))
        }

        assertEquals(1, context.contentResolver.delete(goalUri(id), null, null))
        assertEquals(0, count(uri(InboxContract.PATH_GOALS)))
        assertEquals("the second delete has nothing to take", 0, context.contentResolver.delete(goalUri(id), null, null))
    }

    // --- everything else -----------------------------------------------------------------------
    /**
     * A goal's numbers have to mean something.
     *
     * Nothing downstream checks them: Do-day's `Suggest` skips a goal whose length is zero or
     * less, so a goal typed as "-5 minutes twice a week" would be stored, listed, and silently
     * never suggested — a cíl that exists and does nothing, with nothing on screen to say why.
     * Better refused at the door, where the write came from.
     */
    @Test fun aGoalWithNumbersThatMeanNothingIsRefusedAndNoRowIsWritten() {
        val backwards = goalValues().apply { put(InboxContract.COL_LENGTH_MINUTES, -5) }
        assertThrows("a goal cannot take -5 minutes", IllegalArgumentException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_GOALS), backwards)
        }

        val never = goalValues().apply { put(InboxContract.COL_TIMES_PER_PERIOD, 0) }
        assertThrows("nor happen zero times a week", IllegalArgumentException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_GOALS), never)
        }

        assertEquals(0, count(uri(InboxContract.PATH_GOALS)))
    }

    /**
     * An edit may carry only what changed.
     *
     * Do-day's goal sheet sends all four columns, so nothing needs this yet — but demanding all
     * four means any later screen that nudges one number has to read the row back first and
     * resend the other three, and a resend is a chance to overwrite something that changed in
     * between. What is not in the write keeps the value it had.
     */
    @Test fun aGoalEditMayCarryOnlyTheColumnThatChanged() {
        val id = runBlocking {
            db.goalDao().insert(
                GoalEntity(title = "Běh", lengthMinutes = 45, timesPerPeriod = 2, period = "WEEK"),
            )
        }

        val touched = context.contentResolver.update(
            goalUri(id),
            ContentValues().apply { put(InboxContract.COL_LENGTH_MINUTES, 30) },
            null,
            null,
        )

        assertEquals(1, touched)
        read(goalUri(id))!!.use { answer ->
            assertTrue(answer.moveToFirst())
            assertEquals("the title it had", "Běh", answer.text(InboxContract.COL_TITLE))
            assertEquals(30L, answer.long(InboxContract.COL_LENGTH_MINUTES))
            assertEquals("the count it had", 2L, answer.long(InboxContract.COL_TIMES_PER_PERIOD))
            assertEquals("the period it had", "WEEK", answer.text(InboxContract.COL_PERIOD))
        }
    }

    /** A goal that is not there takes nothing, however little the write carries. */
    @Test fun anEditOfAGoalThatIsNotThereAnswersZero() {
        assertEquals(
            0,
            context.contentResolver.update(
                goalUri(404),
                ContentValues().apply { put(InboxContract.COL_TITLE, "Nic") },
                null,
                null,
            ),
        )
    }


    @Test fun writingToAReadOnlyAddressIsRefused() {
        assertThrows("a task may not be created from Do-day", UnsupportedOperationException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_TASKS), ContentValues())
        }
        assertThrows("an item may not be edited, only made and taken", UnsupportedOperationException::class.java) {
            context.contentResolver.update(itemUri(1), ContentValues(), null, null)
        }
        assertThrows("the whole goals table may not be deleted", UnsupportedOperationException::class.java) {
            context.contentResolver.delete(uri(InboxContract.PATH_GOALS), null, null)
        }
        assertThrows("nor may the version be written", UnsupportedOperationException::class.java) {
            context.contentResolver.insert(uri(InboxContract.PATH_VERSION), ContentValues())
        }
    }

    // --- the fixture ---------------------------------------------------------------------------

    private fun uri(path: String): Uri =
        Uri.parse("content://${InboxProvider.authority(context)}/$path")

    private fun itemUri(id: Long): Uri = ContentUris.withAppendedId(uri(InboxContract.PATH_ITEMS), id)

    private fun taskUri(id: Long): Uri = ContentUris.withAppendedId(uri(InboxContract.PATH_TASKS), id)

    private fun goalUri(id: Long): Uri = ContentUris.withAppendedId(uri(InboxContract.PATH_GOALS), id)

    private fun read(uri: Uri): Cursor? = context.contentResolver.query(uri, null, null, null, null)

    private fun count(uri: Uri): Int = read(uri)!!.use { it.count }

    private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))

    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))

    private fun goalValues(): ContentValues = ContentValues().apply {
        put(InboxContract.COL_TITLE, "Běh")
        put(InboxContract.COL_LENGTH_MINUTES, 45)
        put(InboxContract.COL_TIMES_PER_PERIOD, 2)
        put(InboxContract.COL_PERIOD, "WEEK")
    }

    private fun item(title: String): Long = runBlocking {
        tasks.add(
            title = title,
            listId = db.listDao().inboxId(),
            dueDate = null,
            dueMinute = null,
            priority = 4,
        )
    }

    private fun dated(
        title: String,
        dueDate: Long,
        recurrence: String? = null,
        done: Boolean = false,
    ): Long = runBlocking {
        db.taskDao().insert(
            TaskEntity(
                title = title,
                titleNormalised = title.lowercase(),
                notesNormalised = "",
                listId = db.listDao().inboxId(),
                dueDate = dueDate,
                recurrence = recurrence,
                done = done,
                updatedAt = 7,
            ),
        )
    }
}
