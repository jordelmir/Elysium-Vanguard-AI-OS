package com.elysium369.meet.ride.data.remote

import com.elysium369.meet.data.remote.SupabaseModule
import com.elysium369.meet.ride.domain.RideCommandType
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Serializable
data class RideCommandPayload(
    val vehicleId: String? = null,
    val reasonCode: String? = null,
    val detail: String? = null,
    val displayName: String? = null,
    val guestName: String? = null,
    val guestPhoneE164: String? = null,
    val countryCode: String? = null,
    val pickupLatitude: String? = null,
    val pickupLongitude: String? = null,
    val pickupAddress: String? = null,
    val destinationLatitude: String? = null,
    val destinationLongitude: String? = null,
    val destinationAddress: String? = null,
    val offeredFareMinor: Long? = null,
    val currency: String? = null,
    val paymentMethod: String? = null,
    val stopsJson: String? = null,
    val fareMode: String? = null,
    val distanceRateMinorPerKm: Long? = null,
    val timeRateMinorPerMinute: Long? = null,
    val estimatedDistanceMeters: Long? = null,
    val estimatedDurationSeconds: Long? = null,
    val fareRateCardVersion: Long? = null,
    val allowsInTripStops: Boolean? = null,
    val offerId: String? = null,
    val fareMinor: Long? = null,
    val etaSeconds: Int? = null,
    val boardingPin: String? = null,
    val safetySignalType: String? = null,
    val supportCategory: String? = null,
    val supportSummary: String? = null,
    val evidenceManifestSha256: String? = null,
    val driverLatitude: String? = null,
    val driverLongitude: String? = null,
    val driverAccuracyMeters: String? = null,
    val driverCapturedAt: String? = null,
)

data class RideQueuedCommand(
    val rideId: String,
    val expectedVersion: Long,
    val idempotencyKey: String,
    val type: RideCommandType,
    val payloadVersion: Int,
    val payload: RideCommandPayload,
)

sealed interface RideCommandGatewayResult {
    data class Accepted(
        val status: String,
        val serverVersion: Long,
        val finalPriceMinor: Long?,
        val correlationId: String?,
        val data: JsonObject,
    ) : RideCommandGatewayResult

    data class Rejected(
        val code: String,
        val message: String,
        val retryable: Boolean,
        val currentServerVersion: Long?,
        val correlationId: String?,
    ) : RideCommandGatewayResult

    data class TransportFailure(
        val code: String,
        val message: String,
    ) : RideCommandGatewayResult
}

data class RideRemoteSnapshot(
    val rideId: String,
    val state: String,
    val version: Long,
    val offeredFareMinor: Long,
    val finalFareMinor: Long?,
    val currency: String,
    val assignedDriverId: String?,
    val assignedVehicleId: String?,
)

sealed interface RideSnapshotResult {
    data class Found(
        val snapshot: RideRemoteSnapshot,
    ) : RideSnapshotResult

    data object NotFound : RideSnapshotResult

    data class Failure(
        val code: String,
        val message: String,
    ) : RideSnapshotResult
}

interface RideCommandGateway {
    suspend fun execute(command: RideQueuedCommand): RideCommandGatewayResult
    suspend fun fetchSnapshot(rideId: String): RideSnapshotResult
}

@Serializable
private data class RideRemoteSnapshotWire(
    val id: String,
    val state: String,
    val version: Long,
    @SerialName("offered_fare_minor")
    val offeredFareMinor: Long,
    @SerialName("final_fare_minor")
    val finalFareMinor: Long? = null,
    val currency: String,
    @SerialName("assigned_driver_id")
    val assignedDriverId: String? = null,
    @SerialName("assigned_vehicle_id")
    val assignedVehicleId: String? = null,
)

@Serializable
private data class RideCommandWireError(
    val code: String,
    val message: String,
    val retryable: Boolean = false,
    val details: JsonObject = JsonObject(emptyMap()),
)

@Serializable
private data class RideCommandWireResponse(
    val ok: Boolean,
    val data: JsonObject? = null,
    val error: RideCommandWireError? = null,
    @SerialName("server_timestamp")
    val serverTimestamp: String? = null,
    @SerialName("correlation_id")
    val correlationId: String? = null,
)

