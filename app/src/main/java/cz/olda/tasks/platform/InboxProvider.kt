package cz.olda.tasks.platform

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.database.SQLException
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.sqlite.db.SimpleSQLiteQuery
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.GoalEntity
import cz.olda.tasks.data.share.InboxContract
import cz.olda.tasks.data.share.InboxQuery
import cz.olda.tasks.data.share.InboxSql
import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.LocalDate

/**
 * The door Do-day comes through: this app's dated tasks, its Inbox and Do-day's standing goals.
 *
 * Behind one `signature` permission, so the only app that can open it is one signed with Olda's
 * key. Nothing here decides what a query means — [InboxQuery] builds the statement and this runs
 * it — and nothing here writes to a table directly: a tick goes through [TaskRepository], which is
 * the one door every completion in this app already goes through, so the completion stamp, a
 * repeat's next occurrence and the sync that follows all happen without this file knowing.
 *
 * **[onCreate] touches nothing.** A query from Do-day is what starts this app's process, and
 * Android calls a provider's `onCreate` *before* `Application.onCreate` — so the container may not
 * exist yet. Everything is resolved on the first call instead, which is late enough for the
 * application object to be up.
 */
class InboxProvider : ContentProvider() {

    /** Built on first use rather than in [onCreate]: it needs the context's package name. */
    private val matcher: UriMatcher by lazy { matcherFor(authority(contextOrFail())) }

    @Volatile private var resolved: Parts? = null

    override fun onCreate(): Boolean = true

    /** Do-day never asks, and a cursor's type is not part of the contract. */
    override fun getType(uri: Uri): String? = null

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val wanted = projection?.toList()
        val args = selectionArgs?.toList()
        val query: InboxSql = when (matcher.match(uri)) {
            TASKS -> InboxQuery.tasks(wanted, day(uri, InboxContract.PARAM_FROM), day(uri, InboxContract.PARAM_TO), null, selection, args, sortOrder)
            TASK -> InboxQuery.tasks(wanted, null, null, ContentUris.parseId(uri), selection, args, sortOrder)
            ITEMS -> InboxQuery.items(wanted, null, selection, args, sortOrder)
            ITEM -> InboxQuery.items(wanted, ContentUris.parseId(uri), selection, args, sortOrder)
            GOALS -> InboxQuery.goals(wanted, null, sortOrder)
            GOAL -> InboxQuery.goals(wanted, ContentUris.parseId(uri), sortOrder)
            VERSION -> return version(uri)
            // An address this contract does not have. Null, the way a resolver reports a provider
            // that is not there at all: Do-day already draws that case.
            else -> null
        } ?: return null

