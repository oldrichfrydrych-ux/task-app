package cz.olda.tasks.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cz.olda.tasks.ui.components.blockInputWhile
import cz.olda.tasks.ui.components.SyncRefreshBox
import cz.olda.tasks.ui.components.RepeatsChip
import cz.olda.tasks.ui.components.FoldedRepeatsRow
import cz.olda.tasks.R
import cz.olda.tasks.data.TaskWithList
import cz.olda.tasks.data.day.DAY_END_MINUTE
import cz.olda.tasks.data.day.DAY_START_MINUTE
import cz.olda.tasks.data.day.DayWindow
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import cz.olda.tasks.ui.today.day.AnytimeStrip
import cz.olda.tasks.ui.today.day.DayDragState
import cz.olda.tasks.ui.today.day.DayGrid
import cz.olda.tasks.ui.today.day.rememberDayDragState
import cz.olda.tasks.ui.today.day.rememberRescheduleUndo
import cz.olda.tasks.ui.today.day.rememberResizeUndo
import cz.olda.tasks.ui.today.day.overdueRows
import cz.olda.tasks.ui.components.EmptyStateText
import cz.olda.tasks.ui.components.RailCentre
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.components.formatDueDay
import cz.olda.tasks.ui.components.RowGestures
import cz.olda.tasks.ui.components.rememberFoldingRows
import cz.olda.tasks.ui.components.rememberRowGestures
import cz.olda.tasks.ui.components.rememberTimeColumn
import cz.olda.tasks.ui.components.taskListSection
import cz.olda.tasks.ui.sound.Cue
import cz.olda.tasks.ui.sound.DropFeedback
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.sound.completionCue
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * The side margin the mockups use. Task rows get it too, rather than being pulled closer to the
 * edge to put their rings under the title: the same margin on every screen is what stops the rows
 * sliding sideways as Olda moves between tabs, and that is more noticeable than where the rail is.
 */
private val SideMargin = 20.dp

/** How far the rail line stops short of the first and last row's middle. */
private val RailInset = 22.dp

