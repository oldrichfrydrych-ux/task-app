package cz.olda.tasks.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.FORGOTTEN_AFTER_MILLIS
import cz.olda.tasks.data.focus.FocusRun
import cz.olda.tasks.data.focus.TaskFocus
import cz.olda.tasks.data.focus.TaskRun
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The only writer of `focus_session`: what a start, a pause, an acknowledgement and a stop mean. */
@RunWith(AndroidJUnit4::class)
class FocusRepositoryTest {

    private val minute = 60_000L
    private val hour = 60 * minute

    private class MovingClock : Clock() {
        var ms = 1_000_000_000_000L
        override fun getZone(): ZoneId = ZoneId.of("UTC")
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = Instant.ofEpochMilli(ms)
        override fun millis(): Long = ms
    }

    /**
     * Records what was booked, and **which kind**; `booked` is empty again after a cancel, as a real
     * alarm would be. `punctual` is what costs an icon in his status bar on the real phone, so it is
     * worth pinning here rather than taking on trust.
     */
    private class RecordingBells : BellBooking {
        var booked: Long? = null
        var bookings = 0
        var punctual: Boolean? = null
        override fun book(atMillis: Long) { booked = atMillis; punctual = true; bookings++ }
        override fun bookLoosely(atMillis: Long) { booked = atMillis; punctual = false; bookings++ }
        override fun cancel() { booked = null; punctual = null }
    }

    private lateinit var db: AppDatabase
    private lateinit var clock: MovingClock
    private lateinit var bells: RecordingBells
    private lateinit var settings: SettingsRepository
    private lateinit var focus: FocusRepository
    private lateinit var tasks: TaskRepository

