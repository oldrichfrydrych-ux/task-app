package cz.olda.tasks.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.olda.tasks.R
import cz.olda.tasks.ui.components.ConfirmDeleteDialog
import cz.olda.tasks.ui.components.ScreenHeader
import cz.olda.tasks.ui.AppIcons
import cz.olda.tasks.data.entity.GroupEntity
import cz.olda.tasks.data.entity.ListEntity
import cz.olda.tasks.ui.theme.parseHex
import cz.olda.tasks.ui.theme.LocalThemeShading
import cz.olda.tasks.ui.theme.textShade
import java.text.BreakIterator

/** Groups as headers, their lists as rows with a colour dot and the number of open tasks. */
@Composable
fun ListsScreen(
    viewModel: ListsViewModel,
    onOpenList: (Long) -> Unit,
    onOpenSearch: () -> Unit,
    /**
     * Opens Settings. Required rather than defaulted to `{}` on purpose: a navigation callback
     * with a do-nothing default is how the settings screen came to be unreachable for a month.
     */
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val counts by viewModel.openCounts.collectAsStateWithLifecycle()
    val groups = state

    // Ids rather than entities, so an edit survives rotation and always shows the latest row.
    var creatingList by rememberSaveable { mutableStateOf(false) }
    var editingListId by rememberSaveable { mutableStateOf<Long?>(null) }
    var creatingGroup by rememberSaveable { mutableStateOf(false) }
    var editingGroupId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("screen-Lists")
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenHeader(
            title = stringResource(R.string.lists),
            titleModifier = Modifier.testTag("lists-header"),
            trailing = {
                IconButton(onClick = onOpenSearch, modifier = Modifier.testTag("open-search")) {
                    Icon(AppIcons.Search, contentDescription = stringResource(R.string.search))
                }
            },
        )
        Column(
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { creatingList = true }, modifier = Modifier.testTag("new-list")) {
                    Text(stringResource(R.string.new_list))
                }
                TextButton(onClick = { creatingGroup = true }, modifier = Modifier.testTag("new-group")) {
                    Text(stringResource(R.string.new_group))
                }
            }
            groups?.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    entry.group?.let { group ->
                        Text(
                            text = group.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { editingGroupId = group.id }
                                .padding(horizontal = 4.dp, vertical = 12.dp)
                                .testTag("group-${group.id}"),
                        )
                    }
                    entry.lists.forEach { list ->
                        ListRow(
                            list = list,
                            openCount = counts?.let { it[list.id] ?: 0 },
                            onOpen = { onOpenList(list.id) },
                            onEdit = { editingListId = list.id },
                        )
                    }
                }
            }
            if (groups != null && groups.isEmpty()) {
                Text(
                    text = stringResource(R.string.lists_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("lists-empty"),
                )
            }
            // The one row on this screen that is not a list, so it is last and quieter than one.
            // A row rather than an icon in the header beside Search: Olda's words were that he
            // could not find any settings in the app, and a labelled row is found by reading
            // rather than by recognising a glyph.
            SettingsRow(onOpen = onOpenSettings)
        }
    }

    val allGroups = groups.orEmpty().mapNotNull { it.group }
    val editingList = groups.orEmpty().flatMap { it.lists }.firstOrNull { it.id == editingListId && !it.isInbox }
    if (creatingList) {
        ListEditSheet(
            initial = null,
            onSave = { name, colorHex, groupId ->
                viewModel.createList(name, colorHex, groupId)
                creatingList = false
            },
            onDelete = null,
            onDismiss = { creatingList = false },
            groups = allGroups,
        )
    }
    if (editingList != null) {
        ListEditSheet(
            initial = editingList,
            onSave = { name, colorHex, groupId ->
                if (name != editingList.name) viewModel.renameList(editingList.id, name)
                if (colorHex != null && colorHex != editingList.colorHex) viewModel.recolourList(editingList.id, colorHex)
                if (groupId != editingList.groupId) viewModel.moveListToGroup(editingList.id, groupId)
                editingListId = null
            },
            onDelete = {
                viewModel.deleteList(editingList.id)
                editingListId = null
            },
            onDismiss = { editingListId = null },
            groups = allGroups,
        )
    }
    if (creatingGroup) {
        GroupEditDialog(
            initial = null,
            onSave = { viewModel.createGroup(it); creatingGroup = false },
            onDelete = null,
            onDismiss = { creatingGroup = false },
        )
    }
    val editingGroup = allGroups.firstOrNull { it.id == editingGroupId }
    if (editingGroup != null) {
        GroupEditDialog(
            initial = editingGroup,
            onSave = { viewModel.renameGroup(editingGroup.id, it); editingGroupId = null },
            onDelete = { viewModel.deleteGroup(editingGroup.id); editingGroupId = null },
            onDismiss = { editingGroupId = null },
        )
    }
}

