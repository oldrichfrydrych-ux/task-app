package cz.olda.tasks.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import cz.olda.tasks.R
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.parseHex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What one read of the Inbox gave: what to draw, and which list the `+` should pin. */
data class InboxWidgetRead(
    /**
     * Every open title in the Inbox, in the Inbox screen's own order - not the three that will be
     * drawn. How many of them fit depends on how big an instance of the widget is, and two
     * instances of the same widget can be two different sizes, so the cut is made per instance
     * and not here. See [rowsThatFit].
     */
    val titles: List<String>,
    val inboxListId: Long,
    /**
     * The Inbox list's own colour, as `#RRGGBB`, or null when there was no row to read it from.
     *
     * The dot is this and not the app's accent: every other surface draws an Inbox task in the
     * Inbox's blue - the ring on a row, a block in the Day view, the glance - because they all
     * read `listColorHex`. A coral dot on the home screen would be the one colour the Inbox is
     * not, and a recolour that reached the app but not the widget is the stale anti-goal again.
     */
    val inboxColorHex: String? = null,
)

/**
 * One read, never a collection.
 *
 * `observeInList` is a `Flow`, and a widget has no lifecycle that could ever end a collection -
 * so this takes its first emission and lets go. Freshness is Task 7's job, through the
 * invalidation tracker the app already runs.
 *
 * The same query the Inbox screen uses, by the design's section 3 decision: open, top-level, not
 * deleted, dated tasks included. A widget whose number is not the number behind it is the
 * stale-count anti-goal wearing a different hat.
 *
 * Takes its repositories rather than a `Context` so it can be run against a database that is not
 * Olda's.
 */
internal suspend fun inboxWidgetRead(
    tasks: TaskRepository,
    lists: ListRepository,
): InboxWidgetRead {
    // The row itself rather than `inboxId()`, because the dot needs its colour as well as its id,
    // and one read is better than two. A database mid-restore or mid-migration has no Inbox row at
    // all: there is then nothing to read, nothing to pin and no colour to draw.
    val inbox = lists.observeLists().first().firstOrNull { it.isInbox } ?: return emptyInboxRead()
    val titles = tasks.observeInList(inbox.id).first().map { it.task.title }
    return InboxWidgetRead(titles, inbox.id, inbox.colorHex)
}

/**
 * The dot's colour: the Inbox's own, or the app's accent when there is no row to read.
 *
 * A hex the app cannot parse is treated the same way. It is not a case the app can produce -
 * every colour it writes comes from `ListPalette` - but a row that came back from Google, or from
 * a restored backup, is not the app's to vouch for, and a widget is not the place to find out.
 */
internal fun inboxDotColor(hex: String?, palette: WidgetPalette): Int =
    hex?.let { parseHex(it)?.toArgb() } ?: palette.accent

/** An Inbox nothing could be read from: no titles, and no list for the `+` to pin. */
internal fun emptyInboxRead(): InboxWidgetRead = InboxWidgetRead(emptyList(), 0L)

/**
 * How tall one instance of the widget is, in dp, as the launcher last said.
 *
 * `OPTION_APPWIDGET_MIN_HEIGHT` is the height of the box in its shortest state - which is the one
 * that has to fit. A launcher that has told us nothing yet reports 0; the widget's own declared
 * minimum stands in, because being too careful costs a row and being too hopeful cuts one off.
 */
internal fun widgetHeightDp(options: Bundle?): Int =
    options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        ?.takeIf { it > 0 }
        ?: InboxWidgetMinHeightDp

/** `inbox_widget_info.xml`'s own `minHeight`, which a resize can really shrink the widget to. */
internal const val InboxWidgetMinHeightDp = 110

/**
 * [inboxWidgetRead], for a widget: a database that throws or hangs becomes an empty widget
 * rather than a dead process. See [widgetRead] for why that distinction is the whole point.
 */
internal suspend fun inboxWidgetReadOrEmpty(
    tasks: TaskRepository,
    lists: ListRepository,
): InboxWidgetRead = widgetRead { inboxWidgetRead(tasks, lists) } ?: emptyInboxRead()

/** The body's tap: the app, on the Inbox tab. */
internal fun inboxBodyIntent(context: Context): Intent = tabIntent(context, Destination.Inbox)

/**
 * The `+`'s tap: the sheet, with the Inbox pinned explicitly.
 *
 * Quick-add does default to the Inbox - but only while no list is pinned, and a pin from a draft
 * Olda abandoned days ago survives, which would quietly drop this task into "Shopping".
 */
internal fun inboxAddIntent(context: Context, inboxListId: Long): Intent =
    quickAddIntent(context, pinList = inboxListId.takeIf { it > 0L })