@Singleton
class SupabaseRideCommandGateway @Inject constructor() : RideCommandGateway {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    override suspend fun execute(
        command: RideQueuedCommand,
    ): RideCommandGatewayResult {
        val client = SupabaseModule.client
        if (client.auth.currentUserOrNull() == null) {
            return RideCommandGatewayResult.Rejected(
                code = "UNAUTHENTICATED",
                message = "Autenticación requerida",
                retryable = false,
                currentServerVersion = null,
                correlationId = null,
            )
        }

        val invocation = command.toRpcInvocation()
            ?: return RideCommandGatewayResult.Rejected(
                code = "UNSUPPORTED_COMMAND",
                message = "Comando aún no habilitado en la autoridad remota",
                retryable = false,
                currentServerVersion = null,
                correlationId = null,
            )

        return try {
            val rawElement = client.postgrest
                .rpc(invocation.functionName, invocation.parameters)
                .decodeAs<JsonObject>()

            val isOk = rawElement.bool("ok")
                ?: rawElement.bool("success")
                ?: (rawElement.text("status") != null || rawElement.text("state") != null)

            if (isOk) {
                val data = (rawElement["data"] as? JsonObject) ?: rawElement
                val status = data.text("status") ?: data.text("state") ?: "ACCEPTED"
                if (command.type == RideCommandType.VERIFY_BOARDING_PIN &&
                    status in setOf("INVALID", "LOCKED", "EXPIRED_OR_USED")
                ) {
                    return RideCommandGatewayResult.Rejected(
                        code = "BOARDING_PIN_$status",
                        message = when (status) {
                            "INVALID" -> "PIN incorrecto. Solicita el código vigente al pasajero."
                            "LOCKED" -> "PIN bloqueado temporalmente por intentos fallidos."
                            else -> "El PIN expiró o ya fue usado. Solicita uno nuevo."
                        },
                        retryable = false,
                        currentServerVersion = data.long("version"),
                        correlationId = rawElement.text("correlation_id"),
                    )
                }
                val serverVer = data.long("version")
                    ?: rawElement.long("version")
                if(com.elysium369.meet.ride.domain.RideAuthorityEvidence.validVersion(serverVer)==null) {
                    return RideCommandGatewayResult.Rejected("INVALID_AUTHORITY_RECEIPT","El servidor no devolvió una versión válida; pendiente de reconciliar.",true,null,rawElement.text("correlation_id"))
                }
                val finalPrice = data.long("customer_total_minor")
                    ?: data.long("final_fare_minor")
                    ?: rawElement.long("customer_total_minor")

                RideCommandGatewayResult.Accepted(
                    status = status,
                    serverVersion = requireNotNull(serverVer),
                    finalPriceMinor = finalPrice,
                    correlationId = rawElement.text("correlation_id"),
                    data = data,
                )
            } else {
                val errorObj = rawElement["error"] as? JsonObject
                val code = errorObj?.text("code") ?: rawElement.text("code") ?: "COMMAND_REJECTED"
                val message = errorObj?.text("message") ?: rawElement.text("message") ?: "Comando rechazado por la autoridad remota"
                val retryable = errorObj?.bool("retryable") ?: false
                val currentVersion = (errorObj?.get("details") as? JsonObject)?.long("current_version")
                    ?: errorObj?.long("current_version")
                    ?: rawElement.long("version")

                RideCommandGatewayResult.Rejected(
                    code = code,
                    message = message,
                    retryable = retryable,
                    currentServerVersion = currentVersion,
                    correlationId = rawElement.text("correlation_id"),
                )
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RideCommandGatewayResult.TransportFailure(
                code = "REMOTE_TRANSPORT_FAILURE",
                message = error.safeMessage(),
            )
        }
    }

    override suspend fun fetchSnapshot(rideId: String): RideSnapshotResult {
        if (rideId.isBlank()) {
            return RideSnapshotResult.Failure(
                code = "VALIDATION_ERROR",
                message = "Ride ID is required",
            )
        }
        val client = SupabaseModule.client
        if (client.auth.currentUserOrNull() == null) {
            return RideSnapshotResult.Failure(
                code = "UNAUTHENTICATED",
                message = "Autenticación requerida",
            )
        }
        return try {
            val wire = client.postgrest["ride_requests"]
                .select {
                    filter {
                        eq("id", rideId)
                    }
                    limit(1)
                }
                .decodeSingleOrNull<RideRemoteSnapshotWire>()
                ?: return RideSnapshotResult.NotFound
            RideSnapshotResult.Found(
                RideRemoteSnapshot(
                    rideId = wire.id,
                    state = wire.state,
                    version = wire.version,
                    offeredFareMinor = wire.offeredFareMinor,
                    finalFareMinor = wire.finalFareMinor,
                    currency = wire.currency,
                    assignedDriverId = wire.assignedDriverId,
                    assignedVehicleId = wire.assignedVehicleId,
                ),
            )
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RideSnapshotResult.Failure(
                code = "REMOTE_READ_FAILURE",
                message = error.safeMessage(),
            )
        }
    }

    private fun RideQueuedCommand.toRpcInvocation(): RpcInvocation? {
        val common = buildJsonObject {
            put("p_expected_version", expectedVersion)
            put("p_idempotency_key", idempotencyKey)
        }
        return when (type) {
            RideCommandType.PUBLISH,
            RideCommandType.PUBLISH_GUEST,
            -> {
                val displayName = payload.displayName.nonBlank() ?: return null
                val countryCode = payload.countryCode.nonBlank() ?: return null
                val pickupLatitude = payload.pickupLatitude.jsonNumber() ?: return null
                val pickupLongitude = payload.pickupLongitude.jsonNumber() ?: return null
                val pickupAddress = payload.pickupAddress.nonBlank() ?: return null
                val destinationLatitude =
                    payload.destinationLatitude.jsonNumber() ?: return null
                val destinationLongitude =
                    payload.destinationLongitude.jsonNumber() ?: return null
                val destinationAddress =
                    payload.destinationAddress.nonBlank() ?: return null
                val offeredFareMinor =
                    payload.offeredFareMinor?.takeIf { it > 0 } ?: return null
                val currency = payload.currency.nonBlank() ?: return null
                val paymentMethod = payload.paymentMethod.nonBlank() ?: return null
                val stops = payload.stopsJson
                    ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }
                    ?: return null
                val fareMode = payload.fareMode.nonBlank() ?: return null
                val distanceRate = payload.distanceRateMinorPerKm
                    ?.takeIf { it >= 0L } ?: return null
                val timeRate = payload.timeRateMinorPerMinute
                    ?.takeIf { it >= 0L } ?: return null
                val estimatedDistance = payload.estimatedDistanceMeters
                    ?.takeIf { it >= 0L } ?: return null
                val estimatedDuration = payload.estimatedDurationSeconds
                    ?.takeIf { it >= 0L } ?: return null
                val rateCardVersion = payload.fareRateCardVersion
                    ?.takeIf { it > 0L } ?: return null
                val allowsInTripStops = payload.allowsInTripStops ?: return null
                val guestName = if (type == RideCommandType.PUBLISH_GUEST) {
                    payload.guestName.nonBlank() ?: return null
                } else null
                val guestPhone = if (type == RideCommandType.PUBLISH_GUEST) {
                    payload.guestPhoneE164
                        ?.takeIf { it.matches(Regex("^\\+[1-9][0-9]{7,14}$")) }
                        ?: return null
                } else null
                RpcInvocation(
                    functionName = if (type == RideCommandType.PUBLISH_GUEST) {
                        "ride_create_guest_request_v1"
                    } else if (rateCardVersion >= 3L) {
                        "ride_create_request_v4"
                    } else {
                        "ride_create_request_v3"
                    },
                    parameters = buildJsonObject {
                        put("p_request_id", rideId)
                        put("p_display_name", displayName)
                        put("p_country_code", countryCode)
                        put("p_pickup_latitude", pickupLatitude)
                        put("p_pickup_longitude", pickupLongitude)
                        put("p_pickup_address", pickupAddress)
                        put("p_destination_latitude", destinationLatitude)
                        put("p_destination_longitude", destinationLongitude)
                        put("p_destination_address", destinationAddress)
                        put("p_offered_fare_minor", offeredFareMinor)
                        put("p_currency", currency)
                        put("p_payment_method", paymentMethod)
                        put("p_stops", stops)
                        put("p_fare_mode", fareMode)
                        put("p_distance_rate_minor_per_km", distanceRate)
                        put("p_time_rate_minor_per_minute", timeRate)
                        put("p_estimated_distance_meters", estimatedDistance)
                        put("p_estimated_duration_seconds", estimatedDuration)
                        put("p_fare_rate_card_version", rateCardVersion)
                        put("p_allows_in_trip_stops", allowsInTripStops)
                        put("p_idempotency_key", idempotencyKey)
                        val preferencesJson = payload.detail
                            ?.takeIf { it.isNotBlank() }
                            ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }
                            ?: buildJsonObject {}
                        put("p_preferences", preferencesJson)
                        if (type != RideCommandType.PUBLISH_GUEST && rateCardVersion >= 3L) {
                            put("p_market_id", "CR_GAM")
                            put("p_service_category_id", "STD_RIDE")
                        }
                        if (guestName != null && guestPhone != null) {
                            put("p_guest_name", guestName)
                            put("p_guest_phone_e164", guestPhone)
                        }
                    },
                )
            }
            RideCommandType.SUBMIT_OFFER -> {
                val offerId = payload.offerId.nonBlank() ?: return null
                val vehicleId = payload.vehicleId.nonBlank() ?: return null
                val fareMinor = payload.fareMinor?.takeIf { it > 0 } ?: return null
                val currency = payload.currency.nonBlank() ?: return null
                RpcInvocation(
                    functionName = "ride_submit_offer_v2",
                    parameters = JsonObject(
                        common + buildJsonObject {
                            put("p_request_id", rideId)
                            put("p_offer_id", offerId)
                            put("p_vehicle_id", vehicleId)
                            put("p_fare_minor", fareMinor)
                            put("p_currency", currency)
                            // The SQL RPC declares p_eta_seconds without a default; send the
                            // key even when the driver has no trustworthy ETA yet.
                            put("p_eta_seconds", payload.etaSeconds)
                        },
                    ),
                )
            }
            RideCommandType.ACCEPT_OFFER -> {
                val offerId = payload.offerId.nonBlank() ?: return null
                RpcInvocation(
                    functionName = "ride_accept_offer_v2",
                    parameters = JsonObject(
                        common + mapOf(
                            "p_request_id" to stringJson(rideId),
                            "p_offer_id" to stringJson(offerId),
                        ),
                    ),
                )
            }
            RideCommandType.CLAIM -> {
                val vehicleId = payload.vehicleId?.takeIf(String::isNotBlank)
                    ?: return null
                RpcInvocation(
                    functionName = "ride_claim_request_v2",
                    parameters = JsonObject(
                        common + mapOf(
                            "p_request_id" to stringJson(rideId),
                            "p_vehicle_id" to stringJson(vehicleId),
                        ),
                    ),
                )
            }
            RideCommandType.CANCEL -> {
                val reason = payload.reasonCode?.takeIf(String::isNotBlank)
                    ?: return null
                RpcInvocation(
                    functionName = "ride_cancel_trip_v2",
                    parameters = JsonObject(
                        common + buildJsonObject {
                            put("p_trip_id", rideId)
                            put("p_reason_code", reason)
                            // PostgREST resolves RPC overloads from the exact JSON key set.
                            // The authoritative SQL function requires p_detail even when the
                            // selected reason does not need an explanation.
                            put("p_detail", payload.detail?.trim().orEmpty())
                        },
                    ),
                )
            }
            RideCommandType.COMPLETE -> RpcInvocation(
                functionName = "ride_complete_trip_v2",
                parameters = JsonObject(
                    common + mapOf("p_trip_id" to stringJson(rideId)),
                ),
            )
            RideCommandType.DRIVER_ARRIVED -> {
                val latitude = payload.driverLatitude.jsonNumber() ?: return null
                val longitude = payload.driverLongitude.jsonNumber() ?: return null
                val accuracy = payload.driverAccuracyMeters.jsonNumber() ?: return null
                val capturedAt = payload.driverCapturedAt.nonBlank() ?: return null
                RpcInvocation(
                    functionName = "ride_driver_arrived_v3",
                    parameters = JsonObject(
                        common + buildJsonObject {
                            put("p_trip_id", rideId)
                            put("p_driver_latitude", latitude)
                            put("p_driver_longitude", longitude)
                            put("p_accuracy_meters", accuracy)
                            put("p_captured_at", capturedAt)
                        },
                    ),
                )
            }
            RideCommandType.DRIVER_EN_ROUTE,
            RideCommandType.START,
            -> RpcInvocation(
                functionName = "ride_driver_transition_v2",
                parameters = JsonObject(
                    common + mapOf(
                        "p_trip_id" to stringJson(rideId),
                        "p_command_type" to stringJson(type.name),
                    ),
                ),
            )
            RideCommandType.ISSUE_BOARDING_PIN -> RpcInvocation(
                functionName = "ride_issue_boarding_pin_v2",
                parameters = JsonObject(
                    common + mapOf("p_trip_id" to stringJson(rideId)),
                ),
            )
            RideCommandType.VERIFY_BOARDING_PIN -> {
                val pin = payload.boardingPin
                    ?.takeIf { it.matches(Regex("[0-9]{4}")) }
                    ?: return null
                RpcInvocation(
                    functionName = "ride_verify_boarding_pin_v2",
                    parameters = JsonObject(
                        common + mapOf(
                            "p_trip_id" to stringJson(rideId),
                            "p_pin" to stringJson(pin),
                        ),
                    ),
                )
            }
            RideCommandType.SAFETY_SIGNAL -> {
                val signalType = payload.safetySignalType.nonBlank() ?: return null
                RpcInvocation(
                    functionName = "ride_signal_safety_v2",
                    parameters = JsonObject(
                        common + buildJsonObject {
                            put("p_trip_id", rideId)
                            put("p_signal_type", signalType)
                            payload.detail?.takeIf(String::isNotBlank)?.let {
                                put("p_detail", it)
                            }
                        },
                    ),
                )
            }
            RideCommandType.OPEN_SUPPORT_CASE -> {
                val category = payload.supportCategory.nonBlank() ?: return null
                val summary = payload.supportSummary.nonBlank() ?: return null
                RpcInvocation(
                    functionName = "ride_open_support_case_v2",
                    parameters = JsonObject(
                        common + buildJsonObject {
                            put("p_trip_id", rideId)
                            put("p_category", category)
                            put("p_issue_summary", summary)
                            payload.evidenceManifestSha256
                                ?.takeIf(String::isNotBlank)
                                ?.let { put("p_evidence_manifest_sha256", it) }
                        },
                    ),
                )
            }
            RideCommandType.UPDATE_ROUTE -> {
                val stops = payload.stopsJson
                    ?.let { runCatching { json.parseToJsonElement(it) }.getOrNull() }
                    ?: return null
                val distanceMeters = payload.estimatedDistanceMeters
                    ?.takeIf { it >= 0L } ?: return null
                val durationSeconds = payload.estimatedDurationSeconds
                    ?.takeIf { it >= 0L } ?: return null
                RpcInvocation(
                    functionName = "ride_replace_stops_v3",
                    parameters = JsonObject(
                        common + buildJsonObject {
                            put("p_trip_id", rideId)
                            put("p_stops", stops)
                            put("p_estimated_distance_meters", distanceMeters)
                            put("p_estimated_duration_seconds", durationSeconds)
                        },
                    ),
                )
            }
            else -> null
        }
    }

    private data class RpcInvocation(
        val functionName: String,
        val parameters: JsonObject,
    )
}

