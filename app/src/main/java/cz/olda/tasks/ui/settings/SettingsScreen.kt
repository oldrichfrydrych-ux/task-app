package cz.olda.tasks.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontWeight
import cz.olda.tasks.R
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.data.backup.BackupCheck
import cz.olda.tasks.platform.BackupOutcome
import cz.olda.tasks.platform.openNotificationSettings
import cz.olda.tasks.platform.openQuietAccessSettings
import cz.olda.tasks.platform.restartApp
import cz.olda.tasks.platform.suggestedBackupName
import java.time.LocalDate
import cz.olda.tasks.ui.components.ColorPicker
import cz.olda.tasks.ui.theme.parseHex
import cz.olda.tasks.ui.components.SwipeAction
import cz.olda.tasks.ui.components.SwipeSide
import cz.olda.tasks.ui.sound.SoundLevel
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.LocalThemeShading
import cz.olda.tasks.ui.theme.priorityShade

/**
 * Settings: the colour section Phase 1 left here, plus — only when it is true — a line saying
 * Android is not letting reminders through.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    /**
     * Opens Statistics. Required rather than defaulted to `{}` on purpose, the way
     * `ListsScreen.onOpenSettings` is: a navigation callback with a do-nothing default is how the
     * settings screen itself came to be unreachable for a month.
     */
    onOpenStats: () -> Unit,
    onEditCustomTheme: () -> Unit = {},
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // He may have changed Android's own switch while the app was away.
    LaunchedEffect(Unit) { viewModel.refresh() }
    // The consent screen comes back as an activity result; signing in again then finds the grant
    // already given and gets a token without showing anything.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.signIn { }
    }
    val restart by viewModel.restartForRestore.collectAsStateWithLifecycle()
    val describe = describeBackupOutcome()

    // Both pickers hand back null when he cancels, and a null is not a file: the ViewModel
    // returns without touching anything, message included.
    val backUpPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { target -> viewModel.backUp(target, describe) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { source ->
        viewModel.stageRestore(source, describe)
    }

    // The swap itself happens in AppContainer, before Room opens anything, so all this has to do
    // is end the process that is holding the database open.
    LaunchedEffect(restart) { if (restart) restartApp(context) }
    SettingsContent(
        state = state,
        onOpenSystemSettings = { openNotificationSettings(context) },
        onOpenStats = onOpenStats,
        onSignIn = {
            viewModel.signIn { pendingIntent ->
                consent.launch(IntentSenderRequest.Builder(pendingIntent).build())
            }
        },
        onSignOut = viewModel::signOut,
        onPickPriorityColour = viewModel::setPriorityColour,
        onPickTheme = viewModel::pickTheme,
        onPickSoundLevel = viewModel::pickSoundLevel,
        onPickFocusLength = viewModel::pickFocusLength,
        onOpenQuietSettings = { openQuietAccessSettings(context) },
        onPickSwipeAction = viewModel::pickSwipeAction,
        onEditCustomTheme = onEditCustomTheme,
        onBack = onBack,
        onBackUp = { backUpPicker.launch(suggestedBackupName(LocalDate.now())) },
        onRestore = { restorePicker.launch(arrayOf("*/*")) },
        modifier = modifier,
    )
}

/** Turns what the backup code did into something Olda can read. */
@Composable
private fun describeBackupOutcome(): (BackupOutcome) -> String {
    val written = stringResource(R.string.backup_written, "%s")
    val staged = stringResource(R.string.backup_staged)
    val notADatabase = stringResource(R.string.backup_not_a_database)
    val tooNew = stringResource(R.string.backup_too_new)
    val failed = stringResource(R.string.backup_failed, "%s")
    return { outcome ->
        when (outcome) {
            is BackupOutcome.Written -> written.format(formatSize(outcome.bytes))
            is BackupOutcome.Staged -> staged
            is BackupOutcome.Refused -> when (outcome.reason) {
                is BackupCheck.FromALaterVersion -> tooNew
                else -> notADatabase
            }
            is BackupOutcome.Failed -> failed.format(outcome.message)
        }
    }
}

