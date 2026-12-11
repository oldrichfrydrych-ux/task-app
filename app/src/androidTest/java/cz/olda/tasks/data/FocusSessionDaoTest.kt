package cz.olda.tasks.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.dao.FocusSessionDao
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The recorded-time query: closed rows only, and no row may ever subtract from the total. */
@RunWith(AndroidJUnit4::class)
class FocusSessionDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var sessions: FocusSessionDao

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        sessions = db.focusSessionDao()
    }

    @After fun close() = db.close()

    private fun row(startedAt: Long, endedAt: Long?, pausedMillis: Long = 0) = FocusSessionEntity(
        taskId = null, startedAt = startedAt, endedAt = endedAt, pausedAt = null,
        pausedMillis = pausedMillis, mode = FocusMode.STOPWATCH, plannedMillis = null,
    )

    @Test fun aRowStoredAfterAClockJumpBackwardsCountsAsZeroNotNegative() = runBlocking<Unit> {
        val taskId = db.openTaskForTest()
        sessions.insert(row(1_000, 61_000).copy(taskId = taskId))
        sessions.insert(row(500_000, 400_000).copy(taskId = taskId))
        assertEquals(60_000L, sessions.closedMillisForTask(taskId))
    }

    @Test fun closedTimeLeavesOutPausesAndRunningRows() = runBlocking<Unit> {
        val taskId = db.openTaskForTest()
        sessions.insert(row(0, 100_000, pausedMillis = 30_000).copy(taskId = taskId))
        sessions.insert(row(200_000, null).copy(taskId = taskId))
        assertEquals(70_000L, sessions.closedMillisForTask(taskId))
    }
}

private suspend fun AppDatabase.openTaskForTest(): Long = taskDao().insert(
    cz.olda.tasks.data.entity.TaskEntity(
        title = "t", titleNormalised = "t", notesNormalised = "", listId = 1,
    ),
)
