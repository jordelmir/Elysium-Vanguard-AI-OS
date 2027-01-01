package com.elysium.vanguard.xr.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.elysium.vanguard.xr.capabilities.XrDeviceCapabilitiesProbe
import com.elysium.vanguard.xr.core.XrCinemaAspectMode
import com.elysium.vanguard.xr.core.XrCinemaEnvironment
import com.elysium.vanguard.xr.core.XrCinemaScreenSize
import com.elysium.vanguard.xr.core.XrDepthPreset
import com.elysium.vanguard.xr.core.XrDeviceCapabilities
import com.elysium.vanguard.xr.core.XrError
import com.elysium.vanguard.xr.core.XrGiantScreenConfig
import com.elysium.vanguard.xr.core.XrImaxConfig
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.core.XrInstalledGameStatus
import com.elysium.vanguard.xr.core.XrMediaItem
import com.elysium.vanguard.xr.core.XrOpticalProfile
import com.elysium.vanguard.xr.core.XrOutputMode
import com.elysium.vanguard.xr.core.XrPerformanceProfile
import com.elysium.vanguard.xr.core.XrPreferencesStore
import com.elysium.vanguard.xr.core.XrRuntimeState
import com.elysium.vanguard.xr.core.XrRuntimeTelemetry
import com.elysium.vanguard.xr.core.XrTab
import com.elysium.vanguard.xr.core.XrYtVrConfig
import com.elysium.vanguard.xr.diagnostics.XrDiagnosticsReport
import com.elysium.vanguard.xr.gaming.XrGameCatalog
import com.elysium.vanguard.xr.launcher.XrDiscoveredApp
import com.elysium.vanguard.xr.launcher.XrLauncherDiscovery
import com.elysium.vanguard.xr.launcher.XrLauncherFilter
import com.elysium.vanguard.xr.launcher.XrLauncherSessionStore
import com.elysium.vanguard.xr.launcher.XrSessionRecord
import com.elysium.vanguard.xr.media.XrMediaInspector
import com.elysium.vanguard.xr.renderer.XrPlaybackSnapshot
import com.elysium.vanguard.xr.renderer.XrRenderParams
import com.elysium.vanguard.xr.stereo.XrFrameStats
import com.elysium.vanguard.xr.stereo.XrGiantScreenMath
import com.elysium.vanguard.xr.stereo.XrStereoMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VanguardXrUiState(
    val activeTab: XrTab = XrTab.OVERVIEW,
    val runtimeState: XrRuntimeState = XrRuntimeState.IDLE,
    val capabilities: XrDeviceCapabilities? = null,
    val telemetry: XrRuntimeTelemetry = XrRuntimeTelemetry(),
    val opticalProfile: XrOpticalProfile = XrOpticalProfile.SAFE_SHINECON,
    val ytVrConfig: XrYtVrConfig = XrYtVrConfig(),
    val imaxConfig: XrImaxConfig = XrImaxConfig(),
    val giantScreenConfig: XrGiantScreenConfig = XrGiantScreenConfig(),
    val depthPreset: XrDepthPreset = XrDepthPreset.EQUILIBRADO,
    val customProfiles: List<XrOpticalProfile> = emptyList(),
    val performanceProfile: XrPerformanceProfile = XrPerformanceProfile.BALANCED,
    val inputLayout: XrInputStereoLayout = XrInputStereoLayout.MONO_2D,
    val outputMode: XrOutputMode = XrOutputMode.SBS_DUAL_EYE,
    val aspectMode: XrCinemaAspectMode = XrCinemaAspectMode.FIT,
    val environment: XrCinemaEnvironment = XrCinemaEnvironment.DEEP_SPACE,
    val screenSize: XrCinemaScreenSize = XrCinemaScreenSize.GIANT_300,
    val virtualDistanceMeters: Float = XrCinemaScreenSize.GIANT_300.defaultDistanceMeters,
    val headTracking3Dof: Boolean = false,
    val playbackSpeed: Float = 1.0f,
    val library: List<XrMediaItem> = emptyList(),
    val selectedMedia: XrMediaItem? = null,
    val games: List<XrInstalledGameStatus> = emptyList(),
    val launcherApps: List<XrDiscoveredApp> = emptyList(),
    val launcherFilter: XrLauncherFilter = XrLauncherFilter.VR_ADAPTERS,
    val launcherQuery: String = "",
    val isDefaultHomeRoleHeld: Boolean = false,
    val playback: XrPlaybackSnapshot = XrPlaybackSnapshot(),
    val isFullscreenPlayerOpen: Boolean = false,
    val lastError: XrError? = null,
    val statusBanner: String? = null,
) {
    fun toRenderParams(): XrRenderParams = XrRenderParams(
        inputLayout = inputLayout,
        outputMode = outputMode,
        aspectMode = aspectMode,
        environment = environment,
        screenSize = imaxConfig.screenSize,
        virtualDistanceMeters = virtualDistanceMeters,
        opticalProfile = opticalProfile,
        ytVrConfig = ytVrConfig,
        imaxConfig = imaxConfig,
        giantScreenConfig = giantScreenConfig,
        performanceProfile = performanceProfile,
        targetRefreshHz = telemetry.displayRefreshHz.takeIf { it > 0f } ?: 60f,
        headTracking3Dof = headTracking3Dof,
        playbackSpeed = playbackSpeed,
    )
}

