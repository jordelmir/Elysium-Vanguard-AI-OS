package com.elysium369.meet.ride.domain

/** Prevents a role switch or stale Room pointer from exposing another actor's ride. */
object RideActiveSelectionPolicy {
    fun canRestoreCompletedPassengerReceipt(
        passengerActorIds: Set<String>,
        passengerId: String,
        serverState: String?,
        serverVersion: Long,
    ): Boolean =
        serverVersion > 0L &&
            serverState.equals("COMPLETED", ignoreCase = true) &&
            passengerId in passengerActorIds

    fun canSelect(
        ownerId: String?,
        driverMode: Boolean,
        passengerId: String,
        assignedDriverId: String?,
        serverState: String?,
        serverVersion: Long,
        allowSelfRide: Boolean = false,
    ): Boolean {
        if (ownerId.isNullOrBlank()) return false
        return if (driverMode) {
            assignedDriverId == ownerId ||
                (allowSelfRide && (assignedDriverId != null || passengerId == ownerId)) ||
                (
                    (allowSelfRide || passengerId != ownerId) &&
                    assignedDriverId == null &&
                        serverVersion > 0L &&
                        serverState in setOf("SEARCHING", "OFFERED")
                )
        } else {
            passengerId == ownerId || (allowSelfRide && assignedDriverId == ownerId)
        }
    }
}
