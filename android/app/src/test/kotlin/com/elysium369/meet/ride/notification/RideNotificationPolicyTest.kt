package com.elysium369.meet.ride.notification

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RideNotificationPolicyTest {
    @Test
    fun `chat notifications require a stable unseen message id`() {
        assertTrue(RideNotificationPolicy.shouldNotifyChatEvent("message-2", setOf("message-1")))
        assertFalse(RideNotificationPolicy.shouldNotifyChatEvent("message-1", setOf("message-1")))
        assertFalse(RideNotificationPolicy.shouldNotifyChatEvent(null, emptySet()))
        assertFalse(RideNotificationPolicy.shouldNotifyChatEvent("", emptySet()))
    }

    @Test
    fun `same state with a new version updates cursor without repeating the alert`() {
        assertFalse(RideNotificationPolicy.shouldNotifyProjectionTransition("SEARCHING", 4, "SEARCHING", 5))
    }

    @Test
    fun `new state version notifies and an old projection is ignored`() {
        assertTrue(RideNotificationPolicy.shouldNotifyProjectionTransition("SEARCHING", 4, "ASSIGNED", 5))
        assertFalse(RideNotificationPolicy.shouldNotifyProjectionTransition("SEARCHING", 5, "ASSIGNED", 4))
    }

    @Test
    fun `state can notify again after a genuine transition away and back`() {
        assertTrue(RideNotificationPolicy.shouldNotifyProjectionTransition("DRIVER_EN_ROUTE", 8, "ARRIVED", 9))
    }

    @Test
    fun `unversioned projections cannot notify`() {
        assertFalse(RideNotificationPolicy.shouldNotifyProjectionTransition(null, 0, "ARRIVED", 0))
    }
}
