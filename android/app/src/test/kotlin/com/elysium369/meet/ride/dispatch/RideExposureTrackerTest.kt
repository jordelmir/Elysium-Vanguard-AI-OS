package com.elysium369.meet.ride.dispatch

import org.junit.Assert.*
import org.junit.Test

class RideExposureTrackerTest {

    @Test
    fun does_not_send_heartbeat_immediately_when_card_becomes_visible() {
        val tracker = RideExposureTracker()
        val shouldAck = tracker.onRequestVisible("req1", nowMs = 1000L)
        assertFalse(shouldAck)
    }

    @Test
    fun first_heartbeat_waits_until_card_has_been_visible_for_500ms() {
        val tracker = RideExposureTracker()
        tracker.onRequestVisible("req1", nowMs = 1000L)
        val shouldAck = tracker.onRequestVisible("req1", nowMs = 1500L) // +500ms
        assertTrue(shouldAck)
    }

    @Test
    fun does_not_count_time_when_card_was_hidden_before_500ms() {
        val tracker = RideExposureTracker()
        tracker.onRequestVisible("req1", nowMs = 1000L)
        tracker.onRequestHidden("req1") // Hidden at 1300ms
        
        val shouldAck = tracker.onRequestVisible("req1", nowMs = 1400L) // Re-entered, timer reset
        assertFalse(shouldAck)
    }

    @Test
    fun heartbeat_repeats_on_a_15_second_lease_refresh() {
        val tracker = RideExposureTracker()
        tracker.onRequestVisible("req1", nowMs = 1000L)
        assertTrue(tracker.onRequestVisible("req1", nowMs = 1500L))
        tracker.markHeartbeatAttempted("req1", nowMs = 1500L)

        assertFalse(tracker.onRequestVisible("req1", nowMs = 16_499L))
        assertTrue(tracker.onRequestVisible("req1", nowMs = 16_500L))
    }
}
