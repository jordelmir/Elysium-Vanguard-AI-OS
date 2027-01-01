package com.elysium369.meet.ride.notification

/** Idempotency policy for durable ride-state projections. */
object RideNotificationPolicy {
    fun shouldNotifyChatEvent(messageId: String?, knownMessageIds: Set<String>): Boolean =
        !messageId.isNullOrBlank() && messageId !in knownMessageIds

    fun shouldNotifyProjectionTransition(
        previousState: String?,
        previousVersion: Long,
        nextState: String,
        nextVersion: Long,
    ): Boolean = nextVersion > 0L &&
        nextVersion > previousVersion &&
        !nextState.equals(previousState, ignoreCase = true)
}
