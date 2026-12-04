package cz.olda.tasks.ui.icon

import cz.olda.tasks.sound.resRaw
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The launcher icon is four XML files and no code, so nothing in the app would ever notice them
 * being wrong - and the one that was wrong was wrong for months: `mipmap-anydpi/ic_launcher.xml`
 * named the **foreground** as its monochrome layer, which is how Android Studio's template leaves
 * it, so a themed icon on the home screen showed the full-colour drawing's shapes in one flat
 * colour.
 *
 * These are text checks on the resources rather than a rendering test: what can silently go wrong
 * here is a layer pointing at the wrong drawable or a leftover from the template, and both are
 * visible in the file. How the icon *looks* is Olda's eyes on his home screen; this only promises
 * that it is the app's own icon and that all three layers are.
 */
class LauncherIconTest {

    /** `app/src/main/res`. Borrowed from the sound tests' finder, which already locates `res/raw`. */
    private fun res(): File = resRaw().parentFile!!

    private fun text(path: String): String {
        val file = File(res(), path)
        assertTrue("$path is missing", file.isFile)
        return file.readText()
    }

    @Test
    fun bothAdaptiveIconsNameTheirOwnMonochromeLayer() {
        for (name in listOf("mipmap-anydpi/ic_launcher.xml", "mipmap-anydpi/ic_launcher_round.xml")) {
            val xml = text(name)
            assertTrue("$name has no monochrome layer at all", xml.contains("<monochrome"))
            assertTrue(
                "$name uses some other drawable as its monochrome layer - a themed icon needs the " +
                    "layer drawn for it",
                xml.contains("<monochrome android:drawable=\"@drawable/ic_launcher_monochrome\""),
            )
        }
    }

    @Test
    fun theBackgroundIsTheAppsPaperAndNotTheTemplatesGreen() {
        val xml = text("drawable/ic_launcher_background.xml")
        assertTrue(
            "Android Studio's green (#3DDC84) is still in the background",
            !xml.contains("3DDC84", ignoreCase = true),
        )
        assertTrue("the Paper colour #FAF7F3 is not the background", xml.contains("#FAF7F3", ignoreCase = true))
    }

    /** Blue done, orange and green open: the same three list colours the Today screen uses. */
    @Test
    fun theForegroundCarriesTheThreeListColours() {
        val xml = text("drawable/ic_launcher_foreground.xml")
        for (colour in listOf("#3D6BE0", "#E07B39", "#23865A")) {
            assertTrue("$colour is not in the foreground", xml.contains(colour, ignoreCase = true))
        }
    }

    /**
     * Android takes **only the alpha** of the monochrome layer and tints it itself, so any colour
     * in this file is a colour nobody will ever see - and a sign the layer was copied from the
     * colour one. The tick inside the done ring has to be a cut-out, because a `VectorDrawable`
     * has no masks: an `evenOdd` fill is the only way a hole gets into a filled circle.
     */
    @Test
    fun theMonochromeLayerIsAlphaOnlyAndCutsTheTickOut() {
        val xml = text("drawable/ic_launcher_monochrome.xml")
        val coloured = Regex("#[0-9A-Fa-f]{6,8}").findAll(xml)
            .map { it.value.uppercase() }
            .filterNot { it.endsWith("000000") }
            .toList()
        assertEquals("the monochrome layer carries colour", emptyList<String>(), coloured)
        assertTrue("nothing is cut out, so the done ring is a plain filled dot", xml.contains("evenOdd"))
    }
}
