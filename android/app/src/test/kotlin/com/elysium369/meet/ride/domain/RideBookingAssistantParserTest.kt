package com.elysium369.meet.ride.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideBookingAssistantParserTest {
    @Test
    fun affirmativeAndNegativeAnswersAreExplicit() {
        assertTrue(RideBookingAssistantParser.isAffirmative("Sí, por favor"))
        assertTrue(RideBookingAssistantParser.isNegative("No, cancelar"))
        assertFalse(RideBookingAssistantParser.isAffirmative("tal vez"))
        assertFalse(RideBookingAssistantParser.isNegative("mañana"))
    }

    @Test
    fun passengerAndSavedPlaceShortcutsAreRecognized() {
        assertEquals(true, RideBookingAssistantParser.passengerIsOther("para otra persona"))
        assertEquals(false, RideBookingAssistantParser.passengerIsOther("para mí"))
        assertEquals("HOME", RideBookingAssistantParser.savedPlaceSlot("desde Casa"))
        assertEquals("WORK", RideBookingAssistantParser.savedPlaceSlot("al Trabajo"))
        assertTrue(RideBookingAssistantParser.isCurrentGps("mi ubicación actual"))
        listOf(
            "GPS actual", "ubicación actual", "usa mi GPS", "dónde estoy",
            "recógeme aquí", "usar mi ubicación satelital",
        ).forEach { phrase -> assertTrue("Expected GPS shortcut for: $phrase", RideBookingAssistantParser.isCurrentGps(phrase)) }
        assertFalse(RideBookingAssistantParser.isCurrentGps("no GPS, mejor Casa"))
        assertFalse(RideBookingAssistantParser.isCurrentGps("sin ubicación actual, usa Trabajo"))
        assertFalse(RideBookingAssistantParser.isCurrentGps("no quiero usar mi GPS"))
        assertTrue(RideBookingAssistantParser.isCurrentGps("no estoy aquí, usa mi GPS"))
        assertEquals("HOME", RideBookingAssistantParser.savedPlaceSlot("no GPS, mejor Casa"))
    }

    @Test
    fun quickActionsFollowTheQuestionAndOnlyShowConfiguredSavedPlaces() {
        val noSavedPlaces = RideBookingAssistantQuickActions.passenger(
            RideBookingAssistantStep.ASKING_PICKUP,
            hasHome = false,
            hasWork = false,
        )
        assertEquals(listOf("GPS actual"), noSavedPlaces.map { it.label })

        val configuredPlaces = RideBookingAssistantQuickActions.passenger(
            RideBookingAssistantStep.ASKING_PICKUP,
            hasHome = true,
            hasWork = false,
        )
        assertEquals(listOf("GPS actual", "Casa"), configuredPlaces.map { it.label })

        val destinationCandidates = RideBookingAssistantQuickActions.passenger(
            RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION,
            hasHome = true,
            hasWork = true,
        )
        assertEquals(listOf("Primera opción", "Segunda opción", "Tercera opción"), destinationCandidates.map { it.label })
        assertTrue(destinationCandidates.none { it.label.contains("GPS", ignoreCase = true) })

        val confirmation = RideBookingAssistantQuickActions.passenger(
            RideBookingAssistantStep.CONFIRMING_REQUEST,
            hasHome = true,
            hasWork = true,
            summaryReady = true,
        )
        assertEquals(listOf("Enviar solicitud", "Cancelar"), confirmation.map { it.label })

        val needsReview = RideBookingAssistantQuickActions.passenger(
            RideBookingAssistantStep.CONFIRMING_REQUEST,
            hasHome = true,
            hasWork = true,
            summaryReady = false,
        )
        assertEquals(listOf("Revisar resumen", "Cancelar"), needsReview.map { it.label })

        val completedWithPendingRating = RideBookingAssistantQuickActions.passenger(
            RideBookingAssistantStep.COMPLETED,
            hasHome = false,
            hasWork = false,
            ratingAvailable = true,
        )
        assertEquals(
            listOf("Calificar conductor", "Pedir otro viaje"),
            completedWithPendingRating.map { it.label },
        )
        assertEquals("calificar conductor", completedWithPendingRating.first().command)
        assertEquals(
            listOf(RideBookingQuickAction("Calificar pasajero", "calificar pasajero")),
            RideBookingAssistantQuickActions.completed(isDriver = true, ratingAvailable = true),
        )
        assertTrue(RideBookingAssistantQuickActions.completed(isDriver = true, ratingAvailable = false).isEmpty())
        assertEquals(
            listOf("Pedir otro viaje"),
            RideBookingAssistantQuickActions.passenger(
                RideBookingAssistantStep.COMPLETED,
                hasHome = false,
                hasWork = false,
            ).map { it.label },
        )
    }

    @Test
    fun ambiguousMapAndPassengerAnswersDoNotPickAnUnverifiedValue() {
        assertEquals(1, RideBookingAssistantParser.selectionOrdinal("la segunda opción"))
        assertNull(RideBookingAssistantParser.selectionOrdinal("el lugar de siempre"))
        assertNull(RideBookingAssistantParser.childCount("viajan niños"))
        assertNull(RideBookingAssistantParser.childCount("ok"))
        assertNull(RideBookingAssistantParser.petType("ok"))
        assertEquals(0, RideBookingAssistantParser.childCount("cero"))
        assertEquals(0, RideBookingAssistantParser.childCount("no llevo niños"))
        assertEquals(RidePetType.NONE, RideBookingAssistantParser.petType("ninguna"))
        assertEquals(RidePetType.NONE, RideBookingAssistantParser.petType("no llevo perro"))
        assertEquals(RidePetType.NONE, RideBookingAssistantParser.petType("sin gato"))
        assertEquals(RidePetType.NONE, RideBookingAssistantParser.petType("no llevo perro ni gato"))
        assertEquals(RidePetType.CAT, RideBookingAssistantParser.petType("no llevo perro, pero sí gato"))
        assertNull(RideBookingAssistantParser.petType("llevo perro y gato"))
        assertNull(RideBookingAssistantParser.fivePassengers("no sé"))
        assertEquals(false, RideBookingAssistantParser.fivePassengers("no"))
        assertEquals(RidePetType.DOG, RideBookingAssistantParser.petType("con un perro"))
    }

    @Test
    fun gpsPickupRequiresRecentCaptureAndOnlyGpsPinsAreExcludedFromDraftPersistence() {
        val now = 1_000_000L
        assertFalse(RidePickupSelectionPolicy.requiresGpsRefresh("GPS", now - 30_000L, now))
        assertTrue(RidePickupSelectionPolicy.requiresGpsRefresh("GPS", now - 30_001L, now))
        assertTrue(RidePickupSelectionPolicy.requiresGpsRefresh("GPS", null, now))
        assertTrue(RidePickupSelectionPolicy.requiresGpsRefresh("GPS", now + 1L, now))
        assertFalse(RidePickupSelectionPolicy.requiresGpsRefresh("MAP", now - 3_600_000L, now))
        assertFalse(RidePickupSelectionPolicy.requiresGpsRefresh("SAVED_HOME", null, now))
        assertFalse(RidePickupSelectionPolicy.shouldPersistPin("GPS"))
        assertTrue(RidePickupSelectionPolicy.shouldPersistPin("MAP"))
        assertTrue(RidePickupSelectionPolicy.shouldPersistPin("SAVED_WORK"))
    }

    @Test
    fun requestRemainsLockedUntilCompletionAndUnlocksAfterServerCompletion() {
        assertTrue(RideBookingAssistantState(RideBookingAssistantStep.CONFIRMING_REQUEST).locksRequestForm)
        assertTrue(RideBookingAssistantState(RideBookingAssistantStep.WAITING_FOR_SERVER).locksRequestForm)
        assertTrue(RideBookingAssistantState(RideBookingAssistantStep.IN_PROGRESS).locksRequestForm)
        assertFalse(RideBookingAssistantState(RideBookingAssistantStep.COMPLETED).locksRequestForm)
    }
}
