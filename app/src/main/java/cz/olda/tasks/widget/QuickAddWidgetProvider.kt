package cz.olda.tasks.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import cz.olda.tasks.R
import cz.olda.tasks.ui.theme.ThemeCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Exactly what a launcher is handed.
 *
 * A top-level function rather than a method on the provider, because this is the one part of a
 * widget a test can reach: `RemoteViews.apply` inflates this very tree, while the `PendingIntent`
 * inside it is opaque and the launcher's own process is not ours. So the intent is built by
 * [quickAddIntent], which is tested on its own, and wrapped here.
 *
 * Every colour arrives as a tint on a white shape: a `RemoteViews` can call `setColorFilter` on an
 * `ImageView` across processes, but it cannot build a drawable.
 */
internal fun quickAddWidgetViews(
    context: Context,
    appWidgetId: Int,
    palette: WidgetPalette,
): RemoteViews = RemoteViews(context.packageName, R.layout.widget_quick_add).apply {
    setInt(R.id.widget_quick_add_ground, "setColorFilter", palette.ground)
    setInt(R.id.widget_quick_add_pill_ground, "setColorFilter", palette.pill)
    setInt(R.id.widget_quick_add_plus_ground, "setColorFilter", palette.accent)
    setInt(R.id.widget_quick_add_plus_icon, "setColorFilter", palette.onAccent)
    // The app's own hint, so the widget asks the question the sheet asks.
    setTextViewText(R.id.widget_quick_add_hint, context.getString(R.string.quick_add_hint))
    setTextColor(R.id.widget_quick_add_hint, palette.onPill)
    // One door for both targets: the words are the invitation, and the + is where a thumb goes.
    val door = PendingIntent.getActivity(
        context,
        widgetRequestCode(WidgetKind.QUICK_ADD, appWidgetId),
        quickAddIntent(context),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    setOnClickPendingIntent(R.id.widget_quick_add_pill, door)
    setOnClickPendingIntent(R.id.widget_quick_add_plus, door)
}

/**
 * The 4x1 widget: a pill asking what needs doing, and the accent `+`.
 *
 * It reads the theme and nothing else - no tasks, no counts - so there is nothing it can fail to
 * draw and nothing about it that can go stale except the colours.
 */
class QuickAddWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        // A receiver's main thread is under the ANR deadline, and the theme lives in Room.
        // goAsync() buys the work a background thread and a deadline of its own.
        val finish = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            // Nothing a refresh does may reach the top of this coroutine: it has no handler, and
            // an uncaught throw here would take the process with it. See [widgetRead].
            try {
                val palette = widgetRead { widgetPalette(context) }
                    // A database that will not answer in eight seconds must not leave the home
                    // screen blank: Paper, in whichever half the system is in, draws fine.
                    ?: widgetPaletteOf(ThemeCatalog.paper.half(systemDarkOf(context)))
                appWidgetIds.forEach { id ->
                    appWidgetManager.updateAppWidget(id, quickAddWidgetViews(context, id, palette))
                }
            } catch (failed: Throwable) {
                // A widget that cannot be drawn keeps whatever the launcher drew last.
            } finally {
                finish.finish()
            }
        }
    }
}