        return run(query).apply { setNotificationUri(contextOrFail().contentResolver, uri) }
    }

    /**
     * Runs a statement, and lets nothing SQLite refuses leave as a `SQLiteException`.
     *
     * `selection` and `sortOrder` arrive from the caller and go to SQLite as written, so a Do-day
     * reaching for a column by this app's entity name rather than the contract's gets one. It is
     * not a type `Parcel.writeException` can carry: across the process boundary it does not reach
     * Do-day as an error at all — it kills **this** app's process mid-read, taking the Google
     * Tasks sync and the reminder scheduler with it. `IllegalArgumentException` marshals, and is
     * what a provider conventionally answers a caller that asked for something impossible.
     */
    private fun run(query: InboxSql): Cursor = try {
        parts().database.openHelper.readableDatabase
            .query(SimpleSQLiteQuery(query.sql, query.args.toTypedArray()))
    } catch (refused: SQLException) {
        throw IllegalArgumentException("the Inbox provider cannot answer that: ${refused.message}")
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        val given = values ?: ContentValues()
        return when (matcher.match(uri)) {
            ITEMS -> ContentUris.withAppendedId(uri, addItem(uri, given))
                .also { announce(InboxContract.PATH_ITEMS) }
            GOALS -> ContentUris.withAppendedId(uri, addGoal(uri, given))
                .also { announce(InboxContract.PATH_GOALS) }
            else -> refuse(uri)
        }
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int {
        val given = values ?: ContentValues()
        return when (matcher.match(uri)) {
            TASK -> tick(uri, given).announcing(InboxContract.PATH_TASKS)
            GOAL -> editGoal(uri, given).announcing(InboxContract.PATH_GOALS)
            else -> refuse(uri)
        }
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        when (matcher.match(uri)) {
            ITEM -> removeItem(ContentUris.parseId(uri)).announcing(InboxContract.PATH_ITEMS)
            GOAL -> runBlocking {
                parts().database.goalDao().markDeleted(ContentUris.parseId(uri), parts().clock.millis())
            }.announcing(InboxContract.PATH_GOALS)
            else -> refuse(uri)
        }

    /**
     * A captured line becomes an undated task in the Inbox list.
     *
     * Through [TaskRepository.add] and not at the table, so it gets its position among its
     * siblings and its stamp the way every other task in this app does. The day his line mentioned
     * travels as a wish and **not** as a due date: an item is undated in both apps until he plans
     * it, which is the whole difference between Do-day's *Někdy* and its Agenda.
     */
    private fun addItem(uri: Uri, values: ContentValues): Long {
        values.only(ITEM_WRITABLE, uri)
        val title = values.getAsString(InboxContract.COL_TITLE)?.trim()
        require(!title.isNullOrBlank()) { "an Inbox item needs a title" }
        val parts = parts()
        return runBlocking {
            parts.tasks.add(
                title = title,
                listId = parts.database.listDao().inboxId(),
                dueDate = null,
                dueMinute = null,
                priority = NO_PRIORITY,
                durationMinutes = values.getAsInteger(InboxContract.COL_DURATION_MINUTES),
                wishedForDate = values.getAsLong(InboxContract.COL_WISHED_FOR_DATE)
                    ?.let(LocalDate::ofEpochDay),
                wishedForMinute = values.getAsInteger(InboxContract.COL_WISHED_FOR_MINUTE),
            )
        }
    }

    private fun addGoal(uri: Uri, values: ContentValues): Long {
        values.only(GOAL_WRITABLE, uri)
        val goal = values.asGoal()
        val parts = parts()
        return runBlocking {
            parts.database.goalDao().insert(goal.copy(updatedAt = parts.clock.millis()))
        }
    }

    /**
     * Changes a goal, carrying only the columns that changed.
     *
     * Do-day's goal sheet sends all four, so nothing needs the partial form yet — but demanding
     * all four means any later screen that nudges one number has to read the row back and resend
     * the other three, and a resend is a chance to overwrite something that moved in between.
     * What the write leaves out keeps the value the row has.
     */
    private fun editGoal(uri: Uri, values: ContentValues): Int {
        values.only(GOAL_WRITABLE, uri)
        val id = ContentUris.parseId(uri)
        val parts = parts()
        return runBlocking {
            val stored = parts.database.goalDao().goal(id) ?: return@runBlocking 0
            val wanted = values.appliedTo(stored)
            parts.database.goalDao().edit(
                id = id,
                title = wanted.title,
                lengthMinutes = wanted.lengthMinutes,
                timesPerPeriod = wanted.timesPerPeriod,
                period = wanted.period,
                now = parts.clock.millis(),
            )
        }
    }

    /**
     * Done, and nothing else.
     *
     * [TaskRepository.setDone] is the one door every completion in this app goes through, so
     * everything that follows a tick — the completion stamp, the next occurrence of a repeat, the
     * sync a minute later — happens here too, and this file never has to know about any of it.
     */
    private fun tick(uri: Uri, values: ContentValues): Int {
        values.only(TASK_WRITABLE, uri)
        val done = requireNotNull(values.getAsInteger(InboxContract.COL_DONE)) {
            "a task update carries ${InboxContract.COL_DONE} and nothing else"
        }
        val id = ContentUris.parseId(uri)
        val parts = parts()
        return runBlocking {
            if (parts.tasks.getTask(id) == null) {
                0
            } else {
                parts.tasks.setDone(id, done != 0)
                1
            }
        }
    }

    /**
     * Takes away an Inbox item — and nothing else that happens to carry that id.
     *
     * The same clause the read side uses, so "is this an item?" has one answer in this file: a
     * live, open, top-level task of the Inbox list with no day. Asking only whether *a task* with
     * that id exists was enough for one off-by-one in a later Do-day to soft-delete a dated task
     * of his through an address whose whole meaning is "a line I captured and have not planned
     * yet" — and there is no cloud copy to get it back from.
     */
    private fun removeItem(id: Long): Int {
        val parts = parts()
        val isItem = run(InboxQuery.items(listOf(InboxContract.COL_ID), rowId = id))
            .use { it.moveToFirst() }
        if (!isItem) return 0
        return runBlocking {
            parts.tasks.softDelete(id)
            1
        }
    }

    /**
     * Says at once that this address changed.
     *
     * `InboxNotifier` would say it anyway, a refresh tick later, and a doubled notification costs
     * nothing because the observers coalesce. But the write Do-day cares about most is its own: a
     * line he has just captured should be on its Inbox screen on the next frame.
     */
    private fun announce(vararg paths: String) {
        val context = contextOrFail()
        paths.forEach { context.contentResolver.notifyChange(uriFor(context, it), null) }
    }

    /** Announces [path] when the write actually touched something, and answers the same count. */
    private fun Int.announcing(path: String): Int = also { if (it > 0) announce(path) }

    /**
     * Refuses a write this address does not take.
     *
     * A throw rather than a count of zero: Do-day never sends one, because an unwritable address
     * or column is a bug on its side rather than a case to draw on screen — and its `ProviderInbox`
     * wraps every write in `runCatching`, so a refusal cannot reach Olda as a crash either way.
     */
    private fun refuse(uri: Uri): Nothing =
        throw UnsupportedOperationException("not writable: $uri")

    /**
     * Refuses the whole write if it carries a column this address does not take — **before**
     * anything is written. A half-applied write to a task is worse than a refusal, because
     * nothing would tell Olda which half landed.
     */
    private fun ContentValues.only(allowed: Set<String>, uri: Uri) {
        val extra = keySet() - allowed
        if (extra.isNotEmpty()) {
            throw UnsupportedOperationException("$uri does not take ${extra.sorted()}")
        }
    }

    /** Every column a goal needs, or `IllegalArgumentException` before any row exists. */
    private fun ContentValues.asGoal(): GoalEntity = goalOf(
        title = getAsString(InboxContract.COL_TITLE),
        length = getAsInteger(InboxContract.COL_LENGTH_MINUTES),
        times = getAsInteger(InboxContract.COL_TIMES_PER_PERIOD),
        period = getAsString(InboxContract.COL_PERIOD),
    )

    /** What this write carries, over the row as it stands — and the result judged as a whole. */
    private fun ContentValues.appliedTo(stored: GoalEntity): GoalEntity = goalOf(
        title = if (containsKey(InboxContract.COL_TITLE)) {
            getAsString(InboxContract.COL_TITLE)
        } else {
            stored.title
        },
        length = if (containsKey(InboxContract.COL_LENGTH_MINUTES)) {
            getAsInteger(InboxContract.COL_LENGTH_MINUTES)
        } else {
            stored.lengthMinutes
        },
        times = if (containsKey(InboxContract.COL_TIMES_PER_PERIOD)) {
            getAsInteger(InboxContract.COL_TIMES_PER_PERIOD)
        } else {
            stored.timesPerPeriod
        },
        period = if (containsKey(InboxContract.COL_PERIOD)) {
            getAsString(InboxContract.COL_PERIOD)
        } else {
            stored.period
        },
    )

    /**
     * The one place a goal's words and numbers are judged, for an insert and an edit alike.
     *
     * The numbers have to mean something: nothing downstream checks them, and Do-day's `Suggest`
     * skips a goal whose length is zero or less — so "-5 minutes twice a week" would be stored,
     * listed, and silently never suggested, with nothing on screen to say why.
     */
    private fun goalOf(title: String?, length: Int?, times: Int?, period: String?): GoalEntity {
        val name = title?.trim()
        require(!name.isNullOrBlank()) { "a goal needs a title" }
        val minutes = requireNotNull(length) { "a goal needs a ${InboxContract.COL_LENGTH_MINUTES}" }
        require(minutes > 0) {
            "a goal's ${InboxContract.COL_LENGTH_MINUTES} is minutes, and more than none: $minutes"
        }
        val howOften = requireNotNull(times) {
            "a goal needs a ${InboxContract.COL_TIMES_PER_PERIOD}"
        }
        require(howOften > 0) { "a goal happens at least once in its period, not $howOften times" }
        val every = requireNotNull(period) { "a goal needs a ${InboxContract.COL_PERIOD}" }
        require(every in InboxContract.PERIODS) {
            "a goal's ${InboxContract.COL_PERIOD} is one of ${InboxContract.PERIODS}, not $every"
        }
        return GoalEntity(
            title = name,
            lengthMinutes = minutes,
            timesPerPeriod = howOften,
            period = every,
        )
    }

    /** One row, one Int, so Do-day can tell a provider older than its contract from this one. */
    private fun version(uri: Uri): Cursor =
        MatrixCursor(arrayOf(InboxContract.COL_VERSION), 1).apply {
            addRow(arrayOf<Any?>(InboxContract.VERSION))
            setNotificationUri(contextOrFail().contentResolver, uri)
        }

    /**
     * A window bound read off the URI: null when it is absent, refused when it is not a day.
     *
     * Junk was treated as absent until 4 December, which sounds harmless until only one of the
     * two bounds is junk: `?from=abc&to=20800` then means "everything up to 20800", which is
     * every dated task Olda has ever written rather than the week a screen asked for, and
     * nothing anywhere says the question was wrong. `IllegalArgumentException` crosses the
     * process boundary intact, and Do-day's reads keep the rows they had rather than going down
     * with it. A window the wrong way round needs no case of its own: `BETWEEN` holds nothing.
     */
    private fun day(uri: Uri, parameter: String): Long? {
        val given = uri.getQueryParameter(parameter) ?: return null
        return given.toLongOrNull()
            ?: throw IllegalArgumentException("$parameter is a day as a number, not \"$given\"")
    }

    private fun parts(): Parts = testParts ?: resolved ?: resolve().also { resolved = it }

    private fun resolve(): Parts {
        val container = (contextOrFail().applicationContext as TasksApplication).container
        return Parts(container.database, container.taskRepository, container.clock)
    }

    /** Ours, not `ContentProvider.requireContext()`, which arrived in API 30 and minSdk here is 29. */
    private fun contextOrFail(): Context =
        context ?: error("the provider was asked something before Android attached it")

    /** What the provider needs from the app, so a test can hand it a database of its own. */
    class Parts(
        val database: AppDatabase,
        val tasks: TaskRepository,
        val clock: Clock,
    )

    companion object {

        /** `<applicationId>.provider`, so the authority is a literal on neither side. */
        fun authority(context: Context): String =
            context.packageName + InboxContract.AUTHORITY_SUFFIX

        /** One place that builds an address, so the provider and `InboxNotifier` cannot drift. */
        fun uriFor(context: Context, path: String): Uri =
            Uri.parse("content://${authority(context)}/$path")

        /**
         * Set by a device test to point the provider at an in-memory database.
         *
         * Safe as a static because the provider is declared in the **app's** manifest and so lives
         * in the process instrumentation runs in. Null in every build Olda installs.
         */
        @VisibleForTesting
        @Volatile
        var testParts: Parts? = null

        /** What an item arrives with: the `tasks` table's own default, "no priority". */
        private const val NO_PRIORITY = 4

        private val ITEM_WRITABLE = setOf(
            InboxContract.COL_TITLE,
            InboxContract.COL_DURATION_MINUTES,
            InboxContract.COL_WISHED_FOR_DATE,
            InboxContract.COL_WISHED_FOR_MINUTE,
        )

        private val GOAL_WRITABLE = setOf(
            InboxContract.COL_TITLE,
            InboxContract.COL_LENGTH_MINUTES,
            InboxContract.COL_TIMES_PER_PERIOD,
            InboxContract.COL_PERIOD,
        )

        private val TASK_WRITABLE = setOf(InboxContract.COL_DONE)

        private const val TASKS = 1
        private const val TASK = 2
        private const val ITEMS = 3
        private const val ITEM = 4
        private const val GOALS = 5
        private const val GOAL = 6
        private const val VERSION = 7

        private fun matcherFor(authority: String) = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, InboxContract.PATH_TASKS, TASKS)
            addURI(authority, "${InboxContract.PATH_TASKS}/#", TASK)
            addURI(authority, InboxContract.PATH_ITEMS, ITEMS)
            addURI(authority, "${InboxContract.PATH_ITEMS}/#", ITEM)
            addURI(authority, InboxContract.PATH_GOALS, GOALS)
            addURI(authority, "${InboxContract.PATH_GOALS}/#", GOAL)
            addURI(authority, InboxContract.PATH_VERSION, VERSION)
        }
    }
}
