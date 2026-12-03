package cz.olda.tasks.ui.sound

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import org.junit.Assert.assertEquals
import org.junit.Test

class HapticsTest {
    /** The app's floor is 29, so there is exactly one version that cannot have CONFIRM. */
    @Test fun belowApiThirtyTheConfirmIsAPlainClick() {
        assertEquals(HapticFeedbackType.ContextClick, confirmFeedback(29))
    }

    @Test fun fromApiThirtyItIsConfirm() {
        assertEquals(HapticFeedbackType.Confirm, confirmFeedback(30))
        assertEquals(HapticFeedbackType.Confirm, confirmFeedback(37))
    }
}
