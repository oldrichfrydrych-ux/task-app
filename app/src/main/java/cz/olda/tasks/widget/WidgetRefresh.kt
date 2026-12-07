package cz.olda.tasks.widget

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
