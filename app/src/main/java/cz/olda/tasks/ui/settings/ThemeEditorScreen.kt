package cz.olda.tasks.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.ui.components.ColorPicker
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.theme.AppPalette
import cz.olda.tasks.ui.theme.MinTextContrast
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.ThemePalette
import cz.olda.tasks.ui.theme.ThemeRole
import cz.olda.tasks.ui.theme.contrastRatio
import cz.olda.tasks.ui.theme.colourFor
import cz.olda.tasks.ui.theme.toHex

/** The custom theme's seven colours, with the app in front of him as he changes them. */
@Composable
fun ThemeEditorScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    ThemeEditorContent(
        custom = state.customTheme,
        onSetColour = viewModel::setCustomColour,
        onSeedFrom = viewModel::seedCustomFrom,
        onBack = onBack,
        modifier = modifier,
    )
}

/**
 * Preview at the top, a Light/Dark toggle choosing which half is being edited, then the seven
 * roles.
 *
 * There is no Save. Every pick writes straight through, because the preview *is* the app and a
 * theme he is looking at is already his; *Start from…* is how a change is undone, and going back
 * is how he leaves. The toggle is what lets both halves be set without touching the phone's own
 * light/dark switch.
 */
@Composable
fun ThemeEditorContent(
    custom: ThemePalette,
    onSetColour: (Boolean, ThemeRole, String) -> Unit,
    onSeedFrom: (ThemeId) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editingDark by rememberSaveable { mutableStateOf(false) }
    var openRole by rememberSaveable { mutableStateOf<String?>(null) }
    var startingFrom by rememberSaveable { mutableStateOf(false) }
    val half = custom.half(editingDark)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .testTag("screen-ThemeEditor"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader(title = stringResource(R.string.theme_editor_title), onBack = onBack)

        ThemePreview(
            palette = custom,
            darkMode = editingDark,
            modifier = Modifier
                .width(200.dp)
                .testTag(if (editingDark) "theme-preview-custom-dark" else "theme-preview-custom-light"),
        )

        HalfToggle(editingDark = editingDark, onPick = { editingDark = it })

        UnreadableWarning(half)

        ThemeRole.entries.filter { it.editable }.forEach { role ->
            RoleRow(
                role = role,
                colour = half.colourFor(role),
                expanded = openRole == role.key,
                onToggle = { openRole = if (openRole == role.key) null else role.key },
                onPick = { hex -> onSetColour(editingDark, role, hex) },
            )
        }

        Text(
            text = stringResource(R.string.theme_start_from),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { startingFrom = !startingFrom }
                .testTag("theme-start-from")
                .padding(vertical = 8.dp),
        )
        if (startingFrom) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ThemeCatalog.builtIn.keys.forEach { id ->
                    Text(
                        text = stringResource(id.nameRes),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { startingFrom = false; onSeedFrom(id) }
                            .testTag("theme-start-from-${id.key}")
                            .padding(vertical = 8.dp, horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

/**
 * Says when text would be hard to read on its own paper, and never stops him — the rule
 * `docs/design.md` already set for list colours: "it warns but still allows it".
 */
@Composable
private fun UnreadableWarning(half: AppPalette) {
    val unreadable = listOf(half.ink, half.quietInk).any { text ->
        contrastRatio(text, half.paper) < MinTextContrast || contrastRatio(text, half.card) < MinTextContrast
    }
    if (!unreadable) return
    Text(
        text = stringResource(R.string.theme_low_contrast),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("theme-contrast-warning"),
    )
}

@Composable
private fun HalfToggle(editingDark: Boolean, onPick: (Boolean) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.selectableGroup(),
    ) {
        listOf(false to R.string.theme_half_light, true to R.string.theme_half_dark).forEach { (dark, label) ->
            val selected = dark == editingDark
            Surface(
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onPick(dark) })
                    .testTag(if (dark) "theme-half-dark" else "theme-half-light"),
            ) {
                Text(
                    text = stringResource(label),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * One role: a swatch of the colour it has now, its name, and — when tapped — the picker, whose
 * suggestions are that same role taken from the five built-in themes.
 */
@Composable
private fun RoleRow(
    role: ThemeRole,
    colour: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .testTag("theme-role-${role.key}")
                .padding(vertical = 8.dp),
        ) {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(colour)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Text(stringResource(role.nameRes), style = MaterialTheme.typography.bodyLarge)
            Text(
                text = colour.toHex(),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            ColorPicker(
                selected = colour.toHex(),
                onPick = onPick,
                swatches = ThemeCatalog.builtIn.values.map { it.light.colourFor(role) },
                modifier = Modifier.testTag("theme-picker-${role.key}"),
            )
        }
    }
}

