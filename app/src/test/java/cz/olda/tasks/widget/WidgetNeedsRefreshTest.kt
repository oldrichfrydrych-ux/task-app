package cz.olda.tasks.widget

import cz.olda.tasks.data.SettingsRepository
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which settings changes the home screen can actually see.
 *
 * `settings` is one table holding everything, so a raw watch on it would redraw both widgets on
 * every sync run - and a sync writes several rows, so it would do it several times over. The
 * widgets read the theme and nothing else, so that is all this compares.
 */
class WidgetNeedsRefreshTest {

    private val theme = mapOf(
        SettingsRepository.THEME_ID to "paper",
        "sync.lastRunAt" to "1764979200000",
    )

    @Test
    fun aThemeChangeIsVisible() {
        assertTrue(
            widgetNeedsRefresh(theme, theme + (SettingsRepository.THEME_ID to "carbon")),
        )
    }

    @Test
    fun aCustomThemeColourIsVisible() {
        val before = theme + ("theme.custom.light.ink" to "#1F1B17")
        val after = theme + ("theme.custom.light.ink" to "#000000")
        assertTrue(widgetNeedsRefresh(before, after))
    }

    @Test
    fun aSyncRowIsNotVisible() {
        assertFalse(
            widgetNeedsRefresh(theme, theme + ("sync.lastRunAt" to "1764982800000")),
        )
    }

    @Test
    fun nothingChangedIsNotVisible() {
        assertFalse(widgetNeedsRefresh(theme, theme))
    }
}
