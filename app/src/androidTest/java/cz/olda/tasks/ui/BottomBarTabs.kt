package cz.olda.tasks.ui

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText

/**
 * The bottom bar's tab called [name], whether the bar is showing the word under its icon or, where
 * five labels do not fit the phone's width, only says it to a screen reader. A test that wants a
 * tab wants the tab, not one of the two ways the bar can name it - and not the screen header that
 * carries the same word, which is why the bar is part of the match.
 */
fun tabNamed(name: String): SemanticsMatcher =
    hasAnyAncestor(hasTestTag("bottom-bar")) and (hasText(name) or hasContentDescription(name))
