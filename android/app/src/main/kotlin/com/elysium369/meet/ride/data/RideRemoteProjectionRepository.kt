package com.elysium369.meet.ride.data

import com.elysium369.meet.data.local.dao.RideDao
import com.elysium369.meet.data.local.entities.RideOfferEntity
import com.elysium369.meet.data.local.entities.RideRequestEntity
import com.elysium369.meet.data.remote.SupabaseModule
import com.elysium369.meet.ride.domain.RideStopSnapshot
import io.github.jan.supabase.gotrue.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

sealed interface RideProjectionRefreshResult {
    data class Refreshed(val count: Int) : RideProjectionRefreshResult
    data object AuthenticationRequired : RideProjectionRefreshResult
    data class Failed(val message: String) : RideProjectionRefreshResult
}

@Serializable
internal data class RemoteRideRequestProjection(
    val id: String,
    @SerialName("passenger_id")
    val passengerId: String,
    @SerialName("assigned_driver_id")
    val assignedDriverId: String? = null,
    @SerialName("assigned_vehicle_id")
    val assignedVehicleId: String? = null,
    @SerialName("pickup_latitude")
    val pickupLatitude: Double,
    @SerialName("pickup_longitude")
    val pickupLongitude: Double,
    @SerialName("pickup_address")
    val pickupAddress: String,
    @SerialName("destination_latitude")
    val destinationLatitude: Double,
    @SerialName("destination_longitude")
    val destinationLongitude: Double,
    @SerialName("destination_address")
    val destinationAddress: String,
    @SerialName("offered_fare_minor")
    val offeredFareMinor: Long,
    @SerialName("final_fare_minor")
    val finalFareMinor: Long? = null,
    val currency: String,
    val state: String,
    val version: Long,
    @SerialName("payment_method")
    val paymentMethod: String? = null,
    @SerialName("fare_mode")
    val fareMode: String = "OPEN_BID",
    @SerialName("distance_rate_minor_per_km")
    val distanceRateMinorPerKm: Long = 0L,
    @SerialName("time_rate_minor_per_minute")
    val timeRateMinorPerMinute: Long = 0L,
    @SerialName("estimated_fare_minor")
    val estimatedFareMinor: Long = 0L,
    @SerialName("fare_rate_card_version")
    val fareRateCardVersion: Long = 1L,
    @SerialName("allows_in_trip_stops")
    val allowsInTripStops: Boolean = false,
    @SerialName("quote_version")
    val quoteVersion: Long = 1L,
    @SerialName("fare_breakdown")
    val fareBreakdown: JsonObject = JsonObject(emptyMap()),
    @SerialName("created_at")
    val createdAt: String,
    @SerialName("completed_at")
    val completedAt: String? = null,
    @SerialName("driver_arrived_at")
    val driverArrivedAt: String? = null,
)

@Serializable
private data class RemoteRideStopProjection(
    @SerialName("request_id")
    val requestId: String,
    @SerialName("stop_order")
    val stopOrder: Int,
    @SerialName("provider_place_id")
    val providerPlaceId: String? = null,
    val label: String,
    val latitude: Double,
    val longitude: Double,
)

@Serializable
private data class RemoteRideOfferProjection(
    val id: String,
    @SerialName("request_id")
    val requestId: String,
    @SerialName("driver_id")
    val driverId: String,
    @SerialName("vehicle_id")
    val vehicleId: String,
    @SerialName("fare_minor")
    val fareMinor: Long,
    val currency: String,
    @SerialName("eta_seconds")
    val etaSeconds: Int? = null,
    val state: String,
    @SerialName("created_at")
    val createdAt: String,
)

@Serializable
private data class RemoteRideVehicleProjection(
    val id: String,
    @SerialName("display_name")
    val displayName: String,
)

@Serializable
private data class RemoteRideProfileProjection(
    @SerialName("user_id")
    val userId: String,
    @SerialName("display_name")
    val displayName: String,
)

