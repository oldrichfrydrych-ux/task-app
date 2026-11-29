package cz.olda.tasks.data.sync

import kotlinx.serialization.Serializable

/** `status` for a task Google considers finished. */
const val STATUS_DONE = "completed"

/** `status` for a task still to do. */
const val STATUS_OPEN = "needsAction"

/** Google's ceiling on a task's title, from its own REST reference. */
const val GOOGLE_TITLE_LIMIT = 1024

/**
 * A Google task, exactly as its REST reference describes it.
 *
 * **Every field is nullable with a null default**, which is not laziness: the same class is both
 * what Google sends and what this app sends back, and a request body must carry only the fields it
 * means to change. `explicitNulls = false` in the JSON configuration then leaves the nulls out of
 * the wire format entirely, so a `PATCH` cannot blank a field it never mentioned.
 *
 * [parent] and [position] are **output-only** in Google: they are read here and never sent. A
 * task's parent is set with the `move` call, which is why making a subtask takes two requests.
 * [hidden] is output-only too, and means *completed and tidied away* — never *deleted*.
 */
@Serializable
data class GoogleTask(
    val id: String? = null,
    val title: String? = null,
    val notes: String? = null,
    /** [STATUS_DONE] or [STATUS_OPEN]. */
    val status: String? = null,
    /** RFC 3339, but only the date part means anything: Google discards the time of day. */
    val due: String? = null,
    val completed: String? = null,
    val deleted: Boolean? = null,
    /** Output-only. Completed and cleared from the list, which is not the same as deleted. */
    val hidden: Boolean? = null,
    /** Output-only. Set with `move`, never in a body. */
    val parent: String? = null,
    /** Output-only. This app does not sync the order of tasks. */
    val position: String? = null,
    /** Output-only. RFC 3339, from Google's clock and not the phone's. */
    val updated: String? = null,
)

/** A Google task list. Each of Olda's lists is one of these. */
@Serializable
data class GoogleTaskList(
    val id: String? = null,
    val title: String? = null,
    val updated: String? = null,
)

/** One page of [GoogleTask]s. Google pages at 100; there is no sync token to ask for instead. */
@Serializable
data class GoogleTaskPage(
    val items: List<GoogleTask> = emptyList(),
    val nextPageToken: String? = null,
)

/** One page of [GoogleTaskList]s. */
@Serializable
data class GoogleTaskListPage(
    val items: List<GoogleTaskList> = emptyList(),
    val nextPageToken: String? = null,
)
