package com.elysium369.meet.ui.components

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.content.ContextCompat
import androidx.navigation.NavController
import com.elysium369.meet.core.agent.ui.*
import com.elysium369.meet.core.agentstore.domain.OfficialAgents
import com.elysium369.meet.core.agentstore.ui.Agent3dAvatarCanvas
import com.elysium369.meet.core.audio.VoiceInteractionBus
import com.elysium369.meet.core.audio.VoiceTranscriptEvent
import com.elysium369.meet.ride.domain.RideCancellationReason
import com.elysium369.meet.ride.domain.RidePassengerPreferences
import com.elysium369.meet.ride.domain.RidePetType
import com.elysium369.meet.ride.domain.RideVehicleKind
import com.elysium369.meet.ride.domain.RideFareMode
import com.elysium369.meet.ride.domain.RideBookingAssistantAction
import com.elysium369.meet.ride.domain.RideBookingAssistantFeedback
import com.elysium369.meet.ride.domain.RideBookingAssistantParser
import com.elysium369.meet.ride.domain.RideBookingAssistantQuickActions
import com.elysium369.meet.ride.domain.RideBookingAssistantStep
import com.elysium369.meet.ride.domain.RideBookingQuickAction
import com.elysium369.meet.ride.domain.RideBookingLocationTarget
import com.elysium369.meet.ride.domain.RideGuideSpeechGate
import com.elysium369.meet.ride.domain.RideLifecycleGuide
import com.elysium369.meet.ride.domain.RideGuideVoiceRoutingPolicy
import com.elysium369.meet.ride.map.RideSavedPlacesStore
import com.elysium369.meet.ride.observability.RideObservability
import com.elysium369.meet.ui.ObdViewModel
import com.elysium369.meet.ui.navigation.MeetDestinations
import com.elysium369.meet.ui.navigation.safeNavigate
import com.elysium369.meet.ui.theme.MeetColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * ══════════════════════════════════════════════════════════════════════
 *  E L Y S I U M   L I V I N G   C O M P A N I O N   O V E R L A Y
 *  ──────────────────────────────────────────────────────────────
 *  Compañero 3D Vivo Flotante omnipresente con Inteligencia de Voz Conversacional:
 *  - Ubicación inicial: CENTRO SUPERIOR de la pantalla al iniciar la app.
 *  - Arrastrable libremente por toda la pantalla.
 *  - Flujo guiado de viaje por voz: Recogida -> Destino -> Pago -> Preferencias -> Publicación.
 *  - Cancelación de viaje por voz en cualquier estado.
 *  - Lado del chofer: Aceptación de viaje por voz (por nombre del pasajero o viaje único),
 *    y avance de estados (llegué, pasajero a bordo, completar).
 *  - Reconocimiento de Voz bidireccional (SpeechRecognizer es-CR + TTS).
 * ══════════════════════════════════════════════════════════════════════
 */
