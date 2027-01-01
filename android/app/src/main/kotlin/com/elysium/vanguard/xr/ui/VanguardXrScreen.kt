package com.elysium.vanguard.xr.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.viewmodel.compose.viewModel
import com.elysium.vanguard.xr.core.XrAngularFovPreset
import com.elysium.vanguard.xr.core.XrCinemaAspectMode
import com.elysium.vanguard.xr.core.XrCinemaEnvironment
import com.elysium.vanguard.xr.core.XrCinemaScreenSize
import com.elysium.vanguard.xr.core.XrDepthPreset
import com.elysium.vanguard.xr.core.XrImaxSeatingRow
import com.elysium.vanguard.xr.core.XrImaxTheme
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.core.XrInstalledGameStatus
import com.elysium.vanguard.xr.core.XrMediaItem
import com.elysium.vanguard.xr.core.XrOpticalProfile
import com.elysium.vanguard.xr.core.XrOutputMode
import com.elysium.vanguard.xr.core.XrPerformanceProfile
import com.elysium.vanguard.xr.core.XrTab
import com.elysium.vanguard.xr.launcher.StereoCapability
import com.elysium.vanguard.xr.launcher.XrAdapterStrategy
import com.elysium.vanguard.xr.launcher.XrLauncherFilter
import com.elysium.vanguard.xr.stereo.XrGiantScreenMath
import com.elysium.vanguard.xr.stereo.XrStereoMath
import java.util.Locale

private val BgDeep = Color(0xFF05080F)
private val BgMid = Color(0xFF0A1120)
private val CardBg = Color(0xFF0E1729)
private val CardBgElevated = Color(0xFF132038)
private val CardBorder = Color(0xFF1F3252)
private val NeonCyan = Color(0xFF00E5FF)
private val NeonEmerald = Color(0xFF39FF88)
private val NeonViolet = Color(0xFF9B6CFF)
private val NeonAmber = Color(0xFFFFB74D)
private val TextPrimary = Color(0xFFF2F6FF)
private val TextMuted = Color(0xFF8EA3C7)

/**
 * Vanguard XR Experience Center — next-gen console style, 100% local.
 * Entry point: Elysium Vanguard AI OS -> Acciones rápidas -> Vanguard XR.
 */
