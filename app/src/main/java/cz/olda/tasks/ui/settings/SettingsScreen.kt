package cz.olda.tasks.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import cz.olda.tasks.R
import cz.olda.tasks.platform.openNotificationSettings
import cz.olda.tasks.ui.components.ColorPicker
import cz.olda.tasks.ui.theme.parseHex
import cz.olda.tasks.ui.theme.priorityShade

/**
 * Settings: the colour section Phase 1 left here, plus — only when it is true — a line saying
 * Android is not letting reminders through.
 */
@Composable
fun SettingsScreen(viewModel: SettingsViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // He may have changed Android's own switch while the app was away.
    LaunchedEffect(Unit) { viewModel.refresh() }
    // The consent screen comes back as an activity result; signing in again then finds the grant
    // already given and gets a token without showing anything.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.signIn { }
    }
    SettingsContent(
        state = state,
        onOpenSystemSettings = { openNotificationSettings(context) },
        onSignIn = {
            viewModel.signIn { pendingIntent ->
                consent.launch(IntentSenderRequest.Builder(pendingIntent).build())
            }
        },
        onSignOut = viewModel::signOut,
        onPickPriorityColour = viewModel::setPriorityColour,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsContent(
    state: SettingsState,
    onOpenSystemSettings: () -> Unit,
    onSignIn: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onPickPriorityColour: (Int, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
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
        if (state.remindersBlocked) RemindersBlocked(onOpenSystemSettings)

        GoogleSection(state = state, onSignIn = onSignIn, onSignOut = onSignOut)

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
@Composable
private fun PriorityColourRow(
    priority: Int,
    hex: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (String) -> Unit,
) {
    val swatch = parseHex(hex)?.let { priorityShade(it, isSystemInDarkTheme()) }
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
            ColorPicker(
                selected = hex,
                onPick = onPick,
                modifier = Modifier.testTag("priority-picker-$priority"),
            )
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

@Composable
private fun RemindersBlocked(onOpenSystemSettings: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().testTag("settings-reminders-blocked"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.reminders_blocked),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            OutlinedButton(onClick = onOpenSystemSettings) {
                Text(stringResource(R.string.open_notification_settings))
            }
        }
    }
}
