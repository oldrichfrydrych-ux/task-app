package cz.olda.tasks.ui.today

import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.dao.DayDot
import cz.olda.tasks.data.dao.ListOpenCount
import cz.olda.tasks.data.dao.SettingDao
import cz.olda.tasks.data.dao.TaskDao
import cz.olda.tasks.data.entity.SettingEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.reminder.ReminderInput
import cz.olda.tasks.data.stats.CompletionRow
import cz.olda.tasks.data.stats.OpenRow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** A clock the test can move; the zone is fixed so "midnight" is unambiguous. */
private class MutableClock(private var instant: Instant, private val zone: ZoneId) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId?): Clock = MutableClock(instant, zone ?: this.zone)
    override fun instant(): Instant = instant
    fun advanceBy(duration: Duration) {
        instant = instant.plus(duration)
    }
}

/** Serves only the day queries; every day query is keyed by the epoch day it is asked about. */
internal class FakeTaskDao(
    private val overdue: List<TaskWithList>,
    /** Done tasks per epoch day, for the glance line's "N of M done". */
    private val doneByDay: Map<Long, Int> = emptyMap(),
    /** Everything dated to a day, done and repeating included, for the free-time sum. */
    private val wholeDayByDay: Map<Long, List<TaskWithList>> = emptyMap(),
) : TaskDao() {
    val dayQueries = mutableListOf<Pair<Long, Long>>()

    override fun observeDoneCount(epochDay: Long): Flow<Int> = flowOf(doneByDay[epochDay] ?: 0)

    override fun observeOverdue(epochDay: Long): Flow<List<TaskWithList>> = flowOf(overdue)
    override fun observeDueBetween(fromDay: Long, toDay: Long): Flow<List<TaskWithList>> {
        dayQueries += fromDay to toDay
        return flowOf(emptyList())
    }

    override fun observeDots(fromDay: Long, toDay: Long): Flow<List<DayDot>> = flowOf(emptyList())

    override fun observeDueAfter(epochDay: Long): Flow<List<TaskWithList>> = flowOf(emptyList())
    override fun observeInList(listId: Long): Flow<List<TaskWithList>> = TODO()
    override fun observeSubtasks(parentId: Long): Flow<List<TaskEntity>> = TODO()
    override fun observeTask(id: Long): Flow<TaskEntity?> = TODO()
    override suspend fun getTask(id: Long): TaskEntity? = TODO()
    override fun search(pattern: String): Flow<List<TaskWithList>> = TODO()
    override fun observeOpenCounts(): Flow<List<ListOpenCount>> = TODO()
    override suspend fun nextPosition(listId: Long, headingId: Long?, parentTaskId: Long?): Int = TODO()
    override suspend fun insert(task: TaskEntity): Long = TODO()
    override suspend fun updateEditable(
        id: Long, title: String, titleNormalised: String, notes: String, notesNormalised: String,
        listId: Long, headingId: Long?, dueDate: Long?, dueMinute: Int?, priority: Int,
        recurrence: String?, durationMinutes: Int?, clearAnchor: Boolean, now: Long,
    ): Unit = TODO()
    override fun observeDayIncludingDone(epochDay: Long): Flow<List<TaskWithList>> =
        flowOf(wholeDayByDay[epochDay] ?: emptyList())
    override suspend fun setTime(id: Long, dueDate: Long?, dueMinute: Int?, now: Long): Unit = TODO()
    override suspend fun setDuration(id: Long, durationMinutes: Int?, now: Long): Unit = TODO()
    override suspend fun setWhen(id: Long, dueDate: Long?, dueMinute: Int?, durationMinutes: Int?, seriesAnchor: Long?, now: Long): Unit = TODO()
    override suspend fun setDay(id: Long, dueDate: Long?, seriesAnchor: Long?, now: Long): Unit = TODO()
    override suspend fun followParent(parentId: Long, now: Long): Unit = TODO()
    override suspend fun markDone(id: Long, done: Boolean, completedAt: Long?, now: Long): Unit = TODO()
    override suspend fun completedAtOf(id: Long): Long? = TODO()

    // The statistics screen's three. Today never reaches them, so they are TODO like the rest.
    override fun observeCompletions(fromMillis: Long, toMillis: Long): Flow<List<CompletionRow>> = TODO()
    override fun observeOpenForStats(): Flow<List<OpenRow>> = TODO()
    override fun earliestCompletion(): Flow<Long?> = TODO()
    override suspend fun reopenStamped(id: Long, stamp: Long, now: Long): Unit = TODO()
    override suspend fun completeOpenSubtasks(parentId: Long, completedAt: Long, now: Long): Unit = TODO()
    override suspend fun deletedAtOf(id: Long): Long? = TODO()
    override suspend fun stampDeleted(id: Long, stamp: Long): Unit = TODO()
    override suspend fun clearDeleted(id: Long, stamp: Long, now: Long): Unit = TODO()

    // Phase 3's queries. The day screens never reach them, so they are TODO like the rest - but
    // they have to be here, or this class stops compiling the moment the DAO grows.
    override suspend fun getTaskWithList(id: Long): TaskWithList? = TODO()
    override fun observeReminderInputs(): Flow<List<ReminderInput>> = TODO()
    override suspend fun setSnooze(id: Long, until: Long?, now: Long): Unit = TODO()
    override suspend fun copyTags(fromId: Long, toId: Long): Unit = TODO()
    override suspend fun deleteHard(id: Long): Unit = TODO()

    // Phase 4's sync columns. The day screens never read them, so these stay unimplemented like
    // their neighbours - they are here because TaskDao is an abstract class and this must satisfy
    // it, which is the one chore that buys the JVM tests a database-free DAO.
    override suspend fun occurrenceRolledFrom(completedTaskId: Long): Long? = TODO()
    override suspend fun setSyncState(id: Long, googleId: String?, shadow: String?): Unit = TODO()
    override suspend fun clearSyncIdentity(id: Long): Unit = TODO()
    override suspend fun clearAllSyncState(): Unit = TODO()
    override suspend fun forgetSyncStateIn(listId: Long): Unit = TODO()
    override suspend fun subtaskIdsOf(parentId: Long): List<Long> = TODO()
    override suspend fun withGoogleId(googleId: String): TaskEntity? = TODO()
    override suspend fun moveToList(id: Long, listId: Long, now: Long): Unit = TODO()
    override suspend fun liveIn(listId: Long): List<TaskEntity> = TODO()
    override fun observeLastChange(): Flow<Long?> = TODO()
    override suspend fun deletedWithGoogleId(): List<TaskEntity> = TODO()
    override suspend fun applyFromGoogle(
        id: Long,
        title: String,
        titleNormalised: String,
        notes: String,
        notesNormalised: String,
        listId: Long,
        dueDate: Long?,
        dueMinute: Int?,
        parentTaskId: Long?,
        now: Long,
    ): Unit = TODO()
}