/** One day's tasks under a week strip; overdue and tomorrow appear only while the day is today. */
@Composable
fun TodayScreen(
    viewModel: TodayViewModel,
    onOpenTask: (Long) -> Unit,
    modifier: Modifier = Modifier,
    // Threaded through so a test can fix the clock: the grid draws a now line only while the time
    // is inside the day, so a test that took the real time would pass by day and fail by night.
    now: LocalTime = LocalTime.now(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val gestures = rememberRowGestures(
        actions = viewModel,
        // Today is the only screen that knows what the day still holds, so it is the only one that
        // can ask for Den splněn. The sections are read before the write, so the ticked task is
        // still among them.
        cue = { id ->
            completionCue(
                sections = state.sections,
                taskIsOverdue = state.sections.overdue.any { it.task.id == id },
                dayIsToday = state.isToday,
            )
        },
    )
    val complete = gestures.complete
    // One drag holder for the whole Day view, and the undo that makes a mis-drop survivable: the
    // grid is the only screen here where a slip of the thumb rewrites data.
    val drag = rememberDayDragState()
    val moved = rememberRescheduleUndo(
        onMove = viewModel::reschedule,
        onPutBack = viewModel::putBack,
    )
    // Dopad bloku. One wrap covers the grid and the Anytime strip, which hand down this same
    // lambda; resize keeps its own path and stays silent, because making a block longer is an
    // adjustment where putting one down is a decision.
    val sounds = LocalSoundCue.current
    val haptics = LocalHapticFeedback.current
    val drop: (Long, Int) -> Unit = remember(sounds, haptics, moved) {
        { id, minute ->
            sounds.play(Cue.Drop)
            haptics.performHapticFeedback(DropFeedback)
            moved(id, minute)
        }
    }
    val resize = rememberResizeUndo(
        onResize = viewModel::resize,
        onPutBack = viewModel::putBack,
    )
    // Pull down to sync. Wrapped here and not inside TodayContent, so the stateless body stays
    // free of WorkManager and its existing tests keep testing just the screen.
    SyncRefreshBox {
        TodayContent(
            state = state,
            onToggleDone = complete,
            onOpenTask = onOpenTask,
            gestures = gestures,
            onPickDay = viewModel::showDay,
            onBackToToday = viewModel::showToday,
            onHideRepeats = viewModel::setHideRepeats,
            onShowDay = viewModel::setDayShown,
            onDrop = drop,
            onResize = resize,
            drag = drag,
            now = now,
            modifier = modifier,
        )
    }
}

/**
 * The stateless body of [TodayScreen]; shows no empty text until [TodayState.isLoaded].
 *
 * [now] is a parameter rather than read inside, so a test can say what time it is and the now row
 * lands somewhere predictable.
 */
@Composable
fun TodayContent(
    state: TodayState,
    onToggleDone: (Long) -> Unit,
    onOpenTask: (Long) -> Unit,
    onPickDay: (LocalDate) -> Unit,
    onBackToToday: () -> Unit,
    onHideRepeats: (Boolean) -> Unit = {},
    onShowDay: (Boolean) -> Unit = {},
    onDrop: (Long, Int) -> Unit = { _, _ -> },
    onResize: ((Long, Int) -> Unit)? = null,
    drag: DayDragState? = null,
    gestures: RowGestures? = null,
    modifier: Modifier = Modifier,
    now: LocalTime = LocalTime.now(),
) {
    val sections = state.sections
    // A peek at the hidden repeats lasts the visit and no longer: the screen's own state, not a
    // setting, so looking costs one tap and undoes itself.
    var peeking by rememberSaveable { mutableStateOf(false) }
    val nowMinute = now.hour * 60 + now.minute
    // The now line goes between the two tasks the time falls between, so the timed section is
    // split in two rather than having a line dropped on top of it. With no timed task there is
    // nothing for it to sit between, and on another day it would mark a moment that has nothing
    // to do with what is on screen.
    val showNow = state.isToday && sections.timed.isNotEmpty()
    val (beforeNow, afterNow) = if (showNow) {
        sections.timed.partition { (it.task.dueMinute ?: 0) <= nowMinute }
    } else {
        sections.timed to emptyList<TaskWithList>()
    }
    val tomorrow = state.shownDay.plusDays(1)

    // One list for the whole screen, not one per body: the header and the week strip stay above
    // the fade that way, exactly as they did when the body was a Box inside a scrolling Column.
    // The state is rebuilt when the view changes, because an index into one body means nothing in
    // the other.
    val listState = rememberSaveable(state.dayShown, saver = LazyListState.Saver) { LazyListState() }
    // All of these are read here because a lazy builder block is not a composable scope: neither
    // `remember` nor `stringResource` is available down there.
    val overdueTitle = stringResource(R.string.section_overdue)
    val anytimeTitle = stringResource(R.string.section_anytime)
    val overdueFold = rememberFoldingRows(sections.overdue)
    val beforeNowFold = rememberFoldingRows(beforeNow)
    val afterNowFold = rememberFoldingRows(afterNow)
    val anytimeFold = rememberFoldingRows(sections.anytime)
    val repeatFold = rememberFoldingRows(sections.hiddenRepeats)
    val overdueColumn = rememberTimeColumn(overdueFold.rows, showDate = false)
    val beforeNowColumn = rememberTimeColumn(beforeNowFold.rows, showDate = false)
    val afterNowColumn = rememberTimeColumn(afterNowFold.rows, showDate = false)
    val anytimeColumn = rememberTimeColumn(anytimeFold.rows, showDate = false)
    val repeatColumn = rememberTimeColumn(repeatFold.rows, showDate = false)

    val gridWindow = state.dayLayout?.window ?: DayWindow(DAY_START_MINUTE, DAY_END_MINUTE)

    // **Not a cut.** The body that arrives fades in rather than appearing, so the change reads
    // as one thing becoming another instead of the screen being replaced.
    //
    // A fade on the arriving body rather than a cross-fade of both, because the two have
    // different layout contracts and cannot share one animated container: the grid has to be
    // given a bounded height to divide into hours, while the list has to be free to outgrow
    // the screen and scroll. `docs/design.md`'s per-row morph - each row visibly becoming its
    // own block - would need both laid out at once and is not what this does.
    //
    // With Android's "remove animations" on, the fade is instant and everything still works.
    var arrived by remember(state.dayShown) { mutableStateOf(false) }
    LaunchedEffect(state.dayShown) { arrived = true }
    val bodyAlpha by animateFloatAsState(
        targetValue = if (arrived) 1f else 0f,
        animationSpec = if (LocalAnimationsEnabled.current) AppMotion.effects() else snap(),
        label = "view-morph",
    )
    // The fade and the side margin every body item shares. One instance for all of them, and on
    // the items rather than on the list, so the furniture above and below does not fade with the
    // body. Alpha gates what is drawn, not what is touched.
    val body = Modifier
        .graphicsLayer { alpha = bodyAlpha }
        .blockInputWhile(bodyAlpha < VISIBLE_ENOUGH)
        .padding(horizontal = SideMargin)

    Box(modifier = modifier.fillMaxSize()) {
        if (!state.dayShown) TodayRail(listState, bodyAlpha)
        // **The screen always scrolls, in both views.** Day view aims to fit on one screen
        // and usually does, but it cannot be *made* to: four overdue rows above the grid, a
        // wrapped Anytime strip, landscape, or a large font scale each take height the grid
        // then has to give up. Without a scroll the grid was squeezed towards nothing — and at
        // zero height it has no hours, so dropping a block silently did nothing — while the
        // Tomorrow row was pushed off the bottom with no way to reach it. The grid keeps a
        // floor instead (see DayGrid's MinHourHeight) and the screen scrolls if the day needs
        // more room than the phone has. It is also what pull-to-refresh hangs off, which in
        // Day view would otherwise have had nothing to pull.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().testTag("screen-Today"),
        ) {
            item(key = "today/header", contentType = "header") {
                ScreenHeader(
                    title = if (state.isToday) {
                        stringResource(R.string.today)
                    } else {
                        state.shownDay.format(
                            DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.getDefault()),
                        )
                    },
                    // The date belongs beside the word "Today", which on its own does not say which
                    // day it is; on any other day the title is already the full date.
                    subtitle = if (state.isToday) formatDueDay(state.shownDay.toEpochDay()) else null,
                    titleModifier = Modifier.testTag("today-header"),
                    // The switch is on every day now, so it has stopped sharing this slot with
                    // "Back to today" and the two sit side by side on a day that is not today.
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!state.isToday) {
                                TextButton(
                                    onClick = onBackToToday,
                                    modifier = Modifier.testTag("back-to-today"),
                                ) { Text(stringResource(R.string.back_to_today)) }
                            }
                            ViewSwitch(dayShown = state.dayShown, onShowDay = onShowDay)
                        }
                    },
                )
            }
            item(key = "today/strip", contentType = "strip") {
                Column(
                    modifier = Modifier.padding(horizontal = SideMargin).padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WeekStrip(
                        weekStart = state.weekStart,
                        shownDay = state.shownDay,
                        dots = state.dots,
                        onPickDay = onPickDay,
                    )
                    // The day's own tasks only: overdue rows belong to days that have gone, and the
                    // done count behind "of 7" counts this day alone.
                    // The hidden repeats are counted too: the chip changes which rows are listed and
                    // nothing that counts a day, or the "of 7" would shrink while the done count
                    // behind its "2" stayed put, and one sentence would disagree with itself.
                    DayGlance(
                        open = sections.timed + sections.anytime + sections.hiddenRepeats,
                        doneCount = state.doneCount,
                        freeMinutes = state.freeMinutes,
                        // In Day view the bar changes meaning: the same hours as the grid, compressed
                        // to one line. Fed from the same layout, so the two cannot disagree.
                        layout = if (state.dayShown) state.dayLayout else null,
                        rows = state.dayRows,
                        nowMinute = if (state.isToday) nowMinute else null,
                    )
                    RepeatsChip(hidden = state.hideRepeats, onToggle = onHideRepeats)
                }
            }

            if (state.dayShown) {
                // The 10.dp the body used to carry above itself, and the 8.dp its Column put
                // between the blocks. Spent by the first block that really draws something.
                var firstBlock = true
                fun gap(): Dp = if (firstBlock) {
                    firstBlock = false
                    10.dp
                } else {
                    8.dp
                }

                // Above the grid, because an overdue task has no place on today's clock — and
                // burying it is what the Phase 3 hide-repeats work was careful not to do.
                if (state.isToday) {
                    overdueRows(
                        rows = overdueFold,
                        onOpenTask = onOpenTask,
                        onToggleDone = onToggleDone,
                        itemModifier = body,
                        gestures = gestures,
                        gapAbove = if (overdueFold.isEmpty) 0.dp else gap(),
                    )
                }
                val gridTop = gap()
                item(key = "today/grid", contentType = "grid") {
                    DayGrid(
                        window = gridWindow,
                        rows = state.dayRows,
                        slots = state.dayLayout?.freeSlots.orEmpty(),
                        drag = drag,
                        onDrop = onDrop,
                        onResize = onResize,
                        // No now line on a day that is not today: it would mark a moment that has
                        // nothing to do with what is on screen.
                        nowMinute = if (state.isToday) nowMinute else null,
                        onOpenTask = onOpenTask,
                        modifier = body.padding(top = gridTop),
                    )
                }
                if (sections.anytime.isNotEmpty()) {
                    val anytimeTop = gap()
                    // The strip he drags *from*: this day's untimed tasks, which is the List
                    // view's own Anytime section and not every undated task in the app.
                    item(key = "today/anytime", contentType = "anytime") {
                        AnytimeStrip(
                            tasks = sections.anytime,
                            onOpenTask = onOpenTask,
                            drag = drag,
                            onDrop = onDrop,
                            modifier = body.padding(top = anytimeTop),
                        )
                    }
                }
            } else {
                // The 10.dp the body used to carry above itself, and the 6.dp its Column put between
                // the sections. Spent by the first section that really draws something, which is why
                // it is a function and not an index.
                var firstBody = true
                fun gap(): Dp = if (firstBody) {
                    firstBody = false
                    10.dp
                } else {
                    6.dp
                }

                taskListSection(
                    section = "overdue",
                    title = overdueTitle,
                    rows = overdueFold,
                    timeColumn = overdueColumn,
                    onToggleDone = onToggleDone,
                    onClick = onOpenTask,
                    itemModifier = body,
                    gestures = gestures,
                    gapAbove = if (overdueFold.isEmpty) 0.dp else gap(),
                )
                taskListSection(
                    section = "beforeNow",
                    title = null,
                    rows = beforeNowFold,
                    timeColumn = beforeNowColumn,
                    onToggleDone = onToggleDone,
                    onClick = onOpenTask,
                    itemModifier = body,
                    gestures = gestures,
                    gapAbove = if (beforeNowFold.isEmpty) 0.dp else gap(),
                )
                if (showNow) {
                    val top = gap()
                    item(key = "today/now") { NowRow(nowMinute, modifier = body.padding(top = top)) }
                }
                taskListSection(
                    section = "afterNow",
                    title = null,
                    rows = afterNowFold,
                    timeColumn = afterNowColumn,
                    onToggleDone = onToggleDone,
                    onClick = onOpenTask,
                    itemModifier = body,
                    gestures = gestures,
                    gapAbove = if (afterNowFold.isEmpty) 0.dp else gap(),
                )
                taskListSection(
                    section = "anytime",
                    title = anytimeTitle,
                    rows = anytimeFold,
                    timeColumn = anytimeColumn,
                    onToggleDone = onToggleDone,
                    onClick = onOpenTask,
                    itemModifier = body,
                    gestures = gestures,
                    gapAbove = if (anytimeFold.isEmpty) 0.dp else gap(),
                )
            }

            // Below the body, and outside its fade, as it was when this was a Column of its own: the
            // 12.dp it carried above itself is now on each of its blocks, which is what
            // `spacedBy(12.dp)` did between them.
            val furniture = Modifier.padding(horizontal = SideMargin).padding(top = 12.dp)
            if (sections.hiddenRepeats.isNotEmpty()) {
                item(key = "today/folded") {
                    FoldedRepeatsRow(
                        count = sections.hiddenRepeats.size,
                        expanded = peeking,
                        onToggle = { peeking = !peeking },
                        modifier = furniture,
                    )
                }
                if (peeking) {
                    taskListSection(
                        section = "repeats",
                        title = null,
                        rows = repeatFold,
                        timeColumn = repeatColumn,
                        onToggleDone = onToggleDone,
                        onClick = onOpenTask,
                        itemModifier = Modifier.padding(horizontal = SideMargin),
                        gapAbove = 12.dp,
                    )
                }
            }
            // "Nothing due today" must never sit above a row saying two are hidden.
            if (state.isLoaded &&
                sections.hiddenRepeats.isEmpty() &&
                listOf(sections.overdue, sections.timed, sections.anytime).all { it.isEmpty() }
            ) {
                item(key = "today/empty") {
                    EmptyStateText(
                        text = stringResource(if (state.isToday) R.string.today_empty else R.string.day_empty),
                        modifier = furniture.testTag("today-empty"),
                    )
                }
            }
            if (state.isToday && sections.tomorrow.isNotEmpty()) {
                item(key = "today/tomorrow") {
                    TomorrowRow(
                        date = tomorrow,
                        count = sections.tomorrow.size,
                        onOpen = { onPickDay(tomorrow) },
                        modifier = furniture,
                    )
                }
            }
            // The clearance the old scrolling Column carried as its own bottom padding.
            item(key = "today/bottom") { Spacer(Modifier.height(12.dp)) }
        }
    }
}

