package com.elysium369.meet.ride.observability

import android.util.Log
import com.elysium369.meet.observability.MeetTelemetry
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

enum class RideTelemetryEventType {
    RIDE_CREATED, RIDE_PUBLISHED, OFFER_SUBMITTED, OFFER_ACCEPTED, ASSIGNMENT_WON,
    ASSIGNMENT_LOST, DRIVER_EN_ROUTE, DRIVER_ARRIVED, PIN_ISSUED, PIN_VERIFIED,
    RIDE_STARTED, RIDE_COMPLETED, RIDE_CANCELLED, SAFETY_CHECK_TRIGGERED,
    SUPPORT_CASE_OPENED, SYNC_RECOVERED, SYNC_FAILED,
}

@Serializable
data class RideTelemetryEvent(
    val eventType: String,
    val eventId: String,
    val correlationId: String? = null,
    val commandId: String? = null,
    val tripId: String? = null,
    val tenantId: String? = null,
    val version: Long? = null,
    val latencyMs: Long? = null,
    val errorCode: String? = null,
    val occurredAtEpochMs: Long,
)

/** Low-cardinality ride diagnostics. Never records free-form text or raw identifiers. */
object RideObservability {
    private const val TAG = "ElysiumRidesEvent"
    private val json = Json { encodeDefaults = false; explicitNulls = false }
    private val safeOutcomes = setOf(
        "INFO", "STARTED", "SUCCEEDED", "SUCCESS", "PENDING", "FAILED", "REJECTED",
        "BLOCKED", "RECOVERED", "SKIPPED", "DENIED", "AVAILABLE", "UNAVAILABLE",
    )
    private val safeEventNames = setOf(
        "command_failure_feedback", "projection_refresh_started", "projection_refresh",
        "driver_mode_changed", "ride_claim", "ride_request_rejected", "offer_submit_started",
        "offer_submit", "offer_accept_started", "offer_accept", "rating_remote",
        "ride_outbox_enqueue_started", "ride_outbox_enqueue_result", "ride_outbox_worker_started",
        "ride_outbox_worker_empty", "ride_outbox_command_started", "ride_outbox_command_result",
        "ride_outbox_retry_scheduled", "ride_outbox_dead_letter", "ride_snapshot_reconciled",
        "ride_realtime_state_changed", "ride_realtime_reconnect", "ride_offer_projection_observed",
        "active_ride_selection_rejected", "ride_chat_media_failure", "ride_driver_liveness_sync",
        "ride_driver_vehicle_refresh", "ride_chat_sync", "ride_trail_pdf_export",
        "ride_voice_feedback", "ride_driver_enrollment_upload",
        "ride_verification_evaluated", "ride_verification_submitted", "ride_audio_recording",
        "ride_audio_playback", "ride_location_share", "ride_road_report_sync",
        "ride_speed_observation_sync", "ride_voice_transport_selected",
        "driver_presence_heartbeat", "driver_presence_activation", "driver_tracking_service_started",
        "driver_tracking_service_stopped", "driver_tracking_permission_blocked",
        "ride_location_sample_rejected", "ride_location_sample_queued", "ride_location_sample_failed",
        "ride_breadcrumb_upload_started", "ride_breadcrumb_upload_result",
        "ride_trail_record_started", "ride_trail_record_stopped", "ride_trail_record_failed",
        "ride_trail_loaded", "ride_trail_deleted", "notification_authority_blocked",
        "notification_state_observed", "notification_offer_observed", "notification_chat_observed",
        "notification_push_observed", "notification_eta_observed", "notification_state_ignored", "notification_deduplicated",
        "notification_permission_blocked", "notification_posted", "incoming_ride_projection",
        "ride_push_received", "ride_push_ignored", "ride_schedule_created",
        "gps_capture_started", "gps_capture_result", "gps_location_fix", "gps_fix_accuracy",
        "gps_fix_age", "gps_geocoder", "gps_pickup_capture_requested", "gps_pickup_selected",
        "gps_pickup_capture_failed", "booking_step_changed", "booking_command_received",
        "booking_command_rejected", "booking_start_intent_while_active", "place_search_started",
        "place_search_completed", "place_candidate_selected", "place_candidate_rejected",
        "route_search_started", "route_search_completed", "route_search_failed",
        "ride_summary_blocked", "ride_summary_ready", "ride_submission_started",
        "ride_submission_blocked", "ride_outbox_enqueue_started", "passenger_active_ride_conflict", "driver_active_ride_conflict",
        "ride_outbox_enqueue_result", "ride_request_created", "ride_projection_refreshed",
        "ride_authoritative_projection",
        "ride_presence_sync", "ride_fare_update", "ride_location_tracking_started",
        "ride_location_tracking_stopped", "driver_feed_computed",
        "ride_viewer_count_sync", "ride_viewer_heartbeat", "ride_viewer_stop",
        "ride_timeline_refresh",
    )
    private val safeDetails = setOf(
        "refreshed", "authentication_required", "provider_error", "permission_missing",
        "fine_permission_required", "last_location_unavailable", "fresh_location_requested",
        "location_stale", "location_accuracy_rejected", "location_invalid", "geocoder_failed",
        "button", "agent", "passenger", "driver", "pickup", "destination", "succeeded",
        "search_failed", "no_results", "gps", "saved_place", "map_pin", "typed_address",
        "remote_failure", "invalid_destination_coordinates", "validation_blocked",
        "form_incomplete", "summary_not_ready", "non_authoritative", "permission_denied",
        "duplicate", "notification_permission_missing", "server_projection", "local_pending",
        "offer", "route", "location", "timeout", "stale", "invalid_accuracy", "accepted",
        "rejected", "published", "cancelled", "completed", "arrived", "driver_en_route",
        "gps_current", "gps_label", "no_verified_passenger", "no_verified_phone",
        "invalid_payment", "invalid_guest", "destination_unresolved", "pickup_unresolved",
        "route_unavailable", "missing_gps", "fare_invalid", "motorcycle_capacity",
        "guest_details", "outbox_enqueue", "outbox_rejected", "server_ack", "projection", "invalid_request",
        "incoming_ride", "state_transition", "step_change", "voice", "manual", "quick_action",
        "passenger_id", "location_search", "summary", "notification_sent", "notification_skipped", "automation",
        "not_authoritative", "network_unavailable", "geocoder_unavailable", "location_fix_received",
        "accuracy_0_5m", "accuracy_5_15m", "accuracy_15_100m", "accuracy_over_100m",
        "age_under_30s", "age_30_60s", "age_over_60s", "age_invalid", "role_mismatch",
        "request_missing", "retry_scheduled", "conflict", "remote_error", "permission_ok", "message",
        "search_started", "search_completed", "candidate_selected", "no_candidate",
        "route_started", "route_completed", "route_failed", "summary_ready", "draft_reset",
        "form_validation", "submission_started", "submission_blocked", "command_enqueued",
        "command_rejected", "projection_updated", "projection_stale", "dispatch_refresh",
        "notification_deduplicated", "notification_delivered", "event_sanitized", "redacted",
        "server_projection_confirmed", "awaiting_server_authority", "server_authority_required",
        "command", "publish", "publish_guest", "submit_offer", "accept_offer", "claim",
        "driver_en_route", "driver_arrived", "issue_boarding_pin", "verify_boarding_pin",
        "start", "complete", "cancel", "safety_signal", "open_support_case",
        "unauthenticated", "verification_not_approved", "enabled", "disabled", "unknown",
        "worker_started", "worker_empty", "command_started", "server_ack", "server_rejected",
        "transport_failure", "invalid_local_command", "retry_scheduled", "dead_letter",
        "snapshot_reconciled", "realtime_connected", "realtime_disconnected", "reconnect_scheduled",
        "presence_available", "presence_offline", "heartbeat_ack", "heartbeat_failed",
        "service_start", "service_stop", "provider_started", "provider_error", "permission_missing",
        "encrypted_queue", "local_write_failure", "trail_limit_reached", "trail_loaded",
        "trail_deleted", "ride_state", "ride_offer", "ride_chat", "ride_push", "ride_dispatch",
        "ride_eta", "push_wakeup", "unknown_event", "local_projection", "remote_projection",
        "search_count", "pending_projection", "no_trip_id", "invalid_sample", "stale_sample",
        "inaccurate_sample", "sample_rate_limited", "breadcrumb_uploaded", "breadcrumb_retry",
        "breadcrumb_failed", "invalid_payload", "decrypt_failed", "auth_required", "upload_failed",
        "push_wakeup", "evidence_ready", "local_pilot_allowed", "evidence_incomplete",
        "review_pending", "review_submitted", "offer_received", "ride_scheduled",
        "pdf_exported", "audio_playback_failed", "evidence_upload_failed",
        "retained_locally", "recording_started", "recording_start_failed",
        "recording_stop_failed", "playback_failed", "share_failed", "ride_created",
        "bridge_fallback",
        "projection_updated", "realtime_wakeup", "notification_not_allowed", "state_transition",
        "visible_card", "card_hidden", "live_viewer", "rpc_failure",
        "invalid_server_sample", "server_events", "query_failure",
        "awaiting_server_projection",
    ) + setOf(
        "IDLE", "ASKING_START_CONFIRMATION", "ASKING_TRAVELER", "WAITING_FOR_GUEST_DETAILS",
        "ASKING_PICKUP", "WAITING_FOR_PICKUP_SELECTION", "ASKING_DESTINATION",
        "WAITING_FOR_DESTINATION_SELECTION", "ASKING_FARE_MODE", "WAITING_FOR_FARE_AMOUNT",
        "ASKING_PAYMENT", "ASKING_VEHICLE_TYPE", "CONFIRMING_MOTORCYCLE_CAPACITY",
        "ASKING_CHILD_COUNT", "ASKING_PET_TYPE", "ASKING_FIVE_PASSENGERS",
        "ASKING_COMPATIBLE_CAR_CONFIRMATION", "CONFIRMING_REQUEST", "WAITING_FOR_SERVER",
        "WAITING_FOR_DRIVER", "DRIVER_ASSIGNED", "DRIVER_EN_ROUTE", "DRIVER_ARRIVED",
        "PASSENGER_ONBOARD", "IN_PROGRESS", "COMPLETED",
    ).map(String::lowercase)

