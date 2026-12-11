package cz.olda.tasks.ui.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import cz.olda.tasks.R
import cz.olda.tasks.data.AppDatabase
import cz.olda.tasks.data.FocusRepository
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.data.SettingsRepository
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.BellBooking
import cz.olda.tasks.data.focus.RingState
import cz.olda.tasks.platform.QuietAllowances
import cz.olda.tasks.platform.QuietSenders
import cz.olda.tasks.ui.focus.FocusContent
import cz.olda.tasks.ui.focus.FocusViewModel
import cz.olda.tasks.ui.theme.AppTheme
import androidx.lifecycle.viewModelScope
import java.time.Clock
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Focus rows of Settings and the quiet line of the focus screen: what he is told about Do Not
 * Disturb access, what the screen says still gets through, and the lengths he can change.
 */
@RunWith(AndroidJUnit4::class)
class FocusSettingsTest {
    @get:Rule
    val rule = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsRepository

    @Before fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(AppDatabase.seedInbox(context.getString(R.string.inbox)))
            .build()
        settings = SettingsRepository(db.settingDao())
    }

    @After fun close() = db.close()

    private fun text(id: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private fun stored(key: String) = runBlocking { settings.getString(key) }

    /** The section seeded from what is stored, writing a pick straight through the way the ViewModel does. */
    private fun showLengths(onAttempt: (FocusLength, Int) -> Unit = { _, _ -> }) {
        rule.setContent {
            AppTheme {
                var lengths by mutableStateOf(readLengths())
                FocusSection(
                    lengths = lengths,
                    quietGranted = true,
                    onOpenQuietSettings = {},
                    onPick = { length, value ->
                        onAttempt(length, value)
                        if (length.accepts(value)) {
                            runBlocking { settings.setString(length.key, length.stored(value)) }
                            lengths = readLengths()
                        }
                    },
                )
            }
        }
    }

    private fun readLengths() = FocusLengths(
        pomodoro = FocusLength.Pomodoro.fromStored(stored(FocusLength.Pomodoro.key)),
        shortBreak = FocusLength.ShortBreak.fromStored(stored(FocusLength.ShortBreak.key)),
        longBreak = FocusLength.LongBreak.fromStored(stored(FocusLength.LongBreak.key)),
        roundsPerSet = FocusLength.RoundsPerSet.fromStored(stored(FocusLength.RoundsPerSet.key)),
    )

    @Test fun theQuietRowOffersTheAndroidSettingWhenThePermissionIsMissing() {
        var opened = 0
        rule.setContent {
            AppTheme {
                FocusSection(
                    lengths = FocusLengths(),
                    quietGranted = false,
                    onOpenQuietSettings = { opened++ },
                    onPick = { _, _ -> },
                )
            }
        }
        rule.onNodeWithTag("focus-quiet-explanation").assertTextEquals(text(R.string.focus_quiet_missing))
        rule.onNodeWithTag("focus-quiet-open-settings").performClick()
        rule.runOnIdle { assertEquals(1, opened) }
    }

    @Test fun theQuietRowOffersNothingToOpenOnceThePermissionIsGiven() {
        rule.setContent {
            AppTheme {
                FocusSection(lengths = FocusLengths(), quietGranted = true, onOpenQuietSettings = {}, onPick = { _, _ -> })
            }
        }
        rule.onNodeWithTag("focus-quiet-explanation").assertTextEquals(text(R.string.focus_quiet_granted))
        rule.onNodeWithTag("focus-quiet-open-settings").assertDoesNotExist()
    }

    private fun showScreenWith(allowed: QuietAllowances) {
        val now = 1_800_000_000_000L
        val session = FocusSessionEntity(
            id = 1, taskId = null, startedAt = now - 60_000, endedAt = null, pausedAt = null,
            mode = FocusMode.POMODORO, plannedMillis = 25 * 60_000L,
        )
        rule.setContent {
            AppTheme {
                FocusContent(
                    state = FocusState(session, breakEndsAt = null, roundsDone = 0, forgotten = false),
                    ring = RingState(0.1f, overPlan = false, overMillis = 0),
                    now = now,
                    plannedMillis = 25 * 60_000L,
                    roundsPerSet = 4,
                    taskTitle = null,
                    listName = null,
                    listColor = null,
                    quietOn = true,
                    onPause = {},
                    onResume = {},
                    onAcknowledge = {},
                    onStop = {},
                    onFix = {},
                    allowed = allowed,
                )
            }
        }
    }

    @Test fun theFocusScreenSaysWhatStillGetsThrough() {
        showScreenWith(QuietAllowances(alarms = true, calls = QuietSenders.Anyone, messages = QuietSenders.Starred, repeatCallers = false))
        rule.onNodeWithTag("focus-quiet-allowed").assertTextEquals(
            text(
                R.string.focus_quiet_allows,
                listOf(R.string.focus_quiet_alarms, R.string.focus_quiet_calls_anyone, R.string.focus_quiet_messages_starred)
                    .joinToString(", ") { text(it) },
            ),
        )
    }

    @Test fun theFocusScreenNeverClaimsNothingGetsThroughWhenSomethingDoes() {
        // The line is what his policy says: a policy with only starred messages is not "nothing".
        showScreenWith(QuietAllowances(alarms = false, calls = QuietSenders.None, messages = QuietSenders.Starred, repeatCallers = false))
        rule.onNodeWithTag("focus-quiet-allowed").assertTextEquals(
            text(R.string.focus_quiet_allows, text(R.string.focus_quiet_messages_starred)),
        )
    }

    @Test fun theFocusScreenSaysSoWhenReallyNothingGetsThrough() {
        showScreenWith(QuietAllowances(alarms = false, calls = QuietSenders.None, messages = QuietSenders.None, repeatCallers = false))
        rule.onNodeWithTag("focus-quiet-allowed").assertTextEquals(text(R.string.focus_quiet_nothing))
    }

    @Test fun theFocusViewModelLightsTheQuietLineFromTheStoredFilterAndHisPolicy() = runBlocking<Unit> {
        val policy = QuietAllowances(alarms = true, calls = QuietSenders.None, messages = QuietSenders.Starred, repeatCallers = true)
        val clock = Clock.systemUTC()
        val focus = FocusRepository(db.focusSessionDao(), settings, NoBell, clock)
        var filterIsPriority = true
        val viewModel = FocusViewModel(
            focus, TaskRepository(db.taskDao(), clock, focus), settings, clock,
            allowedThrough = { policy }, quietFilterOn = { filterIsPriority },
        )
        try {
            // Nothing is stored yet: only a flow that really emits afterwards can satisfy these.
            settings.setString(SettingsRepository.FOCUS_PREVIOUS_DND_FILTER, "1")
            withTimeout(5_000) { viewModel.quietOn.first { it } }
            assertEquals(policy, withTimeout(5_000) { viewModel.quietAllowed.first { it != null } })

            // He turns Do Not Disturb off by hand: the screen must stop saying it is on.
            filterIsPriority = false
            withTimeout(5_000) { viewModel.quietOn.first { !it } }
            withTimeout(5_000) { viewModel.quietAllowed.first { it == null } }
        } finally {
            viewModel.viewModelScope.cancel()
        }
    }

    private object NoBell : BellBooking {
        override fun book(atMillis: Long) = Unit
        override fun cancel() = Unit
    }

    @Test fun thePomodoroLengthsCanBeChangedAndAreRemembered() {
        showLengths()
        rule.onNodeWithTag("focus-length-Pomodoro-value").assertTextEquals(text(R.string.focus_length_minutes, 25))
        rule.onNodeWithTag("focus-length-Pomodoro-plus").performClick()
        rule.onNodeWithTag("focus-length-ShortBreak-minus").performClick()
        rule.onNodeWithTag("focus-length-RoundsPerSet-plus").performClick()

        rule.onNodeWithTag("focus-length-Pomodoro-value").assertTextEquals(text(R.string.focus_length_minutes, 30))
        rule.onNodeWithTag("focus-length-ShortBreak-value").assertTextEquals(text(R.string.focus_length_minutes, 4))
        rule.onNodeWithTag("focus-length-RoundsPerSet-value").assertTextEquals("5")
        // Stored the way the repository and the focus screen read them: milliseconds, and a count.
        rule.runOnIdle {
            assertEquals("1800000", stored(SettingsRepository.FOCUS_POMODORO_MILLIS))
            assertEquals("240000", stored(SettingsRepository.FOCUS_SHORT_BREAK_MILLIS))
            assertEquals("5", stored(SettingsRepository.FOCUS_ROUNDS_PER_SET))
            assertNull(stored(SettingsRepository.FOCUS_LONG_BREAK_MILLIS))
        }
    }

    @Test fun aRoundLengthOfZeroIsRefused() {
        runBlocking { settings.setString(SettingsRepository.FOCUS_ROUNDS_PER_SET, "1") }
        val attempts = mutableListOf<Int>()
        showLengths { _, value -> attempts += value }
        rule.onNodeWithTag("focus-length-RoundsPerSet-value").assertTextEquals("1")
        // At the bottom of the range the way down is shut, not merely ignored.
        rule.onNodeWithTag("focus-length-RoundsPerSet-minus").assertIsNotEnabled()
        rule.onNodeWithTag("focus-length-RoundsPerSet-plus").assertIsEnabled()
        FocusLength.entries.forEach { assertFalse("${it.name} accepts 0", it.accepts(0)) }
        assertTrue(FocusLength.Pomodoro.accepts(25))
        rule.runOnIdle {
            assertEquals("1", stored(SettingsRepository.FOCUS_ROUNDS_PER_SET))
            assertTrue(attempts.isEmpty())
        }
    }
}
