package cz.olda.tasks.ui.focus

import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/** What he will actually hit when he types a time: the three ways a span is refused, and the way it is not. */
class CheckSpanTest {

    private val zone = ZoneOffset.UTC
    private fun at(hour: Int, minute: Int): Long =
        LocalDateTime.of(2026, 12, 10, hour, minute).toInstant(zone).toEpochMilli()

    private val now = at(18, 0)
    private val originalStart = at(9, 0)
    private val originalEnd = at(9, 45)

    private fun check(start: String, end: String, at: Long = now) =
        checkSpan(start, end, originalStart, originalEnd, zone, at)

    private fun refused(problem: SpanProblem) = SpanCheck.Refused(problem)

    @Test fun twoTimesInOrderAreAccepted() {
        assertEquals(SpanCheck.Ok(at(8, 30), at(9, 50)), check("2026-12-10 08:30", "2026-12-10 09:50"))
    }

    @Test fun textThatIsNotATimeIsRefusedAsSuch() {
        assertEquals(refused(SpanProblem.NotATime), check("yesterday", "2026-12-10 09:50"))
        assertEquals(refused(SpanProblem.NotATime), check("2026-12-10 08:30", "2026-12-10 9:50"))
        assertEquals("a month that is not one", refused(SpanProblem.NotATime), check("2026-13-10 08:30", "2026-12-10 09:50"))
        assertEquals("a day that is not one", refused(SpanProblem.NotATime), check("2026-12-10 08:30", "2026-02-30 09:50"))
        assertEquals(refused(SpanProblem.NotATime), check("", ""))
    }

    @Test fun anEndThatIsNotAfterTheStartIsRefusedWithThatReason() {
        assertEquals(refused(SpanProblem.EndNotAfterStart), check("2026-12-10 09:00", "2026-12-10 08:00"))
        assertEquals("equal is no span either", refused(SpanProblem.EndNotAfterStart), check("2026-12-10 09:00", "2026-12-10 09:00"))
    }

    @Test fun anEndInTheFutureIsRefusedWithThatReason() {
        assertEquals(refused(SpanProblem.EndInTheFuture), check("2026-12-10 17:00", "2026-12-10 18:01"))
        assertEquals("the very moment is not the future", SpanCheck.Ok(at(17, 0), at(18, 0)), check("2026-12-10 17:00", "2026-12-10 18:00"))
    }

    @Test fun aFieldLeftAloneKeepsItsExactMillisSoItsSecondsSurvive() {
        val withSeconds = originalEnd + 41_000
        val result = checkSpan("2026-12-10 09:00", "2026-12-10 09:45", originalStart, withSeconds, zone, now)
        assertEquals(SpanCheck.Ok(originalStart, withSeconds), result)
    }
}
