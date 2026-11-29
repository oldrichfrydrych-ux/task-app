package cz.olda.tasks

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.platform.Notifications
import cz.olda.tasks.platform.SyncScheduling
import cz.olda.tasks.ui.AppShell
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.PriorityColors
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /**
     * The task a tapped reminder asked for, until the shell has navigated to it. The activity is
     * `singleTop`, so a tap while the app is already open arrives at [onNewIntent] rather than
     * building a second copy of the app, and this is how that reaches the composition.
     */
    private val openTask = mutableStateOf<Long?>(null)

    private val settings: SettingsRepository
        get() = (application as TasksApplication).container.settingsRepository

    /** The three priority colours Olda has chosen, each falling back to its preset. */
    private val priorityColorsFlow: Flow<PriorityColors> by lazy {
        combine(
            settings.observePriorityColour(1, PriorityColors.Default.p1),
            settings.observePriorityColour(2, PriorityColors.Default.p2),
            settings.observePriorityColour(3, PriorityColors.Default.p3),
        ) { p1, p2, p3 -> PriorityColors(p1, p2, p3) }
    }

    /** Whatever the answer, the question has been put; see [askAboutNotificationsOnce]. */
    private val askForNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { rememberWeAsked() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openTask.value = taskIdOf(intent)
        askAboutNotificationsOnce()
        // Opening the app syncs, and makes sure the hourly run is booked. Both are unique work, so
        // opening the app twice does not stack two runs or reset the schedule.
        SyncScheduling.enqueueNow(this)
        SyncScheduling.ensurePeriodic(this)
        enableEdgeToEdge()
        setContent {
            // Collected here rather than inside the theme: the theme says what colours mean, and
            // the settings table says which ones Olda chose.
            val priorityColors by priorityColorsFlow.collectAsStateWithLifecycle(PriorityColors.Default)
            AppTheme(priorityColors = priorityColors) {
                AppShell(
                    openTaskId = openTask.value,
                    onTaskOpened = { openTask.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openTask.value = taskIdOf(intent)
    }

    /**
     * Android stops showing the dialog itself after two refusals, so "once" has to be the app's own
     * memory, in the settings table. A refusal changes nothing else: the app works, and Settings
     * grows a line saying reminders are off.
     *
     * It lives on the activity and not inside `AppShell`, because a composable that launches a
     * system dialog puts that dialog over every test of the shell — which is exactly what happened
     * when it was in there: five of `AppShellTest`'s cases died with "No compose hierarchies found".
     */
    private fun askAboutNotificationsOnce() {
        lifecycleScope.launch {
            val asked = settings
                .observeBoolean(SettingsRepository.NOTIFICATIONS_ASKED, default = false)
                .first()
            if (asked) return@launch
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                askForNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                rememberWeAsked()
            }
        }
    }

    private fun rememberWeAsked() {
        lifecycleScope.launch {
            settings.setBoolean(SettingsRepository.NOTIFICATIONS_ASKED, true)
        }
    }

    /** 0 is Android's own default for a missing long, and no task ever has that id. */
    private fun taskIdOf(intent: Intent?): Long? =
        intent?.getLongExtra(Notifications.EXTRA_TASK_ID, 0L)?.takeIf { it > 0L }
}
