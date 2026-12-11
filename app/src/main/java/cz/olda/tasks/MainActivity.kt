package cz.olda.tasks

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.toArgb
import cz.olda.tasks.platform.applyThemeToWindow
import kotlinx.coroutines.runBlocking
import androidx.lifecycle.lifecycleScope
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.platform.Notifications
import cz.olda.tasks.platform.SyncScheduling
import cz.olda.tasks.ui.AppShell
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.QuickAddRequest
import cz.olda.tasks.widget.doorIsFresh
import cz.olda.tasks.widget.withoutDoor
import cz.olda.tasks.widget.captureNote
import cz.olda.tasks.widget.captureTitle
import cz.olda.tasks.widget.opensQuickAdd
import cz.olda.tasks.widget.opensTab
import cz.olda.tasks.widget.pinnedList
import cz.olda.tasks.widget.sharedCapture
import cz.olda.tasks.ui.theme.AppTheme
import cz.olda.tasks.ui.theme.themeFrom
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

    /**
     * What a door asked the quick-add sheet to open with, until the shell has seeded it: a widget's
     * tap, the tile's, or a share from another app. Null means no door is waiting.
     */
    private val quickAdd = mutableStateOf<QuickAddRequest?>(null)

    /** The tab a widget's body asked for, or null. */
    private val openTab = mutableStateOf<Destination?>(null)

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

    /**
     * The theme's rows. A field and not an expression inside `setContent`: a new `Flow` on every
     * recomposition would restart the Room collection on every frame of the cross-fade.
     */
    private val themeFlow: Flow<Map<String, String>> by lazy { settings.observeTheme() }

    /** Whatever the answer, the question has been put; see [askAboutNotificationsOnce]. */
    private val askForNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { rememberWeAsked() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openTask.value = taskIdOf(intent)
        // A non-null savedInstanceState means this activity has lived before: a rotation, or a
        // process Android killed and is now putting back. Either way the door on this intent was
        // dealt with by the instance that came first.
        readDoors(intent, recreated = savedInstanceState != null)
        askAboutNotificationsOnce()
        // Opening the app syncs, and makes sure the hourly run is booked. Both are unique work, so
        // opening the app twice does not stack two runs or reset the schedule.
        SyncScheduling.enqueueNow(this)
        SyncScheduling.ensurePeriodic(this)
        // Read before the first frame, and blocking, so the app never opens in Paper and flips to
        // Carbon a moment later. It is one prefix query on a database the first screen is about to
        // open anyway; `SettingsRepository.readTheme` is a single read, not sixteen.
        val storedTheme = runBlocking { settings.readTheme() }
        // Before `setContent`, not from an effect inside it: this call is also what turns
        // edge-to-edge on, and run after the first composition it leaves one frame inset by the
        // system bars and then expanding. The window background it sets is what Android paints
        // in the frames before Compose has drawn anything.
        val startingHalf = themeFrom(storedTheme).half(resources.configuration.isNightModeActive)
        applyThemeToWindow(startingHalf.paper.toArgb(), startingHalf.darkHalf)
        setContent {
            // Collected here rather than inside the theme: the theme says what colours mean, and
            // the settings table says which ones Olda chose.
            val priorityColors by priorityColorsFlow.collectAsStateWithLifecycle(PriorityColors.Default)
            val stored by themeFlow.collectAsStateWithLifecycle(storedTheme)
            val palette = remember(stored) { themeFrom(stored) }
            val darkTheme = isSystemInDarkTheme()
            // Again on every later change, because a theme switched while the app is open must
            // move the bars too. The first run repeats what `onCreate` already did.
            LaunchedEffect(palette, darkTheme) {
                val half = palette.half(darkTheme)
                applyThemeToWindow(half.paper.toArgb(), half.darkHalf)
            }
            AppTheme(palette = palette, priorityColors = priorityColors) {
                AppShell(
                    openTaskId = openTask.value,
                    onTaskOpened = { openTask.value = null },
                    quickAdd = quickAdd.value,
                    onQuickAddConsumed = { quickAdd.value = null },
                    openTab = openTab.value,
                    onTabOpened = { openTab.value = null },
                )
            }
        }
        // After setContent, so it stays off the first frame's path: the player loads twelve
        // samples, and the first tick of the day should not be the one that waits for them. Here
        // and not in TasksApplication, which also runs for a widget's broadcast; see
        // AppContainer.prewarmSounds.
        (application as TasksApplication).container.prewarmSounds()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openTask.value = taskIdOf(intent)
        readDoors(intent)
    }

    /**
     * Reads a door off the intent and then takes it off the intent.
     *
     * The consuming matters as much as the reading. Android hands the launching intent back after
     * a configuration change and after process death, so a door left in place would reopen the
     * sheet - with the same seeded title - every time Olda rotated the phone or came back to a
     * killed app. [withoutDoor] marks this process's copy; [doorIsFresh]'s `recreated` half covers
     * the one the system kept, which `setIntent` cannot reach.
     */
    private fun readDoors(incoming: Intent?, recreated: Boolean = false) {
        if (!doorIsFresh(incoming, recreated)) return
        val intent = incoming!!
        val shared = intent.action == Intent.ACTION_SEND
        val request = when {
            shared -> sharedCapture(
                intent.getStringExtra(Intent.EXTRA_SUBJECT),
                intent.getStringExtra(Intent.EXTRA_TEXT),
            ).let { QuickAddRequest(title = it.title, note = it.note, pinList = null) }
            intent.opensQuickAdd() -> QuickAddRequest(
                title = intent.captureTitle(),
                note = intent.captureNote(),
                pinList = intent.pinnedList(),
            )
            else -> null
        }
        val tab = intent.opensTab()
        quickAdd.value = request
        openTab.value = tab
        if (request == null && tab == null) return
        setIntent(intent.withoutDoor())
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
