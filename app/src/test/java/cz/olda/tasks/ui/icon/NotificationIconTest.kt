package cz.olda.tasks.ui.icon

import cz.olda.tasks.sound.resRaw
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ic_notification.xml` is what Android draws in the status bar, and it is the drawable whose
 * mistakes are all silent. Android keeps **only the alpha** and throws the colour away, so a
 * coloured icon never looks wrong - it looks like a white blob. A solid glyph borrowed from an icon
 * set looks like one too, and until 5 December 2026 that is what this was: Material's bell, the
 * same bell half the phone's notifications use, which is why Olda could not find his own in the
 * row.
 *
 * What it is now is one task row out of the app - an open ring with the title bar beside it. These
 * are text checks on the file, in the same spirit as `LauncherIconTest`: how it *looks* is Olda's
 * eyes on his status bar, and this only promises that it is still the app's own silhouette, still
 * alpha-only, and still the icon the notifications name.
 */
class NotificationIconTest {

    /** `app/src/main/res`, the same way `LauncherIconTest` finds it. */
    private fun res(): File = resRaw().parentFile!!

    private fun text(path: String): String {
        val file = File(res(), path)
        assertTrue("$path is missing", file.isFile)
        return file.readText()
    }

    private val icon: String get() = text("drawable/ic_notification.xml")

    /**
     * A small icon is scaled from whatever size it declares, so a 24 dp drawable on a 24 unit
     * viewport is the one pairing where the numbers in `pathData` are dp and the safe margin can be
     * reasoned about at all.
     */
    @Test
    fun theIconIsATwentyFourDpVectorOnAMatchingViewport() {
        val xml = icon
        for (attribute in listOf("android:width=\"24dp\"", "android:height=\"24dp\"")) {
            assertTrue("the icon does not declare $attribute", xml.contains(attribute))
        }
        for (attribute in listOf("android:viewportWidth=\"24\"", "android:viewportHeight=\"24\"")) {
            assertTrue("the icon does not declare $attribute", xml.contains(attribute))
        }
    }

    /**
     * White and fully transparent are the only two values that mean anything here. Any other colour
     * is a colour nobody will ever see, and a sign the drawable was copied from somewhere it was
     * meant to be seen. A gradient is worse: it survives as a soft-edged alpha and smears.
     */
    @Test
    fun theIconCarriesNoColourAndroidWouldThrowAway() {
        val xml = icon
        val stray = Regex("#[0-9A-Fa-f]{6,8}").findAll(xml)
            .map { it.value.uppercase() }
            .filterNot { it == "#FFFFFF" || it == "#00000000" }
            .toList()
        assertEquals("the icon carries colour that only the alpha of will ever be drawn", emptyList<String>(), stray)
        assertTrue("a gradient has no meaning in a silhouette", !xml.contains("<gradient"))
    }

    /**
     * The ring and the bar are both strokes, so a file with no `strokeWidth` in it is no longer this
     * drawing - it is a solid shape, which is what every borrowed glyph is. The bell's clapper is
     * named outright because that is the leftover this test exists to catch, the way
     * `LauncherIconTest` names Android Studio's green.
     */
    @Test
    fun theIconIsStrokedAndNotMaterialsSolidBell() {
        val xml = icon
        assertTrue(
            "nothing in the icon is stroked, so the open ring and the bar are gone",
            xml.contains("android:strokeWidth"),
        )
        assertTrue(
            "Material's bell is back: its clapper is still in the path data",
            !xml.contains("c1.1,0 2,-0.9 2,-2h-4"),
        )
    }

    /**
     * The drawable is only ever reached through `setSmallIcon`, so a notification that names
     * something else - the launcher icon, say, which is full of colour - would put a white blob in
     * the status bar and nothing in the app would notice.
     */
    @Test
    fun everyNotificationNamesTheAppsOwnSmallIcon() {
        val source = File(res().parentFile, "java/cz/olda/tasks/platform/Notifications.kt")
        assertTrue("Notifications.kt is missing", source.isFile)
        val named = Regex("setSmallIcon[(]([^)]*)[)]").findAll(source.readText())
            .map { it.groupValues[1].trim() }
            .toList()
        assertTrue("no notification sets a small icon at all", named.isNotEmpty())
        assertEquals(
            "a notification names some other drawable as its small icon",
            named.map { "R.drawable.ic_notification" },
            named,
        )
    }
}
