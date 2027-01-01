package com.elysium369.meet.ride.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.elysium369.meet.data.local.dao.RideDao
import com.elysium369.meet.data.local.entities.ActiveRideSelectionEntity
import com.elysium369.meet.data.remote.SupabaseModule
import com.elysium369.meet.ride.data.local.RideCommandOutboxDao
import com.elysium369.meet.ride.data.local.RideCommandOutboxEntity
import com.elysium369.meet.ride.data.local.RideOutboxStatus
import com.elysium369.meet.ride.data.remote.RideCommandGateway
import com.elysium369.meet.ride.data.remote.RideCommandGatewayResult
import com.elysium369.meet.ride.data.remote.RideCommandPayload
import com.elysium369.meet.ride.data.remote.RideQueuedCommand
import com.elysium369.meet.ride.data.remote.RideSnapshotResult
import com.elysium369.meet.ride.domain.RideCommandType
import com.elysium369.meet.ride.domain.RideIdempotencyKey
import com.elysium369.meet.ride.observability.RideObservability
import com.elysium369.meet.ride.observability.RideTelemetryEventType
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import io.github.jan.supabase.gotrue.auth
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

@HiltWorker
class RideCommandSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParameters: WorkerParameters,
    private val outboxDao: RideCommandOutboxDao,
    private val rideDao: RideDao,
    private val gateway: RideCommandGateway,
) : CoroutineWorker(appContext, workerParameters) {
    private val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = false
    }

    override suspend fun doWork(): Result {
        val sessionUserId = SupabaseModule.client.auth.currentUserOrNull()?.id
            ?: run {
                RideObservability.event(
                    "ride_outbox_worker_started",
                    outcome = "PENDING",
                    detail = "authentication_required",
                )
                return Result.retry()
            }
        val startedAt = System.currentTimeMillis()
        RideObservability.event("ride_outbox_worker_started", detail = "worker_started")

        // Time and transport failure never prove that a trip was cancelled.

        // Deduplicate PENDING cancels and prune old completed commands
        outboxDao.supersedeDuplicatePendingCancels(startedAt)
        outboxDao.pruneCompletedCommands(startedAt - 24L * 60 * 60 * 1000)

        outboxDao.recoverStaleLeases(
            staleBefore = startedAt - STALE_LEASE_MS,
            now = startedAt,
        )
        val commands = outboxDao.acquireBatch(startedAt, BATCH_SIZE)
        if (commands.isEmpty()) {
            RideObservability.event("ride_outbox_worker_empty", detail = "worker_empty")
            return Result.success()
        }
        RideObservability.event(
            "ride_outbox_worker_started",
            count = commands.size,
            detail = "command_started",
        )

        var retryNeeded = false
        commands.forEach { entity ->
            val commandStartedAt = System.currentTimeMillis()
            RideObservability.event(
                "ride_outbox_command_started",
                requestId = entity.rideId,
                detail = entity.commandType.lowercase(),
            )
            if (entity.actorSessionUserId != sessionUserId ||
                SupabaseModule.client.auth.currentUserOrNull()?.id != entity.actorSessionUserId) {
                retryNeeded = true
                finishRetry(
                    entity = entity,
                    code = "AUTH_SESSION_MISMATCH",
                    message = "El comando pertenece a otra sesión autenticada",
                )
                RideObservability.event(
                    "ride_outbox_retry_scheduled",
                    outcome = "PENDING",
                    requestId = entity.rideId,
                    detail = "authentication_required",
                )
                return@forEach
            }

            var command = try {
                entity.decode(json)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: RuntimeException) {
                outboxDao.finishFailure(
                    idempotencyKey = entity.idempotencyKey,
                    status = RideOutboxStatus.DEAD_LETTER,
                    nextAttemptAt = Long.MAX_VALUE,
                    errorCode = "INVALID_LOCAL_COMMAND",
                    errorMessage = error.safeMessage(),
                    correlationId = null,
                    now = System.currentTimeMillis(),
                )
                RideObservability.event(
                    "ride_outbox_dead_letter",
                    outcome = "FAILED",
                    requestId = entity.rideId,
                    detail = "invalid_local_command",
                )
                return@forEach
            }

            // A version-zero cancellation is a durable intent.
            if (command.type == RideCommandType.CANCEL && command.expectedVersion == 0L) {
                when (val snapshot = gateway.fetchSnapshot(entity.rideId)) {
                    is RideSnapshotResult.Found -> {
                        val state = snapshot.snapshot.state
                        if (com.elysium369.meet.ride.domain.RideAuthorityEvidence.isTerminalSnapshot(state,snapshot.snapshot.version)) {
                            // Trip is already terminated on the server.
                            rideDao.applyServerProjection(
                                requestId = entity.rideId,
                                legacyStatus = state,
                                serverState = state,
                                serverVersion = snapshot.snapshot.version,
                                finalPriceMinor = snapshot.snapshot.finalFareMinor,
                                syncedAt = System.currentTimeMillis(),
                                correlationId = "terminal_remote_snapshot",
                            )
                            rideDao.clearActiveRideSelectionsForRide(entity.rideId)
                            outboxDao.acknowledge(
                                idempotencyKey = entity.idempotencyKey,
                                correlationId = "already_terminal",
                                now = System.currentTimeMillis(),
                            )
                            return@forEach
                        }
                        if (snapshot.snapshot.version <= 0L ||
                            outboxDao.resolveCancellationVersion(entity.idempotencyKey, snapshot.snapshot.version) != 1
                        ) {
                            retryNeeded = true
                            finishRetry(entity, "CANCEL_AWAITING_PUBLICATION", "Esperando una versión autoritativa para cancelar.")
                            return@forEach
                        }
                        command = command.copy(expectedVersion = snapshot.snapshot.version)
                    }
                    is RideSnapshotResult.NotFound -> {
                        retryNeeded = true
                        finishRetry(entity,"CANCEL_AWAITING_PUBLICATION","La publicación todavía no tiene una proyección autoritativa; cancelación pendiente.")
                        return@forEach
                    }
                    else -> {
                        retryNeeded = true
                        finishRetry(entity,"CANCEL_AWAITING_PUBLICATION","Cancelación guardada; esperando reconciliar la publicación.")
                        return@forEach
                    }
                }
            }

            when (val result = gateway.execute(command)) {
                is RideCommandGatewayResult.Accepted -> {
                    val now = System.currentTimeMillis()
                    RideObservability.event(
                        "ride_outbox_command_result",
                        outcome = "SUCCEEDED",
                        requestId = entity.rideId,
                        count = result.serverVersion.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                        detail = "server_ack",
                        latencyMs = now - commandStartedAt,
                    )
                    RideObservability.record(
                        RideObservability.event(
                            type = entity.commandType.successTelemetryType(),
                            commandId = entity.idempotencyKey,
                            tripId = entity.rideId,
                            version = result.serverVersion,
                            latencyMs = now - commandStartedAt,
                            correlationId = result.correlationId,
                        ),
                    )
                    if (entity.attemptCount > 1) {
                        RideObservability.record(
                            RideObservability.event(
                                type = RideTelemetryEventType.SYNC_RECOVERED,
                                commandId = entity.idempotencyKey,
                                tripId = entity.rideId,
                                version = result.serverVersion,
                                latencyMs = now - commandStartedAt,
                                correlationId = result.correlationId,
                            ),
                        )
                    }
                    result.data.text("boarding_pin")?.let { pin ->
                        rideDao.storeAuthoritativeBoardingPin(
                            requestId = entity.rideId,
                            pin = pin,
                            expiresAt = result.data.text("expires_at")
                                ?.let { raw ->
                                    runCatching {
                                        Instant.parse(raw).toEpochMilli()
                                    }.getOrNull()
                                },
                        )
                    }
                    if (
                        result.status in setOf(
                            "PASSENGER_ONBOARD",
                            "IN_PROGRESS",
                            "COMPLETED",
                            "CANCELLED",
                        )
                    ) {
                        rideDao.clearAuthoritativeBoardingPin(entity.rideId)
                    }
                    outboxDao.acknowledge(
                        idempotencyKey = entity.idempotencyKey,
                        correlationId = result.correlationId,
                        now = now,
                    )
                    if (
                        !reconcileSnapshot(
                            entity = entity,
                            syncState = "SYNCED",
                            correlationId = result.correlationId,
                        )
                    ) {
                        val state = result.status.toServerState()
                        rideDao.applyServerProjection(
                            requestId = entity.rideId,
                            legacyStatus = state.toLegacyStatus(),
                            serverState = state,
                            serverVersion = result.serverVersion,
                            finalPriceMinor = result.finalPriceMinor,
                            syncedAt = now,
                            correlationId = result.correlationId,
                        )
                    }
                    if (result.status.equals("CANCELLED", ignoreCase = true)) {
                        // Cancellation is terminal. Remove every local owner
                        // pointer for this trip so process death, role changes,
                        // or a later projection refresh cannot resurrect it.
                        rideDao.clearActiveRideSelectionsForRide(entity.rideId)
                    }
                    if (entity.commandType == RideCommandType.CLAIM.name &&
                        result.status in setOf("CLAIMED", "ASSIGNED")
                    ) {
                        val ownerKey = com.elysium369.meet.ride.domain.RideRoleContextPolicy
                            .selectionOwnerKey(entity.actorSessionUserId, true)
                        if (ownerKey != null) {
                            rideDao.upsertActiveRideSelection(
                                ActiveRideSelectionEntity(
                                    ownerPrincipalId = ownerKey,
                                    rideRequestId = entity.rideId,
                                    updatedAtEpochMs = now,
                                ),
                            )
                        }
                    }
                }
                is RideCommandGatewayResult.Rejected -> {
                    if (entity.commandType == RideCommandType.VERIFY_BOARDING_PIN.name &&
                        result.code.startsWith("BOARDING_PIN_")
                    ) {
                        // A rejected PIN leaves the trip ARRIVED. Restore its
                        // projection so the driver can try again or request a new PIN.
                        reconcileSnapshot(entity, syncState = "SYNCED", correlationId = result.correlationId)
                    }
                    RideObservability.record(
                        RideObservability.event(
                            type = result.rejectionTelemetryType(),
                            commandId = entity.idempotencyKey,
                            tripId = entity.rideId,
                            version = result.currentServerVersion,
                            latencyMs = System.currentTimeMillis() - commandStartedAt,
                            correlationId = result.correlationId,
                            errorCode = result.code,
                        ),
                    )
                    RideObservability.event(
                        "ride_outbox_command_result",
                        outcome = "REJECTED",
                        requestId = entity.rideId,
                        detail = "server_rejected",
                        latencyMs = System.currentTimeMillis() - commandStartedAt,
                    )
                    val isConflict = result.code in CONFLICT_CODES
                    if (isConflict) {
                        rideDao.markServerConflict(
                            requestId = entity.rideId,
                            currentServerVersion = result.currentServerVersion,
                            observedAt = System.currentTimeMillis(),
                        )
                        reconcileSnapshot(
                            entity = entity,
                            syncState = "CONFLICT",
                            correlationId = result.correlationId,
                        )
                    }
                    if(result.code in setOf("TERMINAL_STATE","NOT_FOUND")) {
                        val observed=gateway.fetchSnapshot(entity.rideId)
                        if(observed is RideSnapshotResult.Found &&
                            com.elysium369.meet.ride.domain.RideAuthorityEvidence.isTerminalSnapshot(observed.snapshot.state,observed.snapshot.version)) {
                            reconcileSnapshot(entity,"SYNCED",result.correlationId)
                            rideDao.clearActiveRideSelectionsForRide(entity.rideId)
                            outboxDao.acknowledge(entity.idempotencyKey,result.correlationId ?: "terminal_remote_snapshot",System.currentTimeMillis())
                        } else {
                            retryNeeded=true
                            finishRetry(entity,"TERMINAL_PROJECTION_PENDING","Falta una proyección autoritativa para cerrar el comando.",result.correlationId)
                        }
                        return@forEach
                    }

                    if (
                        result.retryable &&
                        !isConflict &&
                        (entity.commandType == RideCommandType.CANCEL.name || entity.attemptCount < MAX_ATTEMPTS)
                    ) {
                        retryNeeded = true
                        RideObservability.event(
                            "ride_outbox_retry_scheduled",
                            outcome = "PENDING",
                            requestId = entity.rideId,
                            detail = if (isConflict) "conflict" else "retry_scheduled",
                        )
                        finishRetry(
                            entity = entity,
                            code = result.code,
                            message = result.message,
                            correlationId = result.correlationId,
                        )
                    } else {
                        RideObservability.event(
                            "ride_outbox_dead_letter",
                            outcome = "FAILED",
                            requestId = entity.rideId,
                            detail = if (isConflict) "conflict" else "remote_error",
                        )
                        outboxDao.finishFailure(
                            idempotencyKey = entity.idempotencyKey,
                            status = when {
                                isConflict -> RideOutboxStatus.CONFLICT
                                entity.attemptCount >= MAX_ATTEMPTS ->
                                    RideOutboxStatus.DEAD_LETTER
                                else -> RideOutboxStatus.FAILED
                            },
                            nextAttemptAt = Long.MAX_VALUE,
                            errorCode = result.code,
                            errorMessage = result.message.take(300),
                            correlationId = result.correlationId,
                            now = System.currentTimeMillis(),
                        )
                        // Failure is not proof of cancellation; retain projection and selection for reconciliation.
                    }
                }
                is RideCommandGatewayResult.TransportFailure -> {
                    RideObservability.event(
                        "ride_outbox_command_result",
                        outcome = "FAILED",
                        requestId = entity.rideId,
                        detail = "transport_failure",
                        latencyMs = System.currentTimeMillis() - commandStartedAt,
                    )
                    RideObservability.record(
                        RideObservability.event(
                            type = RideTelemetryEventType.SYNC_FAILED,
                            commandId = entity.idempotencyKey,
                            tripId = entity.rideId,
                            version = entity.expectedVersion,
                            latencyMs = System.currentTimeMillis() - commandStartedAt,
                            errorCode = result.code,
                        ),
                    )
                    if (entity.commandType == RideCommandType.CANCEL.name || entity.attemptCount < MAX_ATTEMPTS) {
                        retryNeeded = true
                        RideObservability.event(
                            "ride_outbox_retry_scheduled",
                            outcome = "PENDING",
                            requestId = entity.rideId,
                            detail = "network_unavailable",
                        )
                        finishRetry(
                            entity = entity,
                            code = result.code,
                            message = result.message,
                        )
                    } else {
                        RideObservability.event(
                            "ride_outbox_dead_letter",
                            outcome = "FAILED",
                            requestId = entity.rideId,
                            detail = "network_unavailable",
                        )
                        outboxDao.finishFailure(
                            idempotencyKey = entity.idempotencyKey,
                            status = RideOutboxStatus.DEAD_LETTER,
                            nextAttemptAt = Long.MAX_VALUE,
                            errorCode = result.code,
                            errorMessage = result.message.take(300),
                            correlationId = null,
                            now = System.currentTimeMillis(),
                        )
                        // Failure is not proof of cancellation; retain projection and selection for reconciliation.
                    }
                }
            }
        }
        return if (retryNeeded) Result.retry() else Result.success()
    }

    private suspend fun reconcileSnapshot(
        entity: RideCommandOutboxEntity,
        syncState: String,
        correlationId: String?,
    ): Boolean = when (
        val snapshotResult = gateway.fetchSnapshot(entity.rideId)
    ) {
        is RideSnapshotResult.Found -> {
            val snapshot = snapshotResult.snapshot
            check(snapshot.version>0L) { "INVALID_AUTHORITY_VERSION" }
            rideDao.reconcileServerSnapshot(
                requestId = snapshot.rideId,
                legacyStatus = snapshot.state.toLegacyStatus(),
                serverState = snapshot.state,
                serverVersion = snapshot.version,
                offeredFareMinor = snapshot.offeredFareMinor,
                finalFareMinor = snapshot.finalFareMinor,
                assignedDriverId = snapshot.assignedDriverId,
                assignedVehicleId = snapshot.assignedVehicleId,
                syncState = syncState,
                syncedAt = System.currentTimeMillis(),
                correlationId = correlationId,
            )
            RideObservability.event(
                "ride_snapshot_reconciled",
                outcome = "SUCCEEDED",
                requestId = snapshot.rideId,
                count = snapshot.version.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                detail = "snapshot_reconciled",
            )
            true
        }
        RideSnapshotResult.NotFound,
        is RideSnapshotResult.Failure,
        -> false
    }

    private suspend fun finishRetry(
        entity: RideCommandOutboxEntity,
        code: String,
        message: String,
        correlationId: String? = null,
    ) {
        val now = System.currentTimeMillis()
        outboxDao.finishFailure(
            idempotencyKey = entity.idempotencyKey,
            status = RideOutboxStatus.RETRYABLE,
            nextAttemptAt = now + RideCommandRetryPolicy.delayMillis(
                attemptCount = entity.attemptCount,
                idempotencyKey = entity.idempotencyKey,
            ),
            errorCode = code,
            errorMessage = message.take(300),
            correlationId = correlationId,
            now = now,
        )
    }

    private fun isPublicationDeadLettered(entity: RideCommandOutboxEntity): Boolean =
        entity.commandType in setOf(
            RideCommandType.PUBLISH.name,
            RideCommandType.PUBLISH_GUEST.name,
        ) && entity.attemptCount >= MAX_ATTEMPTS

    private fun RideCommandOutboxEntity.decode(
        json: Json,
    ): RideQueuedCommand {
        RideIdempotencyKey.of(idempotencyKey)
        require(
            expectedVersion > 0 ||
                (
                    expectedVersion == 0L &&
                        commandType in setOf(
                            RideCommandType.PUBLISH.name,
                            RideCommandType.PUBLISH_GUEST.name,
                            RideCommandType.CANCEL.name,
                        )
                )
        ) { "Expected version is invalid for this command" }
        require(payloadVersion > 0) { "Payload version must be positive" }
        return RideQueuedCommand(
            rideId = rideId,
            expectedVersion = expectedVersion,
            idempotencyKey = idempotencyKey,
            type = RideCommandType.valueOf(commandType),
            payloadVersion = payloadVersion,
            payload = try {
                json.decodeFromString<RideCommandPayload>(payloadJson)
            } catch (error: SerializationException) {
                throw IllegalArgumentException("Invalid command payload", error)
            },
        )
    }

    companion object {
        const val IMMEDIATE_WORK_NAME = "ride_command_outbox_immediate"
        const val PERIODIC_WORK_NAME = "ride_command_outbox_periodic"
        private const val BATCH_SIZE = 20
        private const val MAX_ATTEMPTS = 8
        private const val STALE_PUBLICATION_MS = 10 * 60 * 1000L
        // RPC calls are bounded by the network stack. A longer lease strands
        // safety-critical cancellation after process death or connectivity loss.
        private const val STALE_LEASE_MS = 2 * 60 * 1000L
        private val CONFLICT_CODES = setOf(
            "VERSION_CONFLICT",
            "ALREADY_ASSIGNED",
            "ALREADY_SETTLED",
            "TERMINAL_STATE",
        )

        fun enqueueNow(context: Context) {
            val request = OneTimeWorkRequestBuilder<RideCommandSyncWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    15,
                    TimeUnit.SECONDS,
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                // A publication can be inserted while the previous worker is
                // finishing an empty batch. KEEP would discard this wake-up
                // and leave the command waiting for the periodic worker.
                // APPEND_OR_REPLACE guarantees a follow-up pass without
                // interrupting the worker that currently owns a lease.
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }
    }
}

