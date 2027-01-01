package com.elysium369.meet.ride.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RideObservabilityPrivacyTest {
    @Test
    fun unknownFreeFormDetailsAreRedacted() {
        assertEquals("redacted", RideObservability.sanitizeDetail("San José, avenida 123"))
        assertEquals("gps", RideObservability.sanitizeDetail("GPS"))
    }

    @Test
    fun onlyKnownEventNamesAreLogged() {
        assertEquals("gps_capture_started", RideObservability.sanitizeEventName("GPS_CAPTURE_STARTED"))
        assertEquals("unknown", RideObservability.sanitizeEventName("Avenida Central 123"))
    }

    @Test
    fun identifiersArePseudonymousAndStable() {
        val first = RideObservability.pseudonymizeIdentifier("ride-id-123")
        val second = RideObservability.pseudonymizeIdentifier("ride-id-123")
        assertEquals(first, second)
        assertNotEquals("ride-id-123", first)
        assertTrue(requireNotNull(first).matches(Regex("[a-f0-9]{12}")))

        val hexIdentifier = "1234abcd5678"
        val sanitizedHex = RideObservability.sanitizeTelemetryIdentifier(hexIdentifier)
        assertNotEquals(hexIdentifier, sanitizedHex)
        assertTrue(requireNotNull(sanitizedHex).matches(Regex("[a-f0-9]{12}")))
    }

    @Test
    fun structuredRideEventsDoNotContainRawIdentifiersOrErrorMessages() {
        val event = RideObservability.event(
            type = RideTelemetryEventType.SYNC_FAILED,
            commandId = "command-id-private-123",
            tripId = "trip-id-private-456",
            correlationId = "server-correlation-private-789",
            errorCode = "server returned private details at Avenida Central 123",
            nowEpochMs = 1_700_000_000_000L,
        )

        val encoded = RideObservability.encode(event)
        assertTrue("raw command id is redacted", !encoded.contains("command-id-private-123"))
        assertTrue("raw trip id is redacted", !encoded.contains("trip-id-private-456"))
        assertTrue("raw correlation id is redacted", !encoded.contains("server-correlation-private-789"))
        assertTrue("raw error text is redacted", !encoded.contains("Avenida Central 123"))
        assertEquals("REMOTE_ERROR", event.errorCode)
    }
}
