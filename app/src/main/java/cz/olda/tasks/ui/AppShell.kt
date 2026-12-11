package cz.olda.tasks.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cz.olda.tasks.ui.theme.AppMotion
import cz.olda.tasks.ui.theme.LocalAnimationsEnabled
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.runtime.mutableStateMapOf
import cz.olda.tasks.ui.components.TaskFlight
import kotlinx.coroutines.delay
import java.time.LocalDate
import cz.olda.tasks.R
import cz.olda.tasks.ui.nav.AppNavHost
import cz.olda.tasks.ui.nav.openTab
import cz.olda.tasks.ui.nav.Routes
import cz.olda.tasks.ui.components.CompletionTracker
import cz.olda.tasks.ui.components.LocalCompletionTracker
import cz.olda.tasks.ui.components.LocalSwipeMapping
import cz.olda.tasks.ui.components.swipeMappingFrom
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.olda.tasks.ui.quickadd.KeyboardReserve
import cz.olda.tasks.ui.quickadd.QuickAddSheet
import cz.olda.tasks.ui.quickadd.QuickAddViewModel
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.ui.sound.LocalSoundCue
import cz.olda.tasks.ui.sound.NoSounds
import cz.olda.tasks.ui.theme.LocalBottomBarColors

/**
 * Lets any screen post a message without owning a snackbar host. The shell provides it
 * around the navigation graph.
 */
val LocalSnackbarHostState: ProvidableCompositionLocal<SnackbarHostState> =
    compositionLocalOf { error("No SnackbarHostState provided") }

/** Touch targets stay at or above this, as docs/design.md asks. */
private val TouchTarget = 48.dp

/**
 * How long a tab a widget asked for waits for the navigation graph, in frames.
 *
 * Normally one is enough: `AppNavHost` sets the graph as it composes, and this is the frame after.
 * Two seconds' worth is a bound rather than a budget - a graph that has not arrived by then is not
 * coming, and the alternative to giving up is a coroutine spinning on every frame for ever.
 */
private const val MaxFramesWaitingForTheGraph = 120

/**
 * What a door wants the quick-add sheet to open with.
 *
 * All three nulls is still a request - the sheet opens empty, which is what the widget's pill and
 * the tile ask for. "No door" is a null [QuickAddRequest], not a request full of nulls.
 */
data class QuickAddRequest(
    val title: String? = null,
    val note: String? = null,
    val pinList: Long? = null,
)

/**
 * Waits for the navigation graph, and says whether it arrived.
 *
 * A door - a tapped reminder, a widget's tab - sets its state before `setContent`, so the shell's
 * effects run on the very first composition. The graph is not there yet: Material's `Scaffold`
 * composes its content, `AppNavHost` among it, during the layout pass, and an effect launched from
 * composition can run before that. Navigating then dies with "Navigation graph has not been set",
 * which is the app crashing on the one tap that was meant to open it.
 *
 * One frame is normally all it takes. [MaxFramesWaitingForTheGraph] is a bound and not a budget: a
 * graph that has not arrived in two seconds is not coming, and the alternative to giving up is a
 * coroutine spinning on every frame for the life of the process.
 */
private suspend fun NavHostController.awaitGraph(): Boolean {
    var frames = 0
    while (currentDestination == null && frames < MaxFramesWaitingForTheGraph) {
        withFrameNanos { }
        frames++
    }
    return currentDestination != null
}

/** [addition] on its own line under whatever the note already says. */
private fun under(note: String, addition: String): String =
    if (note.isBlank()) addition else "$note\n$addition"

/**
 * The frame every screen sits in: the floating bottom bar with the five destinations
 * and the coral add button that opens quick-add, around the navigation graph.
 *
 * [openTaskId] is a task a tapped reminder asked for. It arrives from the activity rather than
 * from the graph because a notification can reach the app when it is not running at all, and it is
 * handed back with [onTaskOpened] once the graph has gone there, so a rotation does not reopen it.
 *
 * [quickAdd] and [openTab] arrive the same way, from a widget, the tile or a share.
 * [quickAddViewModel] is a parameter rather than the sheet's own default because the shell has to
 * seed the very instance the sheet will read, and the sheet is not composed until the sheet opens.
 */