/**
 * The settings table without a database, so the day screens' "hide repeats" can be tested on the
 * PC. This is why `SettingDao` is an abstract class and not an interface.
 */
internal class FakeSettingDao(val stored: MutableMap<String, String> = mutableMapOf()) : SettingDao() {
    private val values = MutableStateFlow(stored.toMap())

    override fun observe(key: String): Flow<String?> = values.map { it[key] }

    override suspend fun get(key: String): String? = values.value[key]

    override suspend fun put(setting: SettingEntity) {
        stored[setting.key] = setting.value
        values.value = stored.toMap()
    }

    override suspend fun remove(key: String) {
        stored.remove(key)
        values.value = stored.toMap()
    }

    override suspend fun removeByPrefix(prefix: String) {
        stored.keys.filter { it.startsWith(prefix) }.forEach { stored.remove(it) }
        values.value = stored.toMap()
    }

    override fun observeByPrefix(prefix: String): Flow<List<SettingEntity>> =
        values.map { rows -> rows.filterKeys { it.startsWith(prefix) }.map { SettingEntity(it.key, it.value) } }

    override suspend fun getByPrefix(prefix: String): List<SettingEntity> =
        values.value.filterKeys { it.startsWith(prefix) }.map { SettingEntity(it.key, it.value) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    private val zone = ZoneId.of("Europe/Prague")
    private val today = LocalDate.of(2026, 11, 23)

    private fun startOfDay(isoLocal: String): Instant =
        LocalDateTime.parse(isoLocal).atZone(zone).toInstant()

    @Before fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun resetMain() = Dispatchers.resetMain()

    private fun overdueRow() = TaskWithList(
        task = TaskEntity(
            id = 1, title = "late", titleNormalised = "late", notesNormalised = "", listId = 1,
            dueDate = today.minusDays(1).toEpochDay(),
        ),
        listName = "Inbox",
        listColorHex = "#E85A4F",
    )

    private fun TestScope.viewModel(clock: Clock, dao: FakeTaskDao = FakeTaskDao(listOf(overdueRow()))): TodayViewModel {
        val vm = TodayViewModel(TaskRepository(dao, clock), clock, SettingsRepository(FakeSettingDao()))
        // WhileSubscribed state only moves while something collects it, as the screen does.
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return vm
    }

    @Test fun isNotLoadedUntilTheFirstEmission() = runTest {
        val clock = MutableClock(startOfDay("2026-11-23T10:00"), zone)
        val vm = TodayViewModel(TaskRepository(FakeTaskDao(emptyList()), clock), clock, SettingsRepository(FakeSettingDao()))
        backgroundScope.launch { vm.state.collect {} }
        assertFalse(vm.state.value.isLoaded) // nothing has run yet: placeholder, not "empty"
        runCurrent()
        assertTrue(vm.state.value.isLoaded)
    }

    @Test fun startsOnToday() = runTest {
        val vm = viewModel(MutableClock(startOfDay("2026-11-23T10:00"), zone))
        val state = vm.state.value
        assertEquals(today, state.shownDay)
        assertTrue(state.isToday)
        assertEquals(listOf("late"), state.sections.overdue.map { it.task.title })
        assertEquals(LocalDate.of(2026, 11, 23), state.weekStart) // a Monday
    }

    /**
     * The glance line counts the day it is looking at, not today: moving to another day has to
     * re-ask, or Thursday would be reported as having finished Monday's tasks.
     */
    @Test fun theDoneCountFollowsTheShownDay() = runTest {
        val clock = MutableClock(startOfDay("2026-11-23T10:00"), zone)
        val dao = FakeTaskDao(
            overdue = listOf(overdueRow()),
            doneByDay = mapOf(today.toEpochDay() to 2, today.plusDays(2).toEpochDay() to 5),
        )
        val vm = viewModel(clock, dao)
        assertEquals(2, vm.state.value.doneCount)

        vm.showDay(today.plusDays(2))
        runCurrent()
        assertEquals(5, vm.state.value.doneCount)
    }

    @Test fun pickingADayDropsOverdueAndTomorrow() = runTest {
        val vm = viewModel(MutableClock(startOfDay("2026-11-23T10:00"), zone))
        assertEquals(1, vm.state.value.sections.overdue.size)
        vm.showDay(today.plusDays(2))
        runCurrent()
        assertEquals(today.plusDays(2), vm.state.value.shownDay)
        assertFalse(vm.state.value.isToday)
        assertTrue(vm.state.value.sections.overdue.isEmpty())
    }

    @Test fun midnightMovesTheShownDay() = runTest {
        val clock = MutableClock(startOfDay("2026-11-23T23:59"), zone)
        val dao = FakeTaskDao(emptyList())
        val vm = viewModel(clock, dao)
        assertEquals(today, vm.state.value.shownDay)
        assertEquals(today.toEpochDay() to today.toEpochDay(), dao.dayQueries.last())

        // The wall clock and the ticker's virtual time pass together, as they would for real.
        clock.advanceBy(Duration.ofMinutes(2))
        advanceTimeBy(Duration.ofMinutes(2).toMillis())
        runCurrent()

        val tomorrow = LocalDate.parse("2026-11-24")
        assertEquals(tomorrow, vm.state.value.shownDay)
        assertTrue(vm.state.value.isToday)
        // The repository read the new date when it was collected again, not the old one.
        assertEquals(tomorrow.toEpochDay() to tomorrow.toEpochDay(), dao.dayQueries.last())
    }

    /** Sunday into Monday: the pick falls in a week that no longer holds today. */
    @Test fun aPickedDayDoesNotStrandTheUserAcrossAWeekBoundary() = runTest {
        val clock = MutableClock(startOfDay("2026-11-29T23:59"), zone) // Sunday
        val vm = viewModel(clock)
        vm.showDay(LocalDate.parse("2026-11-27"))
        runCurrent()
        assertEquals(LocalDate.parse("2026-11-27"), vm.state.value.shownDay)
        assertFalse(vm.state.value.isToday)

        clock.advanceBy(Duration.ofMinutes(2))
        advanceTimeBy(Duration.ofMinutes(2).toMillis())
        runCurrent()

        val monday = LocalDate.parse("2026-11-30")
        assertEquals(monday, vm.state.value.shownDay)
        assertTrue(vm.state.value.isToday)
        assertEquals(monday, vm.state.value.weekStart)
    }

    @Test fun pickingTodayFollowsTheCalendarAgain() = runTest {
        val clock = MutableClock(startOfDay("2026-11-23T23:59"), zone)
        val vm = viewModel(clock)
        vm.showDay(today.plusDays(1))
        vm.showDay(today)
        runCurrent()
        assertTrue(vm.state.value.isToday)
    }

    private fun dayRow(dueMinute: Int?, durationMinutes: Int?, done: Boolean = false) = TaskWithList(
        task = TaskEntity(
            id = 2, title = "x", titleNormalised = "x", notesNormalised = "", listId = 1,
            dueDate = today.toEpochDay(), dueMinute = dueMinute,
            durationMinutes = durationMinutes, done = done,
        ),
        listName = "Inbox",
        listColorHex = "#E85A4F",
    )

    private fun TestScope.freeMinutesWith(vararg rows: TaskWithList): Int? {
        val clock = MutableClock(startOfDay("2026-11-23T10:00"), zone)
        val dao = FakeTaskDao(
            overdue = emptyList(),
            wholeDayByDay = mapOf(today.toEpochDay() to rows.toList()),
        )
        return viewModel(clock, dao).state.value.freeMinutes
    }

    @Test fun theDayWithNothingOnItIsTwelveHoursFree() = runTest {
        assertEquals(12 * 60, freeMinutesWith())
    }

    @Test fun anHourLongTaskLeavesElevenHours() = runTest {
        assertEquals(11 * 60, freeMinutesWith(dayRow(10 * 60, 60)))
    }

    /** The whole reason the read includes them: an hour spent this morning is still gone. */
    @Test fun aDoneTaskStillTakesItsHour() = runTest {
        assertEquals(11 * 60, freeMinutesWith(dayRow(10 * 60, 60, done = true)))
    }

    @Test fun aTaskWithNoTimeTakesNothing() = runTest {
        assertEquals(12 * 60, freeMinutesWith(dayRow(null, 120)))
    }

    @Test fun aTaskWithNoLengthTakesHalfAnHour() = runTest {
        assertEquals(12 * 60 - 30, freeMinutesWith(dayRow(10 * 60, null)))
    }

    /**
     * A task outside 08:00-20:00 stretches the window rather than vanishing from the sum. The grid
     * draws it, so the number has to know about it: 06:00-07:00 makes the day fourteen hours with
     * one taken.
     */
    @Test fun aTaskBeforeTheWorkingHoursStretchesTheDay() = runTest {
        assertEquals(13 * 60, freeMinutesWith(dayRow(6 * 60, 60)))
    }

    @Test fun aTaskAfterTheWorkingHoursStretchesTheDay() = runTest {
        assertEquals(13 * 60, freeMinutesWith(dayRow(21 * 60, 60)))
    }

    // ---- half two: the Day view's own state ----

    private fun TestScope.dayState(
        vararg rows: TaskWithList,
        settings: FakeSettingDao = FakeSettingDao(),
    ): TodayViewModel {
        val clock = MutableClock(startOfDay("2026-11-23T10:00"), zone)
        val dao = FakeTaskDao(
            overdue = emptyList(),
            wholeDayByDay = mapOf(today.toEpochDay() to rows.toList()),
        )
        val vm = TodayViewModel(TaskRepository(dao, clock), clock, SettingsRepository(settings))
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return vm
    }

    @Test fun theViewStartsAsTheList() = runTest {
        assertFalse(dayState().state.value.dayShown)
    }

    @Test fun theChosenViewIsRemembered() = runTest {
        val vm = dayState()
        vm.setDayShown(true)
        runCurrent()
        assertTrue(vm.state.value.dayShown)
        vm.setDayShown(false)
        runCurrent()
        assertFalse(vm.state.value.dayShown)
    }

    /** Remembered across restarts, as the repeats choice is: a second ViewModel opens on Day. */
    @Test fun theChosenViewSurvivesARestart() = runTest {
        val settings = FakeSettingDao()
        dayState(settings = settings).setDayShown(true)
        runCurrent()

        assertTrue(dayState(settings = settings).state.value.dayShown)
    }

    @Test fun theLayoutCoversEveryTimedTaskOfTheDay() = runTest {
        val vm = dayState(dayRow(9 * 60, 60), dayRow(11 * 60, 30), dayRow(null, 60))
        assertEquals(2, vm.state.value.dayRows.size)
        assertEquals(2, vm.state.value.dayLayout?.blocks?.size)
    }

    /** "A day with its finished work erased is not a picture of the day." */
    @Test fun aDoneTaskIsStillInTheLayout() = runTest {
        assertEquals(1, dayState(dayRow(9 * 60, 60, done = true)).state.value.dayRows.size)
    }

    @Test fun anUntimedTaskIsNotABlock() = runTest {
        assertEquals(emptyList<DayBlockRow>(), dayState(dayRow(null, 60)).state.value.dayRows)
    }

    @Test fun eachRowCarriesItsBlockAndItsTask() = runTest {
        val row = dayState(dayRow(9 * 60, 60)).state.value.dayRows.single()
        assertEquals(9 * 60, row.block.startMinute)
        assertEquals(row.task.task.id, row.block.id)
    }

    /**
     * Phase 3's promise, which the new setting goes through the same `combine` as: the view is a
     * view, so switching it must not move the week dots or the done count.
     */
    @Test fun switchingTheViewLeavesTheWeekDotsAndTheDoneCountAlone() = runTest {
        val vm = dayState(dayRow(9 * 60, 60))
        val dots = vm.state.value.dots
        val done = vm.state.value.doneCount

        vm.setDayShown(true)
        runCurrent()

        assertEquals(dots, vm.state.value.dots)
        assertEquals(done, vm.state.value.doneCount)
    }
}

/** Phase 3: the chip that hides repeating tasks, and the choice the phone remembers. */
@OptIn(ExperimentalCoroutinesApi::class)
class TodayHideRepeatsTest {
    private val zone = ZoneId.of("Europe/Prague")
    private val clock = Clock.fixed(
        LocalDate.of(2026, 12, 2).atTime(10, 0).atZone(zone).toInstant(),
        zone,
    )

