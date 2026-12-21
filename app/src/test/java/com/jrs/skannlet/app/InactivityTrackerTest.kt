package com.jrs.skannlet.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InactivityTrackerTest {
    private fun time(ms: Long) = ActivityTime(1_000_000L + ms, 100_000L + ms)

    @Test fun expiresAtConfiguredDeadlineAndRequiresAcknowledgement() {
        val tracker = InactivityTracker(5, time(0))
        assertFalse(tracker.check(time(299_999)))
        assertTrue(tracker.check(time(300_000)))
        tracker.activity(time(300_001))
        assertTrue(tracker.selectionRequired)
        tracker.acknowledge(time(300_002))
        assertFalse(tracker.check(time(600_001)))
        assertTrue(tracker.check(time(600_002)))
    }

    @Test fun activityResetsDeadlineAndChangingTimeoutTakesEffect() {
        val tracker = InactivityTracker(5, time(0))
        tracker.activity(time(240_000))
        assertFalse(tracker.check(time(300_000)))
        tracker.timeoutMinutes = 1
        assertTrue(tracker.check(time(300_000)))
    }

    @Test fun detectsElapsedSleepRebootAndBackwardsClock() {
        val tracker = InactivityTracker(5, time(0))
        assertEquals(0L, tracker.remaining(ActivityTime(1_000_000, 400_000)))
        assertEquals(0L, tracker.remaining(ActivityTime(1_300_000, 1)))
        assertEquals(0L, tracker.remaining(ActivityTime(999_999, 100_001)))
    }
}
