package cz.olda.tasks.platform

import android.app.NotificationManager.Policy
import org.junit.Assert.assertEquals
import org.junit.Test

/** His policy read as the screen's line needs it: who gets through, not merely that something does. */
class QuietAllowancesTest {
    private fun read(categories: Int, calls: Int = Policy.PRIORITY_SENDERS_ANY, messages: Int = Policy.PRIORITY_SENDERS_ANY) =
        quietAllowancesFrom(categories, calls, messages)

    @Test fun anEmptyPolicyLetsNothingThrough() {
        assertEquals(QuietAllowances(false, QuietSenders.None, QuietSenders.None, false), read(0))
    }

    @Test fun callsFromAnyoneAreNotReportedAsStarredOnly() {
        val allowed = read(Policy.PRIORITY_CATEGORY_CALLS, calls = Policy.PRIORITY_SENDERS_ANY)
        assertEquals(QuietSenders.Anyone, allowed.calls)
    }

    @Test fun callsAndMessagesKeepTheirOwnSenders() {
        val allowed = read(
            Policy.PRIORITY_CATEGORY_CALLS or Policy.PRIORITY_CATEGORY_MESSAGES,
            calls = Policy.PRIORITY_SENDERS_CONTACTS,
            messages = Policy.PRIORITY_SENDERS_STARRED,
        )
        assertEquals(QuietSenders.Contacts, allowed.calls)
        assertEquals(QuietSenders.Starred, allowed.messages)
    }

    @Test fun senderSettingsMeanNothingWhenTheCategoryIsOff() {
        val allowed = read(Policy.PRIORITY_CATEGORY_ALARMS, calls = Policy.PRIORITY_SENDERS_STARRED, messages = Policy.PRIORITY_SENDERS_STARRED)
        assertEquals(QuietAllowances(true, QuietSenders.None, QuietSenders.None, false), allowed)
    }

    @Test fun alarmsAndRepeatCallersAreReadFromTheirOwnBits() {
        val allowed = read(Policy.PRIORITY_CATEGORY_ALARMS or Policy.PRIORITY_CATEGORY_REPEAT_CALLERS)
        assertEquals(QuietAllowances(true, QuietSenders.None, QuietSenders.None, true), allowed)
    }
}