@Composable
fun AppShell(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    flights: FlightController = remember { FlightController() },
    openTaskId: Long? = null,
    onTaskOpened: () -> Unit = {},
    quickAdd: QuickAddRequest? = null,
    onQuickAddConsumed: () -> Unit = {},
    openTab: Destination? = null,
    onTabOpened: () -> Unit = {},
    quickAddViewModel: QuickAddViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    LaunchedEffect(openTaskId) {
        if (openTaskId != null && navController.awaitGraph()) {
            navController.navigate(Routes.task(openTaskId))
            onTaskOpened()
        }
    }
    // Saved by name, so the tab survives process death and not just rotation.
    var selectedName by rememberSaveable { mutableStateOf(Destination.Today.name) }
    var quickAddOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(quickAdd) {
        val request = quickAdd ?: return@LaunchedEffect
        val title = request.title?.trim().orEmpty()
        // The draft outlives a dismissal on purpose, so a door must not be what destroys it. When
        // something is already typed, the incoming line goes under the note, where he can see it
        // and move it himself - losing a line he wrote would be the worse failure by far.
        if (title.isNotEmpty()) {
            if (quickAddViewModel.draftInput.isBlank()) {
                quickAddViewModel.setInput(title)
            } else {
                quickAddViewModel.setNote(under(quickAddViewModel.draftNote, title))
            }
        }
        val note = request.note?.trim().orEmpty()
        if (note.isNotEmpty()) quickAddViewModel.setNote(under(quickAddViewModel.draftNote, note))
        request.pinList?.let { quickAddViewModel.setList(it) }
        flights.cancel()
        quickAddOpen = true
        onQuickAddConsumed()
    }
    // Handed back the moment it is used, exactly as [openTaskId] is. Without that, a second tap on
    // the same widget sets the same Destination, which is no change at all to a mutableStateOf -
    // so this effect never re-runs and the tap does nothing while the app comes to the front.
    LaunchedEffect(openTab) {
        if (openTab == null) return@LaunchedEffect
        if (!navController.awaitGraph()) return@LaunchedEffect
        navController.navigate(openTab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
        onTabOpened()
    }
    // Lives out here rather than in the sheet, which is thrown away every time it closes. The
    // keyboard's height is what the sheet has to reserve before the keyboard is there, so the
    // figure has to outlive the sheet that measured it.
    val keyboardReserve = remember { KeyboardReserve() }
    val snackbarHostState = remember { SnackbarHostState() }
    // Lives beside the snackbar host for the same reason: every screen that lists tasks needs
    // it, and none of them should have to own it.
    val completionTracker = remember { CompletionTracker() }
    // The player belongs to the process, not to a screen, so it comes from the container rather
    // than being remembered here. Null-safe on purpose: a preview's context is not the app's, and
    // a preview that cannot make a sound is better than one that will not render.
    val context = LocalContext.current
    val soundCue = remember(context) {
        (context.applicationContext as? TasksApplication)?.container?.soundCue ?: NoSounds
    }
    // Which action sits on which side of a row: one setting for the whole app, so it is read here
    // once rather than by each of the five screens that list tasks. Null-safe for the same reason
    // the player above is - a preview has no container, and it swipes the way a fresh install does.
    val storedSwipe = remember(context) {
        (context.applicationContext as? TasksApplication)?.container?.settingsRepository
            ?.observeSwipeActions()
    }
    val swipeNames by (storedSwipe ?: flowOf(null to null))
        .collectAsStateWithLifecycle(null to null)
    val swipeMapping = remember(swipeNames) {
        swipeMappingFrom(swipeNames.first, swipeNames.second)
    }

    // The graph decides which tab is current, so Back and taps cannot disagree. Detail screens
    // belong to no tab and keep the last top-level one, which is the only thing written to the
    // saved name: it follows the route, never a tap, so there is a single writer.
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    val routeTab = Destination.entries.firstOrNull { it.route == route }
    LaunchedEffect(routeTab) { if (routeTab != null) selectedName = routeTab.name }
    val selected = routeTab ?: Destination.ofName(selectedName)

    // Scrolling down slims the bar, any upward scroll brings it back. Read from onPreScroll
    // so it reacts to the gesture rather than to what the content managed to consume: a short
    // list that cannot scroll should not leave the bar stuck.
    val slimmed = remember { mutableStateOf(false) }
    val slimOnScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -SlimThreshold) slimmed.value = true
                else if (available.y > SlimThreshold) slimmed.value = false
                return Offset.Zero
            }
        }
    }

    // Where the bar's parts are on screen, so the pill knows where to start and where to land.
    // Measured in root coordinates because it crosses from the content area into the bar, which
    // are different parts of the Scaffold.
    val tabBounds = remember { mutableStateMapOf<Destination, Rect>() }
    var addButtonBounds by remember { mutableStateOf<Rect?>(null) }
    var pulsing by remember { mutableStateOf<Destination?>(null) }

    // **The provider wraps everything the shell draws, not just the graph.** It used to sit inside
    // the Scaffold's body, around `AppNavHost` alone - which left quick-add, a sibling of the
    // Scaffold, outside it. `LocalSoundCue` is a static local with a no-op default, so the sheet
    // quietly got that and Přidáno never played in the real app: no crash, no test failure, just
    // one of the six sounds missing. Out here there is no "outside" left for a later sibling to
    // fall into.
    CompositionLocalProvider(
        LocalSnackbarHostState provides snackbarHostState,
        LocalCompletionTracker provides completionTracker,
        LocalSoundCue provides soundCue,
        LocalSwipeMapping provides swipeMapping,
    ) {
        // Everything below is inside this Box: the Scaffold fills it, and the flying pill is
        // drawn on top of it, which is the only way it can cross from the content area into the bar.
        Box(modifier = modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier.fillMaxSize().nestedScroll(slimOnScroll),
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    FloatingBottomBar(
                        selected = selected,
                        slimmed = slimmed.value,
                        pulsing = pulsing,
                        // Pops to the graph start, so tabs do not pile up on the back stack.
                        onSelect = { destination -> navController.openTab(destination) },
                        onAdd = {
                            // Capture beats decoration: whatever is in flight goes.
                            flights.cancel()
                            quickAddOpen = true
                        },
                        onTabBounds = { destination, bounds -> tabBounds[destination] = bounds },
                        onAddButtonBounds = { addButtonBounds = it },
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) },
            ) { innerPadding ->
                Box(modifier = Modifier.padding(innerPadding)) {
                    AppNavHost(navController = navController)
                }
            }

            if (quickAddOpen) {
                QuickAddSheet(
                    viewModel = quickAddViewModel,
                    onDismiss = { quickAddOpen = false },
                    onSaved = { saved -> flights.startFor(saved, LocalDate.now()) },
                    keyboard = keyboardReserve,
                )
            }

            val inFlight = flights.current
            val from = addButtonBounds
            val to = inFlight?.let { tabBounds[it.destination] }
            if (inFlight != null && from != null && to != null) {
                // Keyed on the flight, so a second save starts a new pill rather than inheriting
                // the first one's half-finished animation and its finished-callback.
                key(inFlight.id) {
                    TaskFlight(
                        label = inFlight.label,
                        from = from,
                        to = to,
                        onFinished = {
                            pulsing = inFlight.destination
                            flights.cancel()
                        },
                    )
                }
            }
        }
    }

    // The pulse is brief and then the tab is an ordinary tab again.
    LaunchedEffect(pulsing) {
        if (pulsing != null) {
            delay(PulseMillis)
            pulsing = null
        }
    }
}

