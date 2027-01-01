package com.elysium369.meet.ride.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RideLifecycleGuideTest {
    @Test
    fun `authoritative request state can restore the matching guide step`() {
        assertEquals(
            RideBookingAssistantStep.WAITING_FOR_DRIVER,
            RideLifecycleGuide.bookingAssistantStep("SEARCHING", null),
        )
        assertEquals(
            RideBookingAssistantStep.WAITING_FOR_DRIVER,
            RideLifecycleGuide.bookingAssistantStep("OFFERED", null),
        )
        assertEquals(
            RideBookingAssistantStep.DRIVER_ASSIGNED,
            RideLifecycleGuide.bookingAssistantStep("ASSIGNED", "driver-1"),
        )
        assertEquals(
            RideBookingAssistantStep.DRIVER_ARRIVED,
            RideLifecycleGuide.bookingAssistantStep("ARRIVED", "driver-1"),
        )
        assertEquals(
            RideBookingAssistantStep.COMPLETED,
            RideLifecycleGuide.bookingAssistantStep("COMPLETED", "driver-1"),
        )
        assertNull(RideLifecycleGuide.bookingAssistantStep("UNKNOWN", null))
    }

    @Test
    fun `booking recovery requires passenger ownership and authoritative state or pending outbox`() {
        assertEquals(
            RideBookingAssistantStep.WAITING_FOR_DRIVER,
            RideLifecycleGuide.recoverPassengerBookingStep(
                isPassengerOwner = true,
                serverVersion = 4,
                serverState = "SEARCHING",
                localStatus = "OPEN",
                syncState = "SYNCED",
                assignedDriverId = null,
            ),
        )
        assertEquals(
            RideBookingAssistantStep.WAITING_FOR_SERVER,
            RideLifecycleGuide.recoverPassengerBookingStep(
                isPassengerOwner = true,
                serverVersion = 0,
                serverState = "ACCEPTED",
                localStatus = "ACCEPTED",
                syncState = "PENDING",
                assignedDriverId = "driver-1",
            ),
        )
        assertNull(
            RideLifecycleGuide.recoverPassengerBookingStep(
                isPassengerOwner = false,
                serverVersion = 9,
                serverState = "IN_PROGRESS",
                localStatus = "IN_PROGRESS",
                syncState = "SYNCED",
                assignedDriverId = "driver-1",
            ),
        )
        assertNull(
            RideLifecycleGuide.recoverPassengerBookingStep(
                isPassengerOwner = true,
                serverVersion = 0,
                serverState = null,
                localStatus = "ACCEPTED",
                syncState = "LOCAL_ONLY",
                assignedDriverId = "driver-1",
            ),
        )
    }

    @Test
    fun `search state guides passenger and driver with their next action`() {
        assertEquals("Buscando conductor", RideLifecycleGuide.currentStateLabel("SEARCHING"))
        assertEquals(
            "Espera ofertas reales. Podrás comparar conductor, llegada y precio antes de aceptar.",
            RideLifecycleGuide.nextAction("SEARCHING", isDriver = false),
        )
        assertEquals(
            "Revisa la solicitud visible y envía una oferta solo si puedes atenderla.",
            RideLifecycleGuide.nextAction("OPEN", isDriver = true),
        )
        assertEquals(
            "Abre Viajes para comparar las ofertas recibidas antes de aceptar una.",
            RideLifecycleGuide.nextAction("OFFERED", isDriver = false),
        )
        assertEquals(
            RideBookingQuickAction("Revisar ofertas", "revisar ofertas"),
            RideBookingAssistantQuickActions.passenger(
                step = RideBookingAssistantStep.WAITING_FOR_DRIVER,
                hasHome = false,
                hasWork = false,
                offersAvailable = true,
            ).single(),
        )
        assertEquals(
            RideBookingQuickAction("Ver estado", "estado del viaje"),
            RideBookingAssistantQuickActions.passenger(
                step = RideBookingAssistantStep.WAITING_FOR_DRIVER,
                hasHome = false,
                hasWork = false,
            ).single(),
        )
    }

    @Test
    fun `timeline labels only known server event categories`() {
        val event = RideTimelineEventProjection(
            id = 12L,
            eventType = "DRIVER_ARRIVED",
            fromState = "DRIVER_EN_ROUTE",
            toState = "ARRIVED",
            createdAt = "2026-11-14T12:00:00Z",
        )
        assertEquals("El servidor confirmó la llegada", RideLifecycleGuide.eventLabel(event))
        assertNull(
            RideLifecycleGuide.eventLabel(
                event.copy(eventType = "UNRECOGNIZED_PRIVATE_EVENT", toState = null),
            ),
        )
    }

    @Test
    fun `short answers reach the active ride guide before generic form binding`() {
        assertEquals(
            true,
            RideGuideVoiceRoutingPolicy.prioritizeRideGuide(
                RideBookingAssistantStep.ASKING_TRAVELER,
                isExplicitUiCommand = false,
            ),
        )
        assertEquals(
            false,
            RideGuideVoiceRoutingPolicy.prioritizeRideGuide(
                RideBookingAssistantStep.ASKING_TRAVELER,
                isExplicitUiCommand = true,
            ),
        )
        assertEquals(
            false,
            RideGuideVoiceRoutingPolicy.prioritizeRideGuide(
                RideBookingAssistantStep.IDLE,
                isExplicitUiCommand = false,
            ),
        )
        assertEquals(
            false,
            RideGuideVoiceRoutingPolicy.prioritizeRideGuide(
                RideBookingAssistantStep.COMPLETED,
                isExplicitUiCommand = false,
            ),
        )
    }
}
