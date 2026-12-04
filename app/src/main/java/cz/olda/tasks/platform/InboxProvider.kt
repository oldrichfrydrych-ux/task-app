package cz.olda.tasks.platform

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.sqlite.db.SimpleSQLiteQuery
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.share.InboxContract
import cz.olda.tasks.data.share.InboxQuery
import cz.olda.tasks.data.share.InboxSql
import java.time.Clock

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

        return parts().database.openHelper.readableDatabase
            .query(SimpleSQLiteQuery(query.sql, query.args.toTypedArray()))
            .apply { setNotificationUri(contextOrFail().contentResolver, uri) }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("not writable: $uri")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("not writable: $uri")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("not writable: $uri")

    /** One row, one Int, so Do-day can tell a provider older than its contract from this one. */
    private fun version(uri: Uri): Cursor =
        MatrixCursor(arrayOf(InboxContract.COL_VERSION), 1).apply {
            addRow(arrayOf<Any?>(InboxContract.VERSION))
            setNotificationUri(contextOrFail().contentResolver, uri)
        }

    /**
     * A window bound read off the URI, or null when it is absent **or unreadable**.
     *
     * Treating junk as absent is the spec's own behaviour for a missing bound — every dated task —
     * and the alternative is throwing across the process boundary into a flow Do-day is
     * collecting. A window the wrong way round needs no case of its own: `BETWEEN` holds nothing.
     */
    private fun day(uri: Uri, parameter: String): Long? =
        uri.getQueryParameter(parameter)?.toLongOrNull()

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

        /**
         * Set by a device test to point the provider at an in-memory database.
         *
         * Safe as a static because the provider is declared in the **app's** manifest and so lives
         * in the process instrumentation runs in. Null in every build Olda installs.
         */
        @VisibleForTesting
        @Volatile
        var testParts: Parts? = null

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