/**
 * The line the List view's rows hang off, drawn behind them: an open ring is filled with the page
 * colour, which is what stops the line showing through the middle of a circle.
 *
 * Its span is read in the draw phase from the list's own layout - the first row's top to the last
 * row's bottom, both pulled in by [RailInset] and clamped to what is on screen - so scrolling
 * redraws the line without recomposing the screen. The node is as big as the list, because the tag
 * is on the box that *draws* the rail rather than on the painted line itself.
 */
@Composable
private fun TodayRail(listState: LazyListState, alpha: Float) {
    val colour = MaterialTheme.colorScheme.outlineVariant
    val density = LocalDensity.current
    val inset = with(density) { RailInset.toPx() }
    val centre = with(density) { (SideMargin + RailCentre - 1.dp).toPx() }
    val thickness = with(density) { 2.dp.toPx() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .testTag("today-rail")
            .drawBehind {
                val rows = listState.layoutInfo.visibleItemsInfo.filter { it.key.isRailItem() }
                val first = rows.firstOrNull() ?: return@drawBehind
                val last = rows.last()
                val top = (first.offset + inset).coerceAtLeast(0f)
                val bottom = (last.offset + last.size - inset).coerceAtMost(size.height)
                if (bottom > top) {
                    drawRect(
                        color = colour,
                        topLeft = Offset(centre, top),
                        size = Size(thickness, bottom - top),
                    )
                }
            },
    )
}

/** The List view's own sections, which are what the rail spans - and not the hidden repeats. */
private val RailSections = setOf("overdue", "beforeNow", "afterNow", "anytime")

private fun Any?.isRailItem(): Boolean =
    this is String && (this == "today/now" || substringBefore('/') in RailSections)

/** Below this the body is still fading in and is not ready to be tapped. */
private const val VISIBLE_ENOUGH = 0.9f
