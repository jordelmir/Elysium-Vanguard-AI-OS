package com.elysium369.meet.ui.screens.ride

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.elysium369.meet.BuildConfig
import com.elysium369.meet.data.local.entities.RideRequestEntity
import com.elysium369.meet.ride.data.remote.RideDispatchGateway
import com.elysium369.meet.ride.domain.RideDispatchExpiryPolicy
import com.elysium369.meet.ride.domain.RideFarePresentation
import com.elysium369.meet.ride.domain.RideFareMode
import com.elysium369.meet.ride.domain.RidePassengerPreferences
import com.elysium369.meet.ride.domain.RideStopSnapshot
import com.elysium369.meet.ui.screens.calculateDistance
import com.elysium369.meet.ui.screens.DriverBiddingDialog
import com.elysium369.meet.ui.ObdViewModel
import com.elysium369.meet.ui.theme.MeetColors
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private enum class RideCenterFilter(val label: String) {
    ALL("Todos"),
    OPEN_BID("Pon tu precio"),
    METERED("Tiempo+Distancia"),
    CASH("Efectivo"),
    SINPE("SINPE"),
}

private enum class RideCenterSort(val label: String) {
    RECENT("Reciente"),
    CLOSEST("Más cerca"),
    BEST_FARE("Mejor tarifa"),
    BEST_PER_KM("Mejor /km"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RideCenterScreen(
    viewModel: ObdViewModel,
    onBack: () -> Unit,
) {
    val openRides by viewModel.openRideRequests.collectAsState()
    val currentGps by viewModel.currentGpsLocation.collectAsState()
    val driverVer by viewModel.driverVerification.collectAsState()
    val claimState by viewModel.rideClaimUiState.collectAsState()
    val myDriverId = viewModel.currentUserId ?: driverVer?.driverId ?: viewModel.currentRideActorId.takeIf { it.isNotBlank() }
    val context = LocalContext.current
    val driverPrefs = remember(context, myDriverId) {
        context.getSharedPreferences(
            "elysium_ride_driver_ops_${myDriverId ?: "signed_out"}",
            Context.MODE_PRIVATE,
        )
    }
    val dispatchScope = rememberCoroutineScope()
    val voicePreferences = remember(context) {
        context.getSharedPreferences("meet_prefs", Context.MODE_PRIVATE)
    }

    var activeFilter by remember { mutableStateOf(RideCenterFilter.ALL) }
    var activeSort by remember { mutableStateOf(RideCenterSort.RECENT) }
    var voiceEnabled by remember {
        mutableStateOf(voicePreferences.getBoolean("voice_feedback_enabled", true))
    }
    var hiddenRideIds by remember(myDriverId) {
        mutableStateOf(
            driverPrefs.getStringSet("pending_driver_decisions", emptySet()).orEmpty()
                .mapNotNull { it.substringBefore('|').takeIf(String::isNotBlank) }
                .toSet(),
        )
    }
    var dispatchMessage by remember(myDriverId) { mutableStateOf<String?>(null) }
    var clockMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var biddingRide by remember { mutableStateOf<RideRequestEntity?>(null) }

    fun queueDriverDecisions(rides: List<RideRequestEntity>, action: String) {
        if (rides.isEmpty()) return
        val queuedEntries = rides.map { "${it.requestId}|$action|${UUID.randomUUID()}" }
        hiddenRideIds = hiddenRideIds + rides.map(RideRequestEntity::requestId)
        val persisted = driverPrefs.getStringSet("pending_driver_decisions", emptySet())
            .orEmpty()
            .toMutableSet()
            .apply { addAll(queuedEntries) }
        driverPrefs.edit { putStringSet("pending_driver_decisions", persisted) }
        dispatchMessage = if (action == "REJECT") {
            "Oferta rechazada aquí. El pasajero será avisado y su solicitud seguirá activa."
        } else {
            "Solicitud eliminada de tu Centro de viajes."
        }
        dispatchScope.launch {
            queuedEntries.forEach { encoded ->
                val parts = encoded.split('|')
                runCatching { RideDispatchGateway.decideRequest(parts[0], parts[1], parts[2]) }
                    .onSuccess {
                        val remaining = driverPrefs
                            .getStringSet("pending_driver_decisions", emptySet())
                            .orEmpty()
                            .toMutableSet()
                            .apply { remove(encoded) }
                        driverPrefs.edit { putStringSet("pending_driver_decisions", remaining) }
                    }
            }
        }
    }

    LaunchedEffect(myDriverId) {
        if (myDriverId == null) return@LaunchedEffect
        while (true) {
            clockMillis = System.currentTimeMillis()
            runCatching { RideDispatchGateway.expireStaleRequests() }
            runCatching { RideDispatchGateway.decisions() }
                .onSuccess { decisions -> hiddenRideIds = hiddenRideIds + decisions.map { it.tripId } }
            val pending = driverPrefs.getStringSet("pending_driver_decisions", emptySet()).orEmpty().toSet()
            pending.forEach { encoded ->
                val parts = encoded.split('|')
                if (parts.size == 3) {
                    runCatching { RideDispatchGateway.decideRequest(parts[0], parts[1], parts[2]) }
                        .onSuccess {
                            val remaining = driverPrefs
                                .getStringSet("pending_driver_decisions", emptySet())
                                .orEmpty()
                                .toMutableSet()
                                .apply { remove(encoded) }
                            driverPrefs.edit { putStringSet("pending_driver_decisions", remaining) }
                        }
                }
            }
            delay(15_000L)
        }
    }

    val driverFeed = remember(openRides, myDriverId, hiddenRideIds, clockMillis) {
        val actorIds = setOfNotNull(myDriverId)
        com.elysium369.meet.ride.driver.RideDriverFeedPolicy.evaluate(
            rides = openRides,
            actorIds = actorIds,
            activeRideId = null,
            hiddenRideIds = hiddenRideIds,
            nowEpochMs = clockMillis,
        )
    }
    val eligibleRides = driverFeed.eligibleRides

    val filteredRides = remember(eligibleRides, activeFilter, activeSort, currentGps) {
        val filtered = when (activeFilter) {
            RideCenterFilter.ALL -> eligibleRides
            RideCenterFilter.OPEN_BID -> eligibleRides.filter {
                it.fareMode == RideFareMode.OPEN_BID.name
            }
            RideCenterFilter.METERED -> eligibleRides.filter {
                it.fareMode == RideFareMode.METERED_TIME_DISTANCE.name
            }
            RideCenterFilter.CASH -> eligibleRides.filter {
                it.paymentMethod == "CASH"
            }
            RideCenterFilter.SINPE -> eligibleRides.filter {
                it.paymentMethod == "SINPE_MOVIL" || it.paymentMethod == "SINPE"
            }
        }
        when (activeSort) {
            RideCenterSort.RECENT -> filtered.sortedByDescending { it.createdAt }
            RideCenterSort.CLOSEST -> {
                val gps = currentGps
                if (gps == null) filtered
                else filtered.sortedBy {
                    calculateDistance(gps.latitude, gps.longitude, it.pickupLatitude, it.pickupLongitude)
                }
            }
            RideCenterSort.BEST_FARE -> filtered.sortedByDescending { it.priceOffer }
            RideCenterSort.BEST_PER_KM -> filtered.sortedByDescending {
                if (it.estimatedDistanceKm >= 0.1) it.priceOffer / it.estimatedDistanceKm else -1.0
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Centro de viajes",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver",
                            tint = Color.White,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        voiceEnabled = !voiceEnabled
                        viewModel.voiceFeedbackManager.setEnabled(voiceEnabled)
                        if (voiceEnabled) {
                            viewModel.voiceFeedbackManager.speak(es = "Guía de voz activada.")
                        }
                    }) {
                        Icon(
                            if (voiceEnabled) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                            if (voiceEnabled) "Silenciar toda la guía de voz" else "Activar guía de voz",
                            tint = if (voiceEnabled) MeetColors.neonGreen else MeetColors.textMuted,
                        )
                    }
                    IconButton(onClick = { viewModel.refreshRideProjectionNow() }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Sincronizar solicitudes con Supabase",
                            tint = MeetColors.cyberCyan,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MeetColors.backgroundDark,
                ),
            )
        },
        containerColor = MeetColors.backgroundDark,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // ── Subtitle + Filter row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Elige un viaje",
                    color = MeetColors.textSecondary,
                    fontSize = 14.sp,
                )
                Text(
                    "${filteredRides.size} disponible(s)",
                    color = MeetColors.cyberCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            if (eligibleRides.isNotEmpty()) {
                OutlinedButton(
                    onClick = { queueDriverDecisions(eligibleRides, "DISMISS") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    border = BorderStroke(1.dp, MeetColors.textMuted),
                ) {
                    Icon(Icons.Default.ClearAll, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("LIMPIAR TODAS DE MI CENTRO")
                }
            }

            dispatchMessage?.let { message ->
                Text(
                    message,
                    color = MeetColors.cyberCyan,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            // ── Filter chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RideCenterFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = activeFilter == filter,
                        onClick = { activeFilter = filter },
                        label = {
                            Text(
                                filter.label,
                                fontSize = 12.sp,
                                fontWeight = if (activeFilter == filter) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MeetColors.cyberCyan.copy(alpha = 0.2f),
                            selectedLabelColor = MeetColors.cyberCyan,
                            containerColor = MeetColors.cardBackground,
                            labelColor = MeetColors.textSecondary,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            borderColor = MeetColors.borderSubtle,
                            selectedBorderColor = MeetColors.cyberCyan,
                            enabled = true,
                            selected = activeFilter == filter,
                        ),
                    )
                }
            }

            // ── Smart Sort chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Orden:",
                    color = MeetColors.textMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                RideCenterSort.entries.forEach { sort ->
                    val selected = activeSort == sort
                    Surface(
                        onClick = { activeSort = sort },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MeetColors.neonGreen.copy(alpha = 0.18f) else MeetColors.cardBackground,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (selected) MeetColors.neonGreen else MeetColors.borderSubtle,
                        ),
                    ) {
                        Text(
                            text = sort.label,
                            color = if (selected) MeetColors.neonGreen else MeetColors.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // ── Ride list
            if (filteredRides.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if(com.elysium369.meet.ui.home.LocalHomeExperience.current!=com.elysium369.meet.ui.home.HomeExperience.CLASSIC) com.elysium369.meet.ui.components.ElysiumVanguardBanner()
                        Spacer(Modifier.height(12.dp))
                        Icon(
                            Icons.Default.Search,
                            contentDescription = null,
                            tint = MeetColors.textMuted,
                            modifier = Modifier.size(56.dp),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            if (driverFeed.ownPassengerRequests.isNotEmpty()) "SOLICITUD DE ESTA MISMA CUENTA" else "No hay viajes disponibles",
                            color = MeetColors.textMuted,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            if (driverFeed.ownPassengerRequests.isNotEmpty())
                                "Tu solicitud sí está publicada, pero esta misma cuenta no puede autoasignársela. Usa otra cuenta de conductor para probar el despacho real."
                            else "Las solicitudes de pasajeros aparecerán aquí",
                            color = MeetColors.textMuted,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item { if(com.elysium369.meet.ui.home.LocalHomeExperience.current!=com.elysium369.meet.ui.home.HomeExperience.CLASSIC) com.elysium369.meet.ui.components.ElysiumVanguardBanner() }
                    items(filteredRides, key = { it.requestId }) { ride ->
                        val isPending = (claimState as? ObdViewModel.RideClaimUiState.Pending)?.requestId == ride.requestId
                        RideCenterCard(
                            ride = ride,
                            currentGps = currentGps,
                            isOwnRequest = ride.passengerId == myDriverId,
                            isPending = isPending,
                            onSelect = {
                                viewModel.claimRideFirstCome(ride.requestId)
                            },
                            onCounterOffer = { biddingRide = ride },
                            onDismiss = { queueDriverDecisions(listOf(ride), "DISMISS") },
                            onReject = { queueDriverDecisions(listOf(ride), "REJECT") },
                        )
                    }
                }
            }
        }
    }

    biddingRide?.let { ride ->
        DriverBiddingDialog(
            ride = ride,
            viewModel = viewModel,
            onDismiss = { biddingRide = null },
        )
    }
}

@Composable
private fun RideCenterCard(
    ride: RideRequestEntity,
    currentGps: ObdViewModel.GpsLocationInfo?,
    isOwnRequest: Boolean = false,
    isPending: Boolean = false,
    onSelect: () -> Unit,
    onCounterOffer: () -> Unit,
    onDismiss: () -> Unit,
    onReject: () -> Unit,
) {
    val context = LocalContext.current
    var previewPlace by remember { mutableStateOf<Triple<String, String, Pair<Double, Double>>?>(null) }

    val orderedStops = remember(ride.stopsJson) {
        runCatching { Json.decodeFromString<List<RideStopSnapshot>>(ride.stopsJson) }
            .getOrDefault(emptyList())
            .sortedBy(RideStopSnapshot::order)
    }

    val isOpenBid = ride.fareMode == RideFareMode.OPEN_BID.name
    val fareModeLabel = if (isOpenBid) "Poné Tu Precio" else "Tiempo + Distancia"
    val fareModeBadgeColor = MeetColors.cyberCyan
    val fareMinor = remember(ride.priceOfferMinor, ride.priceOffer, ride.currency) {
        RideFarePresentation.storedFareMinor(ride.priceOfferMinor, ride.priceOffer, ride.currency)
    }
    val fareText = remember(fareMinor, ride.currency) {
        fareMinor?.let { RideFarePresentation.formatMinor(it, ride.currency) } ?: "Importe no disponible"
    }
    val driverEarnings = remember(fareMinor, ride.currency) {
        fareMinor?.let { RideFarePresentation.estimateDriverEarnings(it, ride.currency) }
    }

    val distanceToPickup = remember(currentGps, ride) {
        currentGps?.let {
            calculateDistance(it.latitude, it.longitude, ride.pickupLatitude, ride.pickupLongitude)
        }
    }

    val elapsedMs = System.currentTimeMillis() - ride.createdAt
    val elapsedMins = (elapsedMs / (1_000 * 60)).toInt()

    val paymentLabel = when (ride.paymentMethod) {
        "CASH" -> "Efectivo"
        "SINPE_MOVIL", "SINPE" -> "SINPE"
        else -> "Por definir"
    }
    val paymentIcon = when (ride.paymentMethod) {
        "CASH" -> "\uD83D\uDCB5"
        "SINPE_MOVIL", "SINPE" -> "\uD83D\uDCF1"
        else -> "\u2753"
    }

    val passengerFirstName = remember(ride.passengerName) {
        ride.passengerName.trim().split(Regex("\\s+")).firstOrNull()?.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        } ?: "Pasajero"
    }
    val passengerRatingValue = remember(ride.passengerRating) {
        ride.passengerRating?.takeIf { it > 0.0 }
    }
    val farePerKmText = remember(ride.priceOffer, ride.estimatedDistanceKm, ride.currency) {
        RidePlaceVisualHelper.formatFarePerKm(ride.priceOffer, ride.estimatedDistanceKm, ride.currency)
    }
    val preferences = remember(ride.fareBreakdownJson) {
        RidePassengerPreferences.fromJson(ride.fareBreakdownJson)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MeetColors.cardBackground),
        border = BorderStroke(1.dp, MeetColors.cyberCyan.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // ── Row 1: Badge + Payment badge + permanent owner-scoped dismiss
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Fare mode badge
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isOwnRequest) {
                        Surface(
                            color = MeetColors.neonGreen.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, MeetColors.neonGreen),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = "🧪 TU SOLICITUD (MODO PRUEBA)",
                                color = MeetColors.neonGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    Surface(
                        color = fareModeBadgeColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = fareModeLabel,
                            color = fareModeBadgeColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MeetColors.cardBackground,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            text = "$paymentIcon $paymentLabel",
                            color = MeetColors.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Quitar solicitud de mi Centro de viajes",
                            tint = Color.White,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // ── Row 2: Honest fare + commission estimate + driver /km profitability badge
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = if (isOpenBid) "Oferta total del pasajero" else "Total estimado · tiempo + distancia",
                    color = MeetColors.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = fareText,
                    color = Color.White,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center,
                )
                if (!isOpenBid) {
                    Text(
                        "El total final se valida con el tiempo y la distancia reales.",
                        color = MeetColors.textMuted,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                    )
                }
                if (farePerKmText != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Surface(
                        color = MeetColors.neonGreen.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, MeetColors.neonGreen.copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "Rendimiento: $farePerKmText",
                            color = MeetColors.neonGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            driverEarnings?.let { estimate ->
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MeetColors.neonGreen.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, MeetColors.neonGreen.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Ingreso estimado tras comisión", color = MeetColors.neonGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(
                                RideFarePresentation.formatMinor(estimate.netAfterPlatformCommissionMinor, ride.currency),
                                color = MeetColors.neonGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black,
                            )
                        }
                        Text(
                            "Comisión estimada 5% · antes de combustible y otros costos.",
                            color = MeetColors.textMuted,
                            fontSize = 9.sp,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // ── Row 3: Rating + Passenger first name + elapsed time
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = passengerFirstName,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.width(6.dp))
                if (passengerRatingValue != null) {
                    Icon(
                        Icons.Default.Star,
                        contentDescription = null,
                        tint = Color(0xFFFFD700),
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    Text(
                        text = String.format(Locale.US, "%.1f", passengerRatingValue),
                        color = Color(0xFFFFD700),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                    )
                } else {
                    Text(
                        text = "Nuevo",
                        color = MeetColors.cyberCyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                }
                if (elapsedMins > 0) {
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "· Hace $elapsedMins min",
                        color = MeetColors.textMuted,
                        fontSize = 11.sp,
                    )
                }
            }

            // ── Preferences Badges (if any)
            if (preferences.hasSpecialPreferences) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    preferences.toBadges().forEach { badge ->
                        Surface(
                            color = badge.color.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, badge.color.copy(alpha = 0.5f)),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(badge.icon, fontSize = 11.sp)
                                Text(
                                    badge.label,
                                    color = badge.color,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // ── Row 4: Route info
            // Pickup
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MeetColors.neonGreen),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ride.pickupAddress,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (distanceToPickup != null) {
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.1f", distanceToPickup)} km en línea recta",
                            color = MeetColors.neonGreen,
                            fontSize = 11.sp,
                        )
                    }
                }
                if (RidePlaceVisualHelper.isValidCoordinate(ride.pickupLatitude, ride.pickupLongitude)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                previewPlace = Triple(
                                    "Punto de recogida",
                                    ride.pickupAddress,
                                    ride.pickupLatitude to ride.pickupLongitude,
                                )
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Default.OpenInFull,
                                contentDescription = "Vista satelital recogida",
                                tint = MeetColors.cyberCyan,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                openGoogleStreetView(context, ride.pickupLatitude, ride.pickupLongitude)
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Default.Streetview,
                                contentDescription = "Street View recogida",
                                tint = MeetColors.neonGreen,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Stops
            orderedStops.forEach { stop ->
                Spacer(modifier = Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MeetColors.warning),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stop.label,
                        color = MeetColors.warning,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Destination
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF1744)),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ride.destAddress,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (ride.estimatedDistanceKm > 0) {
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.1f", ride.estimatedDistanceKm)} km · ~${ride.estimatedDurationMin} min",
                            color = Color(0xFFFF1744),
                            fontSize = 11.sp,
                        )
                    }
                }
                if (RidePlaceVisualHelper.isValidCoordinate(ride.destLatitude, ride.destLongitude)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(
                            onClick = {
                                previewPlace = Triple(
                                    "Destino del viaje",
                                    ride.destAddress,
                                    ride.destLatitude to ride.destLongitude,
                                )
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Default.OpenInFull,
                                contentDescription = "Vista satelital destino",
                                tint = MeetColors.cyberCyan,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        IconButton(
                            onClick = {
                                openGoogleStreetView(context, ride.destLatitude, ride.destLongitude)
                            },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                Icons.Default.Streetview,
                                contentDescription = "Street View destino",
                                tint = Color(0xFFFF6E80),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // ── Row 6: actions match the selected pricing mode.
            if (isOpenBid) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onCounterOffer,
                        enabled = !isPending,
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                        border = BorderStroke(1.dp, MeetColors.cyberCyan),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        Text("CONTRAOFERTAR", color = MeetColors.cyberCyan, fontWeight = FontWeight.Black, fontSize = 11.sp)
                    }
                    Button(
                        onClick = onSelect,
                        enabled = !isPending,
                        modifier = Modifier.weight(1.3f).heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MeetColors.cyberCyan,
                            contentColor = Color.Black,
                            disabledContainerColor = MeetColors.cyberCyan.copy(alpha = 0.4f),
                            disabledContentColor = Color.Black.copy(alpha = 0.6f),
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                    ) {
                        if (isPending) {
                            CircularProgressIndicator(Modifier.size(17.dp), color = Color.Black, strokeWidth = 2.dp)
                        } else {
                            Text("ACEPTAR · $fareText", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 11.sp, maxLines = 2)
                        }
                    }
                }
            } else {
                Button(
                    onClick = onSelect,
                    enabled = !isPending,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MeetColors.cyberCyan,
                        contentColor = Color.Black,
                        disabledContainerColor = MeetColors.cyberCyan.copy(alpha = 0.4f),
                        disabledContentColor = Color.Black.copy(alpha = 0.6f),
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 14.dp),
                ) {
                    if (isPending) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("CONFIRMANDO…", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 14.sp)
                    } else {
                        Text("ACEPTAR SERVICIO · $fareText ESTIMADOS", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 13.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onReject,
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, Color(0xFFFF5252)),
            ) {
                Text(
                    "RECHAZAR OFERTA · AVISAR AL PASAJERO",
                    color = Color(0xFFFF5252),
                    fontWeight = FontWeight.Bold,
                )
            }

            // ── Stale indicator
            if (elapsedMins > 5) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Solicitud hace $elapsedMins min — el pasajero podría haber encontrado otro conductor",
                    color = MeetColors.warning.copy(alpha = 0.7f),
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    previewPlace?.let { (label, address, coords) ->
        RidePlaceVisualPreviewDialog(
            title = label,
            address = address,
            latitude = coords.first,
            longitude = coords.second,
            accentColor = if (label.contains("recogida", ignoreCase = true)) MeetColors.neonGreen else MeetColors.cyberCyan,
            onDismiss = { previewPlace = null },
        )
    }
}
