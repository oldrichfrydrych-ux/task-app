package cz.olda.tasks.platform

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
import cz.olda.tasks.data.entity.ListEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.share.InboxContract
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.ZoneId

/**
 * The whole crossing, not a mapping function called by hand: a real `ContentResolver` query at a
 * real authority, answered by the real provider, read out of a real cursor.
 *
 * The database behind it is an in-memory one handed to the provider through
 * [InboxProvider.testParts]. That seam works because the provider is declared in the **app's** own
 * manifest, so it lives in the process instrumentation runs in — a provider declared in a test APK
 * is hosted in a second process, where statics a test has just set do not exist. Do-day learned
 * that the hard way on 4 December; this test would have reported empty rows for ever.
 *
 * Nothing here touches `tasks.db` on the phone, which is where Olda's real tasks are.
 */
@RunWith(AndroidJUnit4::class)
class InboxProviderReadTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase

    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(java.time.Instant.parse("2026-12-04T10:00:00Z"), zone)

    @Before fun open() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        InboxProvider.testParts = InboxProvider.Parts(db, TaskRepository(db.taskDao(), clock), clock)
    }

    @After fun close() {
        InboxProvider.testParts = null
        db.close()
    }

    @Test fun theVersionRowSaysOne() {
        read(uri(InboxContract.PATH_VERSION))!!.use { row ->
            assertTrue("no version row", row.moveToFirst())
            assertEquals(1, row.getInt(row.getColumnIndexOrThrow(InboxContract.COL_VERSION)))
            assertEquals("exactly one row", 1, row.count)
        }
    }

    @Test fun aDatedTaskArrivesWithItsListColourAndName() {
        val listId = list("Práce", "#3D6BE0")
        val id = task(title = "Zavolat Petrovi", listId = listId, dueDate = 20785, dueMinute = 900, duration = 45, goalId = 42)

        read(uri(InboxContract.PATH_TASKS))!!.use { row ->
            assertTrue("the task is not there", row.moveToFirst())
            assertEquals(id, row.long(InboxContract.COL_ID))
            assertEquals("Zavolat Petrovi", row.text(InboxContract.COL_TITLE))
            assertEquals(20785L, row.long(InboxContract.COL_DUE_DATE))
            assertEquals(900L, row.long(InboxContract.COL_DUE_MINUTE))
            assertEquals(45L, row.long(InboxContract.COL_DURATION_MINUTES))
            assertEquals(0L, row.long(InboxContract.COL_DONE))
            assertEquals(42L, row.long(InboxContract.COL_GOAL_ID))
            assertEquals("#3D6BE0", row.text(InboxContract.COL_LIST_COLOR))
            assertEquals("Práce", row.text(InboxContract.COL_LIST_NAME))
            assertEquals("exactly one task", 1, row.count)
        }
    }

    @Test fun aTaskWhoseListIsGoneStillArrivesWithNoColour() {
        task(title = "Sirotek", listId = 999, dueDate = 20785)

        read(uri(InboxContract.PATH_TASKS))!!.use { row ->
            assertTrue("a task was dropped for having no list", row.moveToFirst())
            assertEquals("Sirotek", row.text(InboxContract.COL_TITLE))
            assertNull("with no colour", row.text(InboxContract.COL_LIST_COLOR))
            assertNull("and no list name", row.text(InboxContract.COL_LIST_NAME))
        }
    }

    @Test fun aDoneTaskStillArrivesWithDoneSetToOne() {
        task(title = "Hotovo", listId = list("Práce", "#3D6BE0"), dueDate = 20785, done = true)

        read(uri(InboxContract.PATH_TASKS))!!.use { row ->
            assertTrue("a ticked task went missing", row.moveToFirst())
            assertEquals(1L, row.long(InboxContract.COL_DONE))
        }
    }

    @Test fun theWindowLeavesOutATaskOutsideIt() {
        val listId = list("Práce", "#3D6BE0")
        task(title = "V okně", listId = listId, dueDate = 100)
        task(title = "Mimo okno", listId = listId, dueDate = 200)

        read(window(from = "90", to = "110"))!!.use { row ->
            assertEquals("only the task inside the window", 1, row.count)
            assertTrue(row.moveToFirst())
            assertEquals("V okně", row.text(InboxContract.COL_TITLE))
        }
    }


    @Test fun aReversedWindowAnswersNothing() {
        task(title = "Někde", listId = list("Práce", "#3D6BE0"), dueDate = 150)

        read(window(from = "200", to = "100"))!!.use { row ->
            assertEquals("a backwards window holds nothing", 0, row.count)
        }
    }

    @Test fun anUndatedInboxTaskIsAnItemAndADatedOneIsNot() {
        val inbox = inboxId()
        task(title = "Někdy koupit kolo", listId = inbox, duration = 90, wishedForDate = 20790, wishedForMinute = 540)
        task(title = "Zítra zavolat", listId = inbox, dueDate = 20786)

        read(uri(InboxContract.PATH_ITEMS))!!.use { row ->
            assertEquals("a dated task is not an Inbox item", 1, row.count)
            assertTrue(row.moveToFirst())
            assertEquals("Někdy koupit kolo", row.text(InboxContract.COL_TITLE))
            assertEquals(90L, row.long(InboxContract.COL_DURATION_MINUTES))
            assertEquals(20790L, row.long(InboxContract.COL_WISHED_FOR_DATE))
            assertEquals(540L, row.long(InboxContract.COL_WISHED_FOR_MINUTE))
        }
    }

    @Test fun aTaskOfAnotherListIsNotAnItem() {
        task(title = "Mléko", listId = list("Nákup", "#E06B3D"))

        read(uri(InboxContract.PATH_ITEMS))!!.use { row ->
            assertEquals("an undated task of another list is that list's business", 0, row.count)
        }
    }

    @Test fun aProjectionNamingAColumnTheContractHasNeverHeardOfDoesNotThrow() {
        task(title = "Zavolat", listId = list("Práce", "#3D6BE0"), dueDate = 20785)

        read(uri(InboxContract.PATH_TASKS), arrayOf(InboxContract.COL_TITLE, "nonsense"))!!.use { row ->
            assertTrue(row.moveToFirst())
            assertEquals("Zavolat", row.text(InboxContract.COL_TITLE))
            assertEquals("a column nobody knows is simply not there", -1, row.getColumnIndex("nonsense"))
        }
    }

    @Test fun goalsComeBackInTheContractsOwnColumns() {
        val id = runBlocking {
            db.goalDao().insert(
                GoalEntity(title = "Běh", lengthMinutes = 45, timesPerPeriod = 2, period = "WEEK", updatedAt = 7),
            )
        }

        read(uri(InboxContract.PATH_GOALS))!!.use { row ->
            assertTrue("the goal is not there", row.moveToFirst())
            assertEquals(id, row.long(InboxContract.COL_ID))
            assertEquals("Běh", row.text(InboxContract.COL_TITLE))
            assertEquals(45L, row.long(InboxContract.COL_LENGTH_MINUTES))
            assertEquals(2L, row.long(InboxContract.COL_TIMES_PER_PERIOD))
            assertEquals("WEEK", row.text(InboxContract.COL_PERIOD))
            assertEquals(7L, row.long(InboxContract.COL_UPDATED_AT))
        }
    }

    @Test fun oneRowCanBeAskedForByItsOwnAddress() {
        val inbox = inboxId()
        val wanted = task(title = "Tenhle", listId = inbox)
        task(title = "A tenhle ne", listId = inbox)

        read(Uri.withAppendedPath(uri(InboxContract.PATH_ITEMS), wanted.toString()))!!.use { row ->
            assertEquals("one address, one row", 1, row.count)
            assertTrue(row.moveToFirst())
            assertEquals("Tenhle", row.text(InboxContract.COL_TITLE))
        }
    }

    @Test fun anAddressTheContractDoesNotHaveAnswersNull() {
        assertNull(read(uri("nonsense")))
    }

    /**
     * Review Focus 2: a query from Do-day is what starts this app's process, and
     * `ContentProvider.onCreate` runs **before** `Application.onCreate`. So it must need nothing —
     * no container, no database, no notifier — or the first query of the day would be the one
     * that crashed.
     */
    @Test fun onCreateTouchesNothing() {
        // Taken away deliberately, and not put back: with parts to hand, an `onCreate` that did
        // reach for the database would find them and this test would pass on a provider that
        // crashes on Olda's phone. `@Before` gives the next test its own, and `@After` would
        // have cleared this one anyway.
        InboxProvider.testParts = null
        val fresh = InboxProvider()

        assertTrue("onCreate asked for something it cannot have yet", fresh.onCreate())
    }

    /**
     * **A caller's own SQL must not be able to kill this app's process.**
     *
     * `selection` and `sortOrder` are passed through to SQLite, so a later Do-day reaching for a
     * column by this app's own entity name instead of the contract's gets a `SQLiteException` —
     * which `Parcel.writeException` cannot carry. Across the process boundary that is not an
     * error Do-day can catch: it kills the task app's process mid-read, and everything that was
     * running in it (the Google Tasks sync, the reminder scheduler) goes with it.
     *
     * So anything SQLite refuses leaves as `IllegalArgumentException`, which marshals, and which
     * is the conventional answer to a caller that asked for something impossible.
     */
    @Test fun sqlTheTablesCannotAnswerIsRefusedInsteadOfKillingTheProcess() {
        assertThrows(
            "a sort order naming the entity's column, not the contract's",
            IllegalArgumentException::class.java,
        ) {
            context.contentResolver.query(uri(InboxContract.PATH_TASKS), null, null, null, "updatedAt DESC")
        }
        assertThrows(
            "a selection on a column no table has",
            IllegalArgumentException::class.java,
        ) {
            context.contentResolver.query(uri(InboxContract.PATH_ITEMS), null, "nonsense = 1", null, null)
        }
    }

    // --- the fixture ---------------------------------------------------------------------------
    /**
     * A window bound that is not a day is refused, not quietly dropped.
     *
     * **This reverses the plan's own Review Focus 3**, which mapped junk onto absent, on the
     * grounds that the alternative was throwing across the process boundary into a flow Do-day
     * collects. That reason turned out not to hold: Do-day's reads catch a `RuntimeException`
     * and keep the rows they had, and `IllegalArgumentException` is a type Binder can carry. The
     * rule it replaced sounds harmless until only one of the two bounds is junk — then
     * `?from=abc&to=20800` means "everything up to 20800", which is every dated task Olda has
     * ever written instead of the week a screen asked for, with nothing anywhere saying the
     * question was wrong.
     */
    @Test fun aWindowBoundThatIsNotADayIsRefused() {
        assertThrows("a bound nobody can read", IllegalArgumentException::class.java) {
            read(window(from = "zítra", to = null))
        }
        assertThrows("one junk bound is not a half-open window", IllegalArgumentException::class.java) {
            read(window("abc", "20800"))
        }
        assertThrows("nor is an empty one", IllegalArgumentException::class.java) {
            read(window("20795", ""))
        }
    }


    private fun uri(path: String): Uri =
        Uri.parse("content://${InboxProvider.authority(context)}/$path")

    private fun window(from: String?, to: String?): Uri =
        uri(InboxContract.PATH_TASKS).buildUpon()
            .apply {
                from?.let { appendQueryParameter(InboxContract.PARAM_FROM, it) }
                to?.let { appendQueryParameter(InboxContract.PARAM_TO, it) }
            }
            .build()

    private fun read(uri: Uri, projection: Array<String>? = null): Cursor? =
        context.contentResolver.query(uri, projection, null, null, null)

    private fun Cursor.long(column: String): Long = getLong(getColumnIndexOrThrow(column))

    private fun Cursor.text(column: String): String? = getString(getColumnIndexOrThrow(column))

    private fun inboxId(): Long = runBlocking { db.listDao().inboxId() }

    private fun list(name: String, colorHex: String): Long = runBlocking {
        db.listDao().insert(ListEntity(name = name, colorHex = colorHex, position = 1))
    }

    private fun task(
        title: String,
        listId: Long,
        dueDate: Long? = null,
        dueMinute: Int? = null,
        duration: Int? = null,
        goalId: Long? = null,
        done: Boolean = false,
        wishedForDate: Long? = null,
        wishedForMinute: Int? = null,
    ): Long = runBlocking {
        db.taskDao().insert(
            TaskEntity(
                title = title,
                titleNormalised = title.lowercase(),
                notesNormalised = "",
                listId = listId,
                dueDate = dueDate,
                dueMinute = dueMinute,
                durationMinutes = duration,
                goalId = goalId,
                done = done,
                wishedForDate = wishedForDate,
                wishedForMinute = wishedForMinute,
                updatedAt = 7,
            ),
        )
    }
}