    @Before fun setMain() = Dispatchers.setMain(StandardTestDispatcher())

    @After fun resetMain() = Dispatchers.resetMain()

    private fun viewModel(dao: FakeSettingDao) = TodayViewModel(
        TaskRepository(FakeTaskDao(emptyList()), clock),
        clock,
        SettingsRepository(dao),
    )

    @Test fun theRememberedChoiceIsWhatTheScreenStartsWith() = runTest {
        val dao = FakeSettingDao(mutableMapOf(SettingsRepository.HIDE_REPEATS to "true"))
        val vm = viewModel(dao)
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()

        assertTrue("the chip must come back on", vm.state.value.hideRepeats)
    }

    @Test fun flippingTheChipIsRememberedAndTheStateFollows() = runTest {
        val dao = FakeSettingDao()
        val vm = viewModel(dao)
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        assertFalse(vm.state.value.hideRepeats)

        vm.setHideRepeats(true)
        runCurrent()

        assertTrue(vm.state.value.hideRepeats)
        assertEquals("true", dao.stored[SettingsRepository.HIDE_REPEATS])
    }

    /** One switch, not one per screen: Today and Upcoming read the same key. */
    @Test fun todayAndUpcomingShareTheOneChoice() = runTest {
        val dao = FakeSettingDao()
        val today = viewModel(dao)
        val upcoming = cz.olda.tasks.ui.upcoming.UpcomingViewModel(
            TaskRepository(FakeTaskDao(emptyList()), clock),
            SettingsRepository(dao),
        )
        backgroundScope.launch { today.state.collect {} }
        backgroundScope.launch { upcoming.state.collect {} }
        runCurrent()

        today.setHideRepeats(true)
        runCurrent()

        assertTrue("Upcoming must follow Today", upcoming.state.value.hideRepeats)
    }
}
