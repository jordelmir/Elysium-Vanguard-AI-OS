package com.elysium369.meet.ride.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RideTimelineEventProjection(
    val id: Long,
    @SerialName("event_type") val eventType: String,
    @SerialName("from_state") val fromState: String? = null,
    @SerialName("to_state") val toState: String? = null,
    @SerialName("created_at") val createdAt: String,
)

data class RideLifecycleTimelineState(
    val requestId: String? = null,
    val events: List<RideTimelineEventProjection> = emptyList(),
    val refreshedAtEpochMs: Long? = null,
    val unavailable: Boolean = false,
)

data class RideRequestViewerCountState(
    val requestId: String? = null,
    val count: Int? = null,
    val sampledAtEpochMs: Long? = null,
    val leaseSeconds: Int = 45,
    val unavailable: Boolean = false,
)

object RideLifecycleGuide {
    fun recoverPassengerBookingStep(
        isPassengerOwner: Boolean,
        serverVersion: Long,
        serverState: String?,
        localStatus: String?,
        syncState: String?,
        assignedDriverId: String?,
    ): RideBookingAssistantStep? {
        if (!isPassengerOwner) return null
        if (serverVersion <= 0L) {
            return if (syncState.equals("PENDING", ignoreCase = true)) {
                RideBookingAssistantStep.WAITING_FOR_SERVER
            } else {
                null
            }
        }
        return bookingAssistantStep(
            serverState = serverState?.takeIf(String::isNotBlank) ?: localStatus,
            assignedDriverId = assignedDriverId,
        )
    }

    fun bookingAssistantStep(serverState: String?, assignedDriverId: String?): RideBookingAssistantStep? =
        when (serverState?.trim()?.uppercase()) {
            "OPEN", "SEARCHING", "OFFERED" -> RideBookingAssistantStep.WAITING_FOR_DRIVER
            "ASSIGNED", "ACCEPTED" -> if (assignedDriverId.isNullOrBlank()) {
                RideBookingAssistantStep.WAITING_FOR_DRIVER
            } else RideBookingAssistantStep.DRIVER_ASSIGNED
            "DRIVER_EN_ROUTE" -> RideBookingAssistantStep.DRIVER_EN_ROUTE
            "ARRIVED", "DRIVER_ARRIVED" -> RideBookingAssistantStep.DRIVER_ARRIVED
            "PASSENGER_ONBOARD" -> RideBookingAssistantStep.PASSENGER_ONBOARD
            "IN_PROGRESS", "TRIP_STARTED" -> RideBookingAssistantStep.IN_PROGRESS
            "COMPLETED", "TRIP_COMPLETED" -> RideBookingAssistantStep.COMPLETED
            "CANCELLED", "TRIP_CANCELLED", "EXPIRED", "DISPUTED" -> RideBookingAssistantStep.IDLE
            else -> null
        }

    fun currentStateLabel(state: String?): String = when (state?.uppercase()) {
        "SEARCHING", "OPEN" -> "Buscando conductor"
        "OFFERED" -> "Hay ofertas para revisar"
        "ASSIGNED", "ACCEPTED", "DRIVER_ASSIGNED" -> "Conductor asignado"
        "DRIVER_EN_ROUTE" -> "Conductor en camino"
        "ARRIVED", "DRIVER_ARRIVED" -> "Conductor en el punto de recogida"
        "PASSENGER_ONBOARD", "IN_PROGRESS", "TRIP_STARTED" -> "Viaje en curso"
        "COMPLETED", "TRIP_COMPLETED" -> "Viaje completado"
        "CANCELLED", "TRIP_CANCELLED" -> "Viaje cancelado"
        "EXPIRED" -> "Solicitud vencida"
        "SAFETY_HOLD", "DISPUTED" -> "Revisión de seguridad en curso"
        else -> "Esperando confirmación del servidor"
    }

    fun nextAction(state: String?, isDriver: Boolean): String = when (state?.uppercase()) {
        "SEARCHING", "OPEN" -> if (isDriver) {
            "Revisa la solicitud visible y envía una oferta solo si puedes atenderla."
        } else {
            "Espera ofertas reales. Podrás comparar conductor, llegada y precio antes de aceptar."
        }
        "OFFERED" -> "Abre Viajes para comparar las ofertas recibidas antes de aceptar una."
        "OFFERED" -> if (isDriver) {
            "Espera la decisión del pasajero; una oferta enviada aún no confirma la asignación."
        } else {
            "Compara las ofertas y confirma una para asignar al conductor."
        }
        "ASSIGNED", "ACCEPTED", "DRIVER_ASSIGNED" -> if (isDriver) {
            "Confirma que puedes iniciar el recorrido hacia la recogida y mantén la ubicación activa."
        } else {
            "Revisa el conductor y el vehículo asignados; prepárate en la recogida."
        }
        "DRIVER_EN_ROUTE" -> if (isDriver) {
            "Sigue la navegación y marca llegada cuando estés físicamente en el punto."
        } else {
            "Sigue la llegada estimada y espera en el punto de recogida."
        }
        "ARRIVED", "DRIVER_ARRIVED" -> if (isDriver) {
            "Verifica al pasajero y confirma el PIN en la app antes de iniciar."
        } else {
            "Verifica vehículo y conductor; comparte el PIN únicamente con ese conductor."
        }
        "PASSENGER_ONBOARD", "IN_PROGRESS", "TRIP_STARTED" -> if (isDriver) {
            "Sigue la ruta acordada y registra las paradas autorizadas. Completa al llegar."
        } else {
            "Sigue el viaje; usa el centro de seguridad o mensajes si necesitas ayuda."
        }
        "COMPLETED", "TRIP_COMPLETED" -> if (isDriver) {
            "Revisa el cierre y la liquidación confirmados; califica al pasajero si corresponde."
        } else {
            "Revisa el recibo y califica el servicio cuando estés listo."
        }
        "CANCELLED", "TRIP_CANCELLED" -> "Revisa el motivo y las opciones disponibles antes de volver a pedir."
        "EXPIRED" -> "Revisa la solicitud vencida y ajusta la búsqueda o el precio antes de volver a pedir."
        "SAFETY_HOLD", "DISPUTED" -> "Sigue las instrucciones de Seguridad y espera una actualización confirmada."
        else -> "La app actualizará esta guía cuando reciba una proyección confirmada."
    }

    fun eventLabel(event: RideTimelineEventProjection): String? {
        val type = event.eventType.uppercase()
        val known = when (type) {
            "DRIVER_OFFER_SUBMITTED" -> "El conductor envió una oferta"
            "DRIVER_ASSIGNED" -> "El servidor asignó al conductor"
            "DRIVER_EN_ROUTE" -> "El conductor inició el trayecto a la recogida"
            "DRIVER_ARRIVED" -> "El servidor confirmó la llegada"
            "BOARDING_PIN_ISSUED" -> "El servidor generó el PIN de abordaje"
            "BOARDING_PIN_VERIFIED" -> "El servidor verificó el abordaje"
            "TRIP_STARTED" -> "El servidor confirmó el inicio del viaje"
            "TRIP_COMPLETED" -> "El servidor confirmó la finalización"
            "TRIP_CANCELLED", "RIDE_CANCELLED" -> "El servidor confirmó la cancelación"
            "REQUEST_EXPIRED" -> "El servidor cerró la solicitud vencida"
            "SAFETY_HOLD" -> "El servidor activó una revisión de seguridad"
            else -> null
        }
        return known ?: event.toState?.takeIf { it.isNotBlank() }?.let(::currentStateLabel)
    }
}
