package cz.olda.tasks.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.ThemeId
import cz.olda.tasks.ui.theme.ThemePalette

/** How wide one theme's card is. Narrow enough that the sixth peeks in and invites a scroll. */
private val CardWidth = 108.dp

/**
 * The six themes, each shown as the Today screen in its own colours.
 *
 * Tapping a card only switches to that theme — Custom included. The editor is the row below, so
 * a curious tap on Custom never drags Olda into a screen he did not ask for, and a tap on Paper
 * is always the way back.
 *
 * Each card draws itself in *its* theme rather than the one in force. That is also the way out of
 * a custom theme made unreadable: whatever he has done to Custom, Paper's card stays legible.
 */
@Composable
fun AppearanceSection(
    current: ThemeId,
    custom: ThemePalette,
    darkMode: Boolean,
    onPick: (ThemeId) -> Unit,
    onEditCustom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.settings_appearance), style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ThemeId.entries.forEach { id ->
                ThemeCard(
                    id = id,
                    palette = ThemeCatalog.builtIn[id] ?: custom,
                    darkMode = darkMode,
                    selected = id == current,
                    onPick = { onPick(id) },
                )
            }
        }
        Text(
            text = stringResource(R.string.theme_edit_custom),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    // Editing a theme he cannot see is pointless, and the first colour written
                    // would make the next tap on Custom think it had already been seeded.
                    if (current != ThemeId.Custom) onPick(ThemeId.Custom)
                    onEditCustom()
                }
                .testTag("theme-edit-custom")
                .padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun ThemeCard(
    id: ThemeId,
    palette: ThemePalette,
    darkMode: Boolean,
    selected: Boolean,
    onPick: () -> Unit,
) {
    val name = stringResource(id.nameRes)
    Column(
        modifier = Modifier
            .width(CardWidth)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onPick)
            .testTag("theme-card-${id.key}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ring = if (selected) {
            Modifier.border(3.dp, MaterialTheme.colorScheme.onBackground, RoundedCornerShape(14.dp))
        } else {
            Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
        }
        ThemePreview(
            palette = palette,
            darkMode = darkMode,
            modifier = Modifier
                .fillMaxWidth()
                .then(ring)
                .padding(3.dp)
                .testTag("theme-preview-${id.key}"),
        )
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
