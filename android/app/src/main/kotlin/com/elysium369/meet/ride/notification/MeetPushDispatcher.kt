package com.elysium369.meet.ride.notification

import android.content.Context
import com.elysium369.meet.ride.observability.RideObservability

object MeetPushDispatcher {
    /**
     * State pushes are wake-ups unless they carry a versioned server projection.
     * Room projection and FCM therefore converge on one idempotent notification.
     */
    fun handlePayload(context: Context, ownerUserId: String?, data: Map<String, String>) {
        val coordinator = RideNotificationCoordinator(context, ownerUserId)
        val eventType = data["type"] ?: data["event"] ?: return
        val tripId = data["trip_id"] ?: data["request_id"] ?: ""
        val normalizedType = eventType.uppercase()
        val category = when (normalizedType) {
            "NEW_RIDE", "RIDE_REQUEST", "DISPATCH" -> "incoming_ride"
            "OFFER_ACCEPTED", "TRIP_ACCEPTED", "ASSIGNED" -> "state_transition"
            "CHAT_MESSAGE", "NEW_MESSAGE" -> "message"
            "DESTINATION_ETA" -> "eta"
            else -> null
        }
        if (category == null) {
            RideObservability.event("ride_push_ignored", outcome = "SKIPPED", detail = "unknown_event")
            return
        }
        RideObservability.event("ride_push_received", detail = category)
        RideObservability.event("notification_push_observed", detail = "push_wakeup")

        when (normalizedType) {
            "CHAT_MESSAGE", "NEW_MESSAGE" -> {
                val messageId = data["message_id"] ?: data["event_id"]
                if (tripId.isNotBlank() && !messageId.isNullOrBlank()) {
                    coordinator.notifyNewChatMessage(tripId, "", "", messageId)
                } else {
                    RideObservability.event(
                        "ride_push_ignored",
                        outcome = "PENDING",
                        requestId = tripId.takeIf(String::isNotBlank),
                        detail = "awaiting_chat_event_id",
                    )
                }
            }
            "DESTINATION_ETA" -> {
                val etaSeconds = data["eta_seconds"]?.toLongOrNull() ?: return
                if (tripId.isNotBlank()) coordinator.notifyDestinationEtaSevenMinutes(tripId, etaSeconds)
            }
            else -> {
                val serverState = data["server_state"] ?: data["ride_state"]
                val serverVersion = data["server_version"]?.toLongOrNull()
                if (tripId.isBlank() || serverState.isNullOrBlank() || serverVersion == null || serverVersion <= 0L) {
                    RideObservability.event(
                        "ride_push_ignored",
                        outcome = "PENDING",
                        requestId = tripId.takeIf(String::isNotBlank),
                        detail = "awaiting_server_projection",
                    )
                    return
                }
                val audience = when (data["audience"]?.uppercase() ?: data["recipient_role"]?.uppercase()) {
                    "DRIVER" -> RideNotificationAudience.DRIVER
                    "PASSENGER" -> RideNotificationAudience.PASSENGER
                    else -> if (category == "incoming_ride") {
                        RideNotificationAudience.DRIVER
                    } else {
                        RideNotificationAudience.PASSENGER
                    }
                }
                coordinator.notifyAuthoritativeRideState(
                    tripId = tripId,
                    audience = audience,
                    serverState = serverState,
                    serverVersion = serverVersion,
                )
            }
        }
    }
}
