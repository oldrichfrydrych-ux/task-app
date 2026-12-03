package cz.olda.tasks.ui.sound

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Loading is the one thing between the app starting and its first tick having a sound, so what
 * counts as "loaded" is pinned here rather than left to the player.
 */
class SampleLoadingTest {

    @Test
    fun nothingIsLoadedWhileASampleIsStillInFlight() {
        val loading = SampleLoading()
        loading.expect(listOf(1, 2))

        loading.finished(sampleId = 1, ok = true)

        assertFalse("one of the two has not come back yet", loading.loaded())
    }

    @Test
    fun everySampleAccountedForMeansLoaded() {
        val loading = SampleLoading()
        loading.expect(listOf(1, 2))

        loading.finished(sampleId = 1, ok = true)
        loading.finished(sampleId = 2, ok = true)

        assertTrue(loading.loaded())
    }

    /**
     * **The regression this class exists for.** The counter used to come down only on a successful
     * load, so one sample failing to decode left the count above zero for the life of the process
     * and every sound in the app went quiet - undiagnosably, since nothing says so. A failure is
     * still an answer: it must cost its own sound and no other.
     */
    @Test
    fun aSampleThatFailedStillCountsAsAnswered() {
        val loading = SampleLoading()
        loading.expect(listOf(1, 2))

        loading.finished(sampleId = 1, ok = false)
        loading.finished(sampleId = 2, ok = true)

        assertTrue("one bad sample must not hold the whole app silent", loading.loaded())
    }

    @Test
    fun aSampleThatFailedIsNotPlayable() {
        val loading = SampleLoading()
        loading.expect(listOf(1, 2))
        loading.finished(sampleId = 1, ok = false)
        loading.finished(sampleId = 2, ok = true)

        assertFalse(loading.playable(1))
        assertTrue(loading.playable(2))
    }

    /** Nothing was asked for, so there is nothing to wait for. */
    @Test
    fun anEmptyLoadIsLoaded() {
        assertTrue(SampleLoading().loaded())
    }

    /** A sample nothing has answered for yet is not playable either. */
    @Test
    fun aSampleStillInFlightIsNotPlayable() {
        val loading = SampleLoading()
        loading.expect(listOf(7))

        assertFalse(loading.playable(7))
    }

    /**
     * The platform's load listener is one callback for the whole pool and says nothing about who
     * asked, so an id this was never told about can arrive. It must not answer for one that is
     * still in flight and make a half-loaded app look ready.
     */
    @Test
    fun anUnexpectedCallbackDoesNotAnswerForAPendingSample() {
        val loading = SampleLoading()
        loading.expect(listOf(1))

        loading.finished(sampleId = 99, ok = true)

        assertFalse(loading.loaded())
    }

    /** Loading happens cue by cue, so the expected set is built up in more than one call. */
    @Test
    fun samplesCanBeExpectedInSeveralBatches() {
        val loading = SampleLoading()
        loading.expect(listOf(1))
        loading.expect(listOf(2))

        loading.finished(sampleId = 1, ok = true)
        assertFalse(loading.loaded())
        loading.finished(sampleId = 2, ok = true)
        assertTrue(loading.loaded())
    }
}