    @Before fun open() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        clock = MovingClock()
        bells = RecordingBells()
        settings = SettingsRepository(db.settingDao())
        focus = FocusRepository(db.focusSessionDao(), settings, bells, clock)
        tasks = TaskRepository(db.taskDao(), clock, focus)
    }

    @After fun close() = db.close()

    private suspend fun newTask(): Long = db.taskDao().insert(
        TaskEntity(title = "t", titleNormalised = "t", notesNormalised = "", listId = 1),
    )

    private suspend fun running() = db.focusSessionDao().observeRunning().first()

    private suspend fun allRows() = db.focusSessionDao().observeBetween(0, Long.MAX_VALUE).first()

    @Test fun aBreaksTaskIsKeptOnDiskAndClearedWhenTheRunEnds() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.POMODORO, 25 * minute)
        focus.acknowledge()

        assertEquals(taskId.toString(), settings.getString(SettingsRepository.FOCUS_BREAK_TASK_ID))
        assertEquals(taskId, focus.observeState().first().breakTaskId)

        focus.start(null, FocusMode.POMODORO, 25 * minute)
        assertNull("starting the next round ends the break", settings.getString(SettingsRepository.FOCUS_BREAK_TASK_ID))

        focus.acknowledge()
        focus.stop()
        assertNull("stopping ends the run", settings.getString(SettingsRepository.FOCUS_BREAK_TASK_ID))
    }

    @Test fun startingWritesARunningSessionAndBooksTheBell() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.start(taskId, FocusMode.POMODORO, 25 * minute)

        val row = running()!!
        assertEquals(id, row.id)
        assertEquals(taskId, row.taskId)
        assertEquals(clock.ms, row.startedAt)
        assertNull(row.endedAt)
        assertEquals(25 * minute, row.plannedMillis)
        assertEquals(clock.ms + 25 * minute, bells.booked)
    }

    /**
     * A stopwatch has no bell, but it still holds the quiet, so **something has to be due to end
     * it**. It used to book nothing at all: a stopwatch left running kept his phone on priority-only
     * with no alarm anywhere that would ever free it.
     *
     * And not as an alarm clock. Eight hours of status-bar alarm icon for a cleanup nobody waits for
     * is a worse bargain than the cleanup arriving a few minutes late.
     */
    @Test fun aStopwatchBooksItsBackstopAndNotAnAlarmClock() = runBlocking<Unit> {
        focus.start(null, FocusMode.STOPWATCH, null)
        assertNotNull(running())
        assertEquals(clock.ms + FORGOTTEN_AFTER_MILLIS + 1, bells.booked)
        assertEquals("an eight-hour cleanup is no alarm clock", false, bells.punctual)
    }

    /** And the round's bell is punctual, which is the whole reason the two kinds are told apart. */
    @Test fun aRoundsOwnBellIsBookedPunctually() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        assertEquals(clock.ms + 25 * minute, bells.booked)
        assertEquals("a bell that may arrive late is not a bell", true, bells.punctual)
    }

    /** Pause takes the booking away with the quiet; resume brings both back. */
    @Test fun pausingAStopwatchDropsItsBackstopAndResumingBooksItAgain() = runBlocking<Unit> {
        focus.start(null, FocusMode.STOPWATCH, null)
        assertNotNull("the backstop is booked while it runs", bells.booked)

        focus.pause()
        assertNull("a paused stopwatch is going nowhere, and owes the phone nothing", bells.booked)

        clock.ms += 20 * minute
        focus.resume()
        assertEquals(clock.ms + FORGOTTEN_AFTER_MILLIS + 1, bells.booked)
        assertEquals(false, bells.punctual)
    }

    /**
     * **Discarding the open session ends the run, round count and all.**
     *
     * `remove` cancelled the bell but left `FOCUS_ROUNDS_DONE` behind, so the forgotten panel's
     * Discard threw the sitting away and kept its place in the set: the next round he acknowledged
     * was counted as the discarded set continuing, and he was handed a long break early. Discard is
     * the path this wave hardened, so it should not have left that.
     */
    @Test fun discardingTheOpenSessionEndsTheRunAndItsRoundCount() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 25 * minute
        focus.acknowledge()
        assertEquals("one round of the set is done", "1", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
        val second = focus.start(null, FocusMode.POMODORO, 25 * minute)

        focus.discard(second)

        assertNull("the discarded sitting keeps no place in the set", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
        assertNull("nor a break", settings.getString(SettingsRepository.FOCUS_BREAK_ENDS_AT))
        assertNull("nor a bell", bells.booked)
    }

    /** Discarding a **closed** row is not the end of anything: the open session carries on. */
    @Test fun discardingAPastRowLeavesTheRunAlone() = runBlocking<Unit> {
        val past = focus.addPast(null, clock.ms - 2 * hour, clock.ms - hour)
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, "2")

        focus.discard(past)

        assertNotNull("the open session is untouched", running())
        assertEquals("2", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
        assertEquals("and its bell is still booked", clock.ms + 25 * minute, bells.booked)
    }

    /**
     * **Restoring an open row books what it wants again.**
     *
     * Unreachable today - the past list holds closed rows only, and the forgotten panel discards
     * without an undo - but `restore` putting an open session back with nothing booked is the same
     * hole that `start` had for a stopwatch, waiting for the day that panel gains an undo.
     */
    @Test fun restoringAnOpenRowBooksItsBellAgain() = runBlocking<Unit> {
        val id = focus.start(null, FocusMode.POMODORO, 25 * minute)
        val startedAt = clock.ms
        val row = focus.discard(id)!!
        assertNull("the discard took the bell with it", bells.booked)

        clock.ms += 5 * minute
        focus.restore(row)

        assertEquals("what is left of the round, from where it really started", startedAt + 25 * minute, bells.booked)
        assertEquals(true, bells.punctual)
    }

    /** The backstop is mode-blind: a stopwatch nobody came back to ends the same way a round does. */
    @Test fun theBackstopEndsAnAbandonedStopwatchToo() = runBlocking<Unit> {
        val id = focus.start(null, FocusMode.STOPWATCH, null)

        clock.ms += FORGOTTEN_AFTER_MILLIS + minute
        assertTrue("the run is given up on", focus.endForgottenRun())

        assertNull("but the row is left for him to resolve", db.focusSessionDao().get(id)?.endedAt)
        assertNull("and the alarm is gone", bells.booked)
    }

    @Test fun aSecondStartIsRefusedAndLeavesOneRow() = runBlocking<Unit> {
        val first = focus.start(null, FocusMode.STOPWATCH, null)
        assertTrue(first > 0)
        assertEquals("a refused start returns 0", 0L, focus.start(null, FocusMode.STOPWATCH, null))
        assertEquals(1, allRows().size)

        // Two taps landing together, from two threads, with nothing running yet.
        focus.stop()
        val results = (1..8).map {
            async(Dispatchers.Default) { focus.start(null, FocusMode.STOPWATCH, null) }
        }.awaitAll()
        assertEquals("exactly one of the racing starts wins", 1, results.count { it > 0 })
        assertEquals(1, allRows().count { it.endedAt == null })
    }

    @Test fun pausingCancelsTheBellAndResumingBooksItAgain() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 10 * minute
        focus.pause()
        assertNull("the bell is cancelled while paused", bells.booked)
        assertEquals(clock.ms, running()!!.pausedAt)

        clock.ms += 5 * minute
        focus.resume()
        val row = running()!!
        assertNull(row.pausedAt)
        assertEquals(5 * minute, row.pausedMillis)
        assertEquals("15 minutes of the round are left", clock.ms + 15 * minute, bells.booked)
    }

    @Test fun acknowledgingClosesTheSessionAtThatMomentAndStartsTheBreak() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 31 * minute // the bell rang at 25; he comes back at 31
        focus.acknowledge()

        assertNull(running())
        assertEquals("closed when he acknowledged, not when the bell rang", clock.ms, allRows().single().endedAt)
        assertEquals(clock.ms + FocusRun.DEFAULT_SHORT_BREAK_MILLIS, bells.booked)
        // The break's bell is as punctual as the round's: a break that runs five minutes long is
        // five minutes of focus he does not get back.
        assertEquals("the break's bell is no use late either", true, bells.punctual)
        assertEquals((clock.ms + FocusRun.DEFAULT_SHORT_BREAK_MILLIS).toString(), settings.getString(SettingsRepository.FOCUS_BREAK_ENDS_AT))
        assertEquals("1", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
        assertEquals(FocusRun.DEFAULT_SHORT_BREAK_MILLIS, focus.observeState().first().breakEndsAt!! - clock.ms)
    }

    @Test fun theFourthRoundAcknowledgedGetsTheLongBreakAndTheCountStartsAgain() = runBlocking<Unit> {
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, "3")
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 25 * minute
        focus.acknowledge()
        assertEquals(clock.ms + FocusRun.DEFAULT_LONG_BREAK_MILLIS, bells.booked)
        assertEquals("the long break's bell is punctual too", true, bells.punctual)
        assertEquals("0", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
    }

    @Test fun acknowledgingAStopwatchClosesItWithNoBreak() = runBlocking<Unit> {
        focus.start(null, FocusMode.STOPWATCH, null)
        clock.ms += 20 * minute
        focus.acknowledge()
        assertNull(running())
        assertNull(settings.getString(SettingsRepository.FOCUS_BREAK_ENDS_AT))
        assertNull(bells.booked)
    }

    @Test fun aSessionRunsPastItsPlannedLengthUntilAcknowledged() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 90 * minute // an hour past the bell, and nobody touched anything

        val state = focus.observeState().first()
        assertNotNull("nothing closes a row when the bell rings", state.session)
        assertNull(state.session!!.endedAt)
        assertEquals(1, allRows().count { it.endedAt == null })

        clock.ms += 5 * minute
        focus.acknowledge()
        assertEquals("the whole overrun is worked time", 95 * minute, allRows().single().let { it.endedAt!! - it.startedAt })
    }

    @Test fun stoppingClosesTheSessionAndClearsTheRunsKeys() = runBlocking<Unit> {
        settings.setString(SettingsRepository.FOCUS_BREAK_ENDS_AT, "123")
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, "2")
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 12 * minute
        focus.stop()

        assertNull(running())
        assertEquals(clock.ms, allRows().single().endedAt)
        assertNull(settings.getString(SettingsRepository.FOCUS_BREAK_ENDS_AT))
        assertNull(settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
        assertNull("the bell is cancelled", bells.booked)
    }

    @Test fun stoppingWhilePausedFoldsThePauseSoItIsNotCountedAsWork() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.STOPWATCH, null)
        clock.ms += 10 * minute
        focus.pause()
        clock.ms += 30 * minute
        focus.stop()

        val row = allRows().single()
        assertNull(row.pausedAt)
        assertEquals(30 * minute, row.pausedMillis)
        assertEquals(10 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    @Test fun acknowledgingWhilePausedFoldsThePauseToo() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.POMODORO, 25 * minute)
        clock.ms += 20 * minute
        focus.pause()
        clock.ms += 15 * minute
        focus.acknowledge()

        val row = allRows().single()
        assertNull(row.pausedAt)
        assertEquals(15 * minute, row.pausedMillis)
        assertEquals(20 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    @Test fun completingTheTaskStopsItsRunningSession() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.STOPWATCH, null)
        clock.ms += 10 * minute
        tasks.setDone(taskId, true)

        assertNull(running())
        assertEquals(clock.ms, allRows().single().endedAt)
    }

    @Test fun completingAnotherTaskLeavesTheRunningSessionAlone() = runBlocking<Unit> {
        val focused = newTask()
        val other = newTask()
        focus.start(focused, FocusMode.STOPWATCH, null)
        tasks.setDone(other, true)
        assertNotNull(running())
    }

    @Test fun completingAParentStopsASessionOnItsSubtask() = runBlocking<Unit> {
        val parent = newTask()
        val child = db.taskDao().insert(
            TaskEntity(title = "c", titleNormalised = "c", notesNormalised = "", listId = 1, parentTaskId = parent),
        )
        focus.start(child, FocusMode.STOPWATCH, null)
        tasks.setDone(parent, true)
        assertNull(running())
    }

    @Test fun hardDeletingTheTaskKeepsTheSessionAndItsMinutes() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.STOPWATCH, null)
        clock.ms += 40 * minute
        focus.stop()
        db.taskDao().deleteHard(taskId)

        val row = allRows().single()
        assertNull("it loses its name", row.taskId)
        assertEquals("and keeps its minutes", 40 * minute, row.endedAt!! - row.startedAt)
    }

    @Test fun aForgottenSessionIsReportedAndCountedNowhere() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.STOPWATCH, null)
        assertFalse(focus.observeState().first().forgotten)

        clock.ms += 9 * hour
        val state = focus.observeState().first()
        assertTrue(state.forgotten)
        assertNotNull("it is reported, not closed", state.session)
        assertEquals("an open row is in no total", 0L, db.focusSessionDao().closedMillisForTask(taskId))
    }

    /**
     * The backstop: a run nobody came back to ends without him, and his record survives it.
     *
     * Ending the run is not closing the row. Stamping an end eight hours after a 25-minute round
     * would invent focus time he never spent, in a total he cannot check against anything, so the
     * row is left open for the forgotten panel to resolve.
     */
    @Test fun theBackstopEndsTheRunAndLeavesTheRowOpen() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.start(taskId, FocusMode.POMODORO, 25 * minute)
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, "2")
        clock.ms += 9 * hour

        assertTrue("a run nobody came back to is ended", focus.endForgottenRun())

        val row = allRows().single()
        assertEquals(id, row.id)
        assertNull("the row is left for the forgotten panel, not closed", row.endedAt)
        assertNull("the bell is cancelled with the run", bells.booked)
        assertNull("the round count is cleared with the run", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
        assertEquals("an open row is in no total", 0L, db.focusSessionDao().closedMillisForTask(taskId))
    }

    /** A backstop and not a cut-off: a session still inside the threshold is left exactly as it is. */
    @Test fun theBackstopLeavesASessionThatIsStillRunning() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 40 * minute
        val booked = bells.booked

        assertFalse("ninety minutes past the bell is still worked time", focus.endForgottenRun())
        assertEquals("the booking survives", booked, bells.booked)
        assertNotNull(running())
    }

    /** What the bell does once it has rung: the alarm slot it leaves goes to the backstop. */
    @Test fun theBellBooksTheBackstopBehindTheRoundItRang() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        val startedAt = allRows().single().startedAt
        clock.ms += 25 * minute

        focus.rebookBell()

        assertEquals(startedAt + FORGOTTEN_AFTER_MILLIS + 1, bells.booked)
    }

    /** Resuming past the bell has no round left to book, and must not leave the run with nothing. */
    @Test fun resumingAfterTheBellBooksTheBackstopInstead() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        clock.ms += 30 * minute
        focus.pause()
        clock.ms += 5 * minute
        focus.resume()

        val worked = 30 * minute
        assertEquals(clock.ms + FORGOTTEN_AFTER_MILLIS - worked + 1, bells.booked)
    }

    /**
     * The editor asks for Started, Ended and Task and nothing about pauses, so a correction that
     * threw them away handed him minutes he never worked. He types a span, not a worked time.
     */
    @Test fun correctingASessionKeepsThePausesItReallyTook() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.addPast(taskId, startedAt = 5_000, endedAt = 5_000 + 45 * minute)
        db.focusSessionDao().update(db.focusSessionDao().get(id)!!.copy(pausedMillis = 5 * minute))

        // One minute later on the end, as a nudge in the editor would be.
        assertTrue(focus.correct(id, startedAt = 5_000, endedAt = 5_000 + 46 * minute, taskId = taskId))

        assertEquals("the pause he took is not his to lose", 5 * minute, allRows().single().pausedMillis)
        assertEquals(41 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    /** The worst path: he supplies only the end, and two paused hours used to become worked time. */
    @Test fun typingOnlyTheEndOfAPausedSessionKeepsThePauseAndFoldsTheOpenOne() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.start(taskId, FocusMode.STOPWATCH, null)
        val startedAt = allRows().single().startedAt
        clock.ms += hour
        focus.pause()
        clock.ms += 2 * hour
        focus.resume()
        clock.ms += 20 * minute
        focus.pause() // Still paused when he comes back to it and types the end.

        assertTrue(focus.correct(id, startedAt = startedAt, endedAt = clock.ms + 10 * minute, taskId = taskId))

        val row = allRows().single()
        assertEquals("two hours taken plus the ten minutes it was still paused for", 2 * hour + 10 * minute, row.pausedMillis)
        assertNull(row.pausedAt)
        assertEquals(hour + 20 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    /** A span with no room left for its pauses cannot keep them; the editor warns before he saves. */
    @Test fun aTypedSpanShorterThanItsPausesDropsThem() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.addPast(taskId, startedAt = 5_000, endedAt = 5_000 + 45 * minute)
        db.focusSessionDao().update(db.focusSessionDao().get(id)!!.copy(pausedMillis = 40 * minute))

        assertTrue(focus.correct(id, startedAt = 5_000, endedAt = 5_000 + 30 * minute, taskId = taskId))

        assertEquals(0L, allRows().single().pausedMillis)
        assertEquals(30 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    @Test fun correctingASessionWritesTheTimesItWasGiven() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.start(null, FocusMode.STOPWATCH, null)
        clock.ms += 5 * minute
        focus.stop()

        focus.correct(id, startedAt = 5_000, endedAt = 5_000 + 50 * minute, taskId = taskId)
        val row = allRows().single()
        assertEquals(5_000L, row.startedAt)
        assertEquals(5_000 + 50 * minute, row.endedAt)
        assertEquals(taskId, row.taskId)
        assertEquals(50 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    @Test fun discardingARowRemovesIt() = runBlocking<Unit> {
        val id = focus.start(null, FocusMode.STOPWATCH, null)
        focus.stop()
        focus.discard(id)
        assertTrue(allRows().isEmpty())
    }

    /** A row the statistics would silently count as zero is a row nobody should be able to write. */
    @Test fun correctingToAnEndThatIsNotAfterTheStartIsRefusedAndChangesNothing() = runBlocking<Unit> {
        val id = focus.start(null, FocusMode.STOPWATCH, null)
        clock.ms += 5 * minute
        focus.stop()
        val before = allRows().single()

        assertFalse(focus.correct(id, startedAt = 9_000, endedAt = 8_000, taskId = null))
        assertFalse("a zero-length row is no record either", focus.correct(id, startedAt = 9_000, endedAt = 9_000, taskId = null))
        assertEquals(before, allRows().single())
    }

    @Test fun aSessionAddedByHandIsAClosedRowOnItsTaskAndCountsInTheTotal() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.addPast(taskId, startedAt = 5_000, endedAt = 5_000 + 40 * minute)
        assertTrue("nothing was written", id > 0)
        val row = allRows().single()
        assertEquals(id, row.id)
        assertEquals(taskId, row.taskId)
        assertEquals(5_000L, row.startedAt)
        assertEquals(5_000 + 40 * minute, row.endedAt)
        assertEquals(0L, row.pausedMillis)
        assertNull(row.pausedAt)
        assertEquals(FocusMode.STOPWATCH, row.mode)
        assertEquals(40 * minute, db.focusSessionDao().closedMillisForTask(taskId))
    }

    @Test fun addingBackwardsIsRefusedAndWritesNothing() = runBlocking<Unit> {
        assertEquals(0L, focus.addPast(null, startedAt = 9_000, endedAt = 8_000))
        assertEquals(0L, focus.addPast(null, startedAt = 9_000, endedAt = 9_000))
        assertTrue(allRows().isEmpty())
    }

    /** Adding to the past is not starting: a session already running is neither refused nor touched. */
    @Test fun addingByHandLeavesARunningSessionAlone() = runBlocking<Unit> {
        focus.start(null, FocusMode.POMODORO, 25 * minute)
        val booked = bells.booked
        focus.addPast(null, startedAt = 5_000, endedAt = 5_000 + minute)
        assertNotNull(running())
        assertEquals(booked, bells.booked)
        assertEquals(2, allRows().size)
    }

    /** Typing the end of a forgotten session closes it, and closing ends the run as Stop does. */
    @Test fun correctingTheOpenSessionEndsTheRunLikeAStop() = runBlocking<Unit> {
        val id = focus.start(null, FocusMode.POMODORO, 25 * minute)
        settings.setString(SettingsRepository.FOCUS_ROUNDS_DONE, "2")
        val started = allRows().single().startedAt

        assertTrue(focus.correct(id, startedAt = started, endedAt = started + 30 * minute, taskId = null))
        assertNull(running())
        // Both messages say what should be true, not what went wrong: a failure already prints the
        // value, and a message naming the failure reads as its own opposite beside it.
        assertNull("the bell is cancelled with the run", bells.booked)
        assertNull("the round count is cleared with the run", settings.getString(SettingsRepository.FOCUS_ROUNDS_DONE))
    }

    /** The running session has its own face; the list of what is over holds closed rows only, newest first. */
    @Test fun theClosedListLeavesOutTheRunningSessionAndPutsTheNewestFirst() = runBlocking<Unit> {
        focus.addPast(null, startedAt = 5_000, endedAt = 5_000 + minute)
        focus.addPast(null, startedAt = 9_000_000, endedAt = 9_000_000 + minute)
        val open = focus.start(null, FocusMode.STOPWATCH, null)

        val closed = focus.observeClosed().first()
        assertEquals(listOf(9_000_000L, 5_000L), closed.map { it.startedAt })
        assertTrue("the open row is listed as a past one", closed.none { it.id == open })
    }

    @Test fun changingOnlyTheTaskLeavesTheTimesAndThePausesAlone() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.addPast(null, startedAt = 5_000, endedAt = 5_000 + 45 * minute)
        db.focusSessionDao().update(db.focusSessionDao().get(id)!!.copy(pausedMillis = 5 * minute))

        assertTrue(focus.setTask(id, taskId))
        val row = allRows().single()
        assertEquals(taskId, row.taskId)
        assertEquals(5 * minute, row.pausedMillis)
        assertEquals(40 * minute, db.focusSessionDao().closedMillisForTask(taskId))
        assertFalse("a row that is gone cannot be named", focus.setTask(id + 99, taskId))
    }

    @Test fun aDiscardedRowIsHandedBackAndRestoredExactly() = runBlocking<Unit> {
        val id = focus.addPast(null, startedAt = 5_000, endedAt = 5_000 + 45 * minute)
        db.focusSessionDao().update(db.focusSessionDao().get(id)!!.copy(pausedMillis = 5 * minute))
        val before = allRows().single()

        val removed = focus.discard(id)
        assertEquals(before, removed)
        assertTrue(allRows().isEmpty())
        assertNull("a second discard has nothing to return", focus.discard(id))

        focus.restore(removed!!)
        assertEquals(before, allRows().single())
    }

    /**
     * Undo after the task itself was deleted. The foreign key has nothing left to point at, so the
     * insert would be refused and he would lose a record of real work because of something he did
     * next to it - and the raised failure would have taken the process with it.
     */
    @Test fun aRowWhoseTaskWentInsideTheWindowIsRestoredWithoutIt() = runBlocking<Unit> {
        val taskId = newTask()
        val id = focus.addPast(taskId, startedAt = 5_000, endedAt = 5_000 + 45 * minute)
        val removed = focus.discard(id)!!
        db.taskDao().deleteHard(taskId)

        focus.restore(removed)

        val row = allRows().single()
        assertNull("it loses its name", row.taskId)
        assertEquals("and keeps its minutes", 45 * minute, row.endedAt!! - row.startedAt)
    }

    // --- what task detail reads ---

    /** The open session is shown beside the total and never inside it. */
    @Test fun aTasksFocusKeepsTheClosedTotalApartFromTheOpenSession() = runBlocking<Unit> {
        val taskId = newTask()
        focus.start(taskId, FocusMode.STOPWATCH, null)
        clock.ms += 10 * minute
        focus.stop()
        assertEquals(TaskFocus(10 * minute, TaskRun.Idle), focus.observeTaskFocus(taskId).first())

        focus.start(taskId, FocusMode.STOPWATCH, null)
        clock.ms += 5 * minute
        assertEquals(TaskFocus(10 * minute, TaskRun.Running), focus.observeTaskFocus(taskId).first())

        focus.pause()
        assertEquals(TaskFocus(10 * minute, TaskRun.Paused), focus.observeTaskFocus(taskId).first())
    }

    @Test fun anotherTasksOpenSessionIsNotThisTasksRunningLine() = runBlocking<Unit> {
        val mine = newTask()
        val other = newTask()
        focus.start(other, FocusMode.STOPWATCH, null)

        assertEquals(TaskFocus.None, focus.observeTaskFocus(mine).first())
    }
}
