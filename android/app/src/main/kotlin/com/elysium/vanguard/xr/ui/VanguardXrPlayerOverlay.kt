package com.elysium.vanguard.xr.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.elysium.vanguard.xr.core.XrAngularFovPreset
import com.elysium.vanguard.xr.core.XrCinemaAspectMode
import com.elysium.vanguard.xr.core.XrCinemaScreenSize
import com.elysium.vanguard.xr.core.XrDepthPreset
import com.elysium.vanguard.xr.core.XrImaxSeatingRow
import com.elysium.vanguard.xr.core.XrImaxTheme
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.core.XrOutputMode
import com.elysium.vanguard.xr.renderer.VanguardXrGlView
import com.elysium.vanguard.xr.stereo.XrGiantScreenMath
import com.elysium.vanguard.xr.stereo.XrStereoMath
import kotlinx.coroutines.delay
import java.util.Locale

private val XrCyan = Color(0xFF00E5FF)
private val XrEmerald = Color(0xFF39FF88)
private val XrAmber = Color(0xFFFFB74D)
private val XrSurfaceDark = Color(0xCC060A13)

/**
 * Fullscreen landscape immersive SBS / 3D / IMAX-inspired cinema & optical calibration surface.
 * Uses true physical display centering (cutout short-edges) for accurate Shinecon lens alignment.
 */
