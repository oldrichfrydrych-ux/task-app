package cz.olda.tasks.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A length said the way Olda would say it. This test used to run on a device, because the function
 * read its own strings and so had to be `@Composable`; the pure overload takes the templates, so
 * the arithmetic can be checked on the PC and only the string lookup needs Android.
 */
class LengthFormatTest {

    private fun format(minutes: Int) =
        formatLength(minutes, "%1\$d min", "%1\$d h", "%1\$d h %2\$d")

    @Test fun lengthsAreWrittenAsHoursAndMinutes() {
        assertEquals("15 min", format(15))
        assertEquals("30 min", format(30))
        assertEquals("45 min", format(45))
        assertEquals("1 h", format(60))
        assertEquals("1 h 30", format(90))
        assertEquals("2 h", format(120))
        assertEquals("2 h 15", format(135))
    }

    /** Deliberately not "90 min" past the hour: the Day view writes these on blocks. */
    @Test fun pastTheHourIsAlwaysHoursAndMinutes() {
        assertEquals("1 h 5", format(65))
        assertEquals("3 h 59", format(239))
    }

    @Test fun aWholeDayIsHours() = assertEquals("24 h", format(24 * 60))
}
