package cz.olda.tasks.data.sync

import java.time.Instant

/**
 * Google's `updated` stamps as epoch millis, so they can be put beside the phone's `updatedAt`.
 *
 * This is the **one** place in the phase where the phone's clock and Google's are compared, and
 * only for the last question a three-way merge has left: both sides changed the same field, so
 * which change is newer? Everything else is answered by comparing values against the shadow. A few
 * seconds of skew can therefore pick the wrong side of a genuine same-field conflict and can no
 * longer cause a storm of phantom edits.
 *
 * Returns null for anything unparseable, which the callers treat as "no opinion".
 */
fun millisOf(rfc3339: String?): Long? {
    val text = rfc3339 ?: return null
    return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
}

/** Epoch millis as the RFC 3339 stamp Google's `updatedMin` wants. */
fun rfc3339Of(millis: Long): String = Instant.ofEpochMilli(millis).toString()

/**
 * How far back a run reads, beyond the mark it stored last time.
 *
 * Google has no sync token, so the app keeps its own high-water mark — and a mark used exactly
 * would lose a change written in the same second the last run read. A minute of overlap costs one
 * extra page of a list that rarely changes, and is only safe because applying the same change twice
 * is harmless: see `TaskDao.completeAndCreateNext`, which is where that was not true.
 */
const val SYNC_OVERLAP_MILLIS = 60_000L