@Composable
fun VanguardXrPlayerOverlay(
    state: VanguardXrUiState,
    viewModel: VanguardXrViewModel,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val media = state.selectedMedia
    val isCalibration = state.outputMode == XrOutputMode.CALIBRATION_GRID
    if (media == null && !isCalibration) return

    var showHud by remember { mutableStateOf(true) }
    var glViewRef by remember { mutableStateOf<VanguardXrGlView?>(null) }
    var loadedUri by remember { mutableStateOf<String?>(null) }
    var scrubbingPosition by remember { mutableStateOf<Float?>(null) }

    BackHandler(onBack = onClose)

    // Keep screen on, hide system bars, expand across camera cutout for symmetric L/R lens center.
    DisposableEffect(Unit) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val window = activity?.window
        val prevCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && window != null) {
            window.attributes.layoutInDisplayCutoutMode
        } else 0
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val lp = window.attributes
                lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                window.attributes = lp
            }
            val controller = WindowCompat.getInsetsController(window, view)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            glViewRef?.release()
            glViewRef = null
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, true)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val lp = window.attributes
                    lp.layoutInDisplayCutoutMode = prevCutoutMode
                    window.attributes = lp
                }
                WindowCompat.getInsetsController(window, view).show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = prevOrientation
        }
    }

    // Re-assert true edge-to-edge fullscreen after orientation/cutout relayout
    LaunchedEffect(Unit) {
        delay(250L)
        activity?.window?.let { win ->
            WindowCompat.getInsetsController(win, view).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    LaunchedEffect(glViewRef) {
        while (glViewRef != null) {
            glViewRef?.let { gv ->
                viewModel.onPlaybackChanged(gv.getPlaybackSnapshot())
                viewModel.sampleLiveTelemetry(
                    gpuRenderer = gv.getGpuRenderer(),
                    glVersion = gv.getGlVersion(),
                    frameStats = gv.getFrameStats(),
                    totalFrames = gv.getTotalFrames(),
                )
            }
            delay(1000L)
        }
    }

    LaunchedEffect(showHud, state.playback.isPlaying, isCalibration) {
        if (showHud && state.playback.isPlaying && !isCalibration && scrubbingPosition == null) {
            delay(5000L)
            showHud = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
            ) { showHud = !showHud }
    ) {
        AndroidView(
            factory = { ctx ->
                VanguardXrGlView(
                    context = ctx,
                    onPlaybackStateChanged = { viewModel.onPlaybackChanged(it) },
                    onError = { viewModel.onRuntimeError(it) },
                    onGpuReady = { renderer, version ->
                        viewModel.sampleLiveTelemetry(
                            gpuRenderer = renderer,
                            glVersion = version,
                            frameStats = glViewRef?.getFrameStats() ?: com.elysium.vanguard.xr.stereo.XrFrameStats(0f, 0f, 0f, 0L),
                            totalFrames = glViewRef?.getTotalFrames() ?: 0L,
                        )
                    },
                ).also {
                    it.updateRenderParams(state.toRenderParams())
                    if (media != null) {
                        it.loadVideo(Uri.parse(media.uriString), autoPlay = true)
                        loadedUri = media.uriString
                    }
                    glViewRef = it
                }
            },
            update = { gv ->
                gv.updateRenderParams(state.toRenderParams())
                if (media != null && loadedUri != media.uriString) {
                    gv.loadVideo(Uri.parse(media.uriString), autoPlay = true)
                    loadedUri = media.uriString
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        AnimatedVisibility(
            visible = showHud,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to XrSurfaceDark,
                            0.25f to Color.Transparent,
                            0.65f to Color.Transparent,
                            1f to XrSurfaceDark,
                        )
                    )
                    .padding(horizontal = 24.dp, vertical = 14.dp)
            ) {
                // Top console bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0x99121C2E))
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Salir", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isCalibration) "Patrón Óptico Shinecon (GPU)" else (media?.displayName ?: "Vanguard XR"),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val fpsStr = if (state.telemetry.measuredFps > 0f) {
                            String.format(Locale.US, "%.1f FPS GL", state.telemetry.measuredFps)
                        } else "Midiendo FPS"
                        val thermalTag = if (state.playback.thermalFallbackActive) " · ECO TÉRMICO" else ""
                        val trackingTag = if (state.headTracking3Dof) " · 3DoF" else ""
                        val aiTag = if (state.playback.aiDepthActive) " · ZipDepth ${state.playback.aiDepthInferenceMs}ms" else ""
                        val isYtMode = state.outputMode == XrOutputMode.YOUTUBE_VR_APERTURE
                        val isGiantMode = state.outputMode == XrOutputMode.GIANT_SCREEN
                        val effDist = XrStereoMath.computeImaxEffectiveDistance(state.virtualDistanceMeters, state.imaxConfig.seatingRow.distanceMultiplier)
                        val (wM, _) = XrStereoMath.cinemaScreenDimensionsMeters(state.imaxConfig.screenSize.diagonalInches)
                        val fov = XrStereoMath.computeHorizontalFovDeg(wM, effDist)
                        val modeLabel = when {
                            isYtMode -> String.format(Locale.US, "YT VR %.0f%%", state.ytVrConfig.lensFill * 100f)
                            isGiantMode -> {
                                val gs = state.giantScreenConfig
                                val targetDiag = XrGiantScreenMath.effectiveTargetDiagonalFovDeg(gs)
                                val geom = XrGiantScreenMath.computeVirtualScreenGeometry(
                                    diagonalFovDeg = targetDiag,
                                    distanceMeters = gs.virtualDistanceMeters,
                                    aspectRatio = state.aspectMode.targetRatio ?: (16f / 9f),
                                )
                                val ppd = XrGiantScreenMath.computePerEyePpd(
                                    displayWidthPx = state.telemetry.displayWidthPx.takeIf { it > 0 } ?: state.capabilities?.maxDisplayWidthPx ?: 2376,
                                    displayHeightPx = state.telemetry.displayHeightPx.takeIf { it > 0 } ?: state.capabilities?.maxDisplayHeightPx ?: 968,
                                    sourceVideoWidthPx = state.playback.videoWidth,
                                    sourceVideoHeightPx = state.playback.videoHeight,
                                    inputLayout = state.inputLayout,
                                    geometry = geom,
                                    viewerFovHorizontalDeg = gs.viewerFovHorizontalDeg,
                                    viewerFovVerticalDeg = gs.viewerFovVerticalDeg,
                                )
                                String.format(
                                    Locale.US,
                                    "GIANT %.0f° · %.0f\" @ %.0fm · ~%.1f PPD",
                                    geom.diagonalFovDeg,
                                    geom.diagonalInches,
                                    geom.distanceMeters,
                                    ppd.effectiveVideoHorizontalPpd,
                                )
                            }
                            else -> "${state.outputMode.displayName} · ${state.imaxConfig.screenSize.badge} ${state.imaxConfig.seatingRow.badge} (${fov.toInt()}°)"
                        }
                        Text(
                            "${state.inputLayout.badge} · ${state.depthPreset.badge} · $modeLabel · $fpsStr$aiTag$trackingTag$thermalTag",
                            color = if (state.playback.thermalFallbackActive) XrAmber else XrCyan,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!isCalibration) {
                        TextButton(
                            onClick = { viewModel.cycleDepthPreset() },
                            colors = ButtonDefaults.textButtonColors(
                                containerColor = XrCyan.copy(alpha = 0.22f),
                                contentColor = Color.White,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text(state.depthPreset.badge, fontSize = 10.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                        }
                    }
                    if (state.headTracking3Dof) {
                        IconButton(
                            onClick = { glViewRef?.recenterHeadTracking() },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0x99121C2E))
                        ) {
                            Icon(Icons.Filled.MyLocation, contentDescription = "Recentrar 3DoF", tint = XrEmerald, modifier = Modifier.size(18.dp))
                        }
                    }
                    TextButton(
                        onClick = { viewModel.setHeadTracking3Dof(!state.headTracking3Dof) },
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (state.headTracking3Dof) XrEmerald.copy(alpha = 0.25f) else Color(0x88121C2E),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("3DoF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(
                        onClick = { viewModel.updateOpticalProfile { it.copy(swapEyes = !it.swapEyes) } },
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = if (state.opticalProfile.swapEyes) XrCyan.copy(alpha = 0.25f) else Color(0x88121C2E),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Filled.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (state.opticalProfile.swapEyes) "R | L" else "L | R", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Bottom console HUD
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        XrOutputMode.entries.forEach { mode ->
                            XrOverlayChip(mode.displayName, state.outputMode == mode, XrEmerald) {
                                viewModel.setOutputMode(mode)
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        // Mode-specific independent controls inside player HUD
                        if (state.outputMode == XrOutputMode.YOUTUBE_VR_APERTURE) {
                            listOf(0.96f, 1.00f, 1.04f, 1.08f, 1.12f).forEach { fill ->
                                XrOverlayChip(
                                    text = "${(fill * 100).toInt()}%",
                                    selected = kotlin.math.abs(state.ytVrConfig.lensFill - fill) < 0.015f,
                                    accent = Color(0xFFFFD54F),
                                ) { viewModel.updateYtVrConfig { it.copy(lensFill = fill) } }
                            }
                            listOf(0.10f to "Recta", 0.22f to "OLED", 0.40f to "Suave").forEach { (r, label) ->
                                XrOverlayChip(
                                    text = label,
                                    selected = kotlin.math.abs(state.ytVrConfig.cornerRoundness - r) < 0.04f,
                                    accent = XrCyan,
                                ) { viewModel.updateYtVrConfig { it.copy(cornerRoundness = r) } }
                            }
                            listOf(0.04f to "IPD-", 0.06f to "IPD 06", 0.08f to "IPD 08", 0.10f to "IPD 10").forEach { (inw, label) ->
                                XrOverlayChip(
                                    text = label,
                                    selected = kotlin.math.abs(state.ytVrConfig.inwardOffset - inw) < 0.009f,
                                    accent = Color(0xFF80D8FF),
                                ) { viewModel.updateYtVrConfig { it.copy(inwardOffset = inw) } }
                            }
                        } else if (state.outputMode == XrOutputMode.GIANT_SCREEN) {
                            listOf(
                                XrAngularFovPreset.RAYNEO_46,
                                XrAngularFovPreset.CINEMA_WIDE_60,
                                XrAngularFovPreset.IMMERSIVE_75,
                                XrAngularFovPreset.PANORAMIC_90,
                            ).forEach { preset ->
                                XrOverlayChip(
                                    text = preset.badge,
                                    selected = state.giantScreenConfig.fovPreset == preset,
                                    accent = Color(0xFFFFD54F),
                                ) { viewModel.updateGiantScreenConfig { it.copy(fovPreset = preset) } }
                            }
                            listOf(6f, 10f, 15f, 20f).forEach { dist ->
                                XrOverlayChip(
                                    text = "${dist.toInt()}m",
                                    selected = kotlin.math.abs(state.giantScreenConfig.virtualDistanceMeters - dist) < 0.5f,
                                    accent = XrCyan,
                                ) { viewModel.updateGiantScreenConfig { it.copy(virtualDistanceMeters = dist) } }
                            }
                            XrOverlayChip(
                                text = "Guía",
                                selected = state.giantScreenConfig.showOpticalGuide,
                                accent = XrEmerald,
                            ) { viewModel.updateGiantScreenConfig { it.copy(showOpticalGuide = !it.showOpticalGuide) } }
                        } else if (!isCalibration) {
                            XrCinemaScreenSize.entries.forEach { size ->
                                XrOverlayChip(size.badge, state.imaxConfig.screenSize == size, Color(0xFFFFD54F)) {
                                    viewModel.setScreenSize(size)
                                }
                            }
                            XrImaxSeatingRow.entries.forEach { row ->
                                XrOverlayChip(row.badge, state.imaxConfig.seatingRow == row, XrCyan) {
                                    viewModel.updateImaxConfig { it.copy(seatingRow = row) }
                                }
                            }
                            XrImaxTheme.entries.forEach { theme ->
                                XrOverlayChip(theme.badge, state.imaxConfig.theme == theme, XrAmber) {
                                    viewModel.updateImaxConfig { it.copy(theme = theme) }
                                }
                            }
                        }
                        if (!isCalibration) {
                            Spacer(Modifier.width(6.dp))
                            XrDepthPreset.entries.forEach { preset ->
                                XrOverlayChip(preset.badge, state.depthPreset == preset, Color(0xFF40C4FF)) {
                                    viewModel.setDepthPreset(preset)
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            XrInputStereoLayout.entries.forEach { layout ->
                                XrOverlayChip(layout.badge, state.inputLayout == layout, XrCyan) {
                                    viewModel.setInputLayout(layout)
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            XrCinemaAspectMode.entries.forEach { aspect ->
                                XrOverlayChip(aspect.badge, state.aspectMode == aspect, Color(0xFF9B6CFF)) {
                                    viewModel.setAspectMode(aspect)
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                XrOverlayChip("${spd}×", kotlin.math.abs(state.playbackSpeed - spd) < 0.01f, Color(0xFFFF6E9B)) {
                                    viewModel.setPlaybackSpeed(spd)
                                }
                            }
                        }
                    }

                    if (!isCalibration) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconButton(
                                onClick = { glViewRef?.togglePlayPause() },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(XrCyan)
                            ) {
                                Icon(
                                    if (state.playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (state.playback.isPlaying) "Pausar" else "Reproducir",
                                    tint = Color.Black,
                                )
                            }
                            Text(
                                formatDurationMs(scrubbingPosition?.toLong() ?: state.playback.positionMs),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val duration = state.playback.durationMs.coerceAtLeast(1L).toFloat()
                            Slider(
                                value = (scrubbingPosition ?: state.playback.positionMs.toFloat()).coerceIn(0f, duration),
                                onValueChange = { scrubbingPosition = it },
                                onValueChangeFinished = {
                                    scrubbingPosition?.let { glViewRef?.seekTo(it.toLong()) }
                                    scrubbingPosition = null
                                },
                                valueRange = 0f..duration,
                                colors = SliderDefaults.colors(
                                    thumbColor = XrCyan,
                                    activeTrackColor = XrCyan,
                                    inactiveTrackColor = Color(0x55FFFFFF),
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                formatDurationMs(state.playback.durationMs),
                                color = Color(0xFFB4C5E4),
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XrOverlayChip(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) accent.copy(alpha = 0.25f) else Color(0x88101827),
        border = BorderStroke(1.dp, if (selected) accent else Color(0x44FFFFFF)),
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else Color(0xFFC5D2E8),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

internal fun formatDurationMs(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}
