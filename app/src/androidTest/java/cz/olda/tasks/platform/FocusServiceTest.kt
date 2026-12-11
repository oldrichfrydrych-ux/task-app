package cz.olda.tasks.platform

import android.app.ActivityManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.AppContainer
import cz.olda.tasks.R
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.entity.TaskEntity
import cz.olda.tasks.data.focus.BellBooking
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records what would have been booked, so no real alarm is waited for - and **which kind**.
 *
 * `bookLoosely` has a default that delegates to `book`, so without this override every loose booking
 * would arrive here indistinguishable from a punctual one: `FocusRearm` could start booking the
 * round's bell loosely and every test here would still pass. That bell was measured at over two
 * minutes late for a 25-minute booking when it is not an alarm clock, on the one thing Olda said
 * must happen, so the kind is worth recording even though nothing reads it most of the time.
 */
internal class RecordingBell : BellBooking {
    val booked = CopyOnWriteArrayList<Long>()
    val punctual = CopyOnWriteArrayList<Boolean>()
    @Volatile var cancels = 0

    override fun book(atMillis: Long) {
        booked += atMillis
        punctual += true
    }

    override fun bookLoosely(atMillis: Long) {
        booked += atMillis
        punctual += false
    }

    override fun cancel() {
        cancels++
    }
}

/** Polls until [condition] holds, failing with [what] after [timeoutMillis]. */
internal fun awaitThat(what: String, timeoutMillis: Long = 8_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
        if (condition()) return
        Thread.sleep(50)
    }
    throw AssertionError("timed out waiting for: $what")
}

/** Whether this app's [FocusService] is running, by asking Android rather than the service. */
@Suppress("DEPRECATION") // Still answers for this app's own services, which is all this asks.
internal fun focusServiceRunning(context: Context, foregroundOnly: Boolean = true): Boolean =
    context.getSystemService(ActivityManager::class.java)
        .getRunningServices(Int.MAX_VALUE)
        .any { it.service.className == FocusService::class.java.name && (it.foreground || !foregroundOnly) }

/**
 * The service, the notification's buttons, the bell and the reboot, asserted through what they
 * leave in the database - never through the notification's pixels, and never through the shade,
 * since a post without POST_NOTIFICATIONS is dropped in silence.
 *
 * Everything runs against a **container of its own** with its own database file, swapped into
 * the application for the test: the service and the receivers find their repository through the
 * application, and without the swap a test would start and stop sessions in Olda's real tasks.
 */
