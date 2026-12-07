package cz.olda.tasks.widget

import android.content.Context
import android.content.res.Configuration
import cz.olda.tasks.TasksApplication
import cz.olda.tasks.ui.theme.ThemeCatalog
import cz.olda.tasks.ui.theme.themeFrom

/**
 * The colours a widget should draw itself in, right now.
 *
 * Disk I/O - it reads the settings table - so every caller is inside `goAsync()` on a background
 * dispatcher. A widget update arrives on a broadcast receiver's main thread under the ANR
 * deadline, and the settings read is exactly the kind of work that spends it.
 *
 * Falls back to Paper when the application object is not this app's, which is what a preview
 * or an oddly-built test context looks like: a widget drawn in the wrong theme is better than
 * one that throws inside the launcher.
 */
suspend fun widgetPalette(context: Context): WidgetPalette {
    val stored = (context.applicationContext as? TasksApplication)
        ?.container
        ?.settingsRepository
        ?.readTheme()
    val theme = if (stored == null) ThemeCatalog.paper else themeFrom(stored)
    return widgetPaletteOf(theme.half(systemDarkOf(context)))
}

/**
 * Whether the phone itself is in night mode - which picks the *half*, and is not the same
 * question as whether that half is dark. See [WidgetPalette.darkHalf].
 */
internal fun systemDarkOf(context: Context): Boolean =
    (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
