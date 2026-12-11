package cz.olda.tasks.ui.focus

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.focus.BellBooking
import java.time.Clock
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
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
 * What the focus screen does when it is opened for a task that is gone: the one question the
 * route has to answer that no drawing test can, since it is about what a tap on Start would write.
 */
@RunWith(AndroidJUnit4::class)
class FocusViewModelTest {

    private lateinit var db: AppDatabase
    private lateinit var focus: FocusRepository
    private lateinit var viewModel: FocusViewModel

    private object NoBell : BellBooking {
        override fun book(atMillis: Long) = Unit
        override fun cancel() = Unit
    }

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        val clock = Clock.systemUTC()
        val settings = SettingsRepository(db.settingDao())
        focus = FocusRepository(db.focusSessionDao(), settings, NoBell, clock)
        viewModel = FocusViewModel(focus, TaskRepository(db.taskDao(), clock, focus), settings, clock)
    }

    @After fun close() {
        // The ViewModel's own scope is still reading when the test ends; closing the database under it
        // crashed the process now and then ('connection is closed'), which looked like the code's fault.
        viewModel.viewModelScope.cancel()
        db.close()
    }

    private suspend fun firstUi(): FocusUi = viewModel.ui.filterNotNull().first()

    @Test fun aTaskThatIsGoneOpensTheStartFaceForNoTaskAtAll() = runBlocking<Unit> {
        viewModel.openFor(9_999L)
        val ui = firstUi()
        assertNull("the screen still names a task that does not exist", ui.taskId)
        assertNull(ui.taskTitle)
    }

    /** The row has a foreign key to tasks, so a start on a missing id is a crash, not a session. */
    @Test fun startingFromATaskThatIsGoneStartsASessionWithNoTask() = runBlocking<Unit> {
        viewModel.openFor(9_999L)
        firstUi()
        viewModel.start(FocusMode.STOPWATCH).join()
        val session = db.focusSessionDao().observeRunning().first()
        assertNotNull("nothing was started", session)
        assertNull(session!!.taskId)
        assertEquals(FocusMode.STOPWATCH, session.mode)
    }

    /** The same input class as the crash on the phone, by the other path: the break remembers its task. */
    @Test fun aBreakWhoseTaskWasDeletedStartsTheNextRoundWithNoTask() = runBlocking<Unit> {
        val settings = SettingsRepository(db.settingDao())
        val taskId = db.taskDao().insert(TaskEntity(title = "t", titleNormalised = "t", notesNormalised = "", listId = 1))
        focus.start(taskId, FocusMode.POMODORO, 25 * 60_000L)
        focus.acknowledge()
        assertEquals(taskId, focus.observeState().first().breakTaskId)
        db.taskDao().deleteHard(taskId)
        // The break still names the deleted task on disk; the screen must not.
        assertEquals(taskId.toString(), settings.getString(SettingsRepository.FOCUS_BREAK_TASK_ID))
        assertNull(firstUi().taskId)
        viewModel.start(FocusMode.POMODORO).join()
        val session = db.focusSessionDao().observeRunning().first()
        assertNotNull("nothing was started", session)
        assertNull(session!!.taskId)
    }
}