@RunWith(AndroidJUnit4::class)
class FocusServiceTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = context.applicationContext as TasksApplication
    private val dbName = "focus-service-test.db"
    private val bell = RecordingBell()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var container: AppContainer
    private lateinit var focus: FocusRepository

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
        container = AppContainer(context, dbName, bell)
        focus = container.focusRepository
        app.useContainerForTest(container)
    }

    @After
    fun tearDown() {
        scope.cancel()
        context.stopService(Intent(context, FocusService::class.java))
        awaitThat("the service to be gone") { serviceGone() }
        app.useContainerForTest(null)
        container.database.close()
        context.deleteDatabase(dbName)
    }

    private fun serviceRunning(): Boolean = focusServiceRunning(context)
    private fun serviceGone(): Boolean = !focusServiceRunning(context, foregroundOnly = false)

    private fun row(id: Long): FocusSessionEntity? =
        runBlocking { container.database.focusSessionDao().get(id) }

    private fun startPomodoro(plannedMillis: Long = 25 * 60_000L): Long = runBlocking {
        focus.start(taskId = null, mode = FocusMode.POMODORO, plannedMillis = plannedMillis)
    }.also { assertTrue("the session must start", it > 0) }

    @Test
    fun theServiceStartsWithASessionAndStopsWithIt() {
        FocusServiceLauncher(context, focus, scope).start()
        assertTrue("no session yet, no service", !serviceRunning())

        startPomodoro()
        awaitThat("the service to start with the session") { serviceRunning() }

        runBlocking { focus.stop() }
        awaitThat("the service to stop with the session") { serviceGone() }
    }

    @Test
    fun theNotificationsPauseActionPausesTheSession() {
        val id = startPomodoro()
        FocusService.start(context)
        awaitThat("the service to start") { serviceRunning() }

        val cancelsBefore = bell.cancels
        pressAction(id, R.string.focus_pause)

        awaitThat("the session to be paused") { row(id)?.pausedAt != null }
        awaitThat("pausing to cancel the booked bell") { bell.cancels > cancelsBefore }
        assertNull("pausing is not stopping", row(id)!!.endedAt)
    }

    @Test
    fun theNotificationsStopActionClosesTheSession() {
        val id = startPomodoro()
        FocusService.start(context)
        awaitThat("the service to start") { serviceRunning() }

        val cancelsBefore = bell.cancels
        pressAction(id, R.string.focus_end)

        awaitThat("the session to be closed") { row(id)?.endedAt != null }
        awaitThat("ending to cancel the booked bell") { bell.cancels > cancelsBefore }
        awaitThat("the service to stop with it") { serviceGone() }
    }

    @Test
    fun theBellLeavesTheSessionRunning() {
        val id = startPomodoro(plannedMillis = 1)
        Thread.sleep(30) // The round is now past its planned length, as it is when the bell fires.
        val rung = mutableListOf<FocusBell.Kind>()

        runBlocking { FocusBell(focus, container.clock) { rung += it }.ring() }

        assertEquals("the bell rang once, for a round", listOf(FocusBell.Kind.ROUND), rung)
        val session = row(id)!!
        assertNull("a bell is a prompt, not a cut-off", session.endedAt)
        assertNull(session.pausedAt)
        assertNull("no break is started by the bell", runBlocking { focus.observeState().first() }.breakEndsAt)
        awaitThat("the backstop to be booked behind the round") { bell.booked.isNotEmpty() }
        assertEquals(
            "and the backstop is the loose kind: eight hours of alarm icon buys nothing",
            false,
            bell.punctual.last(),
        )
    }

    /**
     * The backstop landing: the alarm the round's bell left behind finds a session nobody came back
     * to. It says nothing - a second bell eight hours later is no use to anyone - ends the run so
     * the quiet goes back, and leaves the row for the forgotten panel.
     */
    @Test
    fun theBackstopEndsTheRunWithoutClosingTheRow() {
        val startedAt = System.currentTimeMillis() - 9 * 60 * 60_000L
        val id = runBlocking {
            container.settingsRepository.setString(SettingsRepository.FOCUS_ROUNDS_DONE, "2")
            container.database.focusSessionDao().insert(
                FocusSessionEntity(
                    taskId = null, startedAt = startedAt, endedAt = null, pausedAt = null,
                    mode = FocusMode.POMODORO, plannedMillis = 25 * 60_000L,
                ),
            )
        }
        val rung = mutableListOf<FocusBell.Kind>()
        val cancelsBefore = bell.cancels

        runBlocking { FocusBell(focus, container.clock) { rung += it }.ring() }

        assertEquals("a bell eight hours late is no use to anyone", emptyList<FocusBell.Kind>(), rung)
        assertNull("the row is left for him to resolve, not closed", row(id)!!.endedAt)
        assertTrue("the run's bell is cancelled with it", bell.cancels > cancelsBefore)
        assertNull(
            "the round count is cleared with the run",
            runBlocking { container.settingsRepository.getString(SettingsRepository.FOCUS_ROUNDS_DONE) },
        )
    }

    @Test
    fun aSessionSurvivesTheServiceBeingStoppedByTheSystem() {
        val id = startPomodoro()
        FocusService.start(context)
        awaitThat("the service to start") { serviceRunning() }

        context.stopService(Intent(context, FocusService::class.java))
        awaitThat("the service to go") { serviceGone() }

        val session = row(id)
        assertNotNull(session)
        assertNull("the row is the session; the service only shows it", session!!.endedAt)
        assertNull(session.pausedAt)
    }

    /**
     * A force-stop cancels the app's alarms and leaves the row open, and nothing used to re-arm
     * them: `FocusBootReceiver` hears only BOOT_COMPLETED and MY_PACKAGE_REPLACED, while the
     * launcher restored the service and the notification and booked nothing. So the round's bell
     * never rang again until a reboot or a reinstall - and the bell is the one thing he said must
     * happen. Re-arming from here collapses boot, reinstall, force-stop and any other way an alarm
     * is lost into one mechanism.
     */
    @Test
    fun anOrdinaryProcessStartReArmsTheBell() {
        val id = startPomodoro(plannedMillis = 25 * 60_000L)
        val startedAt = row(id)!!.startedAt
        bell.booked.clear() // What the force-stop took away.
        bell.punctual.clear()

        FocusServiceLauncher(context, focus, scope, bells = bell, clock = container.clock).start()

        awaitThat("the bell to be booked again") { bell.booked.isNotEmpty() }
        assertEquals(listOf(startedAt + 25 * 60_000L), bell.booked.toList())
        assertEquals("a round's bell is no use late", listOf(true), bell.punctual.toList())
        awaitThat("the service to come back with it") { serviceRunning() }
    }

    /**
     * **A re-arm that throws must not take the rest of the launcher with it.**
     *
     * The re-arm is awaited inline, in the same coroutine and ahead of both collectors, so a throw
     * from Room or from an `AlarmManager` that an OEM rate-limits or simply refuses used to kill the
     * whole launch body. For the rest of that process the quiet would then never be engaged **and
     * never released** - his real phone left on priority-only, silently, until the next process
     * start. The bell is a bonus by the time it has thrown; the quiet is not.
     */
    @Test
    fun aReArmThatThrowsLeavesTheRestOfTheLauncherRunning() {
        startPomodoro()
        assertTrue("nothing starts the service but the launcher", !serviceRunning())
        val refusing = object : BellBooking {
            override fun book(atMillis: Long): Unit = throw IllegalStateException("this OEM refused the alarm")
            override fun bookLoosely(atMillis: Long): Unit = throw IllegalStateException("this OEM refused the alarm")
            override fun cancel() = Unit
        }

        val job = FocusServiceLauncher(context, focus, scope, bells = refusing, clock = container.clock).start()

        awaitThat("the launcher to carry on past the failed re-arm") { serviceRunning() }
        assertTrue("the launcher died with the re-arm, and the quiet dies with the launcher", job.isActive)
    }

    @Test
    fun aSessionOpenAtRebootGetsItsBellBookedAgain() {
        val id = startPomodoro(plannedMillis = 25 * 60_000L)
        val startedAt = row(id)!!.startedAt
        bell.booked.clear() // What the reboot took away: the booking made at start.
        bell.punctual.clear()

        FocusBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        awaitThat("the bell to be booked again") { bell.booked.isNotEmpty() }
        assertEquals(listOf(startedAt + 25 * 60_000L), bell.booked.toList())
        assertEquals("a round's bell is no use late", listOf(true), bell.punctual.toList())
        awaitThat("the service to come back with it") { serviceRunning() }
    }

    @Test
    fun aSessionOpenAfterAnInstallGetsItsBellBookedAgain() {
        val id = startPomodoro(plannedMillis = 25 * 60_000L)
        val startedAt = row(id)!!.startedAt
        bell.booked.clear() // What the install took away: every installDebug cancels the app's alarms.
        bell.punctual.clear()

        FocusBootReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))

        awaitThat("the bell to be booked again") { bell.booked.isNotEmpty() }
        assertEquals(listOf(startedAt + 25 * 60_000L), bell.booked.toList())
        assertEquals("a round's bell is no use late", listOf(true), bell.punctual.toList())
        awaitThat("the service to come back with it") { serviceRunning() }
    }

    /**
     * The spec names what the ongoing notification holds: task name, elapsed or remaining, Pause
     * and Stop. Three of the four were there and the title was a static "Focus", so from the shade
     * he could not tell which task he was timing - the one thing Today's chip does tell him.
     */
    @Test
    fun theOngoingNotificationNamesTheTaskItIsTiming() {
        val id = startPomodoro()
        val session = row(id)!!
        val now = System.currentTimeMillis()

        val named = FocusNotifications.buildOngoing(context, session, now, "Call Pavel")
        assertEquals("Call Pavel", named.extras.getString(Notification.EXTRA_TITLE))

        val nameless = FocusNotifications.buildOngoing(context, session, now, null)
        assertEquals(
            context.getString(R.string.focus_title),
            nameless.extras.getString(Notification.EXTRA_TITLE),
        )
    }

    /** Where that name comes from: the session's task, read by the service that holds the row. */
    @Test
    fun theTasksNameIsReadFromItsIdAndOneThatIsGoneIsNoName() = runBlocking<Unit> {
        val taskId = container.database.taskDao().insert(
            TaskEntity(title = "Call Pavel", titleNormalised = "call pavel", notesNormalised = "", listId = 1),
        )
        val tasks = container.taskRepository

        assertEquals("Call Pavel", focusTaskTitle(tasks, taskId))
        assertNull("a session with no task names none", focusTaskTitle(tasks, null))
        assertNull("a task that is gone is no name, and no crash", focusTaskTitle(tasks, taskId + 9_999))
    }

    /** Presses the notification's button labelled [label], as the shade would. */
    private fun pressAction(id: Long, label: Int) {
        val notification = FocusNotifications.buildOngoing(context, row(id)!!, System.currentTimeMillis())
        val action = notification.actions.first { it.title == context.getString(label) }
        action.actionIntent.send()
    }
}