private fun String?.nonBlank(): String? = this?.trim()?.takeIf(String::isNotEmpty)

private fun String?.jsonNumber(): kotlinx.serialization.json.JsonElement? {
    val normalized = nonBlank() ?: return null
    if (!normalized.matches(Regex("-?([0-9]+([.][0-9]+)?|[.][0-9]+)"))) {
        return null
    }
    return runCatching {
        Json.parseToJsonElement(normalized)
    }.getOrNull()
}

private fun stringJson(value: String) =
    kotlinx.serialization.json.JsonPrimitive(value)

private fun JsonObject.text(key: String): String? =
    this[key]?.let { element ->
        (element as? kotlinx.serialization.json.JsonPrimitive)?.content
    }

private fun JsonObject.long(key: String): Long? =
    this[key]?.let { element ->
        (element as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
            ?.toLongOrNull()
    }

private fun JsonObject.bool(key: String): Boolean? =
    this[key]?.let { element ->
        (element as? kotlinx.serialization.json.JsonPrimitive)
            ?.content
            ?.toBooleanStrictOrNull()
    }

private fun Throwable.safeMessage(): String =
    (message ?: this::class.simpleName ?: "Remote transport failure")
        .replace(Regex("(?i)(apikey|authorization|bearer)\\s*[:=]?\\s*\\S+"), "$1=[redacted]")
        .take(300)
