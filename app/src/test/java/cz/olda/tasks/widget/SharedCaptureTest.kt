package cz.olda.tasks.widget

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a share from another app becomes.
 *
 * This is the rule the design's first draft had backwards, which is why it lives in a function of
 * its own with no Android in it: when Chrome or Gmail share **selected text**, `EXTRA_SUBJECT` is
 * the page's title and `EXTRA_TEXT` is the sentence Olda picked. Letting the subject win would
 * name every task after the article and bury his own words in the note.
 */
class SharedCaptureTest {

    @Test
    fun selectedTextWinsTheTitle() {
        assertEquals(
            SharedCapture("Dva roky bez cukru", "Jak jsem přestal"),
            sharedCapture(subject = "Jak jsem přestal", text = "Dva roky bez cukru"),
        )
    }

    @Test
    fun aBareUrlGoesToTheNoteAndTheSubjectTakesTheTitle() {
        assertEquals(
            SharedCapture("Jak jsem přestal", "https://example.com/cukr"),
            sharedCapture(subject = "Jak jsem přestal", text = "https://example.com/cukr"),
        )
    }

    @Test
    fun aBareUrlWithNoSubjectLeavesTheTitleEmpty() {
        assertEquals(
            SharedCapture("", "https://example.com/cukr"),
            sharedCapture(subject = null, text = "https://example.com/cukr"),
        )
    }

    @Test
    fun aSentenceWithATrailingUrlSplitsAtTheUrl() {
        assertEquals(
            SharedCapture("Dva roky bez cukru", "https://example.com/cukr"),
            sharedCapture(subject = null, text = "Dva roky bez cukru https://example.com/cukr"),
        )
    }

    @Test
    fun nothingUsableIsAnEmptyCapture() {
        assertEquals(SharedCapture("", ""), sharedCapture(subject = null, text = null))
        assertEquals(SharedCapture("", ""), sharedCapture(subject = null, text = "   "))
        assertEquals(SharedCapture("", ""), sharedCapture(subject = "", text = "\n"))
    }

    @Test
    fun aUrlWithTrailingWhitespaceIsStillAUrl() {
        assertEquals(
            SharedCapture("", "https://example.com/cukr"),
            sharedCapture(subject = null, text = "https://example.com/cukr\n"),
        )
    }
}