private fun String.successTelemetryType(): RideTelemetryEventType = when (this) {
    RideCommandType.PUBLISH.name,
    RideCommandType.PUBLISH_GUEST.name,
    -> RideTelemetryEventType.RIDE_PUBLISHED
    RideCommandType.SUBMIT_OFFER.name -> RideTelemetryEventType.OFFER_SUBMITTED
    RideCommandType.ACCEPT_OFFER.name -> RideTelemetryEventType.OFFER_ACCEPTED
    RideCommandType.CLAIM.name -> RideTelemetryEventType.ASSIGNMENT_WON
    RideCommandType.DRIVER_EN_ROUTE.name -> RideTelemetryEventType.DRIVER_EN_ROUTE
    RideCommandType.DRIVER_ARRIVED.name -> RideTelemetryEventType.DRIVER_ARRIVED
    RideCommandType.ISSUE_BOARDING_PIN.name -> RideTelemetryEventType.PIN_ISSUED
    RideCommandType.VERIFY_BOARDING_PIN.name -> RideTelemetryEventType.PIN_VERIFIED
    RideCommandType.START.name -> RideTelemetryEventType.RIDE_STARTED
    RideCommandType.COMPLETE.name -> RideTelemetryEventType.RIDE_COMPLETED
    RideCommandType.CANCEL.name -> RideTelemetryEventType.RIDE_CANCELLED
    RideCommandType.SAFETY_SIGNAL.name -> RideTelemetryEventType.SAFETY_CHECK_TRIGGERED
    RideCommandType.OPEN_SUPPORT_CASE.name -> RideTelemetryEventType.SUPPORT_CASE_OPENED
    else -> RideTelemetryEventType.RIDE_CREATED
}