    /** Unknown details become `redacted`; callers must pass a fixed category, never user data. */
    fun event(
        name: String,
        outcome: String = "INFO",
        requestId: String? = null,
        count: Int? = null,
        detail: String? = null,
        latencyMs: Long? = null,
    ) {
        val safeName = sanitizeEventName(name)
        val safeOutcome = outcome.uppercase().takeIf { it in safeOutcomes } ?: "INFO"
        val safeDetail = detail?.let(::sanitizeDetail)
        val correlation = requestId?.let(::pseudonymizeIdentifier)
        val fields = buildString {
            append("event=").append(safeName)
            append(" outcome=").append(safeOutcome)
            append(" trace=").append(UUID.randomUUID().toString().take(8))
            correlation?.let { append(" request=").append(it) }
            count?.let { append(" count=").append(it.coerceAtLeast(0)) }
            latencyMs?.let { append(" latency_ms=").append(it.coerceAtLeast(0L)) }
            safeDetail?.let { append(" detail=").append(it) }
        }
        when (safeOutcome) {
            "FAILED", "REJECTED", "BLOCKED", "DENIED" -> Log.w(TAG, fields)
            else -> Log.i(TAG, fields)
        }
        MeetTelemetry.event(
            name = "ride.$safeName",
            attributes = mapOf(
                "vertical" to "RIDES",
                "operation" to safeName.uppercase().take(32),
                "resultCode" to safeOutcome,
                "latencyMs" to latencyMs?.coerceAtLeast(0L),
                "itemCount" to count?.coerceAtLeast(0),
            ),
            correlationId = correlation ?: UUID.randomUUID().toString(),
        )
    }

