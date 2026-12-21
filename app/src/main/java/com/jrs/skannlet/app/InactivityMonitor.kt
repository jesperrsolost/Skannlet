package com.jrs.skannlet.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class InactivityMonitor(
    private val inactivityTracker: InactivityTracker,
    private val scope: CoroutineScope,
    private val clock: () -> ActivityTime,
    private val saveActivity: (ActivityTime) -> Unit,
    private val onSelectionChanged: () -> Unit,
) {
    private var inactivityJob: Job? = null
    private var activityWriteJob: Job? = null
    private var pendingActivity: ActivityTime? = null
    private var lastWriteElapsed: Long? = null

    fun checkInactivity() {
        val now = clock()
        inactivityTracker.check(now)
        onSelectionChanged()
        inactivityJob?.cancel()
        if (!inactivityTracker.selectionRequired) {
            inactivityJob = scope.launch {
                var checkedAt = clock()
                while (!inactivityTracker.check(checkedAt)) {
                    delay(inactivityTracker.remaining(checkedAt))
                    checkedAt = clock()
                }
                onSelectionChanged()
            }
        }
    }

    fun onUserActivity() {
        val now = clock()
        inactivityTracker.activity(now)
        if (inactivityTracker.selectionRequired) {
            onSelectionChanged()
            return
        }
        pendingActivity = now
        val remaining = lastWriteElapsed?.let { 1_000L - (now.elapsed - it) } ?: 0L
        if (remaining <= 0) {
            flushUserActivity()
        } else if (activityWriteJob == null) {
            activityWriteJob = scope.launch {
                delay(remaining)
                flushUserActivity()
            }
        }
    }

    fun flushUserActivity() {
        activityWriteJob?.cancel()
        activityWriteJob = null
        pendingActivity?.let {
            saveActivity(it)
            lastWriteElapsed = clock().elapsed
            pendingActivity = null
        }
    }

    fun acknowledge() {
        val now = clock()
        inactivityTracker.acknowledge(now)
        pendingActivity = now
        flushUserActivity()
        checkInactivity()
    }
}