@Singleton
class RideRemoteProjectionRepository @Inject constructor(
    private val rideDao: RideDao,
) {
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    suspend fun refreshVisibleRides(): RideProjectionRefreshResult {
        val client = SupabaseModule.client
        val ownerAtStart = client.auth.currentUserOrNull()?.id
            ?: return RideProjectionRefreshResult.AuthenticationRequired
        return try {
            val remoteRides = client.postgrest["ride_requests"]
                .select {
                    order("created_at", Order.DESCENDING)
                    limit(MAX_VISIBLE_RIDES)
                }
                .decodeList<RemoteRideRequestProjection>()
            val stops = client.postgrest["ride_request_stops"]
                .select {
                    order("stop_order", Order.ASCENDING)
                    limit(MAX_VISIBLE_STOPS)
                }
                .decodeList<RemoteRideStopProjection>()
                .groupBy(RemoteRideStopProjection::requestId)
            val offers = client.postgrest["ride_offers"]
                .select {
                    order("created_at", Order.DESCENDING)
                    limit(MAX_VISIBLE_OFFERS)
                }
                .decodeList<RemoteRideOfferProjection>()
            val vehicles = client.postgrest["ride_driver_vehicles"]
                .select {
                    limit(MAX_VISIBLE_VEHICLES)
                }
                .decodeList<RemoteRideVehicleProjection>()
                .associateBy(RemoteRideVehicleProjection::id)
            val profiles = client.postgrest["ride_profiles"]
                .select {
                    limit(MAX_VISIBLE_PROFILES)
                }
                .decodeList<RemoteRideProfileProjection>()
                .associateBy(RemoteRideProfileProjection::userId)
            val acceptedOfferByRequest = offers
                .asSequence()
                .filter { it.state == "ACCEPTED" }
                .groupBy(RemoteRideOfferProjection::requestId)

            remoteRides.forEach { remote ->
                currentCoroutineContext().ensureActive()
                if (client.auth.currentUserOrNull()?.id != ownerAtStart) {
                    return RideProjectionRefreshResult.AuthenticationRequired
                }
                val existing = rideDao.getRequestById(remote.id)
                if (existing != null && remote.version < existing.serverVersion) {
                    return@forEach
                }
                val orderedStops = stops[remote.id].orEmpty().map { stop ->
                    RideStopSnapshot(
                        order = stop.stopOrder,
                        label = stop.label,
                        latitude = stop.latitude,
                        longitude = stop.longitude,
                        providerPlaceId = stop.providerPlaceId,
                    )
                }
                val acceptedOffer = acceptedOfferByRequest[remote.id]?.firstOrNull {
                    it.driverId == remote.assignedDriverId &&
                        it.vehicleId == remote.assignedVehicleId
                }
                rideDao.insertRemoteProjection(
                    remote.toLocal(
                        existing = existing,
                        stops = orderedStops,
                        acceptedOfferId = acceptedOffer?.id,
                        assignedDriverName = remote.assignedDriverId
                            ?.let { profiles[it]?.displayName },
                        assignedDriverVehicle = acceptedOffer
                            ?.let { vehicles[it.vehicleId]?.displayName },
                    ),
                )
            }
            offers.forEach { offer ->
                currentCoroutineContext().ensureActive()
                if (client.auth.currentUserOrNull()?.id != ownerAtStart) {
                    return RideProjectionRefreshResult.AuthenticationRequired
                }
                val existingOffer = rideDao.getOfferById(offer.id)
                val existingRequest = rideDao.getRequestById(offer.requestId)
                val isLocallyAccepted = existingOffer?.status == "ACCEPTED" || existingRequest?.acceptedOfferId == offer.id
                val isLocallyRejected = existingOffer?.status == "REJECTED" || (existingRequest?.acceptedOfferId != null && existingRequest.acceptedOfferId != offer.id)
                val resolvedState = when {
                    offer.state in setOf("ACCEPTED", "REJECTED", "EXPIRED", "CANCELLED") -> offer.state
                    isLocallyAccepted -> "ACCEPTED"
                    isLocallyRejected -> "REJECTED"
                    else -> offer.state
                }
                rideDao.insertOffer(
                    offer.toLocal(vehicles[offer.vehicleId]?.displayName, overrideState = resolvedState),
                )
            }
            RideProjectionRefreshResult.Refreshed(remoteRides.size + offers.size)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            RideProjectionRefreshResult.Failed(
                (error.message ?: "No se pudo actualizar Viajes").take(300),
            )
        }
    }

    fun realtimeWakeUps(): Flow<Unit> = flow {
        val client = SupabaseModule.client
        val ownerAtStart = client.auth.currentUserOrNull()?.id ?: return@flow
        val channel = client.channel("elysium-rides-projection-$ownerAtStart")
        val changes = channel
            .postgresChangeFlow<PostgresAction>(schema = "public") {
                table = "ride_requests"
            }
            .map { Unit }
        val offerChanges = channel
            .postgresChangeFlow<PostgresAction>(schema = "public") {
                table = "ride_offers"
            }
            .map { Unit }
        val stopChanges = channel
            .postgresChangeFlow<PostgresAction>(schema = "public") {
                table = "ride_request_stops"
            }
            .map { Unit }
        val vehicleChanges = channel
            .postgresChangeFlow<PostgresAction>(schema = "public") {
                table = "ride_driver_vehicles"
            }
            .map { Unit }
        try {
            channel.subscribe()
            // Subscription events are only wake-ups. Every wake-up is followed
            // by an authenticated RLS-filtered catch-up query.
            emit(Unit)
            emitAll(merge(changes, offerChanges, stopChanges, vehicleChanges))
        } finally {
            withContext(NonCancellable) {
                withTimeoutOrNull(5_000L) { channel.unsubscribe() }
            }
        }
    }

    private fun RemoteRideOfferProjection.toLocal(
        vehicleDisplayName: String?,
        overrideState: String? = null,
    ): RideOfferEntity = RideOfferEntity(
        offerId = id,
        requestId = requestId,
        driverId = driverId,
        // Before assignment the passenger receives only an aggregate identity.
        // This avoids widening profile RLS just to render an offer card.
        driverName = "Conductor",
        driverPhone = "",
        driverRating = 0.0,
        driverTotalTrips = 0,
        vehicleDescription = vehicleDisplayName ?: "Vehículo pendiente de confirmar",
        counterPrice = fareMinor.toLegacyMajor(currency),
        counterPriceMinor = fareMinor,
        currency = currency,
        estimatedArrivalMin = ((etaSeconds ?: 0) / 60.0).toInt(),
        driverLatitude = 0.0,
        driverLongitude = 0.0,
        message = null,
        status = overrideState ?: state,
        createdAt = createdAt.toEpochMillisOr(0L),
        serverProjectionConfirmed = true,
    )

    private fun Long.toLegacyMajor(currency: String): Double =
        if (currency == "CRC") toDouble() else toDouble() / 100.0

    private fun String.toEpochMillisOr(fallback: Long): Long =
        runCatching { Instant.parse(this).toEpochMilli() }.getOrDefault(fallback)

    private fun String.toLegacyStatus(): String = when (this) {
        "SEARCHING", "OFFERED" -> "OPEN"
        "ASSIGNED", "DRIVER_EN_ROUTE" -> "ACCEPTED"
        else -> this
    }

    private companion object {
        const val MAX_VISIBLE_RIDES = 100L
        const val MAX_VISIBLE_STOPS = 512L
        const val MAX_VISIBLE_OFFERS = 300L
        const val MAX_VISIBLE_VEHICLES = 100L
        const val MAX_VISIBLE_PROFILES = 100L
    }
}