@Composable
fun VanguardXrScreen(
    onBack: () -> Unit,
    xrViewModel: VanguardXrViewModel = viewModel(),
) {
    val state by xrViewModel.uiState.collectAsState()
    val context = LocalContext.current

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            xrViewModel.importLocalVideo(uri, openCinema = true)
        }
    }

    val openPicker: () -> Unit = {
        videoPicker.launch(arrayOf("video/*"))
    }

    if (state.isFullscreenPlayerOpen && (state.selectedMedia != null || state.outputMode == XrOutputMode.CALIBRATION_GRID)) {
        VanguardXrPlayerOverlay(
            state = state,
            viewModel = xrViewModel,
            onClose = { xrViewModel.closeFullscreenPlayer() },
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDeep, BgMid, BgDeep)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // ── Top Console Command Bar ──
            XrTopBar(
                runtimeLabel = state.runtimeState.label,
                installedCount = state.games.count { it.isInstalled },
                totalGames = state.games.size,
                onBack = onBack,
                onRefresh = { xrViewModel.refreshDeviceAndGames() },
            )

            // ── Console Navigation Deck ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                XrTab.entries.forEach { tab ->
                    val selected = state.activeTab == tab
                    Surface(
                        onClick = { xrViewModel.selectTab(tab) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) NeonCyan.copy(alpha = 0.18f) else CardBg,
                        border = BorderStroke(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) NeonCyan else CardBorder,
                        ),
                    ) {
                        Text(
                            text = tab.label.uppercase(Locale.US),
                            color = if (selected) NeonCyan else TextMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        )
                    }
                }
            }

            // ── Status / Error Banners ──
            state.lastError?.let { err ->
                Surface(
                    color = Color(0xFF3A131A),
                    border = BorderStroke(1.dp, Color(0xFFFF5252)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = Color(0xFFFF6E6E), modifier = Modifier.size(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(err.code.code, color = Color(0xFFFF8A8A), fontSize = 10.sp, fontWeight = FontWeight.Black)
                            Text(err.message, color = Color.White, fontSize = 12.sp)
                        }
                        TextButton(onClick = { xrViewModel.clearError() }) {
                            Text("OK", color = Color.White, fontSize = 11.sp)
                        }
                    }
                }
            }

            state.statusBanner?.let { banner ->
                Surface(
                    color = NeonEmerald.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, NeonEmerald.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clickable { xrViewModel.dismissBanner() },
                ) {
                    Text(
                        banner,
                        color = NeonEmerald,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            // ── Active Console Deck Content ──
            when (state.activeTab) {
                XrTab.OVERVIEW -> XrOverviewTab(
                    state = state,
                    onImportVideo = openPicker,
                    onSelectTab = { xrViewModel.selectTab(it) },
                    onOpenGame = { xrViewModel.launchGame(it) },
                    onOpenMedia = { xrViewModel.selectLibraryItem(it, openFullscreen = true) },
                )
                XrTab.CINEMA -> XrCinemaTab(
                    state = state,
                    viewModel = xrViewModel,
                    onImportVideo = openPicker,
                )
                XrTab.STEREO -> XrStereoStudioTab(
                    state = state,
                    viewModel = xrViewModel,
                    onImportVideo = openPicker,
                )
                XrTab.GAMING -> XrGamingTab(
                    state = state,
                    viewModel = xrViewModel,
                )
                XrTab.MEDIA_LAB -> XrMediaLabTab(
                    state = state,
                    onImportVideo = openPicker,
                )
                XrTab.OPTICS -> XrOpticsAndPerfTab(
                    state = state,
                    viewModel = xrViewModel,
                    onCopyReport = {
                        val report = xrViewModel.buildDiagnosticsText()
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Vanguard XR Diagnostics", report))
                        Toast.makeText(context, "Diagnóstico local copiado", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}

@Composable
private fun XrTopBar(
    runtimeLabel: String,
    installedCount: Int,
    totalGames: Int,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(CardBg)
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = TextPrimary)
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "VANGUARD XR",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.4.sp,
                )
                XrPill("100% LOCAL", NeonEmerald)
            }
            Text(
                "$runtimeLabel · $installedCount/$totalGames APKs VR detectados · Sin nube",
                color = TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(
            onClick = onRefresh,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(CardBg)
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = "Actualizar", tint = NeonCyan)
        }
    }
}

@Composable
private fun XrOverviewTab(
    state: VanguardXrUiState,
    onImportVideo: () -> Unit,
    onSelectTab: (XrTab) -> Unit,
    onOpenGame: (String) -> Unit,
    onOpenMedia: (XrMediaItem) -> Unit,
) {
    val installedGames = remember(state.games) { state.games.filter { it.isInstalled } }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Console Hero Deck
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.Transparent,
                border = BorderStroke(1.2.dp, NeonCyan.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF0A223D), Color(0xFF141336), Color(0xFF0A172B))
                        ),
                        RoundedCornerShape(22.dp),
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        XrPill("CONSOLA XR", NeonCyan)
                        XrPill("GLES 2.0 + OES", NeonViolet)
                    }
                    Text(
                        "Cine gigante, video SBS/3D y biblioteca VR en un solo centro.",
                        color = TextPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 25.sp,
                    )
                    Text(
                        "Decodificación local por hardware con shaders SBS/Top-Bottom, 2.5D heurístico en GPU y calibración óptica Shinecon. Cero nube obligatoria.",
                        color = Color(0xFFB5C7E8),
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onImportVideo,
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("ABRIR VIDEO", fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { onSelectTab(XrTab.GAMING) },
                            border = BorderStroke(1.dp, NeonViolet),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = NeonViolet, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("JUEGOS VR", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        // Real Hardware Telemetry Strip
        item {
            val caps = state.capabilities
            val refreshText = caps?.supportedRefreshRatesHz?.firstOrNull()
                ?.let { String.format(Locale.US, "%.0f Hz", it) } ?: "N/D"
            val codecsCount = listOfNotNull(
                caps?.supportsH264Hardware?.takeIf { it },
                caps?.supportsHevcHardware?.takeIf { it },
                caps?.supportsAv1Hardware?.takeIf { it },
            ).size
            val codecs = when {
                caps?.supportsAv1Hardware == true -> "AV1 · HW"
                caps?.supportsHevcHardware == true -> "HEVC · HW"
                caps?.supportsH264Hardware == true -> "H264 · HW"
                codecsCount > 0 -> "$codecsCount HW"
                else -> "N/D"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                XrKpiTile(
                    label = "JUEGOS VR",
                    value = "${installedGames.size}/${state.games.size}",
                    accent = NeonEmerald,
                    modifier = Modifier.weight(1f),
                )
                XrKpiTile(
                    label = "VULKAN",
                    value = if (caps?.hasVulkan == true) caps.vulkanVersionLabel.removePrefix("Vulkan ") else "N/D",
                    accent = NeonCyan,
                    modifier = Modifier.weight(1f),
                )
                XrKpiTile(
                    label = "CODECS HW",
                    value = codecs,
                    accent = NeonViolet,
                    modifier = Modifier.weight(1f),
                )
                XrKpiTile(
                    label = "REFRESCO",
                    value = refreshText,
                    accent = NeonAmber,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Installed VR Carousel
        if (installedGames.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("LISTOS PARA LANZAR", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
                    TextButton(onClick = { onSelectTab(XrTab.GAMING) }) {
                        Text("VER TODOS", color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(installedGames, key = { it.entry.id }) { status ->
                        Surface(
                            onClick = { onOpenGame(status.entry.packageName) },
                            shape = RoundedCornerShape(16.dp),
                            color = CardBgElevated,
                            border = BorderStroke(1.dp, CardBorder),
                            modifier = Modifier.width(184.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    XrAppIcon(packageName = status.entry.packageName, size = 38.dp)
                                    XrPill(
                                        if (status.entry.stereoClassification.isTrueDualCamera) "3D NATIVO" else "SBS / VR",
                                        NeonCyan,
                                    )
                                }
                                Text(
                                    status.entry.title,
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "v${status.versionName ?: "?"}",
                                    color = TextMuted,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Recent local videos
        if (state.library.isNotEmpty()) {
            item {
                Text("BIBLIOTECA LOCAL RECIENTE", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            }
            items(state.library.take(4), key = { it.uriString }) { item ->
                XrLibraryRow(item = item, isSelected = state.selectedMedia?.uriString == item.uriString, onPlay = { onOpenMedia(item) }, onRemove = null)
            }
        }

        // Honest architecture matrix
        item {
            XrSectionCard(title = "MATRIZ HONESTA DEL MOTOR") {
                XrStatusLine("Cine local 120\"/200\"/300\" + YT VR Óptico", "IMPLEMENTADO", NeonEmerald)
                XrStatusLine("Vanguard Giant Screen (46°–90° + PPD)", "IMPLEMENTADO", NeonEmerald)
                XrStatusLine("IA monocular ZipDepth (LiteRT 1.4.2, MIT)", "IMPLEMENTADO", NeonEmerald)
                XrStatusLine("Calibración óptica Shinecon (k1/k2/CA/IPD)", "IMPLEMENTADO", NeonEmerald)
                XrStatusLine("Lanzador de 14 APKs VR/3D/SBS vía PackageManager", "IMPLEMENTADO", NeonEmerald)
                XrStatusLine("Conversión 2D→3D rápida en GPU", "2.5D HEURÍSTICO", NeonAmber)
                XrStatusLine("Estéreo geométrico de dos cámaras por APK", "NO UNIVERSAL", TextMuted)
            }
        }
    }
}

@Composable
private fun XrCinemaTab(
    state: VanguardXrUiState,
    viewModel: VanguardXrViewModel,
    onImportVideo: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            XrSectionCard(title = "CINE VIRTUAL INSPIRADO EN IMAX") {
                Text(
                    "Presentación local con formato gigante (1.43:1), widescreen (16:9), scope (2.39:1), Fit y Cover. No es un sistema IMAX certificado ni inventa HDR o resolución.",
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                Button(
                    onClick = onImportVideo,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("IMPORTAR VIDEO LOCAL (SAF)", fontWeight = FontWeight.Black, fontSize = 12.sp)
                }
            }
        }

        state.selectedMedia?.let { media ->
            item {
                XrSectionCard(title = "VIDEO ACTIVO LOCAL") {
                    Text(media.displayName, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${if (media.widthPx > 0) "${media.widthPx}×${media.heightPx}" else "Resolución N/D"} · ${formatDurationMs(media.durationMs)} · ${media.videoMime}",
                        color = NeonCyan,
                        fontSize = 11.sp,
                    )
                    Text("Formato de encuadre", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XrCinemaAspectMode.entries.forEach { mode ->
                            XrChoiceChip(
                                label = mode.displayName,
                                selected = state.aspectMode == mode,
                                accent = NeonViolet,
                                onClick = { viewModel.setAspectMode(mode) },
                            )
                        }
                    }
                }
            }

            // ── CONFIGURACIÓN 1 (INDEPENDIENTE): YT VR ÓPTICO ──
            item {
                val yt = state.ytVrConfig
                XrSectionCard(title = "1 · YT VR ÓPTICO (PANTALLA COMPLETA INDEPENDIENTE)") {
                    Text(
                        "Maximiza el área útil del video con costura central 100% recta (sin muesca negra arriba/abajo) y esquinas exteriores redondeadas suaves.",
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                    XrSliderRow(
                        label = "Llenado de pantalla (menos borde negro)",
                        value = yt.lensFill,
                        range = XrStereoMath.MIN_YT_LENS_FILL..XrStereoMath.MAX_YT_LENS_FILL,
                        format = { String.format(Locale.US, "%.0f%%", it * 100f) },
                        onChange = { v -> viewModel.updateYtVrConfig { it.copy(lensFill = v) } },
                    )
                    XrSliderRow(
                        label = "Redondeo esquinas exteriores",
                        value = yt.cornerRoundness,
                        range = XrStereoMath.MIN_YT_CORNER..XrStereoMath.MAX_YT_CORNER,
                        format = { String.format(Locale.US, "%.2f", it) },
                        onChange = { v -> viewModel.updateYtVrConfig { it.copy(cornerRoundness = v) } },
                    )
                    XrSliderRow(
                        label = "Fusión binocular IPD (une las 2 imágenes)",
                        value = yt.inwardOffset,
                        range = 0f..0.12f,
                        format = { String.format(Locale.US, "%.2f", it) },
                        onChange = { v -> viewModel.updateYtVrConfig { it.copy(inwardOffset = v) } },
                    )
                    XrSliderRow(
                        label = "Viñeta OLED exterior",
                        value = yt.vignetteStrength,
                        range = 0f..0.5f,
                        format = { String.format(Locale.US, "%.0f%%", it * 100f) },
                        onChange = { v -> viewModel.updateYtVrConfig { it.copy(vignetteStrength = v) } },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { viewModel.openYtVrPlayer() },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ABRIR YT VR ÓPTICO", fontWeight = FontWeight.Black, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { viewModel.resetYtVrConfig() },
                            border = BorderStroke(1.dp, CardBorder),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("RESET", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // ── CONFIGURACIÓN 2 (INDEPENDIENTE): SALA IMAX VIRTUAL 300" ──
            item {
                val imax = state.imaxConfig
                val effDist = XrStereoMath.computeImaxEffectiveDistance(state.virtualDistanceMeters, imax.seatingRow.distanceMultiplier)
                val (screenW, screenH) = XrStereoMath.cinemaScreenDimensionsMeters(imax.screenSize.diagonalInches)
                val hfov = XrStereoMath.computeHorizontalFovDeg(screenW, effDist)
                XrSectionCard(title = "2 · SALA IMAX VIRTUAL 300\" (AUDITORIO INDEPENDIENTE)") {
                    Text(
                        "Auditorio 3D procedural en tiempo real: pantalla gigante curva, paneles acústicos, butacas escalonadas, reflejo en suelo y luz Ambilight real del video.",
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                    Text("Tamaño de pantalla", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XrCinemaScreenSize.entries.forEach { size ->
                            XrChoiceChip(
                                label = size.displayName,
                                selected = imax.screenSize == size,
                                accent = NeonAmber,
                                onClick = { viewModel.setScreenSize(size) },
                            )
                        }
                    }
                    Text("Fila de butacas", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XrImaxSeatingRow.entries.forEach { row ->
                            XrChoiceChip(
                                label = row.displayName,
                                selected = imax.seatingRow == row,
                                accent = NeonCyan,
                                onClick = { viewModel.updateImaxConfig { it.copy(seatingRow = row) } },
                            )
                        }
                    }
                    Text("Diseño de sala", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XrImaxTheme.entries.forEach { theme ->
                            XrChoiceChip(
                                label = theme.displayName,
                                selected = imax.theme == theme,
                                accent = NeonViolet,
                                onClick = { viewModel.updateImaxConfig { it.copy(theme = theme) } },
                            )
                        }
                    }
                    Text(
                        String.format(Locale.US, "Sala real: %.2f × %.2f m · %s (%.1f m) · FOV %.0f°", screenW, screenH, imax.seatingRow.badge, effDist, hfov),
                        color = NeonAmber,
                        fontSize = 10.sp,
                    )
                    XrSliderRow(
                        label = "Curvatura envolvente IMAX",
                        value = imax.curvature,
                        range = 0f..XrStereoMath.MAX_IMAX_CURVATURE,
                        format = { String.format(Locale.US, "%.0f%%", it / XrStereoMath.MAX_IMAX_CURVATURE * 100f) },
                        onChange = { v -> viewModel.updateImaxConfig { it.copy(curvature = v) } },
                    )
                    XrSliderRow(
                        label = "Luz Ambilight en sala y suelo",
                        value = imax.ambilightBounce,
                        range = 0f..1f,
                        format = { String.format(Locale.US, "%.0f%%", it * 100f) },
                        onChange = { v -> viewModel.updateImaxConfig { it.copy(ambilightBounce = v) } },
                    )
                    XrSliderRow(
                        label = "Distancia base",
                        value = state.virtualDistanceMeters,
                        range = XrStereoMath.MIN_VIRTUAL_DISTANCE_M..XrStereoMath.MAX_VIRTUAL_DISTANCE_M,
                        format = { String.format(Locale.US, "%.1f m", it) },
                        onChange = { viewModel.setVirtualDistanceMeters(it) },
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (imax.dualEyeSbs) "Salida: Visor Shinecon (Doble ojo SBS)" else "Salida: Cine amplio 2D (Foldable)",
                            color = TextPrimary,
                            fontSize = 12.sp,
                        )
                        Switch(
                            checked = imax.dualEyeSbs,
                            onCheckedChange = { checked -> viewModel.updateImaxConfig { it.copy(dualEyeSbs = checked) } },
                        )
                    }
                    Button(
                        onClick = { viewModel.openImaxPlayer() },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            if (imax.dualEyeSbs) "ENTRAR A SALA IMAX SBS" else "ENTRAR A SALA IMAX 2D",
                            fontWeight = FontWeight.Black,
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            // ── CONFIGURACIÓN 3 (INDEPENDIENTE): VANGUARD GIANT SCREEN (MOTOR ÓPTICO ANGULAR) ──
            item {
                val gs = state.giantScreenConfig
                val srcAspect = state.aspectMode.targetRatio ?: XrStereoMath.effectiveEyeAspect(
                    media.widthPx,
                    media.heightPx,
                    state.inputLayout,
                )
                val targetDiagFov = XrGiantScreenMath.effectiveTargetDiagonalFovDeg(gs)
                val geom = XrGiantScreenMath.computeVirtualScreenGeometry(
                    diagonalFovDeg = targetDiagFov,
                    distanceMeters = gs.virtualDistanceMeters,
                    aspectRatio = srcAspect,
                )
                val dispW = state.telemetry.displayWidthPx.takeIf { it > 0 } ?: state.capabilities?.maxDisplayWidthPx ?: 2376
                val dispH = state.telemetry.displayHeightPx.takeIf { it > 0 } ?: state.capabilities?.maxDisplayHeightPx ?: 968
                val ppd = XrGiantScreenMath.computePerEyePpd(
                    displayWidthPx = dispW,
                    displayHeightPx = dispH,
                    sourceVideoWidthPx = media.widthPx,
                    sourceVideoHeightPx = media.heightPx,
                    inputLayout = state.inputLayout,
                    geometry = geom,
                    viewerFovHorizontalDeg = gs.viewerFovHorizontalDeg,
                    viewerFovVerticalDeg = gs.viewerFovVerticalDeg,
                )
                XrSectionCard(title = "3 · VANGUARD GIANT SCREEN (MOTOR ÓPTICO ANGULAR)") {
                    Text(
                        "Reproduce la geometría angular exacta de pantallas virtuales (ej. 46° = 201\" a 6 m como RayNeo Air 3s Pro) usando tu pantalla + lentes SHINECON, separando tamaño angular de profundidad 3D.",
                        color = TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                    )
                    Text("Ángulo visual diagonal objetivo", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XrAngularFovPreset.entries.forEach { preset ->
                            XrChoiceChip(
                                label = preset.displayName,
                                selected = gs.fovPreset == preset,
                                accent = NeonAmber,
                                onClick = { viewModel.updateGiantScreenConfig { it.copy(fovPreset = preset) } },
                            )
                        }
                    }
                    Text(gs.fovPreset.honestNote, color = NeonAmber, fontSize = 10.sp)
                    if (gs.fovPreset == XrAngularFovPreset.CUSTOM) {
                        XrSliderRow(
                            label = "Ángulo diagonal personalizado",
                            value = gs.customDiagonalFovDeg,
                            range = XrGiantScreenMath.MIN_DIAG_FOV_DEG..XrGiantScreenMath.MAX_DIAG_FOV_DEG,
                            format = { String.format(Locale.US, "%.1f°", it) },
                            onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(customDiagonalFovDeg = v) } },
                        )
                    }
                    Text("Distancia virtual", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(6f, 10f, 15f, 20f).forEach { dist ->
                            XrChoiceChip(
                                label = "${dist.toInt()} m",
                                selected = kotlin.math.abs(gs.virtualDistanceMeters - dist) < 0.5f,
                                accent = NeonCyan,
                                onClick = { viewModel.updateGiantScreenConfig { it.copy(virtualDistanceMeters = dist) } },
                            )
                        }
                    }
                    XrSliderRow(
                        label = "Distancia virtual fina",
                        value = gs.virtualDistanceMeters,
                        range = XrGiantScreenMath.MIN_DISTANCE_M..XrGiantScreenMath.MAX_DISTANCE_M,
                        format = { String.format(Locale.US, "%.1f m", it) },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(virtualDistanceMeters = v) } },
                    )
                    // Honest geometry & RayNeo Air 3s Pro comparison panel
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF07111F),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("BENCHMARK HONESTO VS RAYNEO AIR 3S PRO", color = NeonCyan, fontSize = 10.sp, fontWeight = FontWeight.Black)
                            XrKvRow(
                                "Pantalla calculada",
                                String.format(Locale.US, "%.0f\" (%.2f × %.2f m) @ %.1f m", geom.diagonalInches, geom.widthMeters, geom.heightMeters, geom.distanceMeters),
                            )
                            XrKvRow(
                                "Ángulos (D / H / V)",
                                String.format(Locale.US, "%.1f° / %.1f° / %.1f°", geom.diagonalFovDeg, geom.horizontalFovDeg, geom.verticalFovDeg),
                            )
                            XrKvRow(
                                "RayNeo Air 3s Pro (ref.)",
                                "201\" @ 6 m · 46.1° · 1920×1080/ojo · 49 PPD",
                            )
                            XrKvRow(
                                "Tu panel por ojo (est.)",
                                "${ppd.panelEyeWidthPx}×${ppd.panelEyeHeightPx} px · ~${String.format(Locale.US, "%.1f", ppd.effectivePanelHorizontalPpd)} PPD panel",
                            )
                            XrKvRow(
                                "Video efectivo / ojo",
                                "${ppd.sourceEyeWidthPx}×${ppd.sourceEyeHeightPx} px · ~${String.format(Locale.US, "%.1f", ppd.effectiveVideoHorizontalPpd)} PPD",
                            )
                            Text(
                                "Estimación geométrica según el FOV del visor ingresado (${gs.viewerFovHorizontalDeg.toInt()}°H × ${gs.viewerFovVerticalDeg.toInt()}°V). No sustituye medición óptica física ni iguala micro-OLED.",
                                color = TextMuted,
                                fontSize = 9.sp,
                                lineHeight = 13.sp,
                            )
                        }
                    }
                    XrSliderRow(
                        label = "FOV horizontal estimado del visor",
                        value = gs.viewerFovHorizontalDeg,
                        range = XrGiantScreenMath.MIN_VIEWER_FOV_DEG..XrGiantScreenMath.MAX_VIEWER_FOV_DEG,
                        format = { String.format(Locale.US, "%.0f°", it) },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(viewerFovHorizontalDeg = v) } },
                    )
                    XrSliderRow(
                        label = "Curvatura de pantalla (0 = plana)",
                        value = gs.screenCurvature,
                        range = 0f..XrGiantScreenMath.MAX_CURVATURE,
                        format = { String.format(Locale.US, "%.0f%%", it / XrGiantScreenMath.MAX_CURVATURE * 100f) },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(screenCurvature = v) } },
                    )
                    XrSliderRow(
                        label = "Nitidez CAS 9-tap (cero doble imagen)",
                        value = gs.centralSharpnessBoost,
                        range = 0f..XrGiantScreenMath.MAX_CENTER_SHARPNESS,
                        format = { String.format(Locale.US, "%.0f%%", it / XrGiantScreenMath.MAX_CENTER_SHARPNESS * 100f) },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(centralSharpnessBoost = v) } },
                    )
                    XrSliderRow(
                        label = "Micro-detalle y claridad de texturas",
                        value = gs.detailClarity,
                        range = 0f..1f,
                        format = { String.format(Locale.US, "%.0f%%", it * 100f) },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(detailClarity = v) } },
                    )
                    // Cyberpunk-inspired Reversed-Z DIBR 3D controls
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Motor 3D DIBR (estilo Cyberpunk VR)", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("Profundidad Reversed-Z + 3 pasos + guardia anti-halos.", color = TextMuted, fontSize = 9.sp)
                        }
                        Switch(
                            checked = gs.dibrPrecision,
                            onCheckedChange = { checked -> viewModel.updateGiantScreenConfig { it.copy(dibrPrecision = checked) } },
                        )
                    }
                    XrSliderRow(
                        label = "Presupuesto 3D (${XrGiantScreenMath.comfortZoneLabel(gs.maxDisparityArcmin)})",
                        value = gs.maxDisparityArcmin,
                        range = XrGiantScreenMath.MIN_DISPARITY_ARCMIN..XrGiantScreenMath.MAX_DISPARITY_ARCMIN,
                        format = { String.format(Locale.US, "%.0f' (±%.2f°)", it, it / 120f) },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(maxDisparityArcmin = v) } },
                    )
                    XrSliderRow(
                        label = "Plano 3D (Ventana IMAX ← → Pop-Out)",
                        value = gs.popOutBalance,
                        range = -XrGiantScreenMath.MAX_POP_OUT_BALANCE..XrGiantScreenMath.MAX_POP_OUT_BALANCE,
                        format = {
                            when {
                                it < -0.04f -> "Ventana ${String.format(Locale.US, "%.0f%%", -it * 100f)}"
                                it > 0.04f -> "Pop-Out ${String.format(Locale.US, "%.0f%%", it * 100f)}"
                                else -> "Cyberpunk Puro"
                            }
                        },
                        onChange = { v -> viewModel.updateGiantScreenConfig { it.copy(popOutBalance = v) } },
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Guía óptica de fusión y bordes", color = TextPrimary, fontSize = 12.sp)
                        Switch(
                            checked = gs.showOpticalGuide,
                            onCheckedChange = { checked -> viewModel.updateGiantScreenConfig { it.copy(showOpticalGuide = checked) } },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { viewModel.openGiantScreenPlayer() },
                            colors = ButtonDefaults.buttonColors(containerColor = NeonAmber, contentColor = Color.Black),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("ABRIR GIANT SCREEN", fontWeight = FontWeight.Black, fontSize = 11.sp, maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = { viewModel.resetGiantScreenConfig() },
                            border = BorderStroke(1.dp, CardBorder),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text("46° REF", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (state.library.isNotEmpty()) {
            item {
                Text("BIBLIOTECA LOCAL (${state.library.size})", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 0.8.sp)
            }
            items(state.library, key = { it.uriString }) { item ->
                XrLibraryRow(
                    item = item,
                    isSelected = state.selectedMedia?.uriString == item.uriString,
                    onPlay = { viewModel.selectLibraryItem(item, openFullscreen = true) },
                    onRemove = { viewModel.removeLibraryItem(item.uriString) },
                )
            }
        } else {
            item {
                XrSectionCard(title = "SIN VIDEOS IMPORTADOS") {
                    Text(
                        "Toca «Importar video local (SAF)» para seleccionar un MP4, MKV o WebM en tu Fold6. No copiamos ni modificamos el archivo original.",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun XrStereoStudioTab(
    state: VanguardXrUiState,
    viewModel: VanguardXrViewModel,
    onImportVideo: () -> Unit,
) {
    val p = state.opticalProfile
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            XrSectionCard(title = "FORMATO DE ENTRADA Y CONVERSIÓN 3D") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XrInputStereoLayout.entries.forEach { layout ->
                        XrChoiceChip(
                            label = layout.displayName,
                            selected = state.inputLayout == layout,
                            accent = if (layout.isNativeStereo) NeonEmerald else NeonAmber,
                            onClick = { viewModel.setInputLayout(layout) },
                        )
                    }
                }
                Text(
                    state.inputLayout.honestNote,
                    color = if (state.inputLayout.isNativeStereo) NeonEmerald else NeonAmber,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Orden de ojos: ${if (p.swapEyes) "Derecho | Izquierdo (R|L)" else "Izquierdo | Derecho (L|R)"}", color = TextPrimary, fontSize = 12.sp)
                    Switch(
                        checked = p.swapEyes,
                        onCheckedChange = { checked -> viewModel.updateOpticalProfile { it.copy(swapEyes = checked) } },
                    )
                }
            }
        }

        item {
            XrSectionCard(title = "MEJORA DE EFECTO 3D (HD 2.5D + IA ZIPDEPTH)") {
                Text(
                    "Presets seguros de paralaje, contraste de planos y nitidez frontal (no es estéreo nativo de dos cámaras).",
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XrDepthPreset.entries.forEach { preset ->
                        XrChoiceChip(
                            label = preset.displayName,
                            selected = state.depthPreset == preset,
                            accent = NeonCyan,
                            onClick = { viewModel.setDepthPreset(preset) },
                        )
                    }
                }
                XrSliderRow(
                    label = "Intensidad de profundidad 3D",
                    value = p.depthIntensity,
                    range = 0f..XrStereoMath.MAX_SAFE_DEPTH_INTENSITY,
                    format = { String.format(Locale.US, "%.3f", it) },
                    onChange = { v -> viewModel.updateOpticalProfile { it.copy(depthIntensity = v) } },
                )
                XrSliderRow(
                    label = "Contraste de planos (cerca/lejos)",
                    value = p.depthContrast,
                    range = XrStereoMath.MIN_DEPTH_CONTRAST..XrStereoMath.MAX_DEPTH_CONTRAST,
                    format = { String.format(Locale.US, "%.2f×", it) },
                    onChange = { v -> viewModel.updateOpticalProfile { it.copy(depthContrast = v) } },
                )
                XrSliderRow(
                    label = "Relieve frontal y definición (Pop)",
                    value = p.edgePop,
                    range = 0f..XrStereoMath.MAX_EDGE_POP,
                    format = { String.format(Locale.US, "%.0f%%", it * 100f) },
                    onChange = { v -> viewModel.updateOpticalProfile { it.copy(edgePop = v) } },
                )
                XrSliderRow(
                    label = "Separación estéreo",
                    value = p.stereoSeparation,
                    range = 0f..XrStereoMath.MAX_SAFE_SEPARATION,
                    format = { String.format(Locale.US, "%.3f", it) },
                    onChange = { v -> viewModel.updateOpticalProfile { it.copy(stereoSeparation = v) } },
                )
                XrSliderRow(
                    label = "Convergencia óptica (fusión L/R)",
                    value = p.convergenceNudge,
                    range = -XrStereoMath.MAX_SAFE_CONVERGENCE..XrStereoMath.MAX_SAFE_CONVERGENCE,
                    format = { String.format(Locale.US, "%+.3f", it) },
                    onChange = { v -> viewModel.updateOpticalProfile { it.copy(convergenceNudge = v) } },
                )
                XrSliderRow(
                    label = "Nitidez adaptativa (CAS)",
                    value = p.sharpenStrength,
                    range = 0f..XrStereoMath.MAX_SAFE_SHARPEN,
                    format = { String.format(Locale.US, "%.2f", it) },
                    onChange = { v -> viewModel.updateOpticalProfile { it.copy(sharpenStrength = v) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            if (state.selectedMedia == null) {
                                onImportVideo()
                            } else {
                                viewModel.setOutputMode(XrOutputMode.DEPTH_MAP_DEBUG)
                                viewModel.openFullscreenPlayer()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonViolet, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (state.selectedMedia == null) "ELEGIR VIDEO" else "VER MAPA DEPTH",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.selectOpticalPreset(XrOpticalProfile.SAFE_SHINECON) },
                        border = BorderStroke(1.dp, CardBorder),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("RESET SEGURO", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun XrGamingTab(
    state: VanguardXrUiState,
    viewModel: VanguardXrViewModel,
) {
    val allApps = state.launcherApps
    val query = state.launcherQuery.trim().lowercase(Locale.ROOT)
    val filtered = remember(allApps, state.launcherFilter, query) {
        allApps.filter { app ->
            val filterOk = when (state.launcherFilter) {
                XrLauncherFilter.VR_ADAPTERS -> app.isVerifiedCatalogEntry
                XrLauncherFilter.INSTALLED -> app.isOriginalInstalled
                XrLauncherFilter.ALL_APPS -> true
                XrLauncherFilter.FAVORITES -> app.isFavorite
            }
            val queryOk = query.isEmpty() ||
                app.title.lowercase(Locale.ROOT).contains(query) ||
                app.packageName.lowercase(Locale.ROOT).contains(query)
            filterOk && queryOk
        }
    }
    val installedVrCount = remember(allApps) { allApps.count { it.isVerifiedCatalogEntry && it.isOriginalInstalled } }
    val totalVrCount = remember(allApps) { allApps.count { it.isVerifiedCatalogEntry } }
    val installedTotal = remember(allApps) { allApps.count { it.isOriginalInstalled } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ── Vanguard XR Launcher Command Header (honest 3-route architecture) ──
        item {
            XrSectionCard(title = "VANGUARD XR LAUNCHER · BIBLIOTECA Y ADAPTADORES") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    XrPill("$installedVrCount/$totalVrCount VR", NeonEmerald)
                    XrPill("$installedTotal APKs", NeonCyan)
                    XrPill(
                        if (state.isDefaultHomeRoleHeld) "ROLE_HOME ACTIVO" else "ROLE_HOME OPCIONAL",
                        if (state.isDefaultHomeRoleHeld) NeonEmerald else NeonViolet,
                    )
                }
                Text(
                    "Perfil óptico activo: ${state.opticalProfile.name} (${state.opticalProfile.viewerModelLabel}). Cada APK se resuelve por paquete, versión, firma SHA-256 y ABI — sin fingir estéreo nativo cuando no existe adaptador verificado.",
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
                OutlinedTextField(
                    value = state.launcherQuery,
                    onValueChange = { viewModel.setLauncherQuery(it) },
                    singleLine = true,
                    placeholder = { Text("Buscar APK o paquete...", color = TextMuted, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (state.launcherQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.setLauncherQuery("") }) {
                                Icon(Icons.Filled.Close, contentDescription = "Limpiar", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = CardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XrLauncherFilter.entries.forEach { f ->
                        val count = when (f) {
                            XrLauncherFilter.VR_ADAPTERS -> totalVrCount
                            XrLauncherFilter.INSTALLED -> installedTotal
                            XrLauncherFilter.ALL_APPS -> allApps.size
                            XrLauncherFilter.FAVORITES -> allApps.count { it.isFavorite }
                        }
                        XrChoiceChip("${f.label} ($count)", state.launcherFilter == f, NeonCyan) {
                            viewModel.setLauncherFilter(f)
                        }
                    }
                }
            }
        }

        // ── Honest Android 3-Route Compatibility Card ──
        item {
            XrSectionCard(title = "ARQUITECTURA ANDROID (SIN FALSAS PROMESAS)") {
                XrStatusLine("Ruta A · Adaptador en proceso (14 perfiles)", "PRODUCCIÓN", NeonEmerald)
                XrStatusLine("Ruta B · MediaProjection (ventana autorizada)", "EXPERIMENTAL", NeonAmber)
                XrStatusLine("Ruta C · Privilegios OEM / SurfaceFlinger", "SOLO I+D", TextMuted)
            }
        }

        items(filtered, key = { it.packageName }) { app ->
            val capAccent = when (app.resolvedCapability) {
                StereoCapability.NATIVE_STEREO, StereoCapability.XR_NATIVE -> NeonEmerald
                StereoCapability.DEPTH_BUFFER_25D -> NeonCyan
                StereoCapability.ESTIMATED_DEPTH_25D -> NeonViolet
                StereoCapability.FLAT_SBS -> NeonAmber
                StereoCapability.MONO -> TextMuted
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (app.isOriginalInstalled) CardBgElevated else CardBg,
                border = BorderStroke(
                    1.dp,
                    if (app.isAdaptedVariantInstalled) NeonCyan.copy(alpha = 0.42f) else CardBorder,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (app.isOriginalInstalled) {
                            XrAppIcon(packageName = app.packageName, size = 42.dp)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                app.title,
                                color = TextPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(app.packageName, color = NeonCyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(
                            onClick = { viewModel.toggleLauncherFavorite(app.packageName) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                if (app.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                                contentDescription = "Favorito",
                                tint = if (app.isFavorite) NeonAmber else TextMuted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    // 4 Strictly Separated Evidence States
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XrPill(if (app.isOriginalInstalled) "INSTALADA" else "NO INSTALADA", if (app.isOriginalInstalled) NeonEmerald else TextMuted)
                        XrPill(if (app.isAdaptedVariantInstalled) "ADAPTADOR ACTIVO" else "SIN ADAPTADOR", if (app.isAdaptedVariantInstalled) NeonCyan else TextMuted)
                        XrPill(app.resolvedCapability.badge, capAccent)
                        XrPill(
                            if (app.lastSession?.physicallyVerifiedInHeadset == true) "VERIFICADA VISOR" else "PEND. VISOR",
                            if (app.lastSession?.physicallyVerifiedInHeadset == true) NeonEmerald else NeonAmber,
                        )
                    }

                    // Cryptographic Fingerprint & Strategy
                    if (app.isOriginalInstalled) {
                        val shaShort = app.fingerprint.signingCertificateSha256.take(10).ifEmpty { "N/D" }
                        val abiText = app.fingerprint.supportedAbis.joinToString(",").ifEmpty { "ABI N/D" }
                        val sizeText = if (app.apkSizeBytes > 0L) String.format(Locale.US, " · %.1f MB", app.apkSizeBytes / 1048576f) else ""
                        Text(
                            "v${app.fingerprint.versionName ?: "N/D"} (${app.fingerprint.versionCode}) · $abiText · SHA ${shaShort}…$sizeText",
                            color = TextMuted,
                            fontSize = 10.sp,
                        )
                    }
                    Text(
                        "${app.resolvedStrategy.badge} · ${app.resolvedCapability.label}",
                        color = capAccent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    app.fingerprintMatchWarning?.let { warn ->
                        Text("⚠ $warn", color = NeonAmber, fontSize = 10.sp)
                    }
                    app.supportInstalled?.let { ok ->
                        Text(
                            "Soporte (${app.supportPackageName}): ${if (ok) "instalado" else "ausente"}",
                            color = if (ok) NeonEmerald else NeonAmber,
                            fontSize = 10.sp,
                        )
                    }
                    Text(app.honestNotes, color = Color(0xFFB5C7E8), fontSize = 11.sp, lineHeight = 15.sp)

                    if (app.isOriginalInstalled) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { viewModel.launchLauncherApp(app) },
                                enabled = app.canLaunch,
                                colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (app.resolvedStrategy == XrAdapterStrategy.IN_PROCESS_ADAPTER) "ABRIR EN XR" else "ABRIR",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.toggleLauncherPhysicalVerification(app) },
                                border = BorderStroke(
                                    1.dp,
                                    if (app.lastSession?.physicallyVerifiedInHeadset == true) NeonEmerald else CardBorder,
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    if (app.lastSession?.physicallyVerifiedInHeadset == true) "✓ VISOR" else "VERIF.",
                                    color = if (app.lastSession?.physicallyVerifiedInHeadset == true) NeonEmerald else TextPrimary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            OutlinedButton(
                                onClick = { viewModel.openGameInfo(app.packageName) },
                                border = BorderStroke(1.dp, CardBorder),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text("INFO", color = TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun XrMediaLabTab(
    state: VanguardXrUiState,
    onImportVideo: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            XrSectionCard(title = "INSPECTOR DE METADATOS (LOCAL)") {
                Button(
                    onClick = onImportVideo,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("ANALIZAR ARCHIVO LOCAL", fontSize = 12.sp, fontWeight = FontWeight.Black)
                }
                val m = state.selectedMedia
                if (m == null) {
                    Text("Selecciona un video para extraer contenedor, codec, FPS, bitrate y pista de color reales.", color = TextMuted, fontSize = 12.sp)
                } else {
                    XrKvRow("Archivo", m.displayName)
                    XrKvRow("Contenedor MIME", m.containerMime)
                    XrKvRow("Codec video", m.videoMime)
                    XrKvRow("Codec audio", m.audioMime)
                    XrKvRow("Pistas de audio", m.audioTrackCount.toString())
                    XrKvRow("Resolución", if (m.widthPx > 0 && m.heightPx > 0) "${m.widthPx}×${m.heightPx} px" else "No reportado")
                    XrKvRow("FPS fuente", if (m.frameRateFps > 0f) String.format(Locale.US, "%.2f fps", m.frameRateFps) else "No reportado")
                    XrKvRow("Bitrate", if (m.bitrateBps > 0L) String.format(Locale.US, "%.2f Mbps", m.bitrateBps / 1_000_000f) else "No reportado")
                    XrKvRow("Duración", formatDurationMs(m.durationMs))
                    XrKvRow("Color / HDR", m.colorTransferHint)
                    XrKvRow("Rotación", "${m.rotationDeg}°")
                    XrKvRow("Tamaño", if (m.sizeBytes > 0L) String.format(Locale.US, "%.2f MB", m.sizeBytes / 1048576f) else "No reportado")
                    XrKvRow("Pista estéreo (nombre)", "${m.detectedLayoutHint.displayName} (heurístico)")
                }
            }
        }
        item {
            XrSectionCard(title = "DECODIFICADORES DE VIDEO POR HARDWARE") {
                val decoders = state.capabilities?.hardwareVideoDecoders.orEmpty()
                if (decoders.isEmpty()) {
                    Text("No se reportaron decodificadores HW en MediaCodecList.", color = TextMuted, fontSize = 12.sp)
                } else {
                    decoders.forEach { mime ->
                        Text("• $mime", color = NeonEmerald, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun XrOpticsAndPerfTab(
    state: VanguardXrUiState,
    viewModel: VanguardXrViewModel,
    onCopyReport: () -> Unit,
) {
    val p = state.opticalProfile
    val t = state.telemetry
    var customName by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            XrSectionCard(title = "PERFILES ÓPTICOS SHINECON / PLEGABLES") {
                Button(
                    onClick = { viewModel.openCalibrationGrid() },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonViolet, contentColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.GridOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("PROBAR PATRÓN ÓPTICO SHINECON (GPU)", fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1)
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    XrCinemaEnvironment.entries.forEach { env ->
                        XrChoiceChip(
                            label = env.displayName,
                            selected = state.environment == env,
                            accent = NeonAmber,
                            onClick = { viewModel.setEnvironment(env) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Seguimiento cabeza 3DoF (rotacional)", color = TextPrimary, fontSize = 12.sp)
                    Switch(
                        checked = state.headTracking3Dof,
                        onCheckedChange = { viewModel.setHeadTracking3Dof(it) },
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (XrOpticalProfile.BUILT_IN_PROFILES + state.customProfiles).forEach { preset ->
                        XrChoiceChip(
                            label = preset.name,
                            selected = preset.id == p.id,
                            accent = NeonCyan,
                            onClick = { viewModel.selectOpticalPreset(preset) },
                        )
                    }
                }
                XrSliderRow("Distorsión lente k1", p.lensDistortionK1, -XrStereoMath.MAX_SAFE_DISTORTION_K..XrStereoMath.MAX_SAFE_DISTORTION_K, { String.format(Locale.US, "%.3f", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(lensDistortionK1 = v) }
                }
                Text("Visor actual: ${p.viewerModelLabel}", color = NeonAmber, fontSize = 10.sp)
                XrSliderRow("Distancia pantalla→lente (mm)", p.screenToLensMm, 30f..65f, { String.format(Locale.US, "%.1f mm", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(screenToLensMm = v) }
                }
                XrSliderRow("Separación entre lentes (mm)", p.interLensMm, 52f..76f, { String.format(Locale.US, "%.1f mm", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(interLensMm = v) }
                }
                XrSliderRow("Distorsión lente k2", p.lensDistortionK2, -XrStereoMath.MAX_SAFE_DISTORTION_K..XrStereoMath.MAX_SAFE_DISTORTION_K, { String.format(Locale.US, "%.3f", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(lensDistortionK2 = v) }
                }
                XrSliderRow("Aberración cromática", p.chromaticAberration, 0f..XrStereoMath.MAX_SAFE_CA, { String.format(Locale.US, "%.4f", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(chromaticAberration = v) }
                }
                XrSliderRow("Alineación IPD horizontal", p.ipdShift, -XrStereoMath.MAX_SAFE_IPD_SHIFT..XrStereoMath.MAX_SAFE_IPD_SHIFT, { String.format(Locale.US, "%.3f", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(ipdShift = v) }
                }
                XrSliderRow("Alineación vertical", p.verticalOffset, -XrStereoMath.MAX_SAFE_VERTICAL_OFFSET..XrStereoMath.MAX_SAFE_VERTICAL_OFFSET, { String.format(Locale.US, "%.3f", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(verticalOffset = v) }
                }
                XrSliderRow("Escala por ojo", p.eyeScale, XrStereoMath.MIN_EYE_SCALE..XrStereoMath.MAX_EYE_SCALE, { String.format(Locale.US, "%.2f×", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(eyeScale = v) }
                }
                XrSliderRow("Máscara / viñeta", p.vignetteStrength, 0f..1f, { String.format(Locale.US, "%.2f", it) }) { v ->
                    viewModel.updateOpticalProfile { it.copy(vignetteStrength = v) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        placeholder = { Text("Nombre perfil local", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            viewModel.saveCurrentProfileAsCustom(customName)
                            customName = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonEmerald, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("GUARDAR", fontSize = 11.sp, fontWeight = FontWeight.Black)
                    }
                }
            }
        }

        item {
            XrSectionCard(title = "PERFIL DE RENDIMIENTO") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    XrPerformanceProfile.entries.forEach { mode ->
                        XrChoiceChip(
                            label = mode.displayName,
                            selected = state.performanceProfile == mode,
                            accent = NeonViolet,
                            onClick = { viewModel.setPerformanceProfile(mode) },
                        )
                    }
                }
                Text(state.performanceProfile.description, color = TextMuted, fontSize = 12.sp)
            }
        }

        item {
            XrSectionCard(title = "TELEMETRÍA Y CAPACIDADES REALES") {
                val cap = state.capabilities
                if (cap != null) {
                    XrKvRow("Dispositivo", "${cap.manufacturer} ${cap.model}")
                    XrKvRow("Android / ABI", "${cap.androidVersion} (API ${cap.apiLevel}) · ${cap.primaryAbi}")
                    XrKvRow("RAM total", "${cap.totalRamMb} MB")
                    XrKvRow("Vulkan", cap.vulkanVersionLabel)
                    XrKvRow("OpenGL ES", cap.openGlEsVersionLabel)
                    XrKvRow("Sensores", "Gyro=${if (cap.hasGyroscope) "Sí" else "No"} · RotVec=${if (cap.hasRotationVector) "Sí" else "No"}")
                }
                XrKvRow("Renderer GL activo", t.gpuRenderer)
                XrKvRow("FPS GL medidos", if (t.measuredFps > 0f) String.format(Locale.US, "%.1f fps", t.measuredFps) else "Inicia un video para medir")
                XrKvRow("Frame time p50 / p95", if (t.frameTimeP50Ms > 0f) String.format(Locale.US, "%.2f / %.2f ms", t.frameTimeP50Ms, t.frameTimeP95Ms) else "Sin muestras")
                XrKvRow("Dropped frames", t.droppedFrames.toString())
                XrKvRow("Heap JVM / Native", String.format(Locale.US, "%.1f/%.1f MB · Native %.1f MB", t.jvmHeapUsedMb, t.jvmHeapMaxMb, t.nativeHeapMb))
                XrKvRow("Estado térmico", t.thermalStatusLabel)
                XrKvRow("Batería", if (t.batteryPercent >= 0) "${t.batteryPercent}%" else "No disponible")
                XrKvRow("Uso GPU %", t.gpuUtilizationLabel)

                Button(
                    onClick = onCopyReport,
                    colors = ButtonDefaults.buttonColors(containerColor = NeonCyan, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("COPIAR DIAGNÓSTICO LOCAL", fontSize = 12.sp, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun XrSectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = CardBg,
        border = BorderStroke(1.dp, CardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, color = NeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            content()
        }
    }
}

@Composable
private fun XrKpiTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardBgElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, color = TextMuted, fontSize = 8.sp, fontWeight = FontWeight.Black, maxLines = 1)
            Text(value, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun XrPill(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f)),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.4.sp,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun XrChoiceChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.22f) else CardBgElevated,
        border = BorderStroke(1.dp, if (selected) accent else CardBorder),
    ) {
        Text(
            text = label,
            color = if (selected) TextPrimary else TextMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun XrSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String,
    onChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = TextPrimary, fontSize = 12.sp)
            Text(format(value), color = NeonCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = NeonCyan,
                activeTrackColor = NeonCyan,
                inactiveTrackColor = CardBorder,
            ),
        )
    }
}

@Composable
private fun XrKvRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = TextMuted, fontSize = 11.sp, modifier = Modifier.weight(0.45f))
        Text(value, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.55f))
    }
}

@Composable
private fun XrStatusLine(label: String, status: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextPrimary, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        XrPill(status, color)
    }
}

@Composable
private fun XrLibraryRow(
    item: XrMediaItem,
    isSelected: Boolean,
    onPlay: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    Surface(
        onClick = onPlay,
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) CardBgElevated else CardBg,
        border = BorderStroke(1.dp, if (isSelected) NeonCyan else CardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.Movie, contentDescription = null, tint = NeonCyan)
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayName, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${if (item.widthPx > 0) "${item.widthPx}×${item.heightPx}" else "Res N/D"} · ${formatDurationMs(item.durationMs)} · ${item.detectedLayoutHint.badge}",
                    color = TextMuted,
                    fontSize = 10.sp,
                )
            }
            if (onRemove != null) {
                IconButton(onClick = onRemove) {
                    Icon(Icons.Filled.Delete, contentDescription = "Quitar de biblioteca", tint = TextMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun XrAppIcon(packageName: String, size: Dp) {
    val context = LocalContext.current
    val bitmap: ImageBitmap? = remember(packageName) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            drawable.toBitmap(width = 128, height = 128).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = packageName,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(CardBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.SportsEsports, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(size * 0.55f))
        }
    }
}
