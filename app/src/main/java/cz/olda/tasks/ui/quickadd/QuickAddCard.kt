package cz.olda.tasks.ui.quickadd

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import cz.olda.tasks.R

/** How far the note may grow before it scrolls inside itself, so the sheet's height stays still. */
private const val NoteMaxLines = 3

/** A placeholder is the same ink as its field, turned down. */
private const val PlaceholderAlpha = 0.5f

/**
 * The typed line and a note for it, on one card.
 *
 * A card rather than a bordered text field: a box drawn around the line was most of why this
 * screen read as stock Material rather than as this app, and the note needs to look like a
 * quieter second line of the same thing rather than a second control.
 *
 * The title keeps the one-handed path — one line, Done on the keyboard, [onDone] — because
 * capturing a task quickly is what this screen is for. The note is prose: several lines, no
 * keyboard action of its own, and never parsed, so a hash written in it is a word rather than a
 * list. It grows to [NoteMaxLines] and then scrolls inside itself, which is what stops a long
 * note from changing the height the sheet settled at.
 *
 * [titleFocus] is supplied by the caller rather than made here, because the focus has to be asked
 * for before this content composes — that is what brings the keyboard up with the sheet instead
 * of after it. Defaulted so a test or a preview can leave it out.
 */
@Composable
fun QuickAddCard(
    text: String,
    note: String,
    onText: (String) -> Unit,
    onNote: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    titleFocus: FocusRequester = remember { FocusRequester() },
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CardField(
                value = text,
                onValueChange = onText,
                placeholder = stringResource(R.string.quick_add_hint),
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                tag = "quick-add-field",
                singleLine = true,
                maxLines = 1,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.focusRequester(titleFocus),
            )
            CardField(
                value = note,
                onValueChange = onNote,
                placeholder = stringResource(R.string.quick_add_note_hint),
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                tag = "quick-add-note",
                singleLine = false,
                maxLines = NoteMaxLines,
                keyboardOptions = KeyboardOptions.Default,
                keyboardActions = KeyboardActions.Default,
            )
        }
    }
}

/**
 * Everything inside the sheet: the card, the chips, and the two buttons.
 *
 * Separate from `QuickAddSheet` so that what the sheet *contains* can be driven by a test
 * directly, without a sheet, a keyboard or a window of its own in the way.
 */
@Composable
fun QuickAddSheetContent(
    state: QuickAddState,
    text: String,
    note: String,
    onText: (String) -> Unit,
    onNote: (String) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    onPickList: () -> Unit,
    onPickPriority: () -> Unit,
    onPickRepeat: () -> Unit,
    onPickLength: () -> Unit,
    modifier: Modifier = Modifier,
    titleFocus: FocusRequester = remember { FocusRequester() },
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // The card and the chips scroll; the buttons below do not. `fill = false` is what
        // keeps the sheet content-height when there is room - it takes only what it needs
        // rather than stretching to the screen - while still giving way to the buttons when
        // there is not. Large font, or landscape with the keyboard up, is the case that needs
        // it: Save is the last thing laid out and so the first thing guaranteed.
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuickAddCard(
                text = text,
                note = note,
                onText = onText,
                onNote = onNote,
                onDone = onSave,
                titleFocus = titleFocus,
            )
            QuickAddChips(
                state = state,
                onPickDate = onPickDate,
                onPickTime = onPickTime,
                onPickList = onPickList,
                onPickPriority = onPickPriority,
                onPickRepeat = onPickRepeat,
                onPickLength = onPickLength,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The same door as the scrim and the swipe: it puts the sheet away and keeps the
            // draft. Only a save clears what was typed.
            TextButton(
                onClick = onClose,
                modifier = Modifier.testTag("quick-add-close"),
            ) { Text(stringResource(R.string.close)) }
            // Filled, so it carries the accent of whichever theme is on - the coral of the add
            // button he pressed to get here, come back as the button that finishes the job.
            Button(
                onClick = onSave,
                enabled = state.canSave,
                modifier = Modifier.testTag("quick-add-save"),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

/**
 * One line of the card: the text, and a placeholder behind it while it is empty.
 *
 * Hand-built on `BasicTextField` rather than a Material text field, because every Material
 * variant brings a container and an indicator line with it — the box this card exists to get rid
 * of — and its padding cannot be turned down from the call site.
 */
@Composable
private fun CardField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    tag: String,
    singleLine: Boolean,
    maxLines: Int,
    keyboardOptions: KeyboardOptions,
    keyboardActions: KeyboardActions,
    modifier: Modifier = Modifier,
) {
    Box {
        if (value.isEmpty()) {
            Text(text = placeholder, style = style.copy(color = style.color.copy(alpha = PlaceholderAlpha)))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = style,
            singleLine = singleLine,
            maxLines = maxLines,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = modifier
                .fillMaxWidth()
                .testTag(tag),
        )
    }
}
