package com.elysium369.meet.operations

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationOperationOwnershipGuardTest {
    private val projectDir: File = generateSequence(File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
        .flatMap { dir -> sequenceOf(dir, File(dir, "android")) }
        .first { candidate -> File(candidate, "app/src/main/kotlin").isDirectory }

    private fun source(relative: String) =
        File(projectDir, "app/src/main/kotlin/$relative").readText()

    @Test
    fun `ride realtime is not stopped by leaving ride destination`() {
        val screen = source("com/elysium369/meet/ui/screens/RideServiceScreen.kt")
        assertTrue(screen.contains("viewModel.startRideProjectionSync()"))
        assertFalse(screen.contains("viewModel.stopRideProjectionSync()"))
    }

    @Test
    fun `oscilloscope has explicit stop and navigation does not own it`() {
        val screen = source("com/elysium369/meet/ui/screens/OscilloscopeScreen.kt")
        val back = screen.substringAfter("onBackClick = {").substringBefore("},")
        assertFalse(back.contains("stopOscilloscope"))
        assertFalse(back.contains("stopUsbOscilloscopeStream"))
        val tabs = screen.substringAfter("TabRow(").substringBefore("Spacer(Modifier.height(14.dp))")
        assertFalse(tabs.contains("stopOscilloscope"))
        assertFalse(tabs.contains("stopUsbOscilloscopeStream"))
        assertTrue(screen.contains("if (obdIsRunning) viewModel.stopOscilloscope()"))
    }

    @Test
    fun `publishing Dekra request is not reset by composition disposal`() {
        val screen = source("com/elysium369/meet/ui/screens/DekraConciergeScreen.kt")
        assertFalse(screen.contains("onDispose { viewModel.resetDekraConciergeSubmission()"))
    }

    @Test
    fun `ride selection is owner scoped and restored instead of inferred from refresh`() {
        val viewModel = source("com/elysium369/meet/ui/ObdViewModel.kt")
        assertTrue(viewModel.contains("rideDao.upsertActiveRideSelection"))
        assertTrue(viewModel.contains("selectionOwnerKey(ownerId, driverMode)"))
        val restoreBlock = viewModel.substringAfter("private suspend fun restoreActiveRideSelection(")
            .substringBefore("private fun applyActiveRide(")
        assertTrue(restoreBlock.contains("rideDao.getActiveRideSelection(roleKey)"))
        assertTrue(restoreBlock.contains("rideDao.getRequestById(selected.rideRequestId)"))
        assertTrue(restoreBlock.contains("canSelectRide(request, driverMode)"))
        assertFalse(restoreBlock.contains("firstOrNull"))
    }

    @Test
    fun `selected manual pickup remains usable without a live GPS fix`() {
        val screen = source("com/elysium369/meet/ui/screens/RideServiceScreen.kt")
        val submitBlock = screen.substringAfter("fun submitRideRequest(guidedSubmission: Boolean = false)")
            .substringBefore("val rideBookingAssistantActionHandler")
        assertTrue(submitBlock.contains("val selectedPickup = pickupPin"))
        assertTrue(submitBlock.contains("if (selectedPickup == null)"))
        assertTrue(submitBlock.contains("val pickupPoint = selectedPickup ?: gps?.let"))
        assertTrue(submitBlock.contains("RidePickupSelectionPolicy.requiresGpsRefresh"))
    }

    @Test
    fun `guided request waits for async outbox result before announcing server wait`() {
        val screen = source("com/elysium369/meet/ui/screens/RideServiceScreen.kt")
        val submitBlock = screen.substringAfter("fun submitRideRequest(guidedSubmission: Boolean = false)")
            .substringBefore("val rideBookingAssistantActionHandler")
        assertTrue(submitBlock.contains("onSubmissionResult = { result: RideRequestSubmissionResult ->"))
        assertTrue(submitBlock.contains("if (result.queued)"))
        assertTrue(submitBlock.contains("RideBookingAssistantFeedback.SubmissionBlocked"))

        val viewModel = source("com/elysium369/meet/ui/ObdViewModel.kt")
        val creationBlock = viewModel.substringAfter("fun createRideRequest(")
            .substringBefore("fun replaceRideStops(")
        assertTrue(creationBlock.contains("rejectSubmission(message: String)"))
        assertTrue(creationBlock.contains("if (!queued)"))
        assertTrue(creationBlock.contains("requestId = request.requestId"))
        val overlay = source("com/elysium369/meet/ui/components/ElysiumLivingCompanionOverlay.kt")
        assertTrue(overlay.contains("ride.requestId != bookingGuideState.submittedRequestId"))
        assertFalse(overlay.contains("ride.createdAt < bookingGuideState.submittedAtEpochMs"))
    }

    @Test
    fun `voice cancellation is reported as pending until server projection`() {
        val overlay = source("com/elysium369/meet/ui/components/ElysiumLivingCompanionOverlay.kt")
        assertTrue(overlay.contains("Estoy solicitando la cancelación. Aún no está confirmada"))
        assertFalse(overlay.contains("Tu viaje ha sido cancelado con éxito."))
    }

    @Test
    fun `driver tracking is driver scoped and idempotent per active trip`() {
        val screen = source("com/elysium369/meet/ui/screens/RideServiceScreen.kt")
        val sharedPanelProjection = screen.substringAfter("when (effectiveState)")
            .substringBefore("var pendingActiveStops")
        assertFalse(sharedPanelProjection.contains("RideLocationTrackingService.start"))

        val viewModel = source("com/elysium369/meet/ui/ObdViewModel.kt")
        assertTrue(viewModel.contains("observeAuthoritativeActiveRidesForDriver"))
        assertTrue(viewModel.contains("RideLocationTrackingService.start(context, ride.requestId)"))

        val service = source("com/elysium369/meet/ride/location/RideLocationTrackingService.kt")
        assertTrue(service.contains("if (activeTripId == tripId)"))
        assertTrue(service.contains("operationId?.let(activeOpsKernel::complete)"))
    }

    @Test
    fun `driver accepts measured fares and converts open bids from minor units`() {
        val driverScreen = source("com/elysium369/meet/ui/screens/ride/DriverAppScreen.kt")
        assertTrue(driverScreen.contains("request.fareMode == RideFareMode.METERED_TIME_DISTANCE"))
        assertTrue(driverScreen.contains("viewModel.claimRideFirstCome(request.rideId)"))
        assertTrue(driverScreen.contains("RideFarePresentation.majorUnitsFromMinor(request.fare, request.currency)"))
        assertTrue(driverScreen.contains("counterPrice = offerMajor"))
    }
}
