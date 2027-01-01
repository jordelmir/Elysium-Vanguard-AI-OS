package com.elysium369.meet.ride.driver.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.elysium369.meet.ride.driver.DriverLocationSample
import com.elysium369.meet.ride.driver.DriverTripIntent
import com.elysium369.meet.ride.driver.DriverTripUiState
import com.elysium369.meet.ride.driver.NavigationCameraMode
import com.elysium369.meet.ride.domain.RideLifecycleGuide
import com.elysium369.meet.ride.domain.RideLifecycleTimelineState
import com.elysium369.meet.ride.map.RideGeoPoint
import com.elysium369.meet.ride.map.RideMapStateFactory
import com.elysium369.meet.ui.screens.RideMapPanel
import com.elysium369.meet.ui.theme.MeetColors

@Composable
fun DriverActiveTripCockpit(
    state: DriverTripUiState,
    onIntent: (DriverTripIntent) -> Unit,
    onOpenMessages: () -> Unit,
    timeline: RideLifecycleTimelineState = RideLifecycleTimelineState(requestId = state.rideId),
    modifier: Modifier = Modifier,
) {
    val driverGeoPoint = remember(state.driverLocation) {
        state.driverLocation?.toGeoPoint()
    }

    val mapState = remember(
        state.pickup,
        state.destination,
        state.stops,
        driverGeoPoint,
        state.route,
    ) {
        RideMapStateFactory.create(
            passengerGps = null,
            pickup = state.pickup,
            stops = state.stops,
            destination = state.destination,
            driverGps = driverGeoPoint,
            route = state.route?.geometry,
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
    ) {
        // 1. Interactive Vanguard Map (MapLibre Engine)
        RideMapPanel(
            state = mapState,
            modifier = Modifier.fillMaxSize(),
            userLocation = driverGeoPoint,
            showRecenterButton = false, // We control camera mode explicitly
            onRecenterRequested = { onIntent(DriverTripIntent.RecenterMap) },
        )

        // 2. Top HUD: Turn-by-Turn Navigation Header
        AnimatedVisibility(
            visible = state.navigation != null,
            enter = fadeIn() + slideInVertically(),
            exit = fadeOut() + slideOutVertically(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            state.navigation?.let { guidance ->
                DriverNavigationHeader(guidance = guidance)
            }
        }

        DriverLifecycleGuideOverlay(
            state = state,
            timeline = timeline.takeIf { it.requestId == state.rideId }
                ?: RideLifecycleTimelineState(requestId = state.rideId),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = if (state.navigation != null) 76.dp else 10.dp)
                .widthIn(max = 285.dp),
        )

        // 3. User Message Toast / Banner
        state.userMessage?.let { message ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MeetColors.backgroundDark.copy(alpha = 0.95f),
                border = BorderStroke(1.dp, MeetColors.cyberCyan.copy(alpha = 0.6f)),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (state.navigation != null) 90.dp else 16.dp)
                    .padding(horizontal = 24.dp)
                    .clickable { onIntent(DriverTripIntent.DismissUserMessage) },
            ) {
                Text(
                    text = message,
                    color = MeetColors.cyberCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        // 4. Recenter Map Floating Button (Visible when user panned camera)
        if (state.cameraMode == NavigationCameraMode.USER_CONTROLLED) {
            FloatingActionButton(
                onClick = { onIntent(DriverTripIntent.RecenterMap) },
                containerColor = MeetColors.backgroundDark,
                contentColor = MeetColors.neonGreen,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.MyLocation,
                    contentDescription = "Recentrar mapa en vehículo",
                    tint = MeetColors.neonGreen,
                )
            }
        }

        // 4.1 Floating Waze Navigation Action Button
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MeetColors.backgroundDark.copy(alpha = 0.92f),
            border = BorderStroke(1.2.dp, MeetColors.cyberCyan),
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp, bottom = 80.dp)
                .clickable { onIntent(DriverTripIntent.OpenExternalNavigation) },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Icon(
                    painter = painterResource(id = com.elysium369.meet.R.drawable.ic_waze_logo),
                    contentDescription = "Navegar con Waze",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "WAZE",
                    color = MeetColors.cyberCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.sp,
                )
            }
        }

        // 5. Bottom HUD: Operational Trip Bottom Panel
        DriverTripBottomPanel(
            state = state,
            onIntent = onIntent,
            onOpenMessages = onOpenMessages,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )

        // 6. Trip Details & Settings Sheet
        if (state.activeDetailsSheet) {
            DriverTripDetailsSheet(
                state = state,
                onIntent = onIntent,
            )
        }
    }
}

@Composable
private fun DriverLifecycleGuideOverlay(
    state: DriverTripUiState,
    timeline: RideLifecycleTimelineState,
    modifier: Modifier = Modifier,
) {
    val confirmed = state.serverVersion > 0L && state.serverState.isNotBlank()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MeetColors.backgroundDark.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MeetColors.cyberCyan.copy(alpha = 0.55f)),
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("SIGUIENTE PASO", color = MeetColors.cyberCyan, fontSize = 9.sp, fontWeight = FontWeight.Black)
            Text(
                if (confirmed) RideLifecycleGuide.currentStateLabel(state.serverState)
                else "Esperando confirmación del servidor",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (confirmed) RideLifecycleGuide.nextAction(state.serverState, isDriver = true)
                else "La guía se actualizará con el próximo estado confirmado.",
                color = MeetColors.textSecondary,
                fontSize = 10.sp,
                lineHeight = 14.sp,
            )
            timeline.events.takeLast(2).asReversed().forEach { event ->
                RideLifecycleGuide.eventLabel(event)?.let { label ->
                    Text(label, color = MeetColors.neonGreen, fontSize = 9.sp)
                }
            }
            if (timeline.unavailable) {
                Text("Cronología sin conexión", color = MeetColors.warning, fontSize = 9.sp)
            }
        }
    }
}

private fun DriverLocationSample.toGeoPoint(): RideGeoPoint = RideGeoPoint(
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = accuracyMeters.toFloat(),
    capturedAtEpochMs = capturedAt.toEpochMilli(),
)