/** How long the arrival tab stays pulsed after the pill lands. */
private const val PulseMillis = 420L

/**
 * What a tab keeps clear on each side of its label, for the selected pill's rounded ends; see
 * [tabLabelsFit]. 4 dp is where a 20 dp-high label sits inside a 24 dp radius.
 */
private val LabelInset = 4.dp

/** Pixels of drag before the bar reacts, so a finger resting on the screen cannot flutter it. */
private const val SlimThreshold = 2f

/** The dark rounded pill from docs/design.md, section Look. */
@Composable
private fun FloatingBottomBar(
    selected: Destination,
    slimmed: Boolean,
    pulsing: Destination?,
    onSelect: (Destination) -> Unit,
    onAdd: () -> Unit,
    onTabBounds: (Destination, Rect) -> Unit,
    onAddButtonBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBottomBarColors.current
    val density = LocalDensity.current

    // The slot keeps the bar's full height for good, so Scaffold's innerPadding never changes
    // and the scrolling content never relayouts while the bar shrinks inside it. The tall
    // height is whatever the bar measures when it is not slimmed - taken as a maximum, because
    // growing back through the un-slim animation would otherwise record intermediate heights.
    var tallHeight by remember { mutableStateOf(0.dp) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // The app draws edge to edge, so the bar floats above the system's own
            // bar instead of under it, whichever navigation the phone uses.
            .windowInsetsPadding(WindowInsets.navigationBars)
            .then(if (tallHeight > 0.dp) Modifier.height(tallHeight) else Modifier)
            .testTag("bottom-bar-slot"),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    if (!slimmed) {
                        val measured = with(density) { it.height.toDp() }
                        if (measured > tallHeight) tallHeight = measured
                    }
                }
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("bottom-bar"),
            shape = CircleShape,
            color = colors.container,
            shadowElevation = 8.dp,
        ) {
            // What actually slims the bar. The tabs themselves keep the 48dp touch target
            // docs/design.md requires, so hiding their labels alone would change no height
            // at all; the row's own padding is the part that can go.
            val targetPadding = if (slimmed) 0.dp else 6.dp
            val animatedPadding by animateDpAsState(targetPadding, AppMotion.spatialDp(), label = "bar-padding")
            // Coerced because an expressive spring is underdamped: on the way to 0 it
            // undershoots past it, and a negative padding throws.
            val rowPadding = (if (LocalAnimationsEnabled.current) animatedPadding else targetPadding)
                .coerceAtLeast(0.dp)
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = rowPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabStrip(
                    selected = selected,
                    slimmed = slimmed,
                    pulsing = pulsing,
                    onSelect = onSelect,
                    onTabBounds = onTabBounds,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(6.dp))
                AddButton(onClick = onAdd, onBounds = onAddButtonBounds)
            }
        }
    }
}

