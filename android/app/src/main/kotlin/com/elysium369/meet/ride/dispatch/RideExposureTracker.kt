package com.elysium369.meet.ride.dispatch

/**
 * Driver-side viewport tracker for ride requests.
 */
class RideExposureTracker {
    companion object {
        const val VISIBILITY_THRESHOLD_PERCENT = 50
        const val VISIBILITY_DURATION_MS = 500L
        const val HEARTBEAT_INTERVAL_MS = 15_000L
    }

    private val pendingVisibility = mutableMapOf<String, Long>()
    private val lastHeartbeatAt = mutableMapOf<String, Long>()

    @Synchronized
    fun onRequestVisible(requestId: String, nowMs: Long): Boolean {
        val firstVisible = pendingVisibility.getOrPut(requestId) { nowMs }
        val visibleDuration = nowMs - firstVisible
        val lastSent = lastHeartbeatAt[requestId]
        return visibleDuration >= VISIBILITY_DURATION_MS &&
            (lastSent == null || nowMs - lastSent >= HEARTBEAT_INTERVAL_MS)
    }

    @Synchronized
    fun onRequestHidden(requestId: String) {
        pendingVisibility.remove(requestId)
        lastHeartbeatAt.remove(requestId)
    }

    @Synchronized
    fun markHeartbeatAttempted(requestId: String, nowMs: Long) {
        lastHeartbeatAt[requestId] = nowMs
    }
}
