package cz.olda.tasks.ui.focus

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import cz.olda.tasks.R
import cz.olda.tasks.data.FocusState
import cz.olda.tasks.data.entity.FocusMode
import cz.olda.tasks.data.entity.FocusSessionEntity
import cz.olda.tasks.data.focus.RingState
import cz.olda.tasks.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The focus screen drawn from a state, with no ViewModel and no database, the way `StatsScreenTest`
 * draws the statistics: every face is a value handed in, so the test can draw one that would take
 * eight real hours to reach.
 */
@RunWith(AndroidJUnit4::class)
class FocusScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val minute = 60_000L
    private val now = 1_800_000_000_000L

    private fun text(id: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private fun session(
        mode: String,
        workedMillis: Long,
        plannedMillis: Long? = null,
        pausedAt: Long? = null,
    ) = FocusSessionEntity(
        id = 1, taskId = 7, startedAt = now - workedMillis, endedAt = null, pausedAt = pausedAt,
        mode = mode, plannedMillis = plannedMillis,
    )

    private fun running(session: FocusSessionEntity, roundsDone: Int = 1, forgotten: Boolean = false) =
        FocusState(session = session, breakEndsAt = null, roundsDone = roundsDone, forgotten = forgotten)

    private fun screen(
        state: FocusState,
        ring: RingState = RingState(0.3f, overPlan = false, overMillis = 0),
        plannedMillis: Long? = null,
        taskTitle: String? = "Call Pavel about the contract",
        listName: String? = "Work",
        listColor: Color? = Color(0xFFE07B39),
        quietOn: Boolean = true,
        onFix: (FocusFix) -> Unit = {},
    ) {
        compose.setContent {
            AppTheme {
                FocusContent(
                    state = state,
                    ring = ring,
                    now = now,
                    plannedMillis = plannedMillis,
                    roundsPerSet = 4,
                    taskTitle = taskTitle,
                    listName = listName,
                    listColor = listColor,
                    quietOn = quietOn,
                    onPause = {},
                    onResume = {},
                    onAcknowledge = {},
                    onStop = {},
                    onFix = onFix,
                )
            }
        }
    }

    @Test fun aRunningPomodoroShowsItsTaskTheRemainingTimeAndTheRound() {
        screen(running(session(FocusMode.POMODORO, workedMillis = 7 * minute + 18_000, plannedMillis = 25 * minute)))

        compose.onNodeWithTag("focus-task").assertTextEquals("Call Pavel about the contract")
        compose.onNodeWithTag("focus-time").assertTextEquals("17:42")
        compose.onNodeWithTag("focus-rounds").assertTextEquals(text(R.string.focus_round, 2, 4))
        compose.onNodeWithTag("focus-ring").assertIsDisplayed()
    }

    @Test fun pastThePlannedLengthTheScreenSaysHowFarOverItIs() {
        screen(
            running(session(FocusMode.STOPWATCH, workedMillis = 37 * minute), roundsDone = 0),
            ring = RingState(1f, overPlan = true, overMillis = 7 * minute),
            plannedMillis = 30 * minute,
        )

        compose.onNodeWithTag("focus-time").assertTextEquals("37:00")
        compose.onNodeWithTag("focus-over-plan").assertTextEquals(text(R.string.focus_over_plan, 7))
        compose.onNodeWithTag("focus-ring").assertRangeInfoEquals(ProgressBarRangeInfo(1f, 0f..1f))
    }

    @Test fun aStopwatchUnderThePlanSaysWhatThePlanWas() {
        screen(
            running(session(FocusMode.STOPWATCH, workedMillis = 12 * minute + 3_000), roundsDone = 0),
            ring = RingState(0.4f, overPlan = false, overMillis = 0),
            plannedMillis = 30 * minute,
        )

        compose.onNodeWithTag("focus-time").assertTextEquals("12:03")
        compose.onNodeWithTag("focus-plan").assertTextEquals(text(R.string.focus_of_plan, 30))
        compose.onNodeWithTag("focus-over-plan").assertDoesNotExist()
    }

    @Test fun aTaskWithNoPlannedLengthDrawsTheBareTrack() {
        screen(
            running(session(FocusMode.STOPWATCH, workedMillis = 5 * minute), roundsDone = 0),
            ring = RingState(0f, overPlan = false, overMillis = 0),
            plannedMillis = null,
        )

        compose.onNodeWithTag("focus-ring").assertRangeInfoEquals(ProgressBarRangeInfo(0f, 0f..1f))
        compose.onNodeWithTag("focus-time").assertTextEquals("5:00")
        compose.onNodeWithTag("focus-plan").assertDoesNotExist()
        compose.onNodeWithTag("focus-over-plan").assertDoesNotExist()
    }

    @Test fun aBreakSaysWhatComesAfterIt() {
        screen(
            FocusState(session = null, breakEndsAt = now + 4 * minute + 21_000, roundsDone = 2, forgotten = false),
            ring = RingState(0.87f, overPlan = false, overMillis = 0),
        )

        compose.onNodeWithTag("focus-break")
            .assertTextEquals(text(R.string.focus_break_next, "Call Pavel about the contract"))
        compose.onNodeWithTag("focus-time").assertTextEquals("4:21")
    }

    @Test fun aForgottenSessionOffersTheThreeWaysOut() {
        val chosen = mutableListOf<FocusFix>()
        screen(
            running(session(FocusMode.STOPWATCH, workedMillis = 9 * 60 * minute), forgotten = true),
            onFix = { chosen += it },
        )

        compose.onNodeWithTag("focus-forgotten").assertIsDisplayed()
        FocusFix.entries.forEach { compose.onNodeWithTag("focus-fix-${it.name}").performClick() }

        assertEquals(listOf(FocusFix.StopNow, FocusFix.TypeTheEnd, FocusFix.Discard), chosen)
    }

    @Test fun theScreenSaysWhenTheQuietIsOff() {
        screen(running(session(FocusMode.POMODORO, 5 * minute, 25 * minute)), quietOn = false)

        compose.onNodeWithTag("focus-quiet").assertTextEquals(text(R.string.focus_quiet_off))
        assertNotEquals(text(R.string.focus_quiet_on), text(R.string.focus_quiet_off))
    }

    @Test fun aSessionWithNoTaskDrawsNoListColour() {
        screen(
            running(session(FocusMode.STOPWATCH, 5 * minute), roundsDone = 0),
            taskTitle = null, listName = null, listColor = null,
        )

        compose.onNodeWithTag("focus-task").assertTextEquals(text(R.string.focus_no_task))
        compose.onNodeWithTag("focus-list-dot").assertDoesNotExist()
    }

    @Test fun withNothingRunningBothModesAreOfferedAndStartIsReported() {
        val started = mutableListOf<String>()
        compose.setContent {
            AppTheme {
                FocusStart(
                    modes = listOf(FocusMode.POMODORO, FocusMode.STOPWATCH),
                    task = StartTask("Call Pavel about the contract", "Work", Color(0xFFE07B39)),
                    onStart = { started += it },
                )
            }
        }

        compose.onNodeWithTag("focus-start-STOPWATCH").assertIsDisplayed()
        compose.onNodeWithTag("focus-start-POMODORO").performClick()

        assertEquals(listOf(FocusMode.POMODORO), started)
    }

    @Test fun openedFromTheTabWithNoTaskTheStartScreenStillWorks() {
        val started = mutableListOf<String>()
        compose.setContent {
            AppTheme {
                FocusStart(
                    modes = listOf(FocusMode.POMODORO, FocusMode.STOPWATCH),
                    task = null,
                    onStart = { started += it },
                )
            }
        }

        compose.onNodeWithTag("focus-task").assertDoesNotExist()
        compose.onNodeWithTag("focus-start-STOPWATCH").performClick()

        assertEquals(listOf(FocusMode.STOPWATCH), started)
    }
}
