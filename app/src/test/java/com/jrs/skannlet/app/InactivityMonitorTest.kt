package com.jrs.skannlet.app

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InactivityMonitorTest {
    @Test fun burstKeepsOneDeadlineAndFlushesLatestInput() = runTest {
        fun now() = ActivityTime(testScheduler.currentTime, testScheduler.currentTime)
        val tracker = InactivityTracker(1, now())
        val writes = mutableListOf<ActivityTime>()
        val monitor = InactivityMonitor(tracker, backgroundScope, ::now, writes::add) {}
        monitor.checkInactivity()
        val timer = backgroundScope.coroutineContext[Job]!!.children.single()
        repeat(100) {
            monitor.onUserActivity()
            advanceTimeBy(10)
        }
        runCurrent()
        assertEquals(listOf(0L, 990L), writes.map { it.elapsed })
        assertSame(timer, backgroundScope.coroutineContext[Job]!!.children.single())
        advanceTimeBy(100)
        monitor.onUserActivity()
        monitor.flushUserActivity()
        assertEquals(now(), writes.last())
        advanceTimeBy(59_999)
        assertFalse(tracker.selectionRequired)
        advanceTimeBy(1)
        monitor.onUserActivity()
        assertTrue(tracker.selectionRequired)
        runCurrent()
        assertEquals(3, writes.size)
        assertFalse(timer.isActive)
    }

    @Test fun shorteningTimeoutReschedulesAndExpiresWithoutFurtherInput() = runTest {
        fun now() = ActivityTime(testScheduler.currentTime, testScheduler.currentTime)
        val tracker = InactivityTracker(5, now())
        val monitor = InactivityMonitor(tracker, backgroundScope, ::now, {}, {})
        monitor.checkInactivity()
        advanceTimeBy(10_000)
        monitor.onUserActivity()
        tracker.timeoutMinutes = 1
        monitor.checkInactivity()
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(tracker.selectionRequired)
        monitor.acknowledge()
        assertFalse(tracker.selectionRequired)
    }
}
