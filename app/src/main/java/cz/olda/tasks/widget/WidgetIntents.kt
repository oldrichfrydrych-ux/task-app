package cz.olda.tasks.widget

import android.content.Context
import android.content.Intent
import cz.olda.tasks.MainActivity
import cz.olda.tasks.ui.Destination

/** A door asks for the quick-add sheet. */
const val EXTRA_OPEN_QUICK_ADD = "cz.olda.tasks.extra.OPEN_QUICK_ADD"

/** The line to put in the sheet's field. */
const val EXTRA_CAPTURE_TITLE = "cz.olda.tasks.extra.CAPTURE_TITLE"

/** The prose to put under it. */
const val EXTRA_CAPTURE_NOTE = "cz.olda.tasks.extra.CAPTURE_NOTE"

/** The list the new task should land in, whatever the draft had pinned. */
const val EXTRA_PIN_LIST = "cz.olda.tasks.extra.PIN_LIST"

/** A widget asks for one of the app's tabs, by its [Destination] name. */
const val EXTRA_OPEN_TAB = "cz.olda.tasks.extra.OPEN_TAB"

/**
 * The one door. A widget's tap, the share sheet and the quick-settings tile all build this.
 *
 * Built apart from its `PendingIntent` so a test can read what is inside it - a `PendingIntent`
 * will not show. Named and shaped after `Notifications.tapIntent`, which does the same job for a
 * tapped reminder, so the activity reads them all the same way.
 *
 * `CLEAR_TOP` with the activity's `singleTop` means a door reaches the running app through
 * `onNewIntent` rather than stacking a second copy of it - and the draft already in the sheet is
 * still there when it arrives.
 */
fun quickAddIntent(
    context: Context,
    title: String? = null,
    note: String? = null,
    pinList: Long? = null,
): Intent = Intent(context, MainActivity::class.java)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    .putExtra(EXTRA_OPEN_QUICK_ADD, true)
    .apply {
        if (!title.isNullOrBlank()) putExtra(EXTRA_CAPTURE_TITLE, title)
        if (!note.isNullOrBlank()) putExtra(EXTRA_CAPTURE_NOTE, note)
        if (pinList != null) putExtra(EXTRA_PIN_LIST, pinList)
    }

/** A widget's body, asking for the tab it belongs to rather than for the sheet. */
fun tabIntent(context: Context, tab: Destination): Intent =
    Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        .putExtra(EXTRA_OPEN_TAB, tab.name)

fun Intent.opensQuickAdd(): Boolean = getBooleanExtra(EXTRA_OPEN_QUICK_ADD, false)

fun Intent.captureTitle(): String? = getStringExtra(EXTRA_CAPTURE_TITLE)

fun Intent.captureNote(): String? = getStringExtra(EXTRA_CAPTURE_NOTE)

/** 0 is Android's own default for a missing long, and no list ever has that id. */
fun Intent.pinnedList(): Long? = getLongExtra(EXTRA_PIN_LIST, 0L).takeIf { it > 0L }

/**
 * The tab a widget asked for, or null.
 *
 * A name this build does not know - written by a later version, or a typo - is null rather than
 * an exception, and the shell then stays where it starts. Deliberately not `Destination.ofName`,
 * which answers Today for anything it cannot read: "no tab asked for" and "a tab I could not
 * read" have to look different here, or a widget could silently drag the app off the tab Olda
 * left it on. A widget that can crash the app it opens would be worse than one that does nothing.
 */
fun Intent.opensTab(): Destination? {
    val name = getStringExtra(EXTRA_OPEN_TAB) ?: return null
    return Destination.entries.firstOrNull { it.name == name }
}

/**
 * The mark the activity leaves on an intent it has already read a door off.
 *
 * Stripping the extras is not enough on its own: a share that carried nothing usable and a share
 * whose text has been taken off both arrive with no text, and the first has to open an empty sheet
 * while the second must do nothing at all. Only a mark tells them apart.
 *
 * It is an extra and not a cleared action on purpose. Android identifies an activity by what its
 * intent filters match, and so does `ActivityScenario`, which compares the launch intent with
 * `getIntent()` through `Intent.filterEquals` - action, data, type, component. Extras are not part
 * of that comparison; the action is. Clearing the action made the running activity unrecognisable
 * to the very harness that started it.
 */
internal const val EXTRA_DOOR_USED = "cz.olda.tasks.extra.DOOR_USED"

internal fun Intent.doorUsed(): Boolean = getBooleanExtra(EXTRA_DOOR_USED, false)

/**
 * Whether there is still a door on this intent to act on.
 *
 * Two halves, because one is not enough. [doorUsed] catches a re-read inside this process; a
 * recreate catches what [doorUsed] cannot - `setIntent` rewrites only this process's copy of the
 * intent, while the system keeps the one it launched the activity with and hands that back when
 * the process has been killed and Olda comes back from recents. Without the second half he shares
 * a sentence today and the sheet puts it up again tomorrow, which is exactly what the spec says
 * cannot happen.
 */
internal fun doorIsFresh(intent: Intent?, recreated: Boolean): Boolean =
    intent != null && !recreated && !intent.doorUsed()

/**
 * A copy of this intent with the door taken off it and marked as dealt with.
 *
 * The subject and text go too: they are the share's payload, and a share that still carried them
 * would be read again by anything that looked.
 */
internal fun Intent.withoutDoor(): Intent = Intent(this).apply {
    DOOR_EXTRAS.forEach { removeExtra(it) }
    removeExtra(Intent.EXTRA_SUBJECT)
    removeExtra(Intent.EXTRA_TEXT)
    putExtra(EXTRA_DOOR_USED, true)
}

/** Every extra a door carries, so the activity can take them off the intent once it has read them. */
internal val DOOR_EXTRAS = listOf(
    EXTRA_OPEN_QUICK_ADD,
    EXTRA_CAPTURE_TITLE,
    EXTRA_CAPTURE_NOTE,
    EXTRA_PIN_LIST,
    EXTRA_OPEN_TAB,
)

/**
 * The doors, for request codes that cannot collide.
 *
 * Append only: the ordinal is part of the key, so reordering this would hand one widget another's
 * pending intents on a phone where both are already placed.
 */
internal enum class WidgetKind { QUICK_ADD, INBOX_BODY, INBOX_ADD }

/**
 * A request code belonging to one tap target of one widget instance.
 *
 * Two quick-add widgets carry the same intent, so a collision between those would be harmless -
 * but the Inbox widget's body and its `+` carry different ones, and a collision there would have
 * a tap on one do the other's work. Twenty bits of widget id is far more than a home screen will
 * hand out, and the kind sits above them.
 */
internal fun widgetRequestCode(kind: WidgetKind, appWidgetId: Int): Int =
    ((kind.ordinal + 1) shl 20) or (appWidgetId and 0xF_FFFF)
