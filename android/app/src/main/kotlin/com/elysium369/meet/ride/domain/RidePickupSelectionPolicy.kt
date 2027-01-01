package com.elysium369.meet.ride.domain

/** GPS selections are short lived; explicit map and saved-place selections are stable. */
object RidePickupSelectionPolicy {
    const val GPS_MAX_AGE_MS = 30_000L

    fun requiresGpsRefresh(
        source: String,
        capturedAtEpochMs: Long?,
        nowEpochMs: Long,
    ): Boolean {
        if (source != "GPS") return false
        val capturedAt = capturedAtEpochMs ?: return true
        val age = nowEpochMs - capturedAt
        return age !in 0L..GPS_MAX_AGE_MS
    }

    fun shouldPersistPin(source: String): Boolean = source != "GPS"
}