internal fun RemoteRideRequestProjection.toLocal(
        existing: RideRequestEntity?,
        stops: List<RideStopSnapshot>,
        acceptedOfferId: String?,
        assignedDriverName: String? = null,
        assignedDriverVehicle: String? = null,
    ): RideRequestEntity {
        val resolvedStatus = state.toLegacyStatus()
        val resolvedServerState = state
        val resolvedDriverId = assignedDriverId

        val ownedExisting = existing?.takeIf { it.passengerId == passengerId }
        val ownerUnchanged = ownedExisting != null
        val driverUnchanged = ownerUnchanged && assignedDriverId != null && ownedExisting?.assignedDriverId == assignedDriverId
        val assignmentUnchanged = driverUnchanged && ownedExisting?.serverAssignedVehicleId == assignedVehicleId
        val keepPin = assignmentUnchanged && state in setOf("ASSIGNED", "DRIVER_EN_ROUTE", "ARRIVED")
        val offeredMajor = offeredFareMinor.toLegacyMajor(currency)
        val finalMajor = finalFareMinor?.toLegacyMajor(currency)

        val resolvedDriverName = assignedDriverName?.takeIf { it.isNotBlank() }
            ?: ownedExisting?.assignedDriverName?.takeIf { assignmentUnchanged }
        val resolvedDriverPhone = ownedExisting?.assignedDriverPhone?.takeIf { assignmentUnchanged }
        val resolvedDriverVehicle = assignedDriverVehicle?.takeIf { it.isNotBlank() }
            ?: ownedExisting?.assignedDriverVehicle?.takeIf { assignmentUnchanged }

        return RideRequestEntity(
            requestId = id,
            passengerId = passengerId,
            passengerName = ownedExisting?.passengerName?.takeIf { ownerUnchanged } ?: "Pasajero",
            passengerPhone = ownedExisting?.passengerPhone?.takeIf { ownerUnchanged }.orEmpty(),
            pickupLatitude = pickupLatitude,
            pickupLongitude = pickupLongitude,
            pickupAddress = pickupAddress,
            pickupAccuracy = ownedExisting?.pickupAccuracy ?: 0f,
            destLatitude = destinationLatitude,
            destLongitude = destinationLongitude,
            destAddress = destinationAddress,
            priceOffer = offeredMajor,
            priceOfferMinor = offeredFareMinor,
            currency = currency,
            estimatedDistanceKm = ownedExisting?.estimatedDistanceKm ?: 0.0,
            estimatedDurationMin = ownedExisting?.estimatedDurationMin ?: 0,
            stopsJson = if (stops.isEmpty()) {
                ownedExisting?.stopsJson ?: "[]"
            } else {
                projectionJson.encodeToString(stops)
            },
            paymentMethod = paymentMethod?.takeIf { it.isNotBlank() } ?: "UNKNOWN",
            fareMode = fareMode,
            distanceRateMinorPerKm = distanceRateMinorPerKm,
            timeRateMinorPerMinute = timeRateMinorPerMinute,
            estimatedFareMinor = estimatedFareMinor,
            fareRateCardVersion = fareRateCardVersion,
            allowsInTripStops = allowsInTripStops,
            quoteVersion = quoteVersion,
            fareBreakdownJson = if (fareBreakdown.containsKey("preferences")) {
                fareBreakdown.toString()
            } else if (existing?.fareBreakdownJson?.contains("preferences") == true) {
                existing.fareBreakdownJson
            } else {
                fareBreakdown.toString()
            },
            status = resolvedStatus,
            acceptedOfferId = acceptedOfferId
                ?: ownedExisting?.acceptedOfferId?.takeIf { assignmentUnchanged },
            assignedDriverId = resolvedDriverId,
            assignedDriverName = resolvedDriverName,
            assignedDriverPhone = resolvedDriverPhone,
            assignedDriverVehicle = resolvedDriverVehicle,
            finalPrice = finalMajor,
            finalPriceMinor = finalFareMinor,
            serverState = resolvedServerState,
            serverVersion = version,
            serverAssignedVehicleId = assignedVehicleId,
            syncState = "SYNCED",
            lastSyncedAt = System.currentTimeMillis(),
            lastCorrelationId = ownedExisting?.lastCorrelationId,
            boardingPin = ownedExisting?.boardingPin?.takeIf { keepPin },
            boardingPinExpiresAt = ownedExisting?.boardingPinExpiresAt?.takeIf { keepPin },
            tipAmountMinor = ownedExisting?.tipAmountMinor?.takeIf { ownerUnchanged },
            passengerRating = ownedExisting?.passengerRating?.takeIf { ownerUnchanged },
            driverRating = ownedExisting?.driverRating?.takeIf { ownerUnchanged },
            createdAt = createdAt.toEpochMillisOr(ownedExisting?.createdAt ?: 0L),
            completedAt = completedAt?.toEpochMillisOr(
                ownedExisting?.completedAt ?: 0L,
            )?.takeIf { it > 0L },
            driverArrivedAt = driverArrivedAt?.toEpochMillisOr(
                ownedExisting?.driverArrivedAt ?: 0L,
            )?.takeIf { it > 0L } ?: ownedExisting?.driverArrivedAt,
        )
    }


private val projectionJson = Json { encodeDefaults = true; explicitNulls = false }
private fun Long.toLegacyMajor(currency: String): Double =
    if (currency == "CRC") toDouble() else toDouble() / 100.0
private fun String.toEpochMillisOr(fallback: Long): Long =
    runCatching { Instant.parse(this).toEpochMilli() }.getOrDefault(fallback)
private fun String.toLegacyStatus(): String = when (this) {
    "SEARCHING", "OFFERED" -> "OPEN"
    "ASSIGNED", "DRIVER_EN_ROUTE" -> "ACCEPTED"
    else -> this
}
