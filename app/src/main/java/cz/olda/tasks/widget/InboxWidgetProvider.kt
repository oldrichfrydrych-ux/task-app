package cz.olda.tasks.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import cz.olda.tasks.R
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.data.ListRepository
import cz.olda.tasks.data.TaskRepository
import cz.olda.tasks.ui.Destination
import cz.olda.tasks.ui.theme.ThemeCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What one read of the Inbox gave: what to draw, and which list the `+` should pin. */
data class InboxWidgetRead(val content: InboxWidgetContent, val inboxListId: Long)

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
    // Room answers 0 for a missing row, which is what a database mid-restore can look like. There
    // is no list 0, so there is nothing to read and nothing to pin.
    val inboxId = lists.inboxId()
    if (inboxId <= 0L) return InboxWidgetRead(inboxWidgetContent(emptyList()), 0L)
    val titles = tasks.observeInList(inboxId).first().map { it.task.title }
    return InboxWidgetRead(inboxWidgetContent(titles), inboxId)
}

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
): RemoteViews = RemoteViews(context.packageName, R.layout.widget_inbox).apply {
    setInt(R.id.widget_inbox_ground, "setColorFilter", palette.ground)
    setInt(R.id.widget_inbox_dot, "setColorFilter", palette.accent)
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
            try {
                val container = (context.applicationContext as? TasksApplication)?.container
                val read = withTimeoutOrNull(WidgetReadTimeoutMs) {
                    container?.let {
                        inboxWidgetRead(it.taskRepository, it.listRepository)
                    }
                } ?: InboxWidgetRead(inboxWidgetContent(emptyList()), 0L)
                val palette = withTimeoutOrNull(WidgetReadTimeoutMs) { widgetPalette(context) }
                    ?: widgetPaletteOf(ThemeCatalog.paper.half(systemDarkOf(context)))
                appWidgetIds.forEach { id ->
                    appWidgetManager.updateAppWidget(
                        id,
                        inboxWidgetViews(context, id, read.content, read.inboxListId, palette),
                    )
                }
            } finally {
                finish.finish()
            }
        }
    }
}