    fun event(
        type: RideTelemetryEventType,
        commandId: String? = null,
        tripId: String? = null,
        version: Long? = null,
        latencyMs: Long? = null,
        correlationId: String? = null,
        errorCode: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): RideTelemetryEvent = RideTelemetryEvent(
        eventType = type.name,
        eventId = UUID.randomUUID().toString(),
        correlationId = correlationId?.let(::pseudonymizeIdentifier),
        commandId = commandId?.let(::pseudonymizeIdentifier),
        tripId = tripId?.let(::pseudonymizeIdentifier),
        version = version?.takeIf { it >= 0L },
        latencyMs = latencyMs?.coerceAtLeast(0L),
        errorCode = sanitizeErrorCode(errorCode),
        occurredAtEpochMs = nowEpochMs,
    )

    fun encode(event: RideTelemetryEvent): String = json.encodeToString(event)

    fun record(event: RideTelemetryEvent) {
        val safeEvent = event.copy(
            eventType = event.eventType.uppercase().takeIf { candidate ->
                RideTelemetryEventType.entries.any { it.name == candidate }
            } ?: RideTelemetryEventType.SYNC_FAILED.name,
            eventId = event.eventId.takeIf { it.matches(UUID_PATTERN) } ?: UUID.randomUUID().toString(),
            correlationId = event.correlationId?.let(::sanitizeTelemetryIdentifier),
            commandId = event.commandId?.let(::sanitizeTelemetryIdentifier),
            tripId = event.tripId?.let(::sanitizeTelemetryIdentifier),
            tenantId = event.tenantId?.let(::sanitizeTelemetryIdentifier),
            version = event.version?.takeIf { it >= 0L },
            latencyMs = event.latencyMs?.coerceAtLeast(0L),
            errorCode = sanitizeErrorCode(event.errorCode),
        )
        Log.i(TAG, encode(safeEvent))
        MeetTelemetry.event(
            name = "ride.${safeEvent.eventType.lowercase()}",
            attributes = mapOf(
                "vertical" to "RIDES",
                "operation" to safeEvent.eventType,
                "latencyMs" to safeEvent.latencyMs,
                "failureCode" to safeEvent.errorCode,
            ),
            correlationId = safeEvent.correlationId ?: safeEvent.eventId,
        )
    }