/** Where one tab sits inside the strip, in the strip's own coordinates. */
private data class TabSlot(val x: Dp, val width: Dp, val height: Dp)

/**
 * The travelling marker behind the selected tab. Its animations seed from the first slot it
 * is given, so it appears where it belongs and only moves when the selection does.
 */
@Composable
private fun Pill(slot: TabSlot, color: Color) {
    val animate = LocalAnimationsEnabled.current
    val x by animateDpAsState(slot.x, AppMotion.spatialDp(), label = "pill-x")
    val width by animateDpAsState(slot.width, AppMotion.spatialDp(), label = "pill-width")
    Box(
        modifier = Modifier
            .offset(x = if (animate) x else slot.x)
            // Coerced because a spring can undershoot below zero on its way to a target.
            .size(
                width = (if (animate) width else slot.width).coerceAtLeast(0.dp),
                height = slot.height.coerceAtLeast(0.dp),
            )
            .clip(CircleShape)
            .background(color)
            .testTag("bottom-bar-pill"),
    )
}

/**
 * The five destinations with a single pill behind them.
 *
 * The pill travels to the selected tab's *measured* bounds rather than to a computed fifth
 * of the strip: integer rounding on a fifth can leave it a pixel short of the tab it is
 * meant to mark, and measuring also survives any later change to how the tabs are laid out.
 */
@Composable
private fun TabStrip(
    selected: Destination,
    slimmed: Boolean,
    pulsing: Destination?,
    onSelect: (Destination) -> Unit,
    onTabBounds: (Destination, Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBottomBarColors.current
    val density = LocalDensity.current
    var slots by remember { mutableStateOf(emptyMap<Destination, TabSlot>()) }
    val slot = slots[selected]

    // Measured, not reckoned: whether five labels fit across this strip depends on the phone, its
    // font size and its language, and a label that does not fit is cut mid-word with no error.
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall
    val labels = Destination.entries.map { stringResource(it.label) }
    BoxWithConstraints(modifier = modifier) {
        val tabWidth = constraints.maxWidth / Destination.entries.size
        val showLabels = remember(labels, labelStyle, tabWidth, density) {
            val widths = labels.map { measurer.measure(it, labelStyle, maxLines = 1, softWrap = false).size.width }
            tabLabelsFit(widths, tabWidth, inset = with(density) { LabelInset.roundToPx() })
        }
        // Drawn only once the tabs have been measured. Composing it earlier would seed its
        // animations at zero and swell the pill in from nothing on every launch, before it
        // had anywhere to be.
        if (slot != null) Pill(slot, colors.selectedPill)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Destination.entries.forEach { destination ->
                TabItem(
                    destination = destination,
                    selected = destination == selected,
                    slimmed = slimmed,
                    showLabel = showLabels,
                    pulsing = destination == pulsing,
                    onClick = { onSelect(destination) },
                    modifier = Modifier
                        .weight(1f)
                        .onGloballyPositioned { coordinates ->
                            // Strip-local for the pill behind the tabs...
                            val next = TabSlot(
                                x = with(density) { coordinates.positionInParent().x.toDp() },
                                width = with(density) { coordinates.size.width.toDp() },
                                height = with(density) { coordinates.size.height.toDp() },
                            )
                            if (slots[destination] != next) slots = slots + (destination to next)
                            // ...and root coordinates for the flight, which comes from
                            // outside the bar entirely.
                            onTabBounds(destination, coordinates.boundsInRoot())
                        },
                )
            }
        }
    }
}