class VanguardXrViewModel(application: Application) : AndroidViewModel(application) {
    private val store = XrPreferencesStore(application)
    private val launcherStore = XrLauncherSessionStore(application)
    private val initialLibrary = store.loadLibrary()
    private val initialLastUri = store.loadLastMediaUri()
    private val _uiState = MutableStateFlow(
        VanguardXrUiState(
            opticalProfile = store.loadActiveProfile(),
            ytVrConfig = store.loadYtVrConfig(),
            imaxConfig = store.loadImaxConfig(),
            giantScreenConfig = store.loadGiantScreenConfig(),
            depthPreset = store.loadDepthPreset(),
            customProfiles = store.loadCustomProfiles(),
            performanceProfile = store.loadPerformanceProfile(),
            inputLayout = store.loadLastLayout(),
            outputMode = store.loadLastOutputMode(),
            aspectMode = store.loadLastAspect(),
            environment = store.loadLastEnvironment(),
            screenSize = store.loadLastScreenSize(),
            virtualDistanceMeters = store.loadVirtualDistanceMeters(),
            headTracking3Dof = store.loadHeadTracking3Dof(),
            playbackSpeed = store.loadPlaybackSpeed(),
            library = initialLibrary,
            selectedMedia = initialLibrary.firstOrNull { it.uriString == initialLastUri } ?: initialLibrary.firstOrNull(),
        )
    )
    val uiState: StateFlow<VanguardXrUiState> = _uiState.asStateFlow()

    init {
        refreshDeviceAndGames()
    }

    fun selectTab(tab: XrTab) {
        _uiState.update { it.copy(activeTab = tab, statusBanner = null) }
    }

