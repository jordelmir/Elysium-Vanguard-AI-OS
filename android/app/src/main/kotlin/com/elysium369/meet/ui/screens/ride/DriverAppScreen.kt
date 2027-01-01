package com.elysium369.meet.ui.screens.ride

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.navigation.NavController
import com.elysium369.meet.ride.dispatch.RideExposureTracker
import com.elysium369.meet.ride.domain.RideFarePresentation
import com.elysium369.meet.ride.domain.RideFareMode
import com.elysium369.meet.ride.domain.RideState
import com.elysium369.meet.ride.domain.RideVerificationPolicy
import com.elysium369.meet.ride.payment.RidePaymentMethod
import com.elysium369.meet.ui.ObdViewModel
import com.elysium369.meet.ui.theme.MeetColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * DriverAppScreen — Driver Cockpit and Dispatch Experience (Item 2).
 */
@Composable
fun DriverAppScreen(
    navController: NavController,
    viewModel: ObdViewModel,
    onBack: () -> Unit = {},
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val isOnline by viewModel.rideDriverMode.collectAsState()
    val driverVerification by viewModel.driverVerification.collectAsState()
    var activeRide by remember { mutableStateOf<ActiveDriverRide?>(null) }
    var showEarnings by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showSafetyCenter by remember { mutableStateOf(false) }

    val openRequests by viewModel.openRideRequests.collectAsState(initial = emptyList())
    val rideClaimUiState by viewModel.rideClaimUiState.collectAsState()
    val allRequests by viewModel.rideRequests.collectAsState(initial = emptyList())
    val currentDriverId = viewModel.driverVerification.value?.driverId ?: viewModel.currentRideActorId

    val todayRange = remember {
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val end = start.clone() as Calendar
        end.add(Calendar.DAY_OF_YEAR, 1)
        start.timeInMillis until end.timeInMillis
    }
    val settledRidesToday = remember(allRequests, currentDriverId, todayRange) {
        allRequests.filter { ride ->
            val completedAt = ride.completedAt
            ride.assignedDriverId == currentDriverId &&
                ride.serverState == "COMPLETED" &&
                ride.serverVersion > 0L &&
                ride.finalPriceMinor != null && ride.finalPriceMinor > 0L &&
                completedAt != null && completedAt in todayRange
        }
    }
    val serverCompletedRides = remember(allRequests, currentDriverId) {
        allRequests.filter {
            it.assignedDriverId == currentDriverId && it.serverState == "COMPLETED" && it.serverVersion > 0L
        }
    }
    val settledRidesByCurrency = remember(settledRidesToday) {
        settledRidesToday.groupBy { it.currency.uppercase() }
    }
    val todayNetByCurrency = remember(settledRidesByCurrency) {
        settledRidesByCurrency.mapValues { (currency, rides) ->
            rides.sumOf { ride ->
                val gross = ride.finalPriceMinor ?: 0L
                val net = RideFarePresentation.estimateDriverEarnings(gross, currency)
                    ?.netAfterPlatformCommissionMinor ?: 0L
                net + (ride.tipAmountMinor ?: 0L)
            }
        }
    }
    val todayCommissionByCurrency = remember(settledRidesByCurrency) {
        settledRidesByCurrency.mapValues { (currency, rides) ->
            rides.sumOf { ride ->
                RideFarePresentation.estimateDriverEarnings(ride.finalPriceMinor ?: 0L, currency)
                    ?.platformCommissionMinor ?: 0L
            }
        }
    }
    val todayTipsByCurrency = remember(settledRidesByCurrency) {
        settledRidesByCurrency.mapValues { (_, rides) -> rides.sumOf { it.tipAmountMinor ?: 0L } }
    }
    val tripsToday = settledRidesToday.size

    // Observe actual server-assigned ride for this driver
    val assignedRide = remember(allRequests, currentDriverId) {
        allRequests.firstOrNull {
            it.assignedDriverId == currentDriverId && it.status in setOf("ACCEPTED", "DRIVER_EN_ROUTE", "ARRIVED_PICKUP", "IN_TRIP")
        }?.let { req ->
            ActiveDriverRide(
                rideId = req.requestId,
                passenger = PassengerInfo(
                    passengerId = req.passengerId,
                    name = req.passengerName,
                    rating = null,
                    totalTrips = null,
                    photoUrl = null,
                    phone = req.passengerPhone
                ),
                pickup = RidePlaceInput("p_${req.requestId}", req.pickupAddress, req.pickupAddress, req.pickupLatitude, req.pickupLongitude),
                dropoff = RidePlaceInput("d_${req.requestId}", req.destAddress, req.destAddress, req.destLatitude, req.destLongitude),
                fare = req.priceOfferMinor,
                currency = req.currency,
                state = runCatching { RideState.valueOf(req.status) }.getOrDefault(RideState.UNKNOWN),
                startedAt = req.createdAt
            )
        }
    }

    val incomingRequests = remember(openRequests, isOnline) {
        if (!isOnline) emptyList()
        else openRequests.filter {
            it.assignedDriverId == null &&
                it.serverVersion > 0L &&
                it.serverState in setOf("SEARCHING", "OFFERED")
        }.map { req ->
            IncomingRideRequest(
                rideId = req.requestId,
                passenger = PassengerInfo(
                    passengerId = req.passengerId,
                    name = req.passengerName,
                    rating = null,
                    totalTrips = null,
                    photoUrl = null,
                    phone = req.passengerPhone
                ),
                pickup = RidePlaceInput("p_${req.requestId}", req.pickupAddress, req.pickupAddress, req.pickupLatitude, req.pickupLongitude),
                dropoff = RidePlaceInput("d_${req.requestId}", req.destAddress, req.destAddress, req.destLatitude, req.destLongitude),
                fare = req.priceOfferMinor,
                currency = req.currency,
                distanceKm = req.estimatedDistanceKm,
                durationMin = req.estimatedDurationMin,
                fareMode = runCatching { RideFareMode.valueOf(req.fareMode) }.getOrDefault(RideFareMode.OPEN_BID),
                paymentMethod = runCatching { RidePaymentMethod.valueOf(req.paymentMethod) }.getOrDefault(RidePaymentMethod.UNKNOWN)
            )
        }
    }

    var dismissedRequestId by remember { mutableStateOf<String?>(null) }
    var pendingOfferSubmittedId by remember { mutableStateOf<String?>(null) }
    val activeRideRequest = incomingRequests.firstOrNull { it.rideId != dismissedRequestId }
    var incomingRequestCardVisible by remember(activeRideRequest?.rideId) { mutableStateOf(false) }
    val exposureTracker = remember(viewModel) { RideExposureTracker() }

    LaunchedEffect(
        activeRideRequest?.rideId,
        isOnline,
        currentDriverId,
        driverVerification?.status,
        incomingRequestCardVisible,
    ) {
        val requestId = activeRideRequest?.rideId ?: return@LaunchedEffect
        val mayCountAsViewer = isOnline &&
            currentDriverId.isNotBlank() &&
            RideVerificationPolicy.grantsAccess(driverVerification?.status) &&
            incomingRequestCardVisible
        if (!mayCountAsViewer) return@LaunchedEffect

        var leaseSent = false
        try {
            exposureTracker.onRequestVisible(requestId, System.currentTimeMillis())
            kotlinx.coroutines.delay(RideExposureTracker.VISIBILITY_DURATION_MS)
            while (true) {
                val now = System.currentTimeMillis()
                if (exposureTracker.onRequestVisible(requestId, now)) {
                    val sent = viewModel.heartbeatRideRequestViewer(requestId)
                    exposureTracker.markHeartbeatAttempted(requestId, now)
                    if (sent) {
                        leaseSent = true
                    }
                    kotlinx.coroutines.delay(RideExposureTracker.HEARTBEAT_INTERVAL_MS)
                } else {
                    kotlinx.coroutines.delay(250L)
                }
            }
        } finally {
            exposureTracker.onRequestHidden(requestId)
            if (leaseSent) viewModel.stopRideRequestViewer(requestId)
        }
    }

    val effectiveActiveRide = assignedRide ?: activeRide

    val toggleOnline = {
        viewModel.setRideDriverMode(!isOnline)
    }

    val acceptRide = { request: IncomingRideRequest ->
        if (request.fareMode == RideFareMode.METERED_TIME_DISTANCE) {
            viewModel.claimRideFirstCome(request.rideId)
        } else {
            val driver = viewModel.driverVerification.value
            val dId = driver?.driverId ?: viewModel.currentRideActorId
            val dName = driver?.fullName?.takeIf { it.isNotBlank() }
            val dPhone = driver?.phone?.takeIf { it.isNotBlank() }
            val veh = driver?.vehicleModel ?: viewModel.selectedVehicle.value?.let { "${it.make} ${it.model}" }
            val gps = viewModel.currentGpsLocation.value
            val offerMajor = RideFarePresentation.majorUnitsFromMinor(request.fare, request.currency)

            if (dName != null && dPhone != null && veh != null && offerMajor != null &&
                gps != null && gps.latitude != 0.0 && gps.longitude != 0.0
            ) {
                val dLat = Math.toRadians(request.pickup.latitude - gps.latitude)
                val dLng = Math.toRadians(request.pickup.longitude - gps.longitude)
                val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                    Math.cos(Math.toRadians(gps.latitude)) * Math.cos(Math.toRadians(request.pickup.latitude)) *
                    Math.sin(dLng / 2) * Math.sin(dLng / 2)
                val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
                val distKm = 6371.0 * c
                val estArrival = Math.max(1, (distKm / 30.0 * 60).toInt())

                val ratedTrips = serverCompletedRides.mapNotNull { it.driverRating }
                val avgRating = if (ratedTrips.isNotEmpty()) ratedTrips.average() else 0.0
                val totalTrips = serverCompletedRides.size

                viewModel.makeRideOffer(
                    requestId = request.rideId,
                    driverId = dId,
                    driverName = dName,
                    driverPhone = dPhone,
                    driverRating = avgRating,
                    driverTotalTrips = totalTrips,
                    vehicleDesc = veh,
                    counterPrice = offerMajor,
                    currency = request.currency,
                    estArrivalMin = estArrival,
                    driverLat = gps.latitude,
                    driverLng = gps.longitude,
                    message = "Oferta de viaje enviada"
                )
                pendingOfferSubmittedId = request.rideId
            }
        }
    }

    val declineRide = { request: IncomingRideRequest ->
        dismissedRequestId = request.rideId
    }

    Scaffold(
        containerColor = MeetColors.backgroundDeep,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Regresar", tint = MeetColors.textPrimary)
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (isOnline) MeetColors.neonGreen.copy(alpha = 0.15f) else MeetColors.cardBackground,
                    border = BorderStroke(1.dp, if (isOnline) MeetColors.neonGreen else MeetColors.borderSubtle),
                    modifier = Modifier.clickable { toggleOnline() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(if (isOnline) MeetColors.neonGreen else MeetColors.textMuted)
                        )
                        Text(
                            text = if (isOnline) "EN LÍNEA" else "FUERA DE LÍNEA",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isOnline) MeetColors.neonGreen else MeetColors.textSecondary
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { showEarnings = true }) {
                        Icon(Icons.Default.AttachMoney, contentDescription = "Ganancias", tint = MeetColors.neonGreen)
                    }
                    IconButton(onClick = { showSafetyCenter = true }) {
                        Icon(Icons.Default.Security, contentDescription = "Seguridad", tint = MeetColors.error)
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Online/Offline Status Banner
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                    border = BorderStroke(1.dp, if (isOnline) MeetColors.neonGreen.copy(alpha = 0.4f) else MeetColors.borderSubtle)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                if (isOnline) "Listo para recibir viajes" else "Estás fuera de línea",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MeetColors.textPrimary
                            )
                            Text(
                                if (isOnline) "Buscando pasajeros en tu zona..." else "Presiona conectar para iniciar tu turno",
                                style = MaterialTheme.typography.bodySmall,
                                color = MeetColors.textSecondary
                            )
                        }

                        FilledIconButton(
                            onClick = { toggleOnline() },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = if (isOnline) MeetColors.neonGreen else MeetColors.borderSubtle
                            )
                        ) {
                            Icon(
                                Icons.Default.PowerSettingsNew,
                                contentDescription = "Conectar/Desconectar",
                                tint = if (isOnline) Color.Black else MeetColors.textSecondary
                            )
                        }
                    }
                }

                // Incoming Ride Request Card
                activeRideRequest?.let { req ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coordinates ->
                                val bounds = coordinates.boundsInRoot()
                                val rootSize = coordinates.findRootCoordinates().size
                                val visibleWidth = (minOf(bounds.right, rootSize.width.toFloat()) -
                                    maxOf(bounds.left, 0f)).coerceAtLeast(0f)
                                val visibleHeight = (minOf(bounds.bottom, rootSize.height.toFloat()) -
                                    maxOf(bounds.top, 0f)).coerceAtLeast(0f)
                                val visibleFraction = if (bounds.width > 0f && bounds.height > 0f) {
                                    visibleWidth * visibleHeight / (bounds.width * bounds.height)
                                } else 0f
                                val isVisible = visibleFraction >= RideExposureTracker.VISIBILITY_THRESHOLD_PERCENT / 100f
                                if (incomingRequestCardVisible != isVisible) {
                                    incomingRequestCardVisible = isVisible
                                }
                            },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                        border = BorderStroke(2.dp, MeetColors.neonGreen)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(shape = CircleShape, color = MeetColors.neonGreen.copy(alpha = 0.2f), modifier = Modifier.size(40.dp)) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                            Icon(Icons.Default.Person, contentDescription = null, tint = MeetColors.neonGreen)
                                        }
                                    }
                                    Column {
                                        Text(req.passenger.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MeetColors.textPrimary)
                                        if (req.passenger.rating != null) {
                                            val trips = req.passenger.totalTrips?.let { " ($it viajes)" } ?: ""
                                            Text("★ ${req.passenger.rating}$trips", style = MaterialTheme.typography.labelSmall, color = MeetColors.textSecondary)
                                        } else {
                                            Text("Pasajero registrado", style = MaterialTheme.typography.labelSmall, color = MeetColors.textSecondary)
                                        }
                                    }
                                }
                                Text(
                                    RideFarePresentation.formatMinor(req.fare, req.currency),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Black,
                                    color = MeetColors.neonGreen
                                )
                            }

                            HorizontalDivider(color = MeetColors.borderSubtle, thickness = 1.dp)

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("📍 Recogida: ${req.pickup.displayName}", style = MaterialTheme.typography.bodySmall, color = MeetColors.textPrimary)
                                Text("🏁 Destino: ${req.dropoff.displayName}", style = MaterialTheme.typography.bodySmall, color = MeetColors.textPrimary)
                                Text("Distancia: ${req.distanceKm} km • Tiempo estimado: ${req.durationMin} min", style = MaterialTheme.typography.labelSmall, color = MeetColors.electricBlue)
                            }

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(
                                    onClick = { declineRide(req) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Rechazar", color = MeetColors.textSecondary)
                                }
                                Button(
                                    onClick = { acceptRide(req) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MeetColors.neonGreen, contentColor = Color.Black)
                                ) {
                                    Text(
                                        if (req.fareMode == RideFareMode.METERED_TIME_DISTANCE) "ACEPTAR VIAJE"
                                        else "ENVIAR OFERTA",
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }

                // Pending Offer Feedback
                if (pendingOfferSubmittedId != null && effectiveActiveRide == null) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                        border = BorderStroke(1.dp, MeetColors.electricBlue)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Oferta Enviada", style = MaterialTheme.typography.labelMedium, color = MeetColors.electricBlue, fontWeight = FontWeight.Bold)
                            Text("Esperando que el pasajero confirme la asignación...", style = MaterialTheme.typography.bodySmall, color = MeetColors.textSecondary)
                        }
                    }
                }

                val pendingClaim = rideClaimUiState as? ObdViewModel.RideClaimUiState.Pending
                if (pendingClaim != null &&
                    pendingClaim.requestId == activeRideRequest?.rideId &&
                    effectiveActiveRide == null
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                        border = BorderStroke(1.dp, MeetColors.electricBlue),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Aceptación enviada", style = MaterialTheme.typography.labelMedium, color = MeetColors.electricBlue, fontWeight = FontWeight.Bold)
                            Text("Esperando confirmación del servidor.", style = MaterialTheme.typography.bodySmall, color = MeetColors.textSecondary)
                        }
                    }
                }
                val rejectedClaim = rideClaimUiState as? ObdViewModel.RideClaimUiState.Rejected
                if (rejectedClaim != null &&
                    rejectedClaim.requestId == activeRideRequest?.rideId &&
                    effectiveActiveRide == null
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                        border = BorderStroke(1.dp, MeetColors.warning),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("No se pudo aceptar todavía", style = MaterialTheme.typography.labelMedium, color = MeetColors.warning, fontWeight = FontWeight.Bold)
                            Text(rejectedClaim.message, style = MaterialTheme.typography.bodySmall, color = MeetColors.textSecondary)
                        }
                    }
                }

                // Active Ride Controls (when assigned / in trip)
                effectiveActiveRide?.let { ride ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                        border = BorderStroke(1.5.dp, MeetColors.electricBlue)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Viaje en Curso", style = MaterialTheme.typography.labelMedium, color = MeetColors.electricBlue, fontWeight = FontWeight.Bold)
                            Text("Pasajero: ${ride.passenger.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MeetColors.textPrimary)
                            Text("Destino: ${ride.dropoff.displayName}", style = MaterialTheme.typography.bodyMedium, color = MeetColors.textSecondary)

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.openWaze(context, ride.dropoff.latitude, ride.dropoff.longitude)
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MeetColors.electricBlue)
                                ) {
                                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("NAVEGAR", fontWeight = FontWeight.Bold)
                                }

                                Button(
                                    onClick = {
                                        viewModel.updateRideStatus(ride.rideId, "COMPLETED")
                                        activeRide = null
                                        pendingOfferSubmittedId = null
                                        showEarnings = true
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MeetColors.neonGreen, contentColor = Color.Black)
                                ) {
                                    Text("COMPLETAR", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Today's Earnings Snapshot (Net after 5% Platform Commission)
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
                    border = BorderStroke(1.dp, MeetColors.borderSubtle)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Ganancias confirmadas hoy · neto estimado tras comisión", style = MaterialTheme.typography.labelMedium, color = MeetColors.textSecondary)
                        if (todayNetByCurrency.isEmpty()) {
                            Text("Sin liquidaciones confirmadas hoy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MeetColors.textMuted)
                        } else {
                            todayNetByCurrency.toSortedMap().forEach { (currency, amountMinor) ->
                                Text(
                                    RideFarePresentation.formatMinor(amountMinor, currency),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MeetColors.neonGreen,
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("$tripsToday viajes con liquidación confirmada hoy", style = MaterialTheme.typography.bodySmall, color = MeetColors.textSecondary)
                            Text("Comisión estimada: 5%", style = MaterialTheme.typography.bodySmall, color = MeetColors.textSecondary)
                        }
                        Text("Antes de combustible y otros costos del vehículo. CRC y USD se muestran por separado.", style = MaterialTheme.typography.bodySmall, color = MeetColors.textMuted)
                    }
                }

                Spacer(Modifier.height(40.dp))
            }

            // Bottom Sheets
            if (showEarnings) {
                DriverEarningsBottomSheet(
                    todayEarningsByCurrency = todayNetByCurrency,
                    todayTipsByCurrency = todayTipsByCurrency,
                    todayCommissionByCurrency = todayCommissionByCurrency,
                    tripsToday = tripsToday,
                    onDismiss = { showEarnings = false }
                )
            }

            if (showSettings) {
                DriverSettingsBottomSheet(
                    isOnline = isOnline,
                    onToggleOnline = { toggleOnline() },
                    onDismiss = { showSettings = false }
                )
            }

            if (showSafetyCenter) {
                SafetyCenterOverlay(
                    ride = null,
                    onDismiss = { showSafetyCenter = false },
                    onShareTrip = {
                        val sendIntent = android.content.Intent().apply {
                            action = android.content.Intent.ACTION_SEND
                            putExtra(android.content.Intent.EXTRA_TEXT, "Conductor Elysium en servicio activo.")
                            type = "text/plain"
                        }
                        context.startActivity(android.content.Intent.createChooser(sendIntent, "Compartir estado"))
                    },
                    onSOS = {
                        val dialIntent = android.content.Intent(android.content.Intent.ACTION_DIAL).apply {
                            data = android.net.Uri.parse("tel:911")
                        }
                        context.startActivity(dialIntent)
                    },
                    onGuardian = { /* Guardian mode */ }
                )
            }
        }
    }
}