/**
 * The way into Statistics.
 *
 * A labelled row that leads somewhere, not a section: Settings is switches and pickers, and a
 * sixth block full of charts would break that rhythm. Shaped like the Settings row at the foot of
 * Lists, with the same chevron, because it does the same job.
 */
@Composable
private fun StatsRow(onOpen: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .testTag("open-stats"),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.stats_title),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = AppIcons.Chevron,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Sizes as Olda would say them: "102 kB", not "104857". */
private fun formatSize(bytes: Long): String =
    if (bytes < 1024) "$bytes B" else "${bytes / 1024} kB"

@Composable
internal fun SettingsContent(
    state: SettingsState,
    onOpenSystemSettings: () -> Unit,
    onOpenStats: () -> Unit = {},
    onSignIn: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onPickPriorityColour: (Int, String) -> Unit = { _, _ -> },
    onPickTheme: (ThemeId) -> Unit = {},
    onPickSoundLevel: (SoundLevel) -> Unit = {},
    onPickFocusLength: (FocusLength, Int) -> Unit = { _, _ -> },
    onOpenQuietSettings: () -> Unit = {},
    onPickSwipeAction: (SwipeSide, SwipeAction) -> Unit = { _, _ -> },
    onEditCustomTheme: () -> Unit = {},
    onBack: () -> Unit = {},
    onBackUp: () -> Unit = {},
    onRestore: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var confirmingRestore by rememberSaveable { mutableStateOf(false) }
    // Which priority's colour is open for editing, or null when none is. One at a time, because
    // three pickers stacked would be a very long screen.
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("screen-Settings"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // A title and a way back, which this screen has never had: until 1 December nothing
        // navigated here, so there was nowhere to go back to. It scrolls with the content rather
        // than staying pinned, which is what the Lists screen does with its own header.
        ScreenHeader(
            title = stringResource(R.string.settings),
            titleModifier = Modifier.testTag("settings-header"),
            onBack = onBack,
            backModifier = Modifier.testTag("settings-back"),
        )
        // Still the first thing under the header: a reminder Android is swallowing is the one
        // thing in Settings that must not get quieter for having been given a section.
        RemindersSection(
            blocked = state.remindersBlocked,
            onOpenSystemSettings = onOpenSystemSettings,
        )

        GoogleSection(state = state, onSignIn = onSignIn, onSignOut = onSignOut)

        BackupSection(
            message = state.backupMessage,
            onBackUp = onBackUp,
            onRestore = { confirmingRestore = true },
        )

        if (confirmingRestore) {
            AlertDialog(
                onDismissRequest = { confirmingRestore = false },
                title = { Text(stringResource(R.string.restore_title)) },
                text = { Text(stringResource(R.string.restore_replaces_everything)) },
                confirmButton = {
                    TextButton(
                        onClick = { confirmingRestore = false; onRestore() },
                        modifier = Modifier.testTag("restore-confirm"),
                    ) { Text(stringResource(R.string.restore_pick_file)) }
                },
                dismissButton = {
                    TextButton(
                        onClick = { confirmingRestore = false },
                        modifier = Modifier.testTag("restore-dismiss"),
                    ) { Text(stringResource(R.string.cancel)) }
                },
            )
        }

        StatsRow(onOpen = onOpenStats)

        AppearanceSection(
            current = state.themeId,
            custom = state.customTheme,
            darkMode = isSystemInDarkTheme(),
            onPick = onPickTheme,
            onEditCustom = onEditCustomTheme,
        )

        SoundSection(current = state.soundLevel, onPick = onPickSoundLevel)

        FocusSection(
            lengths = state.focusLengths,
            quietGranted = state.quietGranted,
            onOpenQuietSettings = onOpenQuietSettings,
            onPick = onPickFocusLength,
        )

        GestureSection(mapping = state.swipeMapping, onPick = onPickSwipeAction)

        Text(stringResource(R.string.settings_colours), style = MaterialTheme.typography.titleMedium)
        (1..3).forEach { priority ->
            PriorityColourRow(
                priority = priority,
                hex = state.priorityColors.hexFor(priority).orEmpty(),
                expanded = editing == priority,
                onToggle = { editing = if (editing == priority) null else priority },
                onPick = { onPickPriorityColour(priority, it) },
            )
        }
    }
}