    fun refreshDeviceAndGames() {
        val ctx = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            val caps = XrDeviceCapabilitiesProbe.probe(ctx)
            val games = XrGameCatalog.discoverInstalled(ctx)
            val launcherApps = XrLauncherDiscovery.discoverAllApps(ctx, launcherStore)
            val homeRoleHeld = XrLauncherDiscovery.isDefaultHomeRoleHeld(ctx)
            val telemetry = XrDeviceCapabilitiesProbe.sampleTelemetry(
                context = ctx,
                gpuRenderer = _uiState.value.telemetry.gpuRenderer,
                glVersion = _uiState.value.telemetry.glVersion,
                frameStats = XrFrameStats(0f, 0f, 0f, 0L),
                totalFrames = 0L,
            )
            _uiState.update {
                it.copy(
                    capabilities = caps,
                    games = games,
                    launcherApps = launcherApps,
                    isDefaultHomeRoleHeld = homeRoleHeld,
                    telemetry = telemetry,
                    runtimeState = if (it.selectedMedia != null) it.runtimeState else XrRuntimeState.READY,
                )
            }
        }
    }

    fun importLocalVideo(uri: Uri, openCinema: Boolean = true) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        _uiState.update { it.copy(runtimeState = XrRuntimeState.ANALYZING, lastError = null) }
        viewModelScope.launch {
            val item = XrMediaInspector.inspect(ctx, uri)
            store.upsertLibraryItem(item)
            store.saveLastMediaUri(item.uriString)
            val suggestedLayout = if (item.detectedLayoutHint != XrInputStereoLayout.MONO_2D) {
                item.detectedLayoutHint
            } else {
                _uiState.value.inputLayout
            }
            store.saveLastLayout(suggestedLayout)
            _uiState.update {
                it.copy(
                    selectedMedia = item,
                    library = store.loadLibrary(),
                    inputLayout = suggestedLayout,
                    runtimeState = XrRuntimeState.READY,
                    activeTab = if (openCinema) XrTab.CINEMA else it.activeTab,
                    statusBanner = "Importado localmente: ${item.displayName}",
                )
            }
        }
    }

    fun selectLibraryItem(item: XrMediaItem, openFullscreen: Boolean = false) {
        store.saveLastMediaUri(item.uriString)
        _uiState.update {
            it.copy(
                selectedMedia = item,
                lastError = null,
                isFullscreenPlayerOpen = openFullscreen,
                activeTab = if (!openFullscreen) XrTab.CINEMA else it.activeTab,
                runtimeState = XrRuntimeState.READY,
            )
        }
    }

    fun removeLibraryItem(uriString: String) {
        store.removeLibraryItem(uriString)
        _uiState.update { state ->
            state.copy(
                library = store.loadLibrary(),
                selectedMedia = state.selectedMedia?.takeUnless { it.uriString == uriString },
            )
        }
    }

    fun openFullscreenPlayer() {
        if (_uiState.value.selectedMedia != null || _uiState.value.outputMode == XrOutputMode.CALIBRATION_GRID) {
            _uiState.update { it.copy(isFullscreenPlayerOpen = true, runtimeState = XrRuntimeState.RENDERING) }
        }
    }

    fun openCalibrationGrid() {
        _uiState.update {
            it.copy(
                outputMode = XrOutputMode.CALIBRATION_GRID,
                isFullscreenPlayerOpen = true,
                runtimeState = XrRuntimeState.RENDERING,
            )
        }
    }

    fun setEnvironment(env: XrCinemaEnvironment) {
        store.saveLastEnvironment(env)
        _uiState.update { it.copy(environment = env) }
    }

    fun setHeadTracking3Dof(enabled: Boolean) {
        store.saveHeadTracking3Dof(enabled)
        _uiState.update { it.copy(headTracking3Dof = enabled) }
    }

    fun setPlaybackSpeed(speed: Float) {
        val safe = speed.coerceIn(0.5f, 2.0f)
        store.savePlaybackSpeed(safe)
        _uiState.update { it.copy(playbackSpeed = safe) }
    }

    fun closeFullscreenPlayer() {
        _uiState.update { it.copy(isFullscreenPlayerOpen = false, runtimeState = XrRuntimeState.READY) }
    }

    fun setInputLayout(layout: XrInputStereoLayout) {
        store.saveLastLayout(layout)
        _uiState.update { it.copy(inputLayout = layout) }
    }

    fun setOutputMode(mode: XrOutputMode) {
        store.saveLastOutputMode(mode)
        _uiState.update { it.copy(outputMode = mode) }
    }

    fun setScreenSize(size: XrCinemaScreenSize) {
        store.saveLastScreenSize(size)
        store.saveVirtualDistanceMeters(size.defaultDistanceMeters)
        val nextImax = _uiState.value.imaxConfig.copy(screenSize = size)
        store.saveImaxConfig(nextImax)
        _uiState.update {
            it.copy(
                screenSize = size,
                imaxConfig = nextImax,
                virtualDistanceMeters = size.defaultDistanceMeters,
            )
        }
    }

    fun updateYtVrConfig(transform: (XrYtVrConfig) -> XrYtVrConfig) {
        val raw = transform(_uiState.value.ytVrConfig)
        val safe = raw.copy(
            lensFill = XrStereoMath.sanitizeYtVrLensFill(raw.lensFill),
            cornerRoundness = XrStereoMath.sanitizeYtVrCorner(raw.cornerRoundness),
            vignetteStrength = raw.vignetteStrength.coerceIn(0f, 0.6f),
            inwardOffset = raw.inwardOffset.coerceIn(0f, 0.14f),
        )
        store.saveYtVrConfig(safe)
        _uiState.update { it.copy(ytVrConfig = safe) }
    }

    fun resetYtVrConfig() {
        val def = XrYtVrConfig()
        store.saveYtVrConfig(def)
        _uiState.update { it.copy(ytVrConfig = def, statusBanner = "YT VR Óptico restablecido") }
    }

    fun updateImaxConfig(transform: (XrImaxConfig) -> XrImaxConfig) {
        val raw = transform(_uiState.value.imaxConfig)
        val safe = raw.copy(
            curvature = XrStereoMath.sanitizeImaxCurvature(raw.curvature),
            ambilightBounce = raw.ambilightBounce.coerceIn(0f, 1f),
        )
        store.saveImaxConfig(safe)
        store.saveLastScreenSize(safe.screenSize)
        _uiState.update { it.copy(imaxConfig = safe, screenSize = safe.screenSize) }
    }

    fun openImaxPlayer() {
        if (_uiState.value.selectedMedia == null) return
        val mode = if (_uiState.value.imaxConfig.dualEyeSbs) XrOutputMode.SBS_DUAL_EYE else XrOutputMode.FLAT_CINEMA
        store.saveLastOutputMode(mode)
        _uiState.update { it.copy(outputMode = mode, isFullscreenPlayerOpen = true, runtimeState = XrRuntimeState.RENDERING) }
    }

    fun openYtVrPlayer() {
        if (_uiState.value.selectedMedia == null) return
        store.saveLastOutputMode(XrOutputMode.YOUTUBE_VR_APERTURE)
        _uiState.update {
            it.copy(
                outputMode = XrOutputMode.YOUTUBE_VR_APERTURE,
                isFullscreenPlayerOpen = true,
                runtimeState = XrRuntimeState.RENDERING,
            )
        }
    }

    fun updateGiantScreenConfig(transform: (XrGiantScreenConfig) -> XrGiantScreenConfig) {
        val safe = XrGiantScreenMath.sanitizeConfig(transform(_uiState.value.giantScreenConfig))
        store.saveGiantScreenConfig(safe)
        _uiState.update { it.copy(giantScreenConfig = safe) }
    }

    fun resetGiantScreenConfig() {
        val def = XrGiantScreenConfig()
        store.saveGiantScreenConfig(def)
        _uiState.update { it.copy(giantScreenConfig = def, statusBanner = "Giant Screen restablecido (46° RayNeo Ref)") }
    }

    fun openGiantScreenPlayer() {
        if (_uiState.value.selectedMedia == null) return
        store.saveLastOutputMode(XrOutputMode.GIANT_SCREEN)
        _uiState.update {
            it.copy(
                outputMode = XrOutputMode.GIANT_SCREEN,
                isFullscreenPlayerOpen = true,
                runtimeState = XrRuntimeState.RENDERING,
            )
        }
    }

    fun setDepthPreset(preset: XrDepthPreset) {
        store.saveDepthPreset(preset)
        val next = XrStereoMath.sanitizeProfile(
            _uiState.value.opticalProfile.copy(
                depthIntensity = preset.depthIntensity,
                stereoSeparation = preset.stereoSeparation,
                convergenceNudge = preset.convergenceNudge,
                depthContrast = preset.depthContrast,
                edgePop = preset.edgePop,
            )
        )
        store.saveActiveProfile(next)
        _uiState.update { it.copy(depthPreset = preset, opticalProfile = next) }
    }

    fun cycleDepthPreset() {
        val all = XrDepthPreset.entries
        val nextIdx = (all.indexOf(_uiState.value.depthPreset) + 1) % all.size
        setDepthPreset(all[nextIdx])
    }

    fun setVirtualDistanceMeters(meters: Float) {
        val clamped = meters.coerceIn(XrStereoMath.MIN_VIRTUAL_DISTANCE_M, XrStereoMath.MAX_VIRTUAL_DISTANCE_M)
        store.saveVirtualDistanceMeters(clamped)
        _uiState.update { it.copy(virtualDistanceMeters = clamped) }
    }

    fun setAspectMode(mode: XrCinemaAspectMode) {
        store.saveLastAspect(mode)
        _uiState.update { it.copy(aspectMode = mode) }
    }

    fun setPerformanceProfile(profile: XrPerformanceProfile) {
        store.savePerformanceProfile(profile)
        _uiState.update { it.copy(performanceProfile = profile) }
    }

    fun updateOpticalProfile(transform: (XrOpticalProfile) -> XrOpticalProfile) {
        val next = XrStereoMath.sanitizeProfile(transform(_uiState.value.opticalProfile))
        store.saveActiveProfile(next)
        _uiState.update { it.copy(opticalProfile = next) }
    }

    fun selectOpticalPreset(preset: XrOpticalProfile) {
        val safe = XrStereoMath.sanitizeProfile(preset)
        store.saveActiveProfile(safe)
        _uiState.update { it.copy(opticalProfile = safe, statusBanner = "Perfil aplicado: ${safe.name}") }
    }

    fun saveCurrentProfileAsCustom(label: String) {
        val clean = label.trim().ifBlank { "Perfil ${System.currentTimeMillis() % 1000}" }
        val custom = _uiState.value.opticalProfile.copy(
            id = "custom_${System.currentTimeMillis()}",
            name = clean,
        )
        store.saveCustomProfile(custom)
        store.saveActiveProfile(custom)
        _uiState.update {
            it.copy(
                opticalProfile = custom,
                customProfiles = store.loadCustomProfiles(),
                statusBanner = "Perfil guardado localmente: $clean",
            )
        }
    }

    fun onPlaybackChanged(snapshot: XrPlaybackSnapshot) {
        _uiState.update {
            it.copy(
                playback = snapshot,
                runtimeState = if (snapshot.isPlaying) XrRuntimeState.RENDERING else it.runtimeState,
            )
        }
    }

    fun onRuntimeError(error: XrError) {
        _uiState.update { it.copy(lastError = error, runtimeState = XrRuntimeState.FAILED) }
    }

    fun clearError() {
        _uiState.update { it.copy(lastError = null, runtimeState = XrRuntimeState.READY) }
    }

    fun sampleLiveTelemetry(
        gpuRenderer: String,
        glVersion: String,
        frameStats: XrFrameStats,
        totalFrames: Long,
    ) {
        val ctx = getApplication<Application>()
        val sampled = XrDeviceCapabilitiesProbe.sampleTelemetry(
            context = ctx,
            gpuRenderer = gpuRenderer,
            glVersion = glVersion,
            frameStats = frameStats,
            totalFrames = totalFrames,
        )
        _uiState.update { it.copy(telemetry = sampled) }
    }

    fun setLauncherFilter(filter: XrLauncherFilter) {
        _uiState.update { it.copy(launcherFilter = filter) }
    }

    fun setLauncherQuery(query: String) {
        _uiState.update { it.copy(launcherQuery = query) }
    }

    fun toggleLauncherFavorite(packageName: String) {
        val nextFavs = launcherStore.toggleFavorite(packageName)
        _uiState.update { state ->
            state.copy(
                launcherApps = state.launcherApps
                    .map { it.copy(isFavorite = it.packageName in nextFavs) }
                    .sortedWith(
                        compareByDescending<XrDiscoveredApp> { it.isFavorite }
                            .thenByDescending { it.isVerifiedCatalogEntry }
                            .thenByDescending { it.isOriginalInstalled }
                            .thenBy { it.title.lowercase() }
                    )
            )
        }
    }

    fun toggleLauncherPhysicalVerification(app: XrDiscoveredApp) {
        val state = _uiState.value
        val deviceModel = state.capabilities?.let { "${it.manufacturer} ${it.model}" } ?: android.os.Build.MODEL
        val updated = launcherStore.togglePhysicalVerification(app, state.opticalProfile.id, deviceModel)
        _uiState.update { s ->
            s.copy(
                launcherApps = s.launcherApps.map {
                    if (it.packageName == app.packageName) it.copy(lastSession = updated) else it
                },
                statusBanner = if (updated.physicallyVerifiedInHeadset) {
                    "Verificación física marcada: ${app.title} (${state.opticalProfile.name})"
                } else {
                    "Verificación física retirada: ${app.title}"
                },
            )
        }
    }

    fun launchLauncherApp(app: XrDiscoveredApp): Boolean {
        val ok = XrGameCatalog.launchGame(getApplication(), app.packageName)
        if (ok) {
            val state = _uiState.value
            val deviceModel = state.capabilities?.let { "${it.manufacturer} ${it.model}" } ?: android.os.Build.MODEL
            val rec = XrSessionRecord(
                packageName = app.packageName,
                versionCode = app.fingerprint.versionCode,
                capabilityUsed = app.resolvedCapability,
                strategyUsed = app.resolvedStrategy,
                launchedAtEpochMs = System.currentTimeMillis(),
                deviceModel = deviceModel,
                opticalProfileId = state.opticalProfile.id,
                physicallyVerifiedInHeadset = app.lastSession?.physicallyVerifiedInHeadset ?: false,
            )
            launcherStore.recordSession(rec)
            _uiState.update { s ->
                s.copy(
                    launcherApps = s.launcherApps.map {
                        if (it.packageName == app.packageName) it.copy(lastSession = rec) else it
                    },
                    statusBanner = "Iniciando ${app.title} · ${app.resolvedCapability.badge} (${app.resolvedStrategy.badge})",
                )
            }
        } else {
            _uiState.update {
                it.copy(statusBanner = "No se pudo abrir ${app.packageName} desde este dispositivo.")
            }
        }
        return ok
    }

    fun launchGame(packageName: String): Boolean {
        val matched = _uiState.value.launcherApps.firstOrNull { it.packageName == packageName }
        if (matched != null) return launchLauncherApp(matched)
        val ok = XrGameCatalog.launchGame(getApplication(), packageName)
        if (!ok) {
            _uiState.update {
                it.copy(statusBanner = "No se pudo abrir $packageName desde este dispositivo.")
            }
        }
        return ok
    }

    fun openGameInfo(packageName: String) {
        XrGameCatalog.openAppDetails(getApplication(), packageName)
    }

    fun buildDiagnosticsText(): String {
        val s = _uiState.value
        return XrDiagnosticsReport.buildTextReport(
            capabilities = s.capabilities,
            telemetry = s.telemetry,
            profile = s.opticalProfile,
            games = s.games,
            lastError = s.lastError?.let { "${it.code.code}: ${it.message}" },
        )
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }
}
