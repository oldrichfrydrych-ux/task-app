package cz.olda.tasks.platform

import android.app.NotificationManager
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.focus.FocusViewModel
import java.time.Clock
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNull
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What happens when Do Not Disturb access is missing - the normal state until he grants it, and
 * the state after he takes it away or reinstalls. Skipped when the phone has granted it.
 *
 * A restored backup brings the stored filter back with the session row, so "quiet is on" can be
 * true with no access; reading his policy then must not crash the screen.
 */
@RunWith(AndroidJUnit4::class)
class QuietWithoutAccessTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Test fun hisPolicyIsNotKnownAndNothingThrows() {
        assumeFalse("needs access to be missing", manager.isNotificationPolicyAccessGranted)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        try {
            val quiet = QuietMode(context, SettingsRepository(db.settingDao()), Clock.systemUTC()) { error("not read") }
            assertNull(quiet.allowedThrough())
        } finally {
            db.close()
        }
    }

    @Test fun theFocusScreenSurvivesAStoredFilterWithNoAccess() = runBlocking<Unit> {
        assumeFalse("needs access to be missing", manager.isNotificationPolicyAccessGranted)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        val settings = SettingsRepository(db.settingDao())
        val clock = Clock.systemUTC()
        val focus = FocusRepository(db.focusSessionDao(), settings, RecordingBell(), clock)
        val quiet = QuietMode(context, settings, clock) { focus.observeState().first() }
        val viewModel = FocusViewModel(
            focus, TaskRepository(db.taskDao(), clock, focus), settings, clock,
            allowedThrough = { quiet.allowedThrough() },
        )
        try {
            settings.setString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, "1")
            withTimeout(5_000) { viewModel.quietOn.first { it } }
            // Give the derived flow its chance to read the policy; a crash would take this process down.
            Thread.sleep(1_000)
            assertNull(viewModel.quietAllowed.value)
        } finally {
            viewModel.viewModelScope.cancel()
            db.close()
        }
    }
}
