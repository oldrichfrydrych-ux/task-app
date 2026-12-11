package cz.olda.tasks.platform

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.AppContainer
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.entity.FocusMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Quiet mode against the real Do Not Disturb filter, with a container of its own so none of it
 * touches Olda's tasks. It needs the app to have Do Not Disturb access, which only he (or
 * `adb shell cmd notification allow_dnd cz.olda.tasks`) can give; without it every test is skipped,
 * because the timer is meant to work without it.
 *
 * Whatever filter the phone had is put back afterwards.
 */
@RunWith(AndroidJUnit4::class)
class QuietModeTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = context.applicationContext as TasksApplication
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val dbName = "quiet-mode-test.db"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var container: AppContainer
    private var filterBefore = NotificationManager.INTERRUPTION_FILTER_ALL

    @Before
    fun setUp() {
        assumeTrue("needs Do Not Disturb access", manager.isNotificationPolicyAccessGranted)
        filterBefore = manager.currentInterruptionFilter
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        context.deleteDatabase(dbName)
        container = AppContainer(context, dbName, RecordingBell())
        app.useContainerForTest(container)
        FocusServiceLauncher(context, container.focusRepository, scope, container.quietMode).start()
    }

    @After
    fun tearDown() {
        if (!::container.isInitialized) return
        scope.cancel()
        context.stopService(Intent(context, FocusService::class.java))
        awaitThat("the service to be gone") { !focusServiceRunning(context, foregroundOnly = false) }
        app.useContainerForTest(null)
        container.database.close()
        context.deleteDatabase(dbName)
        manager.setInterruptionFilter(filterBefore)
    }

    private fun filter() = manager.currentInterruptionFilter
    private fun stored() = runBlocking { container.settingsRepository.getString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER) }

    private fun start() = runBlocking {
        container.focusRepository.start(null, FocusMode.POMODORO, 25 * 60_000L)
    }

    @Test fun theFilterGoesToPriorityWithASessionAndBackWhenItEnds() {
        start()
        awaitThat("the filter to go to priority") { filter() == NotificationManager.INTERRUPTION_FILTER_PRIORITY }
        assertEquals("1", stored())

        runBlocking { container.focusRepository.stop() }
        awaitThat("the filter to come back") { filter() == NotificationManager.INTERRUPTION_FILTER_ALL }
        awaitThat("the stored filter to be forgotten") { stored() == null }
    }

    @Test fun aBreakThatRunsOutIsEndedByTheBellReceiverWithNoServiceAlive() {
        runBlocking { container.settingsRepository.setString(SettingsRepository.FOCUS_SHORT_BREAK_MILLIS, "1500") }
        start()
        awaitThat("the filter to go to priority") { filter() == NotificationManager.INTERRUPTION_FILTER_PRIORITY }
        runBlocking { container.focusRepository.acknowledge() }
        Thread.sleep(500)
        assertEquals("the break is still open", NotificationManager.INTERRUPTION_FILTER_PRIORITY, filter())

        // The break runs out. No state changes when it does; the alarm is all that happens, and it
        // lands in the receiver.
        Thread.sleep(1_500)
        FocusBellReceiver().onReceive(context, Intent())
        awaitThat("the receiver to put the sound back") { filter() == NotificationManager.INTERRUPTION_FILTER_ALL }
        awaitThat("the stored filter to be forgotten") { stored() == null }
    }

    @Test fun theQuietSurvivesTheBreakAndEndsWhenTheBreakIsEnded() {
        start()
        awaitThat("the filter to go to priority") { filter() == NotificationManager.INTERRUPTION_FILTER_PRIORITY }

        runBlocking { container.focusRepository.acknowledge() }
        Thread.sleep(1_500)
        assertEquals("a break is still focusing", NotificationManager.INTERRUPTION_FILTER_PRIORITY, filter())

        runBlocking { container.focusRepository.stop() }
        awaitThat("the filter to come back when the break is ended") { filter() == NotificationManager.INTERRUPTION_FILTER_ALL }
    }

    @Test fun doNotDisturbThatWasAlreadyOnIsLeftAloneAndNeverSwitchedOff() {
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        start()
        Thread.sleep(1_500)
        assertEquals(NotificationManager.INTERRUPTION_FILTER_ALARMS, filter())
        assertNull(stored())

        runBlocking { container.focusRepository.stop() }
        Thread.sleep(1_500)
        assertEquals("his own Do Not Disturb is not the app's to switch off", NotificationManager.INTERRUPTION_FILTER_ALARMS, filter())
    }

    @Test fun theAppNeverTouchesHisPolicy() {
        val before = manager.notificationPolicy
        start()
        awaitThat("the filter to go to priority") { filter() == NotificationManager.INTERRUPTION_FILTER_PRIORITY }
        runBlocking { container.focusRepository.stop() }
        awaitThat("the filter to come back") { filter() == NotificationManager.INTERRUPTION_FILTER_ALL }
        assertEquals(before, manager.notificationPolicy)
    }
}