/** Exactly what a launcher is handed; see [quickAddWidgetViews] for why this is a function. */
internal fun inboxWidgetViews(
    context: Context,
    appWidgetId: Int,
    content: InboxWidgetContent,
    inboxListId: Long,
    palette: WidgetPalette,
    dotColor: Int = palette.accent,
): RemoteViews = RemoteViews(context.packageName, R.layout.widget_inbox).apply {
    setInt(R.id.widget_inbox_ground, "setColorFilter", palette.ground)
    setInt(R.id.widget_inbox_dot, "setColorFilter", dotColor)
    setTextColor(R.id.widget_inbox_title, palette.ink)
    setTextColor(R.id.widget_inbox_count, palette.quietInk)
    setTextColor(R.id.widget_inbox_more, palette.quietInk)
    // Quiet, not coral: one accent per home screen, the spec's section 3 decision.
    setInt(R.id.widget_inbox_add_icon, "setColorFilter", palette.quietInk)

    val empty = content.count == 0
    setViewVisibility(R.id.widget_inbox_count, if (empty) View.GONE else View.VISIBLE)
    setTextViewText(R.id.widget_inbox_count, content.count.toString())

    val rows = listOf(R.id.widget_inbox_row_1, R.id.widget_inbox_row_2, R.id.widget_inbox_row_3)
    rows.forEachIndexed { index, id ->
        val title = content.titles.getOrNull(index)
        // The empty Inbox says so in the first row, rather than drawing a 0 and three blanks.
        val text = if (empty && index == 0) context.getString(R.string.inbox_empty) else title
        setTextViewText(id, text.orEmpty())
        setTextColor(id, if (empty) palette.quietInk else palette.ink)
        setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
    }

    setViewVisibility(R.id.widget_inbox_more, if (content.more > 0) View.VISIBLE else View.GONE)
    setTextViewText(
        R.id.widget_inbox_more,
        if (content.more > 0) context.getString(R.string.widget_inbox_more, content.more) else "",
    )

    setOnClickPendingIntent(
        R.id.widget_inbox_body,
        PendingIntent.getActivity(
            context,
            widgetRequestCode(WidgetKind.INBOX_BODY, appWidgetId),
            inboxBodyIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )
    setOnClickPendingIntent(
        R.id.widget_inbox_add,
        PendingIntent.getActivity(
            context,
            widgetRequestCode(WidgetKind.INBOX_ADD, appWidgetId),
            inboxAddIntent(context, inboxListId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ),
    )
}

/**
 * The 2x2 widget: the Inbox's colour dot, its open count, and the first three titles.
 *
 * Unlike the quick-add widget this one reads the database, so everything it does happens inside
 * `goAsync()` with a deadline: a broadcast receiver's main thread is under the ANR timer, and the
 * first read on a phone that has just booted can be the one that creates the database.
 */
class InboxWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val finish = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            // Nothing a refresh does may reach the top of this coroutine; see [widgetRead].
            try {
                // One deadline for the whole refresh, not one per query: two of eight seconds
                // each is sixteen, and Android stops waiting long before that.
                val both = widgetRead {
                    val container = (context.applicationContext as? TasksApplication)?.container
                    val read = container
                        ?.let { inboxWidgetRead(it.taskRepository, it.listRepository) }
                        ?: emptyInboxRead()
                    read to widgetPalette(context)
                }
                val read = both?.first ?: emptyInboxRead()
                val palette = both?.second
                    ?: widgetPaletteOf(ThemeCatalog.paper.half(systemDarkOf(context)))
                val dot = inboxDotColor(read.inboxColorHex, palette)
                val fontScale = context.resources.configuration.fontScale
                appWidgetIds.forEach { id ->
                    // Per instance: two of these can be two different sizes on one home screen,
                    // and a row that does not fit is a row the launcher cuts off.
                    val height = widgetHeightDp(appWidgetManager.getAppWidgetOptions(id))
                    val content = inboxWidgetContent(
                        read.titles,
                        shown = rowsThatFit(height, fontScale, read.titles.size),
                    )
                    appWidgetManager.updateAppWidget(
                        id,
                        inboxWidgetViews(context, id, content, read.inboxListId, palette, dot),
                    )
                }
            } catch (failed: Throwable) {
                // A widget that cannot be drawn keeps whatever the launcher drew last.
            } finally {
                finish.finish()
            }
        }
    }

    /**
     * A resize is not an update: Android calls this instead, and without it the widget would keep
     * the row count it was drawn with until something else changed. How many rows fit is exactly
     * what a resize changes.
     */
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        onUpdate(context, appWidgetManager, intArrayOf(appWidgetId))
    }
}
