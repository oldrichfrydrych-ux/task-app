package cz.olda.tasks.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import cz.olda.tasks.data.SettingsRepository

/**
 * Whether a settings change is one the home screen can see.
 *
 * The widgets draw from the theme and nothing else. `settings` is a single table holding
 * everything - when sync last ran, what it said, whether the notification question has been put -
 * so watching it raw would send both widgets to the database on every sync run, several times
 * over, for a change nothing on the home screen could show.
 *
 * Pure on purpose: it is the one part of staying fresh that can be tested without a phone.
 */
fun widgetNeedsRefresh(before: Map<String, String>, after: Map<String, String>): Boolean =
    before.themeRows() != after.themeRows()

private fun Map<String, String>.themeRows(): Map<String, String> =
    filterKeys { it.startsWith(SettingsRepository.THEME_PREFIX) }

/**
 * Every widget this app declares.
 *
 * A widget left out of here has no symptom at all: it draws correctly when placed and then simply
 * never hears that anything changed, so its count is yesterday's until something else happens to
 * poke it. `WidgetRefreshTargetsTest` compares this against the manifest for exactly that reason.
 */
internal val WIDGET_PROVIDERS: List<Class<out AppWidgetProvider>> = listOf(
    QuickAddWidgetProvider::class.java,
    InboxWidgetProvider::class.java,
)

/**
 * Tells every placed widget to update itself.
 *
 * Asks `AppWidgetManager` which instances of each provider actually exist and broadcasts only to
 * those: a widget Olda has never placed costs nothing, and a broadcast with an empty id array
 * would wake the provider for no reason. The update itself happens in the provider, off the main
 * thread, which is why this is a poke and not a redraw.
 */
fun refreshWidgets(context: Context) {
    val manager = AppWidgetManager.getInstance(context) ?: return
    WIDGET_PROVIDERS.forEach { provider ->
        val ids = manager.getAppWidgetIds(ComponentName(context, provider))
        if (ids.isEmpty()) return@forEach
        context.sendBroadcast(
            Intent(context, provider).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            },
        )
    }
}
