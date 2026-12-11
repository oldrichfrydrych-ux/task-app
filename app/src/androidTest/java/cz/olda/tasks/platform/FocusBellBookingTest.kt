package cz.olda.tasks.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.AppContainer
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.entity.FocusMode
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
 * The bell's booking, and the two reboot cases the service test does not cover.
 *
 * "Is the app's bell the real one" is a test of its own because the failure is silent: while a
 * no-op is what the container wires, every other test here passes and no round ever rings.
 */
@RunWith(AndroidJUnit4::class)
class FocusBellBookingTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val app = context.applicationContext as TasksApplication
    private val dbName = "focus-bell-test.db"
    private val bell = RecordingBell()
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        context.deleteDatabase(dbName)
        container = AppContainer(context, dbName, bell)
        app.useContainerForTest(container)
    }

    @After
    fun tearDown() {
        context.stopService(Intent(context, FocusService::class.java))
        awaitThat("the service to be gone") { !focusServiceRunning(context, foregroundOnly = false) }
        app.useContainerForTest(null)
        container.database.close()
        context.deleteDatabase(dbName)
        FocusAlarms(context).cancel()
    }

    private fun bellIntent(flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context,
        FocusAlarms.REQUEST_CODE,
        Intent(context, FocusBellReceiver::class.java),
        flags or PendingIntent.FLAG_IMMUTABLE,
    )

    @Test
    fun bookingLeavesOneAlarmAndCancellingTakesItAway() {
        val alarms = FocusAlarms(context)
        alarms.cancel()
        assertNull(bellIntent(PendingIntent.FLAG_NO_CREATE))

        alarms.book(System.currentTimeMillis() + 10 * 60_000L)
        assertNotNull("booking must leave an alarm for the bell receiver", bellIntent(PendingIntent.FLAG_NO_CREATE))

        alarms.cancel()
        assertNull("cancelling must take it away", bellIntent(PendingIntent.FLAG_NO_CREATE))
    }

    @Test
    fun theContainerBooksTheRealBellUnlessToldOtherwise() {
        val shipped = AppContainer(context, "focus-bell-shipped-test.db")
        try {
            assertTrue("a no-op here means no round ever rings", shipped.focusBell is FocusAlarms)
        } finally {
            shipped.database.close()
            context.deleteDatabase("focus-bell-shipped-test.db")
        }
    }

    @Test
    fun aBreakOpenAtRebootGetsItsBellBookedAgain() = runBlocking<Unit> {
        container.focusRepository.start(null, FocusMode.POMODORO, 25 * 60_000L)
        container.focusRepository.acknowledge()
        val breakEndsAt = container.focusRepository.observeState().first().breakEndsAt!!
        bell.booked.clear()

        FocusBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        awaitThat("the break's bell to be booked again") { bell.booked.isNotEmpty() }
        assertEquals(listOf(breakEndsAt), bell.booked.toList())
        assertTrue("a break has no session to show, so no service", !focusServiceRunning(context, foregroundOnly = false))
    }

    @Test
    fun theManifestDeclaresTheBellReceiver() {
        val receivers = context.packageManager.queryBroadcastReceivers(
            Intent(context, FocusBellReceiver::class.java), 0,
        )
        assertTrue(
            "an undeclared bell receiver would let the alarm fire into nothing",
            receivers.any { it.activityInfo.name == FocusBellReceiver::class.java.name },
        )
    }

    @Test
    fun theManifestDeliversBootAndReplaceToTheFocusReceiver() {
        listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED).forEach { action ->
            val receivers = context.packageManager.queryBroadcastReceivers(
                Intent(action).setPackage(context.packageName), 0,
            )
            assertTrue(
                "the focus receiver does not hear $action",
                receivers.any { it.activityInfo.name == FocusBootReceiver::class.java.name },
            )
        }
    }

    @Test
    fun aRebootWithNothingOpenDoesNothingAtAll() {
        FocusBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        Thread.sleep(500) // Nothing to wait for, which is the point: give a wrong booking time to land.

        assertTrue(bell.booked.isEmpty())
        assertTrue(!focusServiceRunning(context, foregroundOnly = false))
    }

    @Test
    fun anUnrelatedBroadcastBooksNothing() = runBlocking<Unit> {
        container.focusRepository.start(null, FocusMode.POMODORO, 25 * 60_000L)
        bell.booked.clear()

        FocusBootReceiver().onReceive(context, Intent(Intent.ACTION_SCREEN_ON))
        Thread.sleep(500)

        assertTrue(bell.booked.isEmpty())
    }
}