@Composable
private fun TabItem(
    destination: Destination,
    selected: Boolean,
    slimmed: Boolean,
    showLabel: Boolean,
    pulsing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBottomBarColors.current
    val name = stringResource(destination.label)
    val content = if (selected) colors.onSelected else colors.onUnselected
    val animate = LocalAnimationsEnabled.current

    // The tab a task just landed on swells once and settles - icon and label together, so the
    // whole tab answers rather than half of it.
    //
    // No test: a scale held for a few hundred milliseconds and then released leaves nothing a
    // semantics assertion can see afterwards, and the fixtures cannot stop the clock before
    // the flight that triggers it has finished. Better an honest hole than a test that cannot
    // fail - this project has deleted two of those already. The cost of the hole is real: the
    // label was left out of the swell at first and only a reading of the code caught it.
    //
    // The swell goes on the icon and the label themselves, never on the Column above them:
    // that Column is what reports the tab's position for the flight to land on, and a scale
    // there would make the pill chase a moving target.
    val swell by animateFloatAsState(
        targetValue = if (pulsing && animate) 1.25f else 1f,
        animationSpec = AppMotion.fastSpatial(),
        label = "tab-pulse",
    )

    // Every tap sets this tab's own gesture going - a tap on the tab you are already on included,
    // because the icon answering the finger is the point of it, not the navigation. Counted
    // rather than flagged, so two taps in a row are two gestures and the second one starts over.
    var taps by remember { mutableIntStateOf(0) }
    val kick = remember { Animatable(0f) }
    LaunchedEffect(taps) {
        if (taps > 0) {
            kick.snapTo(0f)
            kick.animateTo(1f, tabIconSpring(destination))
        }
    }
    Column(
        // No background of its own: TabStrip draws one pill behind whichever tab is selected.
        modifier = modifier
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = { taps++; onClick() })
            // With no word under the icon the tab still has to say what it is: this is what a screen
            // reader reads, and with the word there it would be read twice.
            .then(if (showLabel) Modifier else Modifier.semantics { contentDescription = name })
            .heightIn(min = TouchTarget)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        TabIcon(
            destination = destination,
            // The tap gesture lives inside the icon, which is where the parts that mean
            // something are; the arrival swell is the whole icon and stays out here.
            progress = if (animate) kick.value else 0f,
            tint = content,
            modifier = Modifier.graphicsLayer { scaleX = swell; scaleY = swell },
        )
        AnimatedVisibility(
            visible = showLabel && !slimmed,
            enter = if (animate) {
                expandVertically(AppMotion.spatialSize()) + fadeIn(AppMotion.effects())
            } else {
                EnterTransition.None
            },
            exit = if (animate) {
                shrinkVertically(AppMotion.spatialSize()) + fadeOut(AppMotion.effects())
            } else {
                ExitTransition.None
            },
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.labelSmall,
                color = content,
                maxLines = 1,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { scaleX = swell; scaleY = swell },
            )
        }
    }
}

@Composable
private fun AddButton(
    onClick: () -> Unit,
    onBounds: (Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalBottomBarColors.current
    Box(
        modifier = modifier
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .size(TouchTarget)
            .clip(CircleShape)
            .background(colors.addButton)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = AppIcons.Add,
            contentDescription = stringResource(R.string.add_task),
            tint = colors.onAddButton,
            modifier = Modifier.size(24.dp),
        )
    }
}