/**
 * The way into Settings.
 *
 * Shaped like a [ListRow] - the same card, the same corner, the same height - because it belongs to
 * the same screen, but with no colour tile and no count, so the eye does not read it as another
 * list. The chevron is the app's own "this row leads somewhere", the same one Today's Tomorrow row
 * uses.
 */
@Composable
private fun SettingsRow(onOpen: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .testTag("open-settings"),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.settings),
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

@Composable
private fun ListRow(
    list: ListEntity,
    openCount: Int?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
) {
    val colour = parseHex(list.colorHex) ?: MaterialTheme.colorScheme.onSurfaceVariant
    // The tile is the list's colour at a sixth of its strength, with the initial in the shade
    // that keeps text readable on it. The mockups put a per-list icon here; `lists.icon` exists
    // but nothing writes it, so every tile would have carried the same glyph.
    val tileColour = colour.copy(alpha = 0.16f)
    val initialColour = textShade(colour, LocalThemeShading.current)
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .testTag("list-row-${list.id}"),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 56.dp)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(tileColour),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = firstCharacter(list.name),
                    style = MaterialTheme.typography.titleMedium,
                    color = initialColour,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = list.name,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (openCount != null) {
                    Text(
                        text = stringResource(R.string.list_open_count, openCount),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.testTag("list-count-${list.id}"),
                    )
                }
            }
            TextButton(onClick = onEdit, modifier = Modifier.testTag("list-edit-${list.id}")) {
                Text(stringResource(R.string.edit_list))
            }
        }
    }
}

/**
 * The first character of a list's name for its tile - one *grapheme*, not one `Char`.
 *
 * Olda names his lists with an emoji in front ("☀️Osobní"), and an emoji is two or more Chars:
 * `take(1)` cut one in half and the tile drew a replacement box. A break iterator takes the whole
 * cluster, which turns his own emoji into the tile's icon rather than breaking it.
 *
 * Uppercasing an emoji does nothing, so it is safe to ask for either.
 */
internal fun firstCharacter(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ""
    val breaks = BreakIterator.getCharacterInstance()
    breaks.setText(trimmed)
    val end = breaks.next()
    val first = if (end == BreakIterator.DONE) trimmed else trimmed.substring(0, end)
    return first.uppercase()
}

/** Names a new group, or renames or deletes one; deleting leaves its lists in place. */
@Composable
private fun GroupEditDialog(
    initial: GroupEntity?,
    onSave: (String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initial?.name.orEmpty()) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.new_group else R.string.edit_group)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(stringResource(R.string.group_name_hint)) },
                singleLine = true,
                modifier = Modifier.testTag("group-name-field"),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("group-save"),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { confirmingDelete = true }, modifier = Modifier.testTag("group-delete")) {
                        Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
    if (confirmingDelete && onDelete != null) {
        ConfirmDeleteDialog(
            title = stringResource(R.string.delete_group_title),
            message = stringResource(R.string.delete_group_keeps_lists),
            onConfirm = onDelete,
            onDismiss = { confirmingDelete = false },
        )
    }
}