private fun RideCommandGatewayResult.Rejected.rejectionTelemetryType():
    RideTelemetryEventType = when (code) {
        "ALREADY_ASSIGNED" -> RideTelemetryEventType.ASSIGNMENT_LOST
        else -> RideTelemetryEventType.SYNC_FAILED
    }

object RideCommandRetryPolicy {
    private const val BASE_DELAY_MS = 15_000L
    private const val MAX_DELAY_MS = 15 * 60 * 1000L

    fun delayMillis(
        attemptCount: Int,
        idempotencyKey: String,
    ): Long {
        val exponent = (attemptCount - 1).coerceIn(0, 10)
        val exponential = (BASE_DELAY_MS shl exponent)
            .coerceAtMost(MAX_DELAY_MS)
        val jitterWindow = (exponential / 4).coerceAtMost(30_000L)
        val stableHash = idempotencyKey.hashCode().toLong() and 0x7fffffffL
        val jitter = if (jitterWindow == 0L) 0L else stableHash % jitterWindow
        return (exponential + jitter).coerceAtMost(MAX_DELAY_MS)
    }
}

private fun String.toServerState(): String = when (this) {
    "CLAIMED" -> "ASSIGNED"
    "CANCELLED" -> "CANCELLED"
    "COMPLETED" -> "COMPLETED"
    else -> this
}

private fun String.toLegacyStatus(): String = when (this) {
    "SEARCHING", "OFFERED" -> "OPEN"
    "ASSIGNED", "DRIVER_EN_ROUTE" -> "ACCEPTED"
    else -> this
}

private fun kotlinx.serialization.json.JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.content

private fun Throwable.safeMessage(): String =
    (message ?: this::class.simpleName ?: "Invalid local command").take(300)
