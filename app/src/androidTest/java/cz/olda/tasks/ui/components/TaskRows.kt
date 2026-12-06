package cz.olda.tasks.ui.components

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider

/**
 * How many task rows are composed right now - the question each lazy list's test asks to show that
 * a list of two hundred builds only what fits on the screen.
 *
 * `onAllNodesWithTag` matches exactly, and a row's tag carries its id: `task-time-<id>` and
 * `task-list-<id>` start the same way and are not rows, hence the digits-only tail. Four tests, on
 * four different screens, had each written that matcher out again.
 */
internal fun SemanticsNodeInteractionsProvider.composedTaskRows(): Int = onAllNodes(
    SemanticsMatcher("test tag matches task-<digits>") { node ->
        node.config.getOrNull(SemanticsProperties.TestTag)?.matches(Regex("task-[0-9]+")) == true
    },
).fetchSemanticsNodes().size