/**
 * One priority's colour: its name, a swatch of the colour it has now, and — when tapped — the
 * picker Phase 1 already built.
 *
 * The swatch is drawn in the same shade the bar on a task row uses, so what he sees here is what
 * he will see there.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PriorityColourRow(
    priority: Int,
    hex: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (String) -> Unit,
) {
    val swatch = parseHex(hex)?.let { priorityShade(it, LocalThemeShading.current) }
    // The colour rows are the last thing on a screen that is already taller than the phone, so the
    // bottom row's picker opens below the fold: a tap that, from where he is sitting, did nothing
    // at all. It asks to be scrolled to instead.
    val reveal = remember { BringIntoViewRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .testTag("priority-colour-row-$priority")
                .padding(vertical = 8.dp),
        ) {
            if (swatch != null) {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(swatch)
                        .testTag("priority-swatch-$priority"),
                )
            }
            Text(
                text = stringResource(R.string.priority_number, priority),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        if (expanded) {
            // Once, when it opens — not on every recomposition, or typing a hex into the field
            // would drag the screen about under his thumb.
            LaunchedEffect(Unit) { reveal.bringIntoView() }
            ColorPicker(
                selected = hex,
                onPick = onPick,
                modifier = Modifier
                    .bringIntoViewRequester(reveal)
                    .testTag("priority-picker-$priority"),
            )
        }
    }
}

/**
 * Backing up, and putting a backup back.
 *
 * The restore row only opens a question. Replacing everything on the phone is the one genuinely
 * destructive thing this app can do, and it is not something to do on one tap.
 */
@Composable
private fun BackupSection(message: String?, onBackUp: () -> Unit, onRestore: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("settings-backup"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.settings_backup), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.backup_why),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("settings-backup-message"),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onBackUp, modifier = Modifier.testTag("settings-back-up")) {
                    Text(stringResource(R.string.back_up_now))
                }
                OutlinedButton(onClick = onRestore, modifier = Modifier.testTag("settings-restore")) {
                    Text(stringResource(R.string.restore_from_file))
                }
            }
        }
    }
}

/**
 * The Google section: who is signed in, when the last sync was, how much there is, and — only when
 * the last run failed — one line saying so.
 *
 * No "sync now" button: pull-to-refresh on the task screens is where that lives, and a second way
 * to do the same thing is exactly the clutter `docs/design.md` names as an anti-goal.
 */
@Composable
private fun GoogleSection(state: SettingsState, onSignIn: () -> Unit, onSignOut: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("settings-google"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.settings_google), style = MaterialTheme.typography.titleMedium)

            if (!state.signedIn) {
                Text(
                    text = stringResource(R.string.google_not_signed_in),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onSignIn, modifier = Modifier.testTag("settings-google-sign-in")) {
                    Text(stringResource(R.string.google_sign_in))
                }
                return@Column
            }

            Text(
                // The address when Play services named it, and an honest "signed in" when it did
                // not: the accessor for it is deprecated and may simply decline.
                text = state.googleAccount?.let { stringResource(R.string.google_signed_in_as, it) }
                    ?: stringResource(R.string.google_signed_in),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("settings-google-account"),
            )
            state.lastSyncedAt?.let { at ->
                Text(
                    text = stringResource(R.string.google_last_synced, formatTimeOfDay(at)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("settings-google-last-run"),
                )
            }
            Text(
                text = stringResource(R.string.google_counts, state.taskCount, state.listCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("settings-google-counts"),
            )
            state.lastSyncError?.let { error ->
                Text(
                    text = stringResource(R.string.google_last_run_failed, error),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("settings-google-error"),
                )
            }
            OutlinedButton(onClick = onSignOut, modifier = Modifier.testTag("settings-google-sign-out")) {
                Text(stringResource(R.string.google_sign_out))
            }
        }
    }
}

/** Just the hour and minute, in the phone's own 12- or 24-hour preference. */
private fun formatTimeOfDay(epochMillis: Long): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
        .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