@Composable
fun ElysiumLivingCompanionOverlay(
    navController: NavController,
    obdViewModel: ObdViewModel,
    activeRoute: String?,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val coroutineScope = rememberCoroutineScope()

    val screenWidthPx = with(density) { config.screenWidthDp.dp.toPx() }
    val screenHeightPx = with(density) { config.screenHeightDp.dp.toPx() }

    // Roster of unlocked companions
    val availableCompanions = remember { OfficialAgents.ALL }
    var equippedCompanion by remember { mutableStateOf(availableCompanions.first()) } // Default: Draco Dragon

    // POSICIÓN INICIAL: Centro en la parte superior al abrir el APK
    var homeOffsetX by remember { mutableFloatStateOf((screenWidthPx / 2f) - with(density) { 40.dp.toPx() }) }
    var homeOffsetY by remember { mutableFloatStateOf(with(density) { 56.dp.toPx() }) }

    val avatarAnimX = remember { Animatable(homeOffsetX) }
    val avatarAnimY = remember { Animatable(homeOffsetY) }
    val avatarAnimScale = remember { Animatable(1.0f) }
    val avatarAnimAlpha = remember { Animatable(1.0f) }

    var highlightedTargetBounds by remember { mutableStateOf<Rect?>(null) }
    var quantumBurstOrigin by remember { mutableStateOf<Offset?>(null) }
    val burstProgress = remember { Animatable(0f) }

    val motionPort = remember(coroutineScope, density) {
        object : CompanionMotionPort {
            override val currentHomePose: CompanionHomePose
                get() = CompanionHomePose(homeOffsetX, homeOffsetY, 1.0f)

            override fun updateHomePose(pose: CompanionHomePose) {
                homeOffsetX = pose.x
                homeOffsetY = pose.y
            }

            override suspend fun teleportTo(target: Rect) {
                val avatarSize = with(density) { 80.dp.toPx() }
                val origin = Offset(
                    avatarAnimX.value + avatarSize / 2f,
                    avatarAnimY.value + avatarSize / 2f
                )
                // 1. Quantum Burst en la posición de origen
                quantumBurstOrigin = origin
                burstProgress.snapTo(0f)
                coroutineScope.launch { burstProgress.animateTo(1f, tween(250)) }

                // 2. Encogimiento y desvanecimiento
                avatarAnimScale.animateTo(0.18f, tween(180, easing = FastOutLinearInEasing))
                avatarAnimAlpha.animateTo(0.0f, tween(80))

                // 3. Teletransportación instantánea al botón destino
                val targetCenter = Offset(target.center.x, target.center.y)
                avatarAnimX.snapTo(targetCenter.x - avatarSize / 2f)
                avatarAnimY.snapTo(targetCenter.y - avatarSize / 2f)
                highlightedTargetBounds = target

                // 4. Reaparición condensada sobre el botón
                quantumBurstOrigin = targetCenter
                burstProgress.snapTo(0f)
                coroutineScope.launch { burstProgress.animateTo(1f, tween(250)) }
                avatarAnimAlpha.animateTo(1.0f, tween(80))
                avatarAnimScale.animateTo(
                    0.38f,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                )
            }

            override suspend fun tapPulse() {
                avatarAnimScale.animateTo(0.28f, tween(90))
                avatarAnimScale.animateTo(0.38f, tween(90))
            }

            override suspend fun returnHome() {
                val avatarSize = with(density) { 80.dp.toPx() }
                val targetPos = Offset(
                    avatarAnimX.value + avatarSize / 2f,
                    avatarAnimY.value + avatarSize / 2f
                )
                // 1. Burst en el botón
                quantumBurstOrigin = targetPos
                burstProgress.snapTo(0f)
                coroutineScope.launch { burstProgress.animateTo(1f, tween(250)) }

                // 2. Desvanecimiento
                avatarAnimScale.animateTo(0.12f, tween(140))
                avatarAnimAlpha.animateTo(0.0f, tween(70))
                highlightedTargetBounds = null

                // 3. Snap a la posición hogar
                avatarAnimX.snapTo(homeOffsetX)
                avatarAnimY.snapTo(homeOffsetY)

                // 4. Reaparición con tamaño completo
                val homeCenter = Offset(
                    homeOffsetX + avatarSize / 2f,
                    homeOffsetY + avatarSize / 2f
                )
                quantumBurstOrigin = homeCenter
                burstProgress.snapTo(0f)
                coroutineScope.launch { burstProgress.animateTo(1f, tween(250)) }
                avatarAnimAlpha.animateTo(1.0f, tween(80))
                avatarAnimScale.animateTo(
                    1.0f,
                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                )
            }
        }
    }


    var isMenuOpen by remember { mutableStateOf(false) }
    var isVisible by remember { mutableStateOf(true) }
    val isListening by obdViewModel.isVoiceCopilotListening.collectAsState()
    var speechBubbleText by remember { mutableStateOf<String?>("¡Draco listo! Tócame para hablar.") }
    var customCommandText by remember { mutableStateOf("") }

    // Estado compartido con el formulario para que el agente no avance sin
    // una ubicación real seleccionada ni permita enviar antes del resumen.
    val bookingGuideState by obdViewModel.rideBookingAssistantState.collectAsState()
    val bookingStep = bookingGuideState.step
    val activeRideGuideTitle = when (bookingStep) {
        RideBookingAssistantStep.IDLE -> null
        RideBookingAssistantStep.ASKING_START_CONFIRMATION -> "INICIO"
        RideBookingAssistantStep.ASKING_TRAVELER,
        RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS -> "PASAJERO"
        RideBookingAssistantStep.ASKING_PICKUP,
        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> "ORIGEN"
        RideBookingAssistantStep.ASKING_DESTINATION,
        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> "DESTINO"
        RideBookingAssistantStep.ASKING_FARE_MODE,
        RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT -> "TARIFA"
        RideBookingAssistantStep.ASKING_PAYMENT -> "PAGO"
        RideBookingAssistantStep.ASKING_VEHICLE_TYPE,
        RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY,
        RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION -> "VEHÍCULO"
        RideBookingAssistantStep.ASKING_PET_TYPE,
        RideBookingAssistantStep.ASKING_CHILD_COUNT,
        RideBookingAssistantStep.ASKING_FIVE_PASSENGERS -> "PREFERENCIAS"
        RideBookingAssistantStep.CONFIRMING_REQUEST -> "REVISIÓN FINAL"
        RideBookingAssistantStep.WAITING_FOR_SERVER -> "CONFIRMACIÓN"
        RideBookingAssistantStep.WAITING_FOR_DRIVER -> "BUSCANDO CONDUCTOR"
        RideBookingAssistantStep.DRIVER_ASSIGNED -> "CONDUCTOR ASIGNADO"
        RideBookingAssistantStep.DRIVER_EN_ROUTE -> "EN CAMINO"
        RideBookingAssistantStep.DRIVER_ARRIVED -> "LLEGADA"
        RideBookingAssistantStep.PASSENGER_ONBOARD -> "ABORDAJE"
        RideBookingAssistantStep.IN_PROGRESS -> "VIAJE EN CURSO"
        RideBookingAssistantStep.COMPLETED -> "CALIFICA AL CONDUCTOR"
    }
    val activeRideGuidePrompt = when (bookingStep) {
        RideBookingAssistantStep.IDLE -> null
        RideBookingAssistantStep.ASKING_START_CONFIRMATION -> "¿Quieres pedir un viaje? Di sí para comenzar o no para cancelar."
        RideBookingAssistantStep.ASKING_TRAVELER -> "¿El viaje es para ti o para otra persona?"
        RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS -> "Completa en Viajes el nombre y el teléfono de quien viajará."
        RideBookingAssistantStep.ASKING_PICKUP -> "¿Desde dónde sales? Di GPS actual, Casa, Trabajo o una dirección."
        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> "Confirma en el mapa el punto de recogida correcto para continuar."
        RideBookingAssistantStep.ASKING_DESTINATION -> "¿A dónde vas? Di el destino o elige Casa o Trabajo."
        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> "Elige el destino correcto del mapa para continuar."
        RideBookingAssistantStep.ASKING_FARE_MODE -> "Te recomiendo Tiempo y Distancia: ₡300/km + ₡60/min, con mínimo de ₡900. También puedes proponer un precio."
        RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT -> "Indica tu precio. Debe ser igual o mayor al estimado de Tiempo y Distancia y nunca menor a ₡900."
        RideBookingAssistantStep.ASKING_PAYMENT -> "¿Pagas en efectivo o con SINPE Móvil?"
        RideBookingAssistantStep.ASKING_VEHICLE_TYPE -> "¿Prefieres automóvil o motocicleta?"
        RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY -> "Confirma una persona, sin niños ni mascotas, para continuar en motocicleta."
        RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION -> "La preferencia necesita automóvil. Confirma el cambio o modifica tus preferencias."
        RideBookingAssistantStep.ASKING_PET_TYPE -> "¿Viaja un perro, un gato o ninguna mascota?"
        RideBookingAssistantStep.ASKING_CHILD_COUNT -> "¿Cuántos niños viajarán?"
        RideBookingAssistantStep.ASKING_FIVE_PASSENGERS -> "¿Viajan cinco personas?"
        RideBookingAssistantStep.CONFIRMING_REQUEST -> if (bookingGuideState.summaryReady) {
            "Revisa el resumen. Di sí para enviar la solicitud o cancela para detenerte."
        } else {
            "Estoy validando ruta, tarifa y datos antes de mostrarte el resumen."
        }
        RideBookingAssistantStep.WAITING_FOR_SERVER -> "La solicitud espera confirmación del servidor. Te avisaré cuando se confirme."
        RideBookingAssistantStep.WAITING_FOR_DRIVER -> "El servidor confirmó tu solicitud. Ahora estamos buscando un conductor."
        RideBookingAssistantStep.DRIVER_ASSIGNED -> "Hay un conductor asignado. Revisa su perfil y los datos del vehículo."
        RideBookingAssistantStep.DRIVER_EN_ROUTE -> "El conductor va en camino. Sigue su llegada en el mapa."
        RideBookingAssistantStep.DRIVER_ARRIVED -> "El conductor llegó. Verifica su identidad y vehículo antes de compartir el PIN."
        RideBookingAssistantStep.PASSENGER_ONBOARD -> "El servidor confirmó el abordaje. El viaje puede comenzar."
        RideBookingAssistantStep.IN_PROGRESS -> "El viaje está en curso. Sigue la ruta y el progreso en el mapa."
        RideBookingAssistantStep.COMPLETED -> "El servidor confirmó el fin del viaje. Revisa el recibo y califica al conductor."
    }
    fun currentBookingStep() = obdViewModel.rideBookingAssistantState.value.step
    fun setBookingStep(
        step: RideBookingAssistantStep,
        summaryReady: Boolean = false,
        submittedAtEpochMs: Long? = null,
    ) {
        obdViewModel.setRideBookingAssistantStep(step, summaryReady, submittedAtEpochMs)
    }

    // Datos de conversación para el resumen. Las ubicaciones exactas quedan
    // en el formulario; el agente habla solo los nombres visibles.
    var pickupLocation by remember { mutableStateOf("Ubicación actual (GPS)") }
    var destinationLocation by remember { mutableStateOf("") }
    var paymentMethod by remember { mutableStateOf("CASH") }
    var petType by remember { mutableStateOf(RidePetType.NONE) }
    var kidsCount by remember { mutableIntStateOf(0) }
    var isFivePassengers by remember { mutableStateOf(false) }
    var travelerIsOther by remember { mutableStateOf(false) }
    var vehicleKind by remember { mutableStateOf(RideVehicleKind.CAR) }
    var pendingPreferenceStep by remember { mutableStateOf(RideBookingAssistantStep.ASKING_PET_TYPE) }
    var spokenFareSummary by remember { mutableStateOf("") }
    var lastAnnouncedRideStatus by remember { mutableStateOf<String?>(null) }
    var suppressedRideRecoveryId by remember { mutableStateOf<String?>(null) }

    // Datos reactivos del sistema de viajes
    val openRides by obdViewModel.openRideRequests.collectAsState(initial = emptyList())
    val activeRide by obdViewModel.activeRideRequest.collectAsState(initial = null)
    val isDriver by obdViewModel.rideDriverMode.collectAsState(initial = false)
    val pendingRatingRide by obdViewModel.pendingRatingRide.collectAsState()
    val completedRideToRate = pendingRatingRide?.takeIf { ride ->
        bookingStep == RideBookingAssistantStep.COMPLETED &&
            ride.requestId == bookingGuideState.submittedRequestId &&
            ride.serverVersion > 0L &&
            ride.serverState.equals("COMPLETED", ignoreCase = true) &&
            (if (isDriver) ride.driverRating else ride.passengerRating) == null
    }
    val savedPlacesPrincipal by obdViewModel.activePrincipal.collectAsState()
    val quickSavedPlaces = remember(context, savedPlacesPrincipal) {
        RideSavedPlacesStore(context).load(obdViewModel.currentUserId)
    }
    val quickActions = remember(
        bookingStep,
        isDriver,
        activeRide?.requestId,
        activeRide?.serverState,
        activeRide?.status,
        activeRide?.serverVersion,
        openRides,
        quickSavedPlaces,
        completedRideToRate?.requestId,
    ) {
        if (isDriver) {
            val authoritativeState = activeRide
                ?.takeIf { it.serverVersion > 0L }
                ?.let { (it.serverState?.ifBlank { it.status } ?: it.status).uppercase() }
            val actions = when {
                completedRideToRate != null -> RideBookingAssistantQuickActions.completed(
                    isDriver = true,
                    ratingAvailable = true,
                )
                authoritativeState == "ACCEPTED" -> listOf(RideBookingQuickAction("En camino", "ir en camino"))
                authoritativeState == "DRIVER_EN_ROUTE" -> listOf(RideBookingQuickAction("Ya llegué", "ya llegué"))
                authoritativeState == "ARRIVED" -> listOf(RideBookingQuickAction("Verificar PIN", "pasajero a bordo"))
                authoritativeState in setOf("PASSENGER_ONBOARD", "IN_PROGRESS") ->
                    listOf(RideBookingQuickAction("Solicitar finalizar", "completar viaje"))
                activeRide == null -> openRides.filter {
                    it.serverVersion > 0L && it.serverState == "OPEN"
                }.takeIf { it.size == 1 }?.map {
                    RideBookingQuickAction("Enviar oferta", "aceptar viaje")
                }.orEmpty()
                else -> emptyList()
            }
            if (activeRide?.serverVersion ?: 0L > 0L && authoritativeState !in setOf("COMPLETED", "CANCELLED")) {
                actions + RideBookingQuickAction("Cancelar viaje", "cancelar viaje")
            } else actions
        } else {
            val activePassengerRide = activeRide?.takeIf {
                (it.serverState?.ifBlank { it.status } ?: it.status).uppercase() !in setOf("COMPLETED", "CANCELLED", "EXPIRED")
            }
            if (activePassengerRide != null && bookingStep in setOf(RideBookingAssistantStep.IDLE, RideBookingAssistantStep.COMPLETED)) {
                buildList {
                    add(RideBookingQuickAction("Estado del viaje", "estado del viaje"))
                    if (activePassengerRide.serverVersion > 0L) add(RideBookingQuickAction("Cancelar viaje", "cancelar viaje"))
                }
            } else {
                val actions = RideBookingAssistantQuickActions.passenger(
                    step = bookingStep,
                    hasHome = quickSavedPlaces.any { it.slot == "HOME" },
                    hasWork = quickSavedPlaces.any { it.slot == "WORK" },
                    summaryReady = bookingGuideState.summaryReady,
                    offersAvailable = activeRide?.let {
                        it.serverVersion > 0L && it.serverState.equals("OFFERED", ignoreCase = true)
                    } == true,
                    ratingAvailable = completedRideToRate != null,
                )
                if (bookingStep !in setOf(RideBookingAssistantStep.IDLE, RideBookingAssistantStep.COMPLETED) &&
                    bookingStep != RideBookingAssistantStep.CONFIRMING_REQUEST &&
                    bookingStep !in setOf(
                        RideBookingAssistantStep.WAITING_FOR_SERVER,
                        RideBookingAssistantStep.WAITING_FOR_DRIVER,
                        RideBookingAssistantStep.DRIVER_ASSIGNED,
                        RideBookingAssistantStep.DRIVER_EN_ROUTE,
                        RideBookingAssistantStep.DRIVER_ARRIVED,
                        RideBookingAssistantStep.PASSENGER_ONBOARD,
                        RideBookingAssistantStep.IN_PROGRESS,
                    )
                ) actions + RideBookingQuickAction("Cancelar guía", "cancelar viaje") else actions
            }
        }
    }
    val passengerVerification by obdViewModel.passengerVerification.collectAsState(initial = null)
    val passengerActorIds = remember(passengerVerification?.passengerId, obdViewModel.currentUserId, obdViewModel.currentRideActorId) {
        setOfNotNull(
            passengerVerification?.passengerId,
            obdViewModel.currentUserId,
            obdViewModel.currentRideActorId,
        )
    }

    val principalKernel = remember(context.applicationContext) {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, CompanionPrincipalEntryPoint::class.java).principalKernel()
    }
    val latestAgentContext by rememberUpdatedState(newValue = {
        com.elysium369.meet.core.agent.context.AgentContextSnapshot(
            principalId = principalKernel.current().id,
            activeVehicleId = obdViewModel.selectedVehicle.value?.id,
            activeRideId = activeRide?.requestId,
            currentScreen = activeRoute,
            activeDtcCodes = obdViewModel.activeDtcs.value,
            isObdConnected = obdViewModel.connectionState.value == com.elysium369.meet.core.obd.ObdState.CONNECTED,
        )
    })
    val orchestrator = remember(principalKernel) {
        EvairInteractionOrchestrator(contextProvider = object : com.elysium369.meet.core.agent.context.AgentContextProvider {
            override fun currentSnapshot() = latestAgentContext()
        })
    }

    // Text to speech instance
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    val rideGuideSpeechGate = remember { RideGuideSpeechGate() }
    var completedRideGuideUtterance by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("es", "CR")
            }
        }
        onDispose {
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Exception) {}
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            obdViewModel.toggleVoiceCopilot(true)
        } else {
            speechBubbleText = "Permiso de micrófono no otorgado."
        }
    }

    fun startVoiceInput(force: Boolean = false) {
        if (force) {
            try {
                tts?.stop()
            } catch (_: Exception) {}
            rideGuideSpeechGate.cancel()
            completedRideGuideUtterance = null
        } else if (tts?.isSpeaking == true) {
            val completedUtterance = rideGuideSpeechGate.requestResumeAfterCurrentUtterance()
            if (completedUtterance != null) completedRideGuideUtterance = completedUtterance
            speechBubbleText = "Termino de hablar y luego te escucho."
            return
        }
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        obdViewModel.toggleVoiceCopilot(true)
    }

    fun stopVoiceInput() {
        rideGuideSpeechGate.cancel()
        completedRideGuideUtterance = null
        obdViewModel.toggleVoiceCopilot(false)
    }

    fun speakRideGuideText(
        text: String,
        utteranceLabel: String,
        resumeListening: Boolean = obdViewModel.isVoiceCopilotListening.value,
    ) {
        stopVoiceInput()
        val utteranceId = rideGuideSpeechGate.beginUtterance(utteranceLabel, resumeListening)
        val speechEngine = tts
        if (speechEngine == null) {
            if (rideGuideSpeechGate.onUtteranceDone(utteranceId)) {
                completedRideGuideUtterance = utteranceId
            }
            return
        }

        // Safety timeout: si TTS no reporta onDone en 5s, liberar el gate automáticamente
        coroutineScope.launch {
            delay(5000)
            if (rideGuideSpeechGate.onUtteranceDone(utteranceId)) {
                completedRideGuideUtterance = utteranceId
            }
        }

        val status = speechEngine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (status == TextToSpeech.ERROR && rideGuideSpeechGate.onUtteranceDone(utteranceId)) {
            completedRideGuideUtterance = utteranceId
        }
    }

    DisposableEffect(tts) {
        val mainHandler = Handler(Looper.getMainLooper())
        val speechEngine = tts
        speechEngine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) = Unit

            override fun onDone(utteranceId: String) {
                if (rideGuideSpeechGate.onUtteranceDone(utteranceId)) {
                    mainHandler.post { completedRideGuideUtterance = utteranceId }
                }
            }

            @Deprecated("Deprecated by the Android TextToSpeech API")
            override fun onError(utteranceId: String) {
                if (rideGuideSpeechGate.onUtteranceDone(utteranceId)) {
                    mainHandler.post { completedRideGuideUtterance = utteranceId }
                }
            }
        })
        onDispose {
            speechEngine?.setOnUtteranceProgressListener(null)
            mainHandler.removeCallbacksAndMessages(null)
        }
    }

    LaunchedEffect(completedRideGuideUtterance) {
        val utteranceId = completedRideGuideUtterance ?: return@LaunchedEffect
        delay(650)
        if (rideGuideSpeechGate.consumeResume(utteranceId)) startVoiceInput()
        if (completedRideGuideUtterance == utteranceId) completedRideGuideUtterance = null
    }

    // Motor de ejecución de intenciones por voz
    fun executeCompanionCommand(rawText: String, source: String = "voice") {
        val commandSource = source.takeIf { it in setOf("voice", "manual", "quick_action", "automation") } ?: "voice"
        RideObservability.event("booking_command_received", detail = commandSource)
        val query = rawText.lowercase().trim()
        val persona = equippedCompanion.avatarVisualType

        // ── 1. CANCELACIÓN DE VIAJE (PASAJERO Y CHOFER) ──
        if (query.contains("cancelar viaje") || query.contains("cancelar el viaje") ||
            query.contains("anular viaje") || query.contains("ya no quiero el viaje") ||
            query.contains("cancelar solicitud")
        ) {
            if (bookingStep in setOf(
                    RideBookingAssistantStep.ASKING_START_CONFIRMATION,
                    RideBookingAssistantStep.ASKING_TRAVELER,
                    RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS,
                    RideBookingAssistantStep.ASKING_PICKUP,
                    RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION,
                    RideBookingAssistantStep.ASKING_DESTINATION,
                    RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION,
                    RideBookingAssistantStep.ASKING_FARE_MODE,
                    RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT,
                    RideBookingAssistantStep.ASKING_PAYMENT,
                    RideBookingAssistantStep.ASKING_VEHICLE_TYPE,
                    RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY,
                    RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION,
                    RideBookingAssistantStep.ASKING_PET_TYPE,
                    RideBookingAssistantStep.ASKING_CHILD_COUNT,
                    RideBookingAssistantStep.ASKING_FIVE_PASSENGERS,
                    RideBookingAssistantStep.CONFIRMING_REQUEST,
                )
            ) {
                suppressedRideRecoveryId = activeRide?.requestId
                setBookingStep(RideBookingAssistantStep.IDLE)
                val resp = "Detuve la guía. No envié la solicitud."
                speechBubbleText = "❌ Solicitud no enviada."
                speakRideGuideText(resp, "cancel_booking")
                return
            }
            if (bookingStep == RideBookingAssistantStep.WAITING_FOR_SERVER && activeRide == null) {
                val resp = "La solicitud todavía no aparece en Viajes; no puedo confirmar ni cancelar un viaje aún. Revisa la conexión y el estado de la solicitud."
                speechBubbleText = "⏳ Esperando estado de la solicitud."
                speakRideGuideText(resp, "cancel_pending_request")
                return
            }
            val ride = activeRide
            if (ride != null) {
                val reason = if (isDriver) RideCancellationReason.PASSENGER_NO_SHOW else RideCancellationReason.CHANGE_OF_PLANS
                obdViewModel.cancelRide(
                    requestId = ride.requestId,
                    reason = reason,
                    detail = "Cancelado por orden de voz del usuario",
                    actorRole = if (isDriver) "DRIVER" else "PASSENGER"
                )
                val resp = "Estoy solicitando la cancelación. Aún no está confirmada; te avisaré cuando el servidor actualice el viaje."
                speechBubbleText = "⏳ Cancelación pendiente de confirmación."
                speakRideGuideText(resp, "cancel_active")
                return
            } else {
                val resp = "No hay un viaje activo seleccionado para cancelar."
                speechBubbleText = resp
                speakRideGuideText(resp, "no_active_ride")
                return
            }
        }

        // ── 2. LADO DEL CHOFER: ACEPTAR VIAJE POR VOZ (CON NOMBRE O ÚNICO) Y AVANCE ──
        if (isDriver || query.contains("modo chofer") || query.contains("soy chofer")) {
            if (query.contains("aceptar")) {
                // Caso A: Aceptar viaje con nombre específico
                val nameQuery = when {
                    query.contains("aceptar viaje de ") -> query.substringAfter("aceptar viaje de ").trim()
                    query.contains("aceptar el viaje de ") -> query.substringAfter("aceptar el viaje de ").trim()
                    query.contains("aceptar a ") -> query.substringAfter("aceptar a ").trim()
                    else -> null
                }

                if (nameQuery != null && nameQuery.isNotBlank()) {
                    val targetRide = openRides.find {
                        it.passengerName.lowercase().contains(nameQuery.lowercase())
                    }
                    if (targetRide != null) {
                        obdViewModel.makeRideOffer(
                            requestId = targetRide.requestId,
                            counterPrice = targetRide.priceOffer,
                            currency = targetRide.currency,
                            estArrivalMin = 8,
                            message = "Oferta solicitada por voz"
                        )
                        val resp = "Solicité enviar tu oferta a ${targetRide.passengerName}. Espera la confirmación y la aceptación del pasajero."
                        speechBubbleText = "Oferta pendiente de confirmación."
                        speakRideGuideText(resp, "driver_accept_name")
                        return
                    } else {
                        val resp = "No encontré solicitudes de $nameQuery. Solicitudes activas: ${openRides.joinToString { it.passengerName }}."
                        speechBubbleText = resp
                        speakRideGuideText(resp, "driver_not_found")
                        return
                    }
                }

                // Caso B: Aceptar viaje si hay 1 solo
                if (openRides.size == 1) {
                    val singleRide = openRides.first()
                    obdViewModel.makeRideOffer(
                        requestId = singleRide.requestId,
                        counterPrice = singleRide.priceOffer,
                        currency = singleRide.currency,
                        estArrivalMin = 8,
                        message = "Oferta solicitada por voz"
                    )
                    val resp = "Solicité enviar tu oferta a ${singleRide.passengerName}. El pasajero debe aceptarla."
                    speechBubbleText = "Oferta pendiente de confirmación."
                    speakRideGuideText(resp, "driver_accept_single")
                    return
                } else if (openRides.size > 1) {
                    val names = openRides.take(3).joinToString(", ") { it.passengerName }
                    val resp = "Hay ${openRides.size} viajes disponibles: $names. Di: 'Aceptar viaje de' y el nombre del pasajero."
                    speechBubbleText = "Hay ${openRides.size} viajes. Di el nombre."
                    speakRideGuideText(resp, "driver_multi_rides")
                    return
                } else {
                    val resp = "No hay solicitudes de viaje abiertas en este momento."
                    speechBubbleText = resp
                    speakRideGuideText(resp, "driver_no_rides")
                    return
                }
            }

            // Comandos de avance de estado para chofer
            if (query.contains("en camino") || query.contains("iniciar ruta")) {
                val ride = activeRide
                if (ride != null && ride.serverVersion > 0L && ride.serverState == "ACCEPTED") {
                    obdViewModel.updateRideStatus(ride.requestId, "DRIVER_EN_ROUTE")
                    val resp = "Solicité marcar la salida hacia la recogida. Espero la confirmación del servidor."
                    speechBubbleText = "Salida pendiente de confirmación."
                    speakRideGuideText(resp, "driver_en_route")
                    return
                }
            }
            if (query.contains("llegué") || query.contains("ya llegue") || query.contains("estoy en el punto")) {
                val ride = activeRide
                if (ride != null && ride.serverVersion > 0L && ride.serverState == "DRIVER_EN_ROUTE") {
                    obdViewModel.updateRideStatus(ride.requestId, "ARRIVED")
                    val resp = "Solicité el siguiente paso del viaje. Espera la confirmación del servidor antes de anunciar tu llegada."
                    speechBubbleText = "Llegada pendiente de confirmación."
                    speakRideGuideText(resp, "driver_arrived")
                    return
                }
            }
            if (query.contains("pasajero a bordo") || query.contains("iniciar viaje") || query.contains("comenzar viaje")) {
                val ride = activeRide
                if (ride != null && ride.serverVersion > 0L && ride.serverState == "ARRIVED") {
                    navController.navigate(com.elysium369.meet.ui.navigation.MeetDestinations.RIDE_HOME)
                    val resp = "Ingresa el PIN del pasajero en Viajes para verificar el abordaje. El viaje todavía no se ha iniciado."
                    speechBubbleText = "Verifica el PIN en Viajes."
                    speakRideGuideText(resp, "driver_in_progress")
                    return
                }
            }
            if (query.contains("completar viaje") || query.contains("terminar viaje") || query.contains("finalizar viaje")) {
                val ride = activeRide
                if (ride != null && ride.serverVersion > 0L && ride.serverState in setOf("PASSENGER_ONBOARD", "IN_PROGRESS")) {
                    obdViewModel.updateRideStatus(ride.requestId, "COMPLETED")
                    val resp = "Solicité finalizar el viaje. Espera la confirmación del servidor."
                    speechBubbleText = "Finalización pendiente de confirmación."
                    speakRideGuideText(resp, "driver_completed")
                    return
                }
            }
        }

        // ── 3. FLUJO GUIADO PASAJERO: cada respuesta debe quedar aplicada ──
        val isRideIntent = query.contains("viaje") || query.contains("viajes") || query.contains("ride") ||
            query.contains("carrera") || query.contains("transporte") || query.contains("uber") ||
            query.contains("llevarme") || query.contains("pedir")
        val isNextStepQuestion = listOf("que sigue", "siguiente paso", "que hago ahora", "y ahora").any(query::contains)
        val normalizedCommand = RideBookingAssistantParser.normalize(rawText)
        val isRideStartCommand = listOf(
            "pedir viaje", "pedirme un viaje", "quiero pedir un viaje", "quiero un viaje",
            "solicitar un viaje", "quiero solicitar viaje",
        ).any(normalizedCommand::contains)

        if (
            isRideStartCommand && bookingStep !in setOf(
                RideBookingAssistantStep.IDLE,
                RideBookingAssistantStep.COMPLETED,
                RideBookingAssistantStep.ASKING_START_CONFIRMATION,
            )
        ) {
            RideObservability.event(
                "booking_start_intent_while_active",
                outcome = "REJECTED",
                detail = bookingStep.name.lowercase(),
            )
            val prompt = when (bookingStep) {
                RideBookingAssistantStep.ASKING_PICKUP,
                RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> "La guía ya está en el origen. Di GPS actual, Casa, Trabajo o indica la dirección de recogida."
                RideBookingAssistantStep.ASKING_DESTINATION,
                RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> "La guía ya está en el destino. Dime el lugar al que quieres llegar o elige un resultado del mapa."
                RideBookingAssistantStep.ASKING_TRAVELER -> "La guía ya está en el paso del pasajero. Dime si viajas tú o alguien más."
                RideBookingAssistantStep.CONFIRMING_REQUEST -> "La guía muestra el resumen. Revísalo y confirma o cancela desde el agente."
                else -> "La guía de viaje ya está en curso. Responde el paso que aparece en pantalla o di cancelar viaje."
            }
            speechBubbleText = prompt
            speakRideGuideText(prompt, "ride_flow_active")
            return
        }

        if (
            bookingStep == RideBookingAssistantStep.COMPLETED &&
            (query.contains("calificar") || query.contains("puntuar"))
        ) {
            val rideToRate = completedRideToRate
            if (rideToRate == null) {
                val prompt = "No hay una calificación pendiente confirmada para este viaje. Revisa Viajes; solo puedo abrirla después del cierre autorizado por el servidor."
                speechBubbleText = "No hay calificación pendiente."
                speakRideGuideText(prompt, "ride_rating_not_available")
                return
            }

            obdViewModel.promptRideRating(rideToRate)
            navController.safeNavigate(MeetDestinations.RIDE_HOME)
            val prompt = if (isDriver) {
                "Abrí la calificación del pasajero. Elige de una a cinco estrellas; el comentario es opcional. Se guardará solo cuando el servidor la confirme."
            } else {
                "Abrí la calificación del conductor. Elige de una a cinco estrellas; el comentario es opcional. Se guardará solo cuando el servidor la confirme."
            }
            speechBubbleText = if (isDriver) "⭐ Califica al pasajero." else "⭐ Califica al conductor."
            speakRideGuideText(prompt, "open_authoritative_ride_rating")
            return
        }

        if (bookingStep == RideBookingAssistantStep.COMPLETED && isRideIntent && !isDriver) {
            setBookingStep(RideBookingAssistantStep.ASKING_START_CONFIRMATION)
            val prompt = "¿Quieres iniciar una nueva solicitud de viaje? Di sí para abrir Elysium Rides o no para volver."
            speechBubbleText = "¿Pedimos otro viaje?"
            speakRideGuideText(prompt, "ask_new_ride", resumeListening = true)
            return
        }

        when (bookingStep) {
            RideBookingAssistantStep.ASKING_START_CONFIRMATION -> {
                if (RideBookingAssistantParser.isAffirmative(rawText)) {
                    pickupLocation = "Ubicación GPS actual"
                    destinationLocation = ""
                    paymentMethod = "CASH"
                    petType = RidePetType.NONE
                    kidsCount = 0
                    isFivePassengers = false
                    travelerIsOther = false
                    vehicleKind = RideVehicleKind.CAR
                    spokenFareSummary = ""
                    obdViewModel.setRideDriverMode(false)
                    navController.safeNavigate(MeetDestinations.RIDE_HOME)
                    setBookingStep(RideBookingAssistantStep.ASKING_TRAVELER)
                    val prompt = "Perfecto, ya abrí Viajes. ¿El viaje es para ti o para otra persona?"
                    speechBubbleText = "👤 ¿Quién va a viajar?"
                    speakRideGuideText(prompt, "ask_traveler", resumeListening = true)
                } else if (RideBookingAssistantParser.isNegative(rawText)) {
                    setBookingStep(RideBookingAssistantStep.IDLE)
                    val prompt = "De acuerdo. No abrí ni envié una solicitud."
                    speechBubbleText = "Solicitud no iniciada."
                    speakRideGuideText(prompt, "decline_ride_start")
                } else {
                    val prompt = "¿Quieres pedir un viaje ahora? Di sí para continuar o no para cancelar."
                    speechBubbleText = "¿Iniciamos el viaje?"
                    speakRideGuideText(prompt, "repeat_ride_start", resumeListening = true)
                }
                return
            }

            RideBookingAssistantStep.ASKING_TRAVELER -> {
                val isOther = RideBookingAssistantParser.passengerIsOther(rawText)
                if (isOther == null) {
                    val prompt = "Dime si el viaje es para ti o para otra persona."
                    speechBubbleText = "¿Para ti o para alguien más?"
                    speakRideGuideText(prompt, "repeat_traveler", resumeListening = true)
                    return
                }
                travelerIsOther = isOther
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SetPassengerIsOther(isOther),
                )
                if (isOther) {
                    setBookingStep(RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS)
                    val prompt = "Completa en pantalla el nombre y el teléfono internacional de quien viajará. Te preguntaré el origen cuando esos datos estén listos."
                    speechBubbleText = "📱 Completa los datos del pasajero."
                    speakRideGuideText(prompt, "guest_details")
                } else {
                    setBookingStep(RideBookingAssistantStep.ASKING_PICKUP)
                    val prompt = "Entendido. ¿Desde dónde salimos? Puedes decir GPS actual, Casa, Trabajo o una dirección."
                    speechBubbleText = "📍 ¿Cuál es el punto de recogida?"
                    speakRideGuideText(prompt, "ask_pickup", resumeListening = true)
                }
                return
            }

            RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS -> {
                val prompt = "Completa el nombre y el teléfono de quien viajará en la pantalla de Viajes. Avanzaré cuando ambos estén completos."
                speechBubbleText = "⏳ Espero los datos del pasajero."
                speakRideGuideText(prompt, "wait_guest_details")
                return
            }

            RideBookingAssistantStep.ASKING_PICKUP,
            RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> {
                val slot = RideBookingAssistantParser.savedPlaceSlot(rawText)
                val locationTarget = RideBookingLocationTarget.PICKUP
                if (RideBookingAssistantParser.isCurrentGps(rawText)) {
                    pickupLocation = "Ubicación GPS actual"
                    setBookingStep(RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION)
                    obdViewModel.sendRideBookingAssistantAction(RideBookingAssistantAction.UseCurrentGpsPickup)
                    return
                }
                if (slot != null) {
                    setBookingStep(RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION)
                    obdViewModel.sendRideBookingAssistantAction(
                        RideBookingAssistantAction.UseSavedPlace(locationTarget, slot),
                    )
                    return
                }
                if (bookingStep == RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION) {
                    val ordinal = RideBookingAssistantParser.selectionOrdinal(rawText)
                    if (ordinal != null || query.contains("esa") || query.contains("ese resultado")) {
                        obdViewModel.sendRideBookingAssistantAction(
                            RideBookingAssistantAction.SelectPlaceCandidate(locationTarget, ordinal, rawText),
                        )
                        return
                    }
                }
                val locationQuery = rawText.trim()
                    .replace(Regex("^(desde|en|por|recogeme en|recógeme en)\\s+", RegexOption.IGNORE_CASE), "")
                    .trim()
                if (locationQuery.length < 3) {
                    val prompt = "Dime GPS actual, Casa, Trabajo o una dirección de al menos tres letras."
                    speechBubbleText = "📍 Necesito una ubicación concreta."
                    speakRideGuideText(prompt, "repeat_pickup", resumeListening = true)
                    return
                }
                setBookingStep(RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION)
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SearchPlace(locationTarget, locationQuery),
                )
                val prompt = "Buscando $locationQuery. Elige el resultado correcto del mapa o di primera, segunda o tercera. No avanzaré hasta resolver el punto."
                speechBubbleText = "🔎 Confirma el resultado de recogida."
                speakRideGuideText(prompt, "search_pickup", resumeListening = true)
                return
            }

            RideBookingAssistantStep.ASKING_DESTINATION,
            RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> {
                val slot = RideBookingAssistantParser.savedPlaceSlot(rawText)
                val locationTarget = RideBookingLocationTarget.DESTINATION
                if (slot != null) {
                    setBookingStep(RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION)
                    obdViewModel.sendRideBookingAssistantAction(
                        RideBookingAssistantAction.UseSavedPlace(locationTarget, slot),
                    )
                    return
                }
                if (bookingStep == RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION) {
                    val ordinal = RideBookingAssistantParser.selectionOrdinal(rawText)
                    if (ordinal != null || query.contains("esa") || query.contains("ese resultado")) {
                        obdViewModel.sendRideBookingAssistantAction(
                            RideBookingAssistantAction.SelectPlaceCandidate(locationTarget, ordinal, rawText),
                        )
                        return
                    }
                }
                val destinationQuery = rawText.trim()
                    .replace(Regex("^(hacia|hasta|a|al|para)\\s+", RegexOption.IGNORE_CASE), "")
                    .trim()
                if (destinationQuery.length < 3) {
                    val prompt = "Dime un destino claro, como una dirección, lugar, Casa o Trabajo."
                    speechBubbleText = "🏁 Necesito un destino concreto."
                    speakRideGuideText(prompt, "repeat_destination", resumeListening = true)
                    return
                }
                setBookingStep(RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION)
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SearchPlace(locationTarget, destinationQuery),
                )
                val prompt = "Buscando $destinationQuery. Elige el resultado correcto del mapa o di primera, segunda o tercera."
                speechBubbleText = "🔎 Confirma el destino."
                speakRideGuideText(prompt, "search_destination", resumeListening = true)
                return
            }

            RideBookingAssistantStep.ASKING_FARE_MODE -> {
                val mode = RideBookingAssistantParser.fareMode(rawText)
                    ?: when {
                        RideBookingAssistantParser.isAffirmative(rawText) -> RideFareMode.METERED_TIME_DISTANCE
                        RideBookingAssistantParser.isNegative(rawText) -> RideFareMode.OPEN_BID
                        else -> null
                    }
                if (mode == null) {
                    val prompt = "Te recomiendo Tiempo más Distancia: verás un estimado de la ruta y el total final usa tiempo y distancia registrados. Di proponer precio si prefieres poner una oferta."
                    speechBubbleText = "💰 ¿Tarifa medida o proponer precio?"
                    speakRideGuideText(prompt, "repeat_fare_mode", resumeListening = true)
                    return
                }
                obdViewModel.sendRideBookingAssistantAction(RideBookingAssistantAction.SetFareMode(mode))
                if (mode == RideFareMode.METERED_TIME_DISTANCE) {
                    setBookingStep(RideBookingAssistantStep.ASKING_PAYMENT)
                    val prompt = "Usaremos Tiempo más Distancia. ¿Prefieres pagar en efectivo o por SINPE Móvil?"
                    speechBubbleText = "💵 ¿Efectivo o SINPE Móvil?"
                    speakRideGuideText(prompt, "ask_payment", resumeListening = true)
                } else {
                    setBookingStep(RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT)
                    val prompt = "Revisa o ajusta el monto de tu oferta en pantalla y di listo cuando quieras continuar. No voy a inventar un precio."
                    speechBubbleText = "💵 Ajusta tu oferta y di listo."
                    speakRideGuideText(prompt, "ask_fare_amount", resumeListening = true)
                }
                return
            }

            RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT -> {
                if (!RideBookingAssistantParser.isAffirmative(rawText)) {
                    val prompt = "Ajusta o revisa tu oferta en pantalla y di listo para que lea el monto."
                    speechBubbleText = "Revisa el monto de la oferta."
                    speakRideGuideText(prompt, "repeat_fare_amount", resumeListening = true)
                    return
                }
                obdViewModel.sendRideBookingAssistantAction(RideBookingAssistantAction.ConfirmCurrentFare)
                return
            }

            RideBookingAssistantStep.ASKING_PAYMENT -> {
                val payment = RideBookingAssistantParser.paymentMethod(rawText)
                if (payment == null) {
                    val prompt = "Elige una forma de pago para esta solicitud: efectivo o SINPE Móvil."
                    speechBubbleText = "💵 Di efectivo o SINPE."
                    speakRideGuideText(prompt, "repeat_payment", resumeListening = true)
                    return
                }
                paymentMethod = payment
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SetPaymentMethod(payment),
                )
                setBookingStep(RideBookingAssistantStep.ASKING_VEHICLE_TYPE)
                val prompt = "Pago por ${if (payment == "CASH") "efectivo" else "SINPE Móvil"}. ¿Quieres un automóvil o una motocicleta?"
                speechBubbleText = "🚘 ¿Automóvil o motocicleta?"
                speakRideGuideText(prompt, "ask_vehicle_kind", resumeListening = true)
                return
            }

            RideBookingAssistantStep.ASKING_VEHICLE_TYPE -> {
                val normalized = RideBookingAssistantParser.normalize(rawText)
                vehicleKind = when {
                    listOf("moto", "motocicleta").any(normalized::contains) -> RideVehicleKind.MOTORCYCLE
                    listOf("carro", "auto", "automovil", "coche", "sedan").any(normalized::contains) -> RideVehicleKind.CAR
                    else -> {
                        val prompt = "Dime automóvil o motocicleta para seleccionar el tipo de vehículo."
                        speechBubbleText = "🚘 ¿Automóvil o motocicleta?"
                        speakRideGuideText(prompt, "repeat_vehicle_kind", resumeListening = true)
                        return
                    }
                }
                if (vehicleKind == RideVehicleKind.MOTORCYCLE) {
                    setBookingStep(RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY)
                    val prompt = if (travelerIsOther) {
                        "La motocicleta admite solo a quien viaja, sin niños ni mascotas. ¿Confirmas que la persona viajará sola?"
                    } else {
                        "La motocicleta admite solo a quien viaja, sin niños ni mascotas. ¿Confirmas que viajas solo?"
                    }
                    speechBubbleText = "🛵 Confirma capacidad de motocicleta."
                    speakRideGuideText(prompt, "confirm_motorcycle_capacity", resumeListening = true)
                } else {
                    petType = RidePetType.NONE
                    kidsCount = 0
                    isFivePassengers = false
                    obdViewModel.sendRideBookingAssistantAction(
                        RideBookingAssistantAction.SetPreferences(RidePassengerPreferences(vehicleKind = RideVehicleKind.CAR)),
                    )
                    setBookingStep(RideBookingAssistantStep.ASKING_PET_TYPE)
                    val prompt = "¿Llevas una mascota? Dime perro, gato o ninguna."
                    speechBubbleText = "🐾 ¿Mascota: perro, gato o ninguna?"
                    speakRideGuideText(prompt, "ask_pet", resumeListening = true)
                }
                return
            }

            RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY -> {
                if (RideBookingAssistantParser.isAffirmative(rawText)) {
                    vehicleKind = RideVehicleKind.MOTORCYCLE
                    petType = RidePetType.NONE
                    kidsCount = 0
                    isFivePassengers = false
                    obdViewModel.sendRideBookingAssistantAction(
                        RideBookingAssistantAction.SetPreferences(
                            RidePassengerPreferences(vehicleKind = RideVehicleKind.MOTORCYCLE),
                        ),
                    )
                    setBookingStep(RideBookingAssistantStep.CONFIRMING_REQUEST)
                    speechBubbleText = "Validando ruta y solicitud para revisar el resumen."
                    return
                }
                if (RideBookingAssistantParser.isNegative(rawText)) {
                    setBookingStep(RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION)
                    val prompt = "Entonces la motocicleta no cumple la capacidad. ¿Cambio a automóvil?"
                    speechBubbleText = "🚘 ¿Prefieres un automóvil?"
                    speakRideGuideText(prompt, "ask_switch_to_car", resumeListening = true)
                } else {
                    val prompt = "Confirma que viajarás solo sin niños ni mascotas, o dime que cambiemos a automóvil."
                    speechBubbleText = "Confirma motocicleta o cambia a automóvil."
                    speakRideGuideText(prompt, "repeat_motorcycle_capacity", resumeListening = true)
                }
                return
            }

            RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION -> {
                if (RideBookingAssistantParser.isAffirmative(rawText)) {
                    vehicleKind = RideVehicleKind.CAR
                    obdViewModel.sendRideBookingAssistantAction(
                        RideBookingAssistantAction.SetPreferences(RidePassengerPreferences(vehicleKind = RideVehicleKind.CAR)),
                    )
                    setBookingStep(pendingPreferenceStep)
                    val prompt = when (pendingPreferenceStep) {
                        RideBookingAssistantStep.ASKING_PET_TYPE -> "¿Llevas una mascota? Dime perro, gato o ninguna."
                        RideBookingAssistantStep.ASKING_CHILD_COUNT -> "¿Cuántos niños viajan? Dime de cero a cuatro."
                        else -> "¿Viajan cinco personas? Di sí o no."
                    }
                    speechBubbleText = prompt
                    speakRideGuideText(prompt, "continue_car_preferences", resumeListening = true)
                } else {
                    setBookingStep(RideBookingAssistantStep.ASKING_VEHICLE_TYPE)
                    val prompt = "De acuerdo. Elige automóvil o motocicleta compatible con quienes viajarán."
                    speechBubbleText = "Elige vehículo compatible."
                    speakRideGuideText(prompt, "repeat_vehicle_kind", resumeListening = true)
                }
                return
            }

            RideBookingAssistantStep.ASKING_PET_TYPE -> {
                val pet = RideBookingAssistantParser.petType(rawText)
                if (pet == null) {
                    val prompt = "Dime si es perro, gato o ninguna mascota."
                    speechBubbleText = "🐾 Perro, gato o ninguna."
                    speakRideGuideText(prompt, "repeat_pet", resumeListening = true)
                    return
                }
                petType = pet
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SetPreferences(
                        RidePassengerPreferences(pet = petType, vehicleKind = RideVehicleKind.CAR),
                    ),
                )
                setBookingStep(RideBookingAssistantStep.ASKING_CHILD_COUNT)
                val prompt = "¿Cuántos niños viajan? Dime de cero a cuatro."
                speechBubbleText = "👶 ¿Cuántos niños?"
                speakRideGuideText(prompt, "ask_children", resumeListening = true)
                return
            }

            RideBookingAssistantStep.ASKING_CHILD_COUNT -> {
                val count = RideBookingAssistantParser.childCount(rawText)
                if (count == null) {
                    val prompt = "Necesito la cantidad exacta de niños, de uno a cuatro."
                    speechBubbleText = "👶 Indica cuántos niños."
                    speakRideGuideText(prompt, "repeat_children", resumeListening = true)
                    return
                }
                kidsCount = count
                if (count > 0 && vehicleKind == RideVehicleKind.MOTORCYCLE) {
                    pendingPreferenceStep = RideBookingAssistantStep.ASKING_CHILD_COUNT
                    setBookingStep(RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION)
                    val prompt = "Una motocicleta no admite niños. ¿Cambio a automóvil para continuar?"
                    speechBubbleText = "🚘 Se requiere automóvil para esta preferencia."
                    speakRideGuideText(prompt, "motorcycle_child_conflict", resumeListening = true)
                    return
                }
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SetPreferences(
                        RidePassengerPreferences(
                            pet = petType,
                            kidsCount = kidsCount,
                            vehicleKind = RideVehicleKind.CAR,
                        ),
                    ),
                )
                setBookingStep(RideBookingAssistantStep.ASKING_FIVE_PASSENGERS)
                val prompt = "¿Son cinco pasajeros en total? Di sí o no."
                speechBubbleText = "👥 ¿Son cinco pasajeros?"
                speakRideGuideText(prompt, "ask_five_passengers", resumeListening = true)
                return
            }

            RideBookingAssistantStep.ASKING_FIVE_PASSENGERS -> {
                val five = RideBookingAssistantParser.fivePassengers(rawText)
                if (five == null) {
                    val prompt = "¿Viajan cinco personas o cuatro o menos?"
                    speechBubbleText = "👥 Cinco personas, sí o no."
                    speakRideGuideText(prompt, "repeat_five_passengers", resumeListening = true)
                    return
                }
                isFivePassengers = five
                if (five && vehicleKind == RideVehicleKind.MOTORCYCLE) {
                    pendingPreferenceStep = RideBookingAssistantStep.ASKING_FIVE_PASSENGERS
                    setBookingStep(RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION)
                    val prompt = "Cinco pasajeros requieren automóvil. ¿Cambio el tipo de vehículo a automóvil?"
                    speechBubbleText = "🚘 Cinco pasajeros requieren automóvil."
                    speakRideGuideText(prompt, "motorcycle_capacity_conflict", resumeListening = true)
                    return
                }
                obdViewModel.sendRideBookingAssistantAction(
                    RideBookingAssistantAction.SetPreferences(
                        RidePassengerPreferences(
                            pet = petType,
                            kidsCount = kidsCount,
                            fivePassengers = isFivePassengers,
                            vehicleKind = RideVehicleKind.CAR,
                        ),
                    ),
                )
                setBookingStep(RideBookingAssistantStep.CONFIRMING_REQUEST)
                speechBubbleText = "Validando ruta, tarifa y datos para leer el resumen."
                speakRideGuideText("Listo. Estoy comprobando la ruta y los datos antes de pedir tu confirmación.", "prepare_ride_summary")
                return
            }

            RideBookingAssistantStep.CONFIRMING_REQUEST -> {
                if (RideBookingAssistantParser.isCurrentGps(rawText)) {
                    setBookingStep(RideBookingAssistantStep.CONFIRMING_REQUEST, summaryReady = false)
                    obdViewModel.sendRideBookingAssistantAction(RideBookingAssistantAction.UseCurrentGpsPickup)
                    val prompt = "Actualizaré tu recogida GPS y volveré a validar la ruta. Cuando termine, dime revisar resumen para confirmar los datos nuevos."
                    speechBubbleText = "📍 Actualizando la recogida GPS."
                    speakRideGuideText(prompt, "refresh_gps_before_submission")
                    return
                }
                if (RideBookingAssistantParser.isAffirmative(rawText)) {
                    if (!bookingGuideState.summaryReady) {
                        val prompt = "Todavía falta validar un dato o calcular la ruta. Completa lo indicado y te leeré de nuevo el resumen."
                        speechBubbleText = "⏳ Aún no puedo enviar la solicitud."
                        speakRideGuideText(prompt, "ride_summary_not_ready")
                        return
                    }
                    obdViewModel.sendRideBookingAssistantAction(RideBookingAssistantAction.SubmitRequest)
                    return
                }
                if (RideBookingAssistantParser.isNegative(rawText)) {
                    suppressedRideRecoveryId = activeRide?.requestId
                    setBookingStep(RideBookingAssistantStep.IDLE)
                    val prompt = "No envié la solicitud. Puedes cambiar los datos y pedirme el viaje cuando quieras."
                    speechBubbleText = "❌ Solicitud no enviada."
                    speakRideGuideText(prompt, "cancel_ride_summary")
                    return
                }
                if (query.contains("resumen") || query.contains("repite")) {
                    if (!bookingGuideState.summaryReady) {
                        obdViewModel.sendRideBookingAssistantAction(RideBookingAssistantAction.BuildRequestSummary)
                        val prompt = "Volveré a revisar origen, destino, ruta y tarifa con los datos actualizados."
                        speechBubbleText = "📋 Revisando el resumen actualizado."
                        speakRideGuideText(prompt, "rebuild_ride_summary")
                        return
                    }
                    val prompt = spokenFareSummary.ifBlank { "Revisemos los datos del viaje en pantalla antes de confirmar." }
                    speechBubbleText = "📋 Resumen de la solicitud."
                    speakRideGuideText(prompt, "repeat_ride_summary", resumeListening = true)
                    return
                }
                val prompt = "Di sí para enviar esta solicitud o cancelar para no publicarla."
                speechBubbleText = "¿Confirmas enviar la solicitud?"
                speakRideGuideText(prompt, "repeat_ride_confirmation", resumeListening = true)
                return
            }

            RideBookingAssistantStep.WAITING_FOR_SERVER,
            RideBookingAssistantStep.WAITING_FOR_DRIVER,
            RideBookingAssistantStep.DRIVER_ASSIGNED,
            RideBookingAssistantStep.DRIVER_EN_ROUTE,
            RideBookingAssistantStep.DRIVER_ARRIVED,
            RideBookingAssistantStep.PASSENGER_ONBOARD,
            RideBookingAssistantStep.IN_PROGRESS,
            RideBookingAssistantStep.COMPLETED -> {
                if (isNextStepQuestion || isRideIntent || query.contains("estado del viaje") ||
                    query.contains("revisar ofertas") || query.contains("ver ofertas")
                ) {
                    if (!isDriver && (query.contains("revisar ofertas") || query.contains("ver ofertas"))) {
                        navController.safeNavigate(MeetDestinations.RIDE_HOME)
                    }
                    val prompt = when (bookingStep) {
                        RideBookingAssistantStep.WAITING_FOR_SERVER -> "Tu solicitud está pendiente de confirmación del servidor. Te avisaré cuando se proyecte un estado autorizado."
                        RideBookingAssistantStep.WAITING_FOR_DRIVER -> if (
                            activeRide?.let {
                                it.serverVersion > 0L && it.serverState.equals("OFFERED", ignoreCase = true)
                            } == true
                        ) {
                            "El servidor confirmó que hay ofertas para tu solicitud. Abre Viajes para comparar el precio y los datos antes de aceptar una."
                        } else {
                            "La solicitud está confirmada y buscando conductor. Espera una asignación confirmada; puedes revisar el estado en Viajes."
                        }
                        RideBookingAssistantStep.DRIVER_ASSIGNED -> "Hay un conductor asignado. Revisa su perfil y los datos del vehículo en la pantalla de Viajes."
                        RideBookingAssistantStep.DRIVER_EN_ROUTE -> "El conductor figura en camino. Espera en el punto de recogida y sigue el seguimiento en pantalla."
                        RideBookingAssistantStep.DRIVER_ARRIVED -> "El conductor reportó llegada. Confirma que conductor y vehículo coincidan antes de compartir el PIN de abordaje."
                        RideBookingAssistantStep.PASSENGER_ONBOARD -> "El abordaje quedó confirmado por el servidor. Espera a que el conductor inicie el viaje."
                        RideBookingAssistantStep.IN_PROGRESS -> "El viaje está en curso según el servidor. Sigue el mapa y pide al conductor finalizar al llegar."
                        RideBookingAssistantStep.COMPLETED -> "El servidor confirmó el viaje finalizado. Revisa el total registrado y califica al conductor si la pantalla lo solicita."
                        else -> "Consulta el estado del viaje en pantalla."
                    }
                    speechBubbleText = prompt
                    speakRideGuideText(prompt, "ride_next_step")
                    return
                }
            }

            RideBookingAssistantStep.IDLE -> {
                if (isRideIntent && !isDriver) {
                    setBookingStep(RideBookingAssistantStep.ASKING_START_CONFIRMATION)
                    val prompt = "Claro. ¿Quieres que abra Elysium Rides para pedir un viaje ahora? Di sí para comenzar o no para cancelar."
                    speechBubbleText = "🚗 ¿Quieres pedir un viaje?"
                    speakRideGuideText(prompt, "ask_start_ride", resumeListening = true)
                    return
                }
            }
        }

        if (bookingStep in setOf(
                RideBookingAssistantStep.ASKING_START_CONFIRMATION,
                RideBookingAssistantStep.ASKING_TRAVELER,
                RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS,
                RideBookingAssistantStep.ASKING_PICKUP,
                RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION,
                RideBookingAssistantStep.ASKING_DESTINATION,
                RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION,
                RideBookingAssistantStep.ASKING_FARE_MODE,
                RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT,
                RideBookingAssistantStep.ASKING_PAYMENT,
                RideBookingAssistantStep.ASKING_VEHICLE_TYPE,
                RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY,
                RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION,
                RideBookingAssistantStep.ASKING_PET_TYPE,
                RideBookingAssistantStep.ASKING_CHILD_COUNT,
                RideBookingAssistantStep.ASKING_FIVE_PASSENGERS,
                RideBookingAssistantStep.CONFIRMING_REQUEST,
                RideBookingAssistantStep.WAITING_FOR_SERVER,
                RideBookingAssistantStep.WAITING_FOR_DRIVER,
                RideBookingAssistantStep.DRIVER_ASSIGNED,
                RideBookingAssistantStep.DRIVER_EN_ROUTE,
                RideBookingAssistantStep.DRIVER_ARRIVED,
                RideBookingAssistantStep.PASSENGER_ONBOARD,
                RideBookingAssistantStep.IN_PROGRESS,
            ) && bookingStep != RideBookingAssistantStep.IDLE
        ) return

        // ── 4. OTROS SERVICIOS Y COMANDOS DEL ECOSISTEMA ──
        val isTow = query.contains("grua") || query.contains("grúa") || query.contains("remolque")
        val isMechanic = query.contains("mecanico") || query.contains("mecánico") || query.contains("taller")
        val isParts = query.contains("repuesto") || query.contains("tienda") || query.contains("part")
        val isPulperia = query.contains("pulperia") || query.contains("pulpería") || query.contains("abarrote") || query.contains("minisuper") || query.contains("minisúper") || query.contains("mandado")
        val isSoda = query.contains("soda") || query.contains("restaurante") || query.contains("comida") || query.contains("casado") || query.contains("almuerzo") || query.contains("desayuno")
        val isServiciosActivos = query.contains("servicios activos") || query.contains("viajes activos") || query.contains("pedidos activos") || query.contains("mis servicios")
        val isServiciosFinalizados = query.contains("servicios finalizados") || query.contains("historial") || query.contains("pedidos finalizados") || query.contains("completados")
        val isScanner = query.contains("scanner") || query.contains("escan") || query.contains("falla") || query.contains("dtc")
        val isDragon = query.contains("dragon") || query.contains("dragón") || query.contains("draco")
        val isVolt = query.contains("volt") || query.contains("aether") || query.contains("chispa") || query.contains("eléctrico")
        val isTitan = query.contains("titan") || query.contains("vanguard") || query.contains("defensa") || query.contains("escudo")

        when {
            isPulperia -> {
                val resp = "Abriendo Pulpería Express. Pide tus abarrotes con chofer repartidor de MEET a tu puerta. 🏪"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "pulperia")
                navController.safeNavigate("services_active?tab=active")
            }
            isSoda -> {
                val resp = "Abriendo Sodas y Restaurantes criollos. Casados y comida casera con entrega express. 🍳"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "soda")
                navController.safeNavigate("services_active?tab=active")
            }
            isServiciosActivos -> {
                val resp = "Abriendo el panel de Servicios y Pedidos Activos. ⚡"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "activos")
                navController.safeNavigate("services_active?tab=active")
            }
            isServiciosFinalizados -> {
                val resp = "Abriendo el historial de Servicios y Viajes Finalizados. 📜"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "finalizados")
                navController.safeNavigate("services_active?tab=completed")
            }
            isTow -> {
                val resp = "Localizando servicio de grúa de emergencia. 🚨"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "tow")
                navController.safeNavigate(MeetDestinations.TOW_TRUCK)
            }
            isMechanic -> {
                val resp = "Abriendo la red de talleres y especialistas certificados. 🔧"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "mechanic")
                navController.safeNavigate(MeetDestinations.MECHANIC_SERVICES)
            }
            isParts -> {
                val resp = "Abriendo el marketplace técnico de repuestos con compatibilidad VIN. 📦"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "parts")
                navController.safeNavigate(MeetDestinations.PARTS_STORE)
            }
            isScanner -> {
                val resp = "Iniciando escaneo de la computadora del vehículo. ⏱️"
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "scanner")
                navController.safeNavigate(MeetDestinations.SCANNER)
            }
            isDragon -> {
                availableCompanions.find { it.avatarVisualType == "DRAGON" }?.let { equippedCompanion = it }
                val resp = "¡Draco Ignis despierta! Fuego en los cilindros."
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "switch_dragon")
            }
            isVolt -> {
                availableCompanions.find { it.avatarVisualType == "VOLT_AETHER" }?.let { equippedCompanion = it }
                val resp = "¡Volt Aether listo! Batería al 100%."
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "switch_volt")
            }
            isTitan -> {
                availableCompanions.find { it.avatarVisualType == "TITAN_VANGUARD" }?.let { equippedCompanion = it }
                val resp = "¡Titan Vanguard al mando! Escudo protector activado."
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "switch_titan")
            }
            query.contains("ocultar") || query.contains("cerrar") -> {
                isVisible = false
                tts?.speak("Compañero minimizado.", TextToSpeech.QUEUE_FLUSH, null, "hide")
            }
            else -> {
                val resp = "Te escuché: “$rawText”. Prueba decir: 'Pedirme un viaje', 'Aceptar viaje', 'Cancelar viaje' o 'Grúa'."
                speechBubbleText = resp
                tts?.speak(resp, TextToSpeech.QUEUE_FLUSH, null, "general")
            }
        }
    }

    val latestExecuteCompanionCommand by rememberUpdatedState<(String, String) -> Unit>(
        newValue = { text, source -> executeCompanionCommand(text, source) },
    )
    fun submitManualCommand() {
        val command = customCommandText.trim()
        if (command.isBlank()) return
        customCommandText = ""
        isMenuOpen = false
        focusManager.clearFocus()
        keyboardController?.hide()
        latestExecuteCompanionCommand(command, "manual")
    }

    LaunchedEffect(obdViewModel) {
        obdViewModel.rideBookingAssistantFeedback.collect { feedback ->
            when (feedback) {
                RideBookingAssistantFeedback.GuestDetailsReady -> {
                    if (currentBookingStep() == RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS) {
                        setBookingStep(RideBookingAssistantStep.ASKING_PICKUP)
                        val prompt = "Listo, ya tengo los datos requeridos de quien viajará. ¿Desde dónde salimos: GPS, Casa, Trabajo o una dirección?"
                        speechBubbleText = "📍 ¿Cuál es el punto de recogida?"
                        speakRideGuideText(prompt, "ask_pickup_after_guest", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.PlaceSelected -> {
                    if (
                        feedback.target == RideBookingLocationTarget.PICKUP &&
                        currentBookingStep() == RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION
                    ) {
                        pickupLocation = feedback.address
                        setBookingStep(RideBookingAssistantStep.ASKING_DESTINATION)
                        val prompt = "Recogida confirmada en ${feedback.address}. ¿Hacia dónde quieres ir? Di un destino, Casa o Trabajo."
                        speechBubbleText = "🏁 ¿Cuál es tu destino?"
                        speakRideGuideText(prompt, "ask_destination", resumeListening = true)
                    } else if (
                        feedback.target == RideBookingLocationTarget.DESTINATION &&
                        currentBookingStep() == RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION
                    ) {
                        destinationLocation = feedback.address
                        setBookingStep(RideBookingAssistantStep.ASKING_FARE_MODE)
                        val prompt = "Destino confirmado en ${feedback.address}. Te recomiendo Tiempo más Distancia: el estimado usa la ruta vial cuando esté calculada y el total final usa el tiempo y distancia registrados. Si prefieres, puedes proponer un precio."
                        speechBubbleText = "💰 ¿Tarifa medida o precio propuesto?"
                        speakRideGuideText(prompt, "ask_fare_mode", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.SavedPlaceUnavailable -> {
                    val expectedTarget = when (currentBookingStep()) {
                        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> RideBookingLocationTarget.PICKUP
                        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> RideBookingLocationTarget.DESTINATION
                        else -> null
                    }
                    if (feedback.target == expectedTarget) {
                        val label = if (feedback.slot == "HOME") "Casa" else "Trabajo"
                        val prompt = "Todavía no tienes $label guardado. Busca la dirección completa en Viajes, selecciona el resultado real del mapa y guárdalo como $label. Luego di $label."
                        speechBubbleText = "📍 Primero configura $label."
                        speakRideGuideText(prompt, "missing_saved_place", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.PlaceOptions -> {
                    val expectedTarget = when (currentBookingStep()) {
                        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> RideBookingLocationTarget.PICKUP
                        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> RideBookingLocationTarget.DESTINATION
                        else -> null
                    }
                    if (feedback.target == expectedTarget && feedback.labels.isNotEmpty()) {
                        val labels = feedback.labels.take(3).mapIndexed { index, label -> "opción ${index + 1}: $label" }.joinToString("; ")
                        val prompt = "Encontré $labels. Di primera, segunda o tercera, o toca el resultado correcto."
                        speechBubbleText = "Elige una opción del mapa."
                        speakRideGuideText(prompt, "ride_place_options", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.PlaceSelectionUnavailable -> {
                    val expectedTarget = when (currentBookingStep()) {
                        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> RideBookingLocationTarget.PICKUP
                        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> RideBookingLocationTarget.DESTINATION
                        else -> null
                    }
                    if (feedback.target == expectedTarget) {
                        speechBubbleText = feedback.message
                        speakRideGuideText(feedback.message, "ride_place_not_resolved", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.FareAmountReady -> {
                    if (currentBookingStep() == RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT) {
                        spokenFareSummary = "Oferta propuesta por ti: ${feedback.amount}."
                        setBookingStep(RideBookingAssistantStep.ASKING_PAYMENT)
                        val prompt = "Anoté ${feedback.amount}. ¿Prefieres pagar en efectivo o por SINPE Móvil?"
                        speechBubbleText = "💵 ¿Efectivo o SINPE Móvil?"
                        speakRideGuideText(prompt, "ask_payment_after_fare", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.FareAmountUnavailable -> {
                    if (currentBookingStep() == RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT) {
                        speechBubbleText = feedback.message
                        speakRideGuideText(feedback.message, "fare_amount_unavailable", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.RequestSummaryReady -> {
                    if (currentBookingStep() == RideBookingAssistantStep.CONFIRMING_REQUEST) {
                        spokenFareSummary = feedback.message
                        setBookingStep(RideBookingAssistantStep.CONFIRMING_REQUEST, feedback.ready)
                        speechBubbleText = if (feedback.ready) "📋 Revisa el resumen. Di sí para enviar o cancelar." else "⏳ ${feedback.message}"
                        speakRideGuideText(feedback.message, "ride_request_summary", resumeListening = true)
                    }
                }
                is RideBookingAssistantFeedback.SubmissionBlocked -> {
                    if (currentBookingStep() == RideBookingAssistantStep.CONFIRMING_REQUEST || currentBookingStep() == RideBookingAssistantStep.WAITING_FOR_SERVER) {
                        setBookingStep(
                            RideBookingAssistantStep.CONFIRMING_REQUEST,
                            summaryReady = feedback.canRetryWithoutReview,
                        )
                        speechBubbleText = "⛔ ${feedback.message}"
                        speakRideGuideText(feedback.message, "ride_submission_blocked", resumeListening = true)
                    }
                }
                RideBookingAssistantFeedback.SubmissionStarted -> {
                    setBookingStep(RideBookingAssistantStep.WAITING_FOR_SERVER)
                    val prompt = "La solicitud está en confirmación con Viajes. Todavía no se considera publicada; te indicaré el próximo paso cuando llegue una proyección autorizada."
                    speechBubbleText = "⏳ Esperando confirmación del servidor."
                    speakRideGuideText(prompt, "ride_waiting_server")
                }
            }
        }
    }

    LaunchedEffect(
        bookingStep,
        activeRide?.requestId,
        activeRide?.createdAt,
        activeRide?.passengerId,
        activeRide?.serverVersion,
        activeRide?.serverState,
        activeRide?.status,
        activeRide?.syncState,
        activeRide?.assignedDriverId,
        bookingGuideState.submittedRequestId,
        passengerActorIds,
        isDriver,
        suppressedRideRecoveryId,
    ) {
        if (bookingStep != RideBookingAssistantStep.IDLE || isDriver) return@LaunchedEffect
        val ride = activeRide ?: return@LaunchedEffect
        if (
            ride.requestId == suppressedRideRecoveryId ||
            ride.passengerId !in passengerActorIds ||
            bookingGuideState.submittedRequestId == ride.requestId ||
            ride.createdAt <= 0L
        ) return@LaunchedEffect

        val recoveredStep = RideLifecycleGuide.recoverPassengerBookingStep(
            isPassengerOwner = ride.passengerId in passengerActorIds,
            serverVersion = ride.serverVersion,
            serverState = ride.serverState,
            localStatus = ride.status,
            syncState = ride.syncState,
            assignedDriverId = ride.assignedDriverId,
        ) ?: return@LaunchedEffect
        if (recoveredStep == RideBookingAssistantStep.IDLE) return@LaunchedEffect

        obdViewModel.setRideBookingAssistantStep(
            step = recoveredStep,
            submittedAtEpochMs = ride.createdAt,
            submittedRequestId = ride.requestId,
        )
        if (ride.serverVersion <= 0L) {
            val message = "Recuperé tu solicitud guardada. Sigue pendiente de confirmación del servidor; todavía no aparece como publicada."
            speechBubbleText = "⏳ Solicitud pendiente de confirmación."
            speakRideGuideText(message, "ride_recovered_pending_authority")
        }
    }

    LaunchedEffect(
        bookingStep,
        activeRide?.requestId,
        activeRide?.createdAt,
        activeRide?.passengerId,
        activeRide?.serverVersion,
        activeRide?.serverState,
        activeRide?.status,
        activeRide?.assignedDriverId,
        bookingGuideState.submittedAtEpochMs,
        bookingGuideState.submittedRequestId,
        passengerActorIds,
    ) {
        if (bookingStep !in setOf(
                RideBookingAssistantStep.WAITING_FOR_SERVER,
                RideBookingAssistantStep.WAITING_FOR_DRIVER,
                RideBookingAssistantStep.DRIVER_ASSIGNED,
                RideBookingAssistantStep.DRIVER_EN_ROUTE,
                RideBookingAssistantStep.DRIVER_ARRIVED,
                RideBookingAssistantStep.PASSENGER_ONBOARD,
                RideBookingAssistantStep.IN_PROGRESS,
                RideBookingAssistantStep.COMPLETED,
            )
        ) return@LaunchedEffect

        val ride = activeRide ?: return@LaunchedEffect
        if (
            bookingGuideState.submittedAtEpochMs <= 0L ||
            bookingGuideState.submittedRequestId.isNullOrBlank() ||
            ride.requestId != bookingGuideState.submittedRequestId ||
            ride.passengerId !in passengerActorIds
        ) return@LaunchedEffect

        if (ride.serverVersion <= 0L) {
            if (bookingStep != RideBookingAssistantStep.WAITING_FOR_SERVER) {
                setBookingStep(RideBookingAssistantStep.WAITING_FOR_SERVER)
            }
            return@LaunchedEffect
        }

        val serverState = (ride.serverState.orEmpty().ifBlank { ride.status.orEmpty() }).trim().uppercase()
        val nextStep = RideLifecycleGuide.bookingAssistantStep(serverState, ride.assignedDriverId)
            ?: return@LaunchedEffect

        val statusKey = "${ride.requestId}:$serverState"
        val changed = nextStep != bookingStep || statusKey != lastAnnouncedRideStatus
        if (!changed) return@LaunchedEffect
        lastAnnouncedRideStatus = statusKey
        setBookingStep(nextStep)

        val message = when (nextStep) {
            RideBookingAssistantStep.WAITING_FOR_DRIVER -> if (serverState == "OFFERED") {
                "El servidor confirmó que hay ofertas para tu solicitud. Revisa Viajes para comparar conductor, llegada y precio antes de aceptar."
            } else {
                "Tu solicitud quedó confirmada por el servidor y está buscando conductor. Te aviso cuando haya una asignación."
            }
            RideBookingAssistantStep.DRIVER_ASSIGNED ->
                "El servidor confirmó un conductor. Revisa su nombre, perfil y vehículo en Viajes antes de abordar."
            RideBookingAssistantStep.DRIVER_EN_ROUTE ->
                "El servidor reporta al conductor en camino. Espera en el punto de recogida y sigue el viaje en pantalla."
            RideBookingAssistantStep.DRIVER_ARRIVED ->
                "El servidor reporta que el conductor llegó. Verifica nombre y vehículo antes de compartir el PIN de abordaje."
            RideBookingAssistantStep.PASSENGER_ONBOARD ->
                "El servidor confirmó el abordaje con PIN. Espera a que el conductor inicie el viaje."
            RideBookingAssistantStep.IN_PROGRESS ->
                "El servidor confirmó el viaje en curso. Sigue el mapa y pide al conductor finalizar al llegar."
            RideBookingAssistantStep.COMPLETED ->
                "El servidor confirmó el viaje finalizado. Revisa el total final registrado y califica al conductor si la pantalla te lo solicita."
            else -> when (serverState) {
                "CANCELLED" -> "El servidor confirmó que la solicitud fue cancelada. No se completó el viaje."
                "EXPIRED" -> "La solicitud venció sin una asignación confirmada. Puedes revisar el destino y volver a solicitar."
                else -> "El viaje requiere revisión; no figura como completado. Revisa el estado en pantalla."
            }
        }
        speechBubbleText = message
        speakRideGuideText(message, "ride_authoritative_${serverState.lowercase()}")
    }

    // Suscripción al bus unificado de transcripciones de voz (VoiceInteractionBus)
    LaunchedEffect(Unit) {
        VoiceInteractionBus.default.transcripts.collect { event ->
            when (event) {
                is VoiceTranscriptEvent.Partial -> {
                    val partialText = event.text.trim()
                    if (partialText.any { it.isLetterOrDigit() }) {
                        speechBubbleText = "🗣️ \"${partialText}...\""
                        val explicitUiCommand = com.elysium369.meet.core.agent.ui.MagicUiCommandParser
                            .isCommandLike(partialText)
                        if (!RideGuideVoiceRoutingPolicy.prioritizeRideGuide(currentBookingStep(), explicitUiCommand)) {
                            orchestrator.handlePartialTranscript(event.copy(text = partialText))
                        }
                    }
                }
                is VoiceTranscriptEvent.Final -> {
                    speechBubbleText = "🗣️ \"${event.text}\""
                    val explicitUiCommand = com.elysium369.meet.core.agent.ui.MagicUiCommandParser
                        .isCommandLike(event.text)
                    if (RideGuideVoiceRoutingPolicy.prioritizeRideGuide(currentBookingStep(), explicitUiCommand)) {
                        latestExecuteCompanionCommand(event.text, "voice")
                        return@collect
                    }
                    val interactionResult = orchestrator.handleFinalTranscript(
                        event = event,
                        motion = motionPort,
                        onNavigate = { route -> navController.safeNavigate(route) }
                    )
                    when (interactionResult) {
                        is EvairInteractionResult.MagicSelectExecuted -> {
                            val msg = "✓ Seleccionado: ${interactionResult.label}"
                            speechBubbleText = msg
                            tts?.speak("Seleccionando ${interactionResult.label}", TextToSpeech.QUEUE_FLUSH, null, "magic_select")
                        }
                        is EvairInteractionResult.MagicSectionNavigated -> {
                            val msg = "✓ Sección: ${interactionResult.label}"
                            speechBubbleText = msg
                            tts?.speak("Entrando a sección ${interactionResult.label}", TextToSpeech.QUEUE_FLUSH, null, "magic_section")
                        }
                        is EvairInteractionResult.MagicAmbiguous -> {
                            val names = interactionResult.candidates.take(3).mapIndexed { index, match -> "${index + 1}: ${match.control.label}" }.joinToString(", ")
                            val msg = "Opciones: $names. Di la primera, segunda o tercera."
                            speechBubbleText = msg
                            tts?.speak("Encontré varias opciones: $names. Di la primera, segunda o tercera.", TextToSpeech.QUEUE_FLUSH, null, "magic_ambiguous")
                        }
                        is EvairInteractionResult.MagicNotFound -> {
                            val msg = "No encontré \"${interactionResult.query}\" en pantalla."
                            speechBubbleText = msg
                            tts?.speak("No encontré ese botón en pantalla", TextToSpeech.QUEUE_FLUSH, null, "magic_not_found")
                        }
                        is EvairInteractionResult.FormBound -> {
                            speechBubbleText = "✍️ ${interactionResult.text}"
                        }
                        is EvairInteractionResult.MultiSlotFormBound -> {
                            speechBubbleText = "✍️ Datos ingresados por voz"
                        }
                        is EvairInteractionResult.FormRejected -> {
                            speechBubbleText = interactionResult.message
                            tts?.speak(interactionResult.message, TextToSpeech.QUEUE_FLUSH, null, "form_rejected")
                        }
                        is EvairInteractionResult.GoalDeferred -> {
                            speechBubbleText = interactionResult.message
                            tts?.speak(interactionResult.message, TextToSpeech.QUEUE_FLUSH, null, "goal_deferred")
                        }
                        is EvairInteractionResult.Unhandled -> {
                            latestExecuteCompanionCommand(interactionResult.text, "voice")
                            if (speechBubbleText?.startsWith("Te escuché:") == true && interactionResult.unavailableMessage != null) {
                                speechBubbleText = interactionResult.unavailableMessage
                                tts?.speak(interactionResult.unavailableMessage, TextToSpeech.QUEUE_FLUSH, null, "goal_unavailable")
                            }
                        }
                    }
                }
                is VoiceTranscriptEvent.Failure -> {
                    // Silently ignore or reset status
                }
            }
        }
    }

    // Bocadillos vivos contextuales según la pantalla activa
    LaunchedEffect(activeRoute, equippedCompanion) {
        delay(1200)
        if (bookingStep == RideBookingAssistantStep.IDLE || bookingStep == RideBookingAssistantStep.COMPLETED) {
            speechBubbleText = when (activeRoute) {
                "home" -> when (equippedCompanion.avatarVisualType) {
                    "DRAGON" -> "¡El motor ruge! 🔥 Pídeme un viaje."
                    "VOLT_AETHER" -> "¡Volt Aether listo! ⚡ Batería al máximo."
                    "TITAN_VANGUARD" -> "¡Titan Vanguard activo! 🛡️ Tócame para hablar."
                    else -> "A tu lado en el camino. Tócame para hablar."
                }
                "ride_service", "rides" -> if (isDriver) {
                    if (openRides.isNotEmpty()) "¡Hay ${openRides.size} viajes! Di: Aceptar viaje" else "Modo Chofer activo. Esperando viajes."
                } else {
                    "Pídeme un viaje guiado paso a paso."
                }
                "scanner", "obd" -> "Monitoreando sensores en vivo ⏱️"
                "dtcs" -> "Escaneando fallas de motor..."
                "elysium_services" -> "¿Ocupas grúa o cerrajero? Tócame 🚨"
                "agent_store" -> "Explora inteligencias con capacidades reales. 🚀"
                else -> "A tu lado en el camino. Tócame para hablar."
            }
            delay(7000)
            if (!isListening && bookingStep == RideBookingAssistantStep.IDLE) {
                speechBubbleText = null
            }
        }
    }

    if (!isVisible) {
        // Minimized pill in top right corner
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            Surface(
                modifier = Modifier.clickable { isVisible = true },
                shape = CircleShape,
                color = Color(0xCC071424),
                border = BorderStroke(1.dp, MeetColors.cyberCyan)
            ) {
                Text(
                    text = "🤖 Abrir Agente 3D",
                    color = MeetColors.cyberCyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Efecto cuántico de anillo y resplandor sobre el botón objetivo seleccionado
        highlightedTargetBounds?.let { bounds ->
            EvairTargetHighlightFx(
                targetBounds = bounds,
                highlightColor = Color(equippedCompanion.themeColorHex)
            )
        }

        // Estallido de partículas cuánticas en origen/llegada de teletransportación
        quantumBurstOrigin?.let { origin ->
            EvairQuantumBurstFx(
                origin = origin,
                progress = burstProgress.value,
                color = Color(equippedCompanion.themeColorHex)
            )
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(avatarAnimX.value.roundToInt(), avatarAnimY.value.roundToInt()) }
                .graphicsLayer {
                    scaleX = avatarAnimScale.value
                    scaleY = avatarAnimScale.value
                    alpha = avatarAnimAlpha.value
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        homeOffsetX = (homeOffsetX + dragAmount.x).coerceIn(10f, screenWidthPx - 210f)
                        homeOffsetY = (homeOffsetY + dragAmount.y).coerceIn(40f, screenHeightPx - 240f)
                        coroutineScope.launch {
                            avatarAnimX.snapTo(homeOffsetX)
                            avatarAnimY.snapTo(homeOffsetY)
                        }
                    }
                }
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (activeRideGuidePrompt == null) {
                    // Bocadillo conversacional fuera de una guía activa.
                    AnimatedVisibility(
                        visible = speechBubbleText != null && avatarAnimScale.value >= 0.8f,
                        enter = fadeIn() + scaleIn(),
                        exit = fadeOut() + scaleOut()
                    ) {
                        speechBubbleText?.let { text ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xF2071626),
                                border = BorderStroke(
                                    1.dp,
                                    if (isListening) MeetColors.neonGreen else Color(equippedCompanion.themeColorHex)
                                ),
                                shadowElevation = 8.dp,
                                modifier = Modifier.padding(bottom = 6.dp)
                            ) {
                                Text(
                                    text = text,
                                    color = if (isListening) MeetColors.neonGreen else Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // 3D Living Character Container with Mic Indicator
                Box(
                    modifier = Modifier.size(80.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Pulsing green aura while listening
                    if (isListening) {
                        val infiniteTransition = rememberInfiniteTransition(label = "pulse")
                        val pulseScale by infiniteTransition.animateFloat(
                            initialValue = 0.95f,
                            targetValue = 1.30f,
                            animationSpec = infiniteRepeatable(
                                animation = tween(600, easing = FastOutSlowInEasing),
                                repeatMode = RepeatMode.Reverse
                            ),
                            label = "scale"
                        )
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(MeetColors.neonGreen.copy(alpha = 0.35f))
                        )
                    }

                    // Main Avatar Surface (Tap toggles voice listening)
                    Surface(
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(12.dp, CircleShape)
                            .clickable {
                                if (tts?.isSpeaking == true) {
                                    try { tts?.stop() } catch (_: Exception) {}
                                    rideGuideSpeechGate.cancel()
                                }
                                if (isListening) {
                                    stopVoiceInput()
                                } else {
                                    startVoiceInput(force = true)
                                }
                            },
                        shape = CircleShape,
                        color = Color(0xEA06111D),
                        border = BorderStroke(
                            2.5.dp,
                            if (isListening) MeetColors.neonGreen else Color(equippedCompanion.themeColorHex)
                        )
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Agent3dAvatarCanvas(
                                avatarVisualType = equippedCompanion.avatarVisualType,
                                themeColor = if (isListening) MeetColors.neonGreen else Color(equippedCompanion.themeColorHex),
                                modifier = Modifier.size(68.dp),
                                isInteractive = false,
                                isPulsing = isListening
                            )
                        }
                    }

                    // Floating Mic Action Badge (Bottom-Right)
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(26.dp)
                            .clickable {
                                if (tts?.isSpeaking == true) {
                                    try { tts?.stop() } catch (_: Exception) {}
                                    rideGuideSpeechGate.cancel()
                                }
                                if (isListening) stopVoiceInput() else startVoiceInput(force = true)
                            },
                        shape = CircleShape,
                        color = if (isListening) MeetColors.neonGreen else Color(0xFF0C1F33),
                        border = BorderStroke(1.5.dp, if (isListening) Color.White else Color(equippedCompanion.themeColorHex)),
                        shadowElevation = 6.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Mic,
                                contentDescription = "Hablar al Agente",
                                tint = if (isListening) Color.Black else Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }

                    // Floating Menu / Cog Badge (Top-Right)
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(22.dp)
                            .clickable { isMenuOpen = true },
                        shape = CircleShape,
                        color = Color(0xDD071424),
                        border = BorderStroke(1.dp, MeetColors.borderSubtle),
                        shadowElevation = 4.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.Settings,
                                contentDescription = "Opciones",
                                tint = MeetColors.textSecondary,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
        }

        // HUD interactivo de la Guía de Viaje:
        // Se dibuja en la parte superior del overlay con opciones táctiles inmediatas y botón de salida.
        activeRideGuidePrompt?.let { prompt ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 42.dp, start = 12.dp, end = 12.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 380.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xF2071626),
                    border = BorderStroke(1.2.dp, Color(equippedCompanion.themeColorHex)),
                    shadowElevation = 10.dp,
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "🤖 GUÍA DE VIAJE · ${activeRideGuideTitle.orEmpty()}",
                                color = MeetColors.cyberCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black,
                            )
                            IconButton(
                                onClick = {
                                    suppressedRideRecoveryId = activeRide?.requestId
                                    setBookingStep(RideBookingAssistantStep.IDLE)
                                    val resp = "Guía cancelada. Modo libre activo."
                                    speechBubbleText = "✕ Guía cancelada."
                                    try { tts?.stop() } catch (_: Exception) {}
                                    rideGuideSpeechGate.cancel()
                                    speakRideGuideText(resp, "cancel_guide_btn")
                                },
                                modifier = Modifier.size(24.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Cerrar guía",
                                    tint = MeetColors.textSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Text(
                            text = prompt,
                            color = Color.White,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )

                        if (quickActions.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(quickActions) { action ->
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = Color(equippedCompanion.themeColorHex).copy(alpha = 0.22f),
                                        border = BorderStroke(1.dp, Color(equippedCompanion.themeColorHex)),
                                        modifier = Modifier.clickable {
                                            latestExecuteCompanionCommand(action.command, "quick_action")
                                        },
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            val icon = when {
                                                action.label.contains("Sí") || action.label.contains("Confirmar") || action.label.contains("Enviar") -> Icons.Default.Check
                                                action.label.contains("No") || action.label.contains("Ahora no") || action.label.contains("Cancelar") -> Icons.Default.Close
                                                action.label.contains("Casa") -> Icons.Default.Home
                                                action.label.contains("Trabajo") -> Icons.Default.Place
                                                action.label.contains("GPS") -> Icons.Default.MyLocation
                                                action.label.contains("Efectivo") || action.label.contains("SINPE") -> Icons.Default.Payment
                                                action.label.contains("Para mí") || action.label.contains("Otra") -> Icons.Default.Person
                                                else -> null
                                            }
                                            if (icon != null) {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    tint = MeetColors.cyberCyan,
                                                    modifier = Modifier.size(13.dp),
                                                )
                                            }
                                            Text(
                                                text = action.label,
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Dialog: Menú Táctico del Compañero Vivo ──
    if (isMenuOpen) {
        Dialog(onDismissRequest = { isMenuOpen = false }) {
            Card(
                modifier = Modifier.fillMaxWidth(0.96f),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF071424)),
                border = BorderStroke(1.5.dp, Color(equippedCompanion.themeColorHex))
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Header with 3D Canvas
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(Color(0x2200E5FF))
                                .border(1.5.dp, Color(equippedCompanion.themeColorHex), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Agent3dAvatarCanvas(
                                avatarVisualType = equippedCompanion.avatarVisualType,
                                themeColor = Color(equippedCompanion.themeColorHex),
                                modifier = Modifier.size(54.dp),
                                isInteractive = false
                            )
                        }

                        Spacer(Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = equippedCompanion.displayName,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = MeetColors.neonGreen.copy(alpha = 0.2f)
                                ) {
                                    Text(
                                        text = if (isDriver) "MODO CHOFER" else "PASAJERO",
                                        color = MeetColors.neonGreen,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = equippedCompanion.subtitle,
                                color = Color(equippedCompanion.themeColorHex),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        IconButton(onClick = { isMenuOpen = false }) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Voice Activation Big Button
                    Button(
                        onClick = {
                            if (isListening) {
                                stopVoiceInput()
                            } else {
                                startVoiceInput()
                            }
                            isMenuOpen = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isListening) MeetColors.neonGreen else Color(0xFF1E3A5F)
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            Icons.Default.Mic,
                            contentDescription = null,
                            tint = if (isListening) Color.Black else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isListening) "DETENER ESCUCHA ⏹️" else "🎙️ HABLAR AHORA AL AGENTE",
                            color = if (isListening) Color.Black else Color.White,
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp
                        )
                    }

                    Spacer(Modifier.height(10.dp))

                    // Indicador interactivo del paso conversacional
                    if (bookingStep != RideBookingAssistantStep.IDLE && bookingStep != RideBookingAssistantStep.COMPLETED) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0x3300E5FF),
                            border = BorderStroke(1.dp, MeetColors.cyberCyan)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "FLUJO GUIADO DE VIAJE ACTIVO:",
                                    color = MeetColors.cyberCyan,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Black
                                )
                                Text(
                                    text = when (bookingStep) {
                                        RideBookingAssistantStep.ASKING_START_CONFIRMATION -> "Inicio · confirma si quieres solicitar un viaje."
                                        RideBookingAssistantStep.ASKING_TRAVELER -> "Pasajero · para ti o para otra persona."
                                        RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS -> "Pasajero · completa nombre y teléfono en pantalla."
                                        RideBookingAssistantStep.ASKING_PICKUP -> "Origen · GPS, Casa, Trabajo o dirección."
                                        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> "Origen · esperando una ubicación real seleccionada."
                                        RideBookingAssistantStep.ASKING_DESTINATION -> "Destino · di el lugar o usa Casa/Trabajo."
                                        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> "Destino · esperando una ubicación real seleccionada."
                                        RideBookingAssistantStep.ASKING_FARE_MODE -> "Tarifa · tiempo y distancia recomendado o proponer precio."
                                        RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT -> "Tarifa · revisa el monto que tú propones."
                                        RideBookingAssistantStep.ASKING_PAYMENT -> "Pago · efectivo o SINPE Móvil."
                                        RideBookingAssistantStep.ASKING_VEHICLE_TYPE -> "Vehículo · automóvil o motocicleta."
                                        RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY -> "Capacidad · confirma una persona, sin niños ni mascotas."
                                        RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION -> "Compatibilidad · confirma cambio a automóvil."
                                        RideBookingAssistantStep.ASKING_PET_TYPE -> "Preferencias · perro, gato o ninguna mascota."
                                        RideBookingAssistantStep.ASKING_CHILD_COUNT -> "Preferencias · indica cuántos niños viajan."
                                        RideBookingAssistantStep.ASKING_FIVE_PASSENGERS -> "Preferencias · confirma si son cinco personas."
                                        RideBookingAssistantStep.CONFIRMING_REQUEST -> if (bookingGuideState.summaryReady) "Revisa el resumen y confirma o cancela." else "Esperando validación de ruta y datos."
                                        RideBookingAssistantStep.WAITING_FOR_SERVER -> "Esperando confirmación autoritativa."
                                        RideBookingAssistantStep.WAITING_FOR_DRIVER -> "Solicitud confirmada · esperando conductor."
                                        RideBookingAssistantStep.DRIVER_ASSIGNED -> "Conductor asignado · revisa perfil y vehículo."
                                        RideBookingAssistantStep.DRIVER_EN_ROUTE -> "Conductor en camino · espera en recogida."
                                        RideBookingAssistantStep.DRIVER_ARRIVED -> "Conductor llegó · verifica identidad antes del PIN."
                                        RideBookingAssistantStep.PASSENGER_ONBOARD -> "Abordaje confirmado por el servidor."
                                        RideBookingAssistantStep.IN_PROGRESS -> "Viaje en curso · sigue el mapa."
                                        RideBookingAssistantStep.COMPLETED -> "Viaje finalizado según la proyección del servidor."
                                        RideBookingAssistantStep.IDLE -> ""
                                    },
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }

                    Text(
                        text = if (isDriver) "ACCIONES SEGÚN ESTADO DEL VIAJE:" else "SIGUIENTE PASO DEL VIAJE:",
                        color = MeetColors.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (quickActions.isEmpty()) {
                        val hint = when {
                            bookingStep == RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS -> "Completa el nombre y teléfono del pasajero en Viajes."
                            isDriver -> "No hay una acción válida para el estado confirmado actual."
                            else -> "Sigue la pregunta de la guía o escribe una respuesta."
                        }
                        Text(hint, color = MeetColors.textSecondary, fontSize = 10.sp)
                    } else {
                        quickActions.chunked(3).forEach { rowActions ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                rowActions.forEach { action ->
                                    val actionColor = if (action.command.contains("cancelar")) {
                                        Color(0xFFFF5252)
                                    } else if (action.command in setOf("sí", "somos cinco", "para mí")) {
                                        MeetColors.neonGreen
                                    } else {
                                        MeetColors.cyberCyan
                                    }
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                isMenuOpen = false
                                                latestExecuteCompanionCommand(action.command, "quick_action")
                                            },
                                        shape = RoundedCornerShape(8.dp),
                                        color = actionColor.copy(alpha = 0.15f),
                                        border = BorderStroke(1.dp, actionColor),
                                    ) {
                                        Text(
                                            text = action.label,
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Text Input Bar for manual commands
                    OutlinedTextField(
                        value = customCommandText,
                        onValueChange = { customCommandText = it },
                        placeholder = { Text("Escribe una respuesta o dirección…", color = MeetColors.textSecondary, fontSize = 11.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitManualCommand() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(equippedCompanion.themeColorHex),
                            unfocusedBorderColor = MeetColors.borderSubtle,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = { submitManualCommand() },
                                enabled = customCommandText.isNotBlank(),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar", tint = Color(equippedCompanion.themeColorHex))
                            }
                        }
                    )

                    Spacer(Modifier.height(12.dp))

                    Text(
                        text = "CAMBIAR DE PERSONAJE 3D",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )

                    Spacer(Modifier.height(6.dp))

                    // Character selector carousel
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(availableCompanions) { comp ->
                            val isSelected = comp.id == equippedCompanion.id
                            Surface(
                                modifier = Modifier.clickable {
                                    equippedCompanion = comp
                                    val ttsMsg = "Cambiando a ${comp.displayName}. ¡Sistemas en línea!"
                                    tts?.speak(ttsMsg, TextToSpeech.QUEUE_FLUSH, null, "comp_switch")
                                },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) Color(comp.themeColorHex).copy(alpha = 0.25f) else Color(0xFF0C1D30),
                                border = BorderStroke(1.5.dp, if (isSelected) Color(comp.themeColorHex) else MeetColors.borderSubtle)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier.size(40.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Agent3dAvatarCanvas(
                                            avatarVisualType = comp.avatarVisualType,
                                            themeColor = Color(comp.themeColorHex),
                                            modifier = Modifier.size(38.dp),
                                            isInteractive = false
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = comp.displayName.split(" ").first(),
                                        color = if (isSelected) Color.White else MeetColors.textSecondary,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                isMenuOpen = false
                                navController.safeNavigate(MeetDestinations.AGENT_STORE)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MeetColors.cyberCyan)
                        ) {
                            Text("Agent Store", color = MeetColors.cyberCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                isVisible = false
                                isMenuOpen = false
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Ocultar", color = MeetColors.textSecondary, fontSize = 10.sp)
                        }
                    }
                }
            }
        }
    }
}

@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
interface CompanionPrincipalEntryPoint {
    fun principalKernel(): com.elysium369.meet.identity.ActivePrincipalKernel
}