    internal fun sanitizeEventName(value: String): String = value.lowercase()
        .replace(Regex("[^a-z0-9_]+"), "_")
        .trim('_')
        .take(64)
        .takeIf { it in safeEventNames }
        ?: "unknown"

    internal fun sanitizeDetail(value: String): String = value.trim()
        .lowercase()
        .takeIf { it in safeDetails }
        ?: "redacted"

    internal fun pseudonymizeIdentifier(value: String): String? {
        val candidate = value.trim().takeIf { it.length in 1..160 } ?: return null
        if (!candidate.all { character -> character.isLetterOrDigit() || character in setOf('-', '_', '.', ':') }) return null
        return MessageDigest.getInstance("SHA-256")
            .digest(candidate.toByteArray(Charsets.UTF_8))
            .take(6)
            .joinToString("") { "%02x".format(it) }
    }

    internal fun sanitizeTelemetryIdentifier(value: String): String? =
        pseudonymizeIdentifier(value)

    private val UUID_PATTERN = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}")

    private fun sanitizeErrorCode(value: String?): String? {
        val code = value?.uppercase() ?: return null
        if (!code.matches(Regex("[A-Z0-9_]{1,80}"))) return "REMOTE_ERROR"
        return code.takeIf {
            it in setOf(
                "AUTH_SESSION_MISMATCH", "AUTHENTICATION_REQUIRED", "UNAUTHENTICATED",
                "INSUFFICIENT_BALANCE", "VEHICLE_NOT_VERIFIED", "VERSION_CONFLICT",
                "ALREADY_ASSIGNED", "INVALID_COMMAND", "INVALID_REQUEST", "NOT_FOUND",
                "TERMINAL_STATE", "PIN_INVALID", "RATE_LIMITED", "NETWORK_ERROR", "TIMEOUT",
                "HTTP_ERROR", "SUPABASE_UNAVAILABLE", "TRANSPORT_ERROR", "RIDE_NOT_FOUND",
                "ROLE_FORBIDDEN", "PERMISSION_DENIED", "CONFLICT", "UNKNOWN_ERROR",
            )
        } ?: "REMOTE_ERROR"
    }
}
