package com.elysium.vanguard.xr.core

import kotlinx.serialization.Serializable

/**
 * Vanguard XR Runtime contracts.
 * 100% local, zero cloud dependency, honest evidence states.
 */
@Serializable
enum class XrRuntimeState(val label: String) {
    IDLE("En espera"),
    ANALYZING("Analizando"),
    READY("Listo"),
    PROCESSING("Procesando"),
    RENDERING("Renderizando"),
    COMPLETED("Completado"),
    FAILED("Error"),
    CANCELLED("Cancelado"),
    UNSUPPORTED("No soportado"),
    WAITING_FOR_RESOURCES("Esperando recursos"),
}

@Serializable
enum class XrErrorCode(val code: String) {
    MEDIA_PERMISSION_REVOKED("XR-MEDIA-001"),
    MEDIA_OPEN_FAILED("XR-MEDIA-002"),
    MEDIA_UNSUPPORTED_CODEC("XR-MEDIA-003"),
    MEDIA_DECODER_ERROR("XR-MEDIA-004"),
    GL_SHADER_COMPILE_FAILED("XR-GL-001"),
    GL_PROGRAM_LINK_FAILED("XR-GL-002"),
    GL_CONTEXT_LOST("XR-GL-003"),
    APP_NOT_INSTALLED("XR-GAME-001"),
    APP_NO_LAUNCH_INTENT("XR-GAME-002"),
    STORAGE_PERSISTENCE_FAILED("XR-STORE-001"),
}

@Serializable
data class XrError(
    val code: XrErrorCode,
    val message: String,
    val recoverable: Boolean = true,
)

@Serializable
enum class XrInputStereoLayout(
    val displayName: String,
    val badge: String,
    val isNativeStereo: Boolean,
    val honestNote: String,
) {
    MONO_2D(
        displayName = "2D Plano",
        badge = "2D MONO",
        isNativeStereo = false,
        honestNote = "Fuente monocámara estándar sin disparidad estéreo real.",
    ),
    SBS_HALF(
        displayName = "SBS Half",
        badge = "SBS NATIVO",
        isNativeStereo = true,
        honestNote = "Mitades izquierda/derecha desde fuente estéreo real (resolución horizontal efectiva 50 % por ojo).",
    ),
    SBS_FULL(
        displayName = "SBS Full",
        badge = "SBS FULL",
        isNativeStereo = true,
        honestNote = "Fotogramas completos lado a lado desde fuente estéreo.",
    ),
    TB_HALF(
        displayName = "Top-Bottom Half",
        badge = "TB NATIVO",
        isNativeStereo = true,
        honestNote = "Mitades superior/inferior desde fuente estéreo (resolución vertical efectiva 50 % por ojo).",
    ),
    TB_FULL(
        displayName = "Top-Bottom Full",
        badge = "TB FULL",
        isNativeStereo = true,
        honestNote = "Fotogramas completos arriba/abajo desde fuente estéreo.",
    ),
    RECONSTRUCTED_2_5D(
        displayName = "2.5D Heurístico",
        badge = "2.5D GPU",
        isNativeStereo = false,
        honestNote = "Reconstrucción local heurística (luminancia/gradiente/perspectiva). No es estéreo nativo ni IA profunda.",
    ),
    AI_ZIPDEPTH(
        displayName = "IA ZipDepth",
        badge = "IA DEPTH",
        isNativeStereo = false,
        honestNote = "Profundidad IA monocular local (ZipDepth 256×256 LiteRT CPU, MIT). Anclaje por plano fijo de escena; no recupera geometría oculta ni distancia métrica.",
    ),
}

@Serializable
enum class XrOutputMode(val displayName: String, val isDualEye: Boolean) {
    FLAT_CINEMA("Cine 2D", false),
    SBS_DUAL_EYE("Visor SBS", true),
    YOUTUBE_VR_APERTURE("YT VR Óptico", true),
    GIANT_SCREEN("Giant Screen", true),
    DEPTH_MAP_DEBUG("Mapa Profundidad", false),
    CALIBRATION_GRID("Patrón Óptico", true),
}

@Serializable
enum class XrAngularFovPreset(
    val displayName: String,
    val badge: String,
    val diagonalFovDeg: Float,
    val honestNote: String,
) {
    RAYNEO_46(
        displayName = "46° RayNeo Ref",
        badge = "46°",
        diagonalFovDeg = 46.1f,
        honestNote = "Mismo ángulo diagonal que RayNeo Air 3s Pro (201\" a 6 m). Máxima nitidez por grado.",
    ),
    CINEMA_WIDE_60(
        displayName = "60° Cine Amplio",
        badge = "60°",
        diagonalFovDeg = 60f,
        honestNote = "Cine virtual de gran formato equilibrado entre tamaño aparente y PPD.",
    ),
    IMMERSIVE_75(
        displayName = "75° Envolvente",
        badge = "75°",
        diagonalFovDeg = 75f,
        honestNote = "Experiencia muy envolvente; reduce PPD respecto a 46°.",
    ),
    PANORAMIC_90(
        displayName = "90° Panorámico",
        badge = "90°",
        diagonalFovDeg = 90f,
        honestNote = "Objetivo experimental amplio; la nitidez periférica depende de las lentes reales del visor.",
    ),
    CUSTOM(
        displayName = "Personalizado",
        badge = "CUSTOM",
        diagonalFovDeg = 0f,
        honestNote = "Ángulo diagonal definido manualmente según calibración física.",
    ),
}

/**
 * Independent configuration for Vanguard Giant Screen (Mobile Optical Cinema Engine).
 * Keeps apparent angular size strictly separated from stereoscopic depth disparity.
 */
@Serializable
data class XrGiantScreenConfig(
    val fovPreset: XrAngularFovPreset = XrAngularFovPreset.CINEMA_WIDE_60,
    val customDiagonalFovDeg: Float = 60.0f,
    val virtualDistanceMeters: Float = 6.0f,
    val viewerFovHorizontalDeg: Float = 85f,
    val viewerFovVerticalDeg: Float = 56f,
    val screenCurvature: Float = 0.0f,
    val centralSharpnessBoost: Float = 0.65f,
    val detailClarity: Float = 0.55f,
    val dibrPrecision: Boolean = true,
    val maxDisparityArcmin: Float = 48f,
    val popOutBalance: Float = 0.0f,
    val dualEyeSbs: Boolean = true,
    val showOpticalGuide: Boolean = false,
)

@Serializable
enum class XrCinemaScreenSize(
    val displayName: String,
    val badge: String,
    val diagonalInches: Int,
    val defaultDistanceMeters: Float,
) {
    STANDARD_120("120\" Sala", "120\"", 120, 4.4f),
    LARGE_200("200\" Cine", "200\"", 200, 5.0f),
    GIANT_300("300\" Gigante", "300\"", 300, 5.2f),
}

@Serializable
enum class XrImaxSeatingRow(
    val displayName: String,
    val badge: String,
    val distanceMultiplier: Float,
    val verticalTilt: Float,
) {
    FRONT_IMMERSIVE("Primera Fila", "FILA A", 0.78f, -0.05f),
    OPTIMAL_CENTER("Centro Óptimo", "CENTRO", 1.00f, 0.0f),
    BALCONY_WIDE("Balcón Alto", "BALCÓN", 1.24f, 0.04f),
}

@Serializable
enum class XrImaxTheme(
    val displayName: String,
    val badge: String,
    val shaderId: Int,
) {
    IMAX_LASER("IMAX Láser", "LÁSER", 0),
    DARK_AUDITORIUM("Sala Oscura", "SALA", 1),
    COSMIC_DOME("Cúpula Espacio", "ESPACIO", 2),
    NEON_ARENA("Arena Neón XR", "NEÓN", 3),
    OLED_VOID("Negro OLED", "OLED", 4),
}

@Serializable
enum class XrDepthPreset(
    val displayName: String,
    val badge: String,
    val depthIntensity: Float,
    val stereoSeparation: Float,
    val convergenceNudge: Float,
    val depthContrast: Float,
    val edgePop: Float,
) {
    SUAVE("Suave (Confort)", "3D SUAVE", 0.011f, 0.006f, 0.005f, 1.00f, 0.00f),
    EQUILIBRADO("Equilibrado", "3D BAL", 0.018f, 0.010f, 0.007f, 1.22f, 0.22f),
    PROFUNDO("Profundo", "3D PLUS", 0.025f, 0.014f, 0.009f, 1.45f, 0.36f),
    ULTRA_3D("Ultra 3D", "3D MAX", 0.032f, 0.018f, 0.011f, 1.65f, 0.48f),
}

/** Independent configuration exclusively for YouTube VR edge-to-edge optical mode. */
@Serializable
data class XrYtVrConfig(
    val lensFill: Float = 1.08f,
    val cornerRoundness: Float = 0.22f,
    val vignetteStrength: Float = 0.14f,
    val inwardOffset: Float = 0.06f,
)

/** Independent configuration exclusively for the virtual IMAX giant-screen auditorium. */
@Serializable
data class XrImaxConfig(
    val screenSize: XrCinemaScreenSize = XrCinemaScreenSize.GIANT_300,
    val seatingRow: XrImaxSeatingRow = XrImaxSeatingRow.OPTIMAL_CENTER,
    val curvature: Float = 0.28f,
    val theme: XrImaxTheme = XrImaxTheme.IMAX_LASER,
    val ambilightBounce: Float = 0.72f,
    val dualEyeSbs: Boolean = true,
)

@Serializable
enum class XrCinemaEnvironment(val displayName: String, val shaderId: Int) {
    DEEP_SPACE("Espacio", 0),
    IMAX_DARK("Sala Oscura", 1),
    VANGUARD_NEON("Neón XR", 2),
    OLED_BLACK("OLED Puro", 3),
}

@Serializable
enum class XrCinemaAspectMode(
    val displayName: String,
    val badge: String,
    val targetRatio: Float?,
    val isCrop: Boolean,
) {
    FIT("Original (Fit)", "FIT", null, false),
    IMAX_INSPIRED_143("Gigante 1.43:1", "1.43:1", 1.43f, true),
    CINEMA_16_9("Widescreen 16:9", "16:9", 16f / 9f, true),
    SCOPE_239("Scope 2.39:1", "2.39:1", 2.39f, true),
    COVER("Llenar (Cover)", "COVER", null, true),
}

@Serializable
enum class XrPerformanceProfile(val displayName: String, val description: String) {
    ECO("ECO", "Menor nitidez/distorsión y tope térmico conservador"),
    BALANCED("BALANCED", "Equilibrio entre estabilidad de fotogramas y óptica"),
    ULTRA("ULTRA", "Máxima calidad local de shader dentro de límites térmicos"),
}

@Serializable
enum class XrStereoClassification(val label: String, val isTrueDualCamera: Boolean) {
    DEPTH_REPROJECTION_2_5D("SBS 2.5D (profundidad)", false),
    DUPLICATED_MONO_SBS("SBS duplicado (no 3D nativo)", false),
    SYNTHETIC_DEPTH_VIDEO("Video depth sintético", false),
    EXPERIMENTAL_BRINGUP("Bring-up experimental", false),
    UNVERIFIED_EXTERNAL("Externo sin auditar", false),
}

@Serializable
enum class XrEvidenceStatus(val label: String) {
    VERIFIED_IMPLEMENTED("VERIFIED_IMPLEMENTED"),
    IMPLEMENTED_UNVERIFIED("IMPLEMENTED_UNVERIFIED"),
    PARTIALLY_IMPLEMENTED("PARTIALLY_IMPLEMENTED"),
    PROTOTYPE("PROTOTYPE"),
    DOCUMENTED_ONLY("DOCUMENTED_ONLY"),
    NOT_IMPLEMENTED("NOT_IMPLEMENTED"),
    BLOCKED("BLOCKED"),
    DEPRECATED("DEPRECATED"),
}

@Serializable
data class XrOpticalProfile(
    val id: String = "shinecon_default",
    val name: String = "Shinecon Seguro (Default)",
    val lensDistortionK1: Float = 0.08f,
    val lensDistortionK2: Float = 0.02f,
    val chromaticAberration: Float = 0.004f,
    val ipdShift: Float = 0.0f,
    val verticalOffset: Float = 0.0f,
    val eyeScale: Float = 1.00f,
    val vignetteStrength: Float = 0.22f,
    val swapEyes: Boolean = false,
    val sharpenStrength: Float = 0.25f,
    val screenCurvature: Float = 0.14f,
    val screenDistanceScale: Float = 0.94f,
    val depthIntensity: Float = 0.018f,
    val stereoSeparation: Float = 0.010f,
    val convergenceNudge: Float = 0.007f,
    val depthContrast: Float = 1.22f,
    val edgePop: Float = 0.22f,
    val viewerModelLabel: String = "SHINECON (SKU por confirmar)",
    val screenToLensMm: Float = 39f,
    val interLensMm: Float = 63f,
) {
    companion object {
        val SAFE_SHINECON = XrOpticalProfile()
        val MAGIC_V2_INNER = XrOpticalProfile(
            id = "magic_v2_inner",
            name = "HONOR Magic V2 Interior",
            lensDistortionK1 = 0.09f,
            lensDistortionK2 = 0.025f,
            chromaticAberration = 0.004f,
            ipdShift = 0.0f,
            eyeScale = 0.92f,
            vignetteStrength = 0.20f,
            sharpenStrength = 0.30f,
            screenCurvature = 0.16f,
            screenDistanceScale = 0.92f,
            depthIntensity = 0.014f,
            stereoSeparation = 0.009f,
        )
        val FOLD6_INNER = XrOpticalProfile(
            id = "fold6_inner",
            name = "Galaxy Z Fold6 Interior",
            lensDistortionK1 = 0.07f,
            lensDistortionK2 = 0.02f,
            chromaticAberration = 0.003f,
            ipdShift = 0.0f,
            eyeScale = 0.93f,
            vignetteStrength = 0.18f,
            sharpenStrength = 0.28f,
            screenCurvature = 0.12f,
            screenDistanceScale = 0.94f,
            depthIntensity = 0.012f,
            stereoSeparation = 0.008f,
        )
        val FLAT_NO_DISTORTION = XrOpticalProfile(
            id = "flat_debug",
            name = "Plano sin distorsión",
            lensDistortionK1 = 0.0f,
            lensDistortionK2 = 0.0f,
            chromaticAberration = 0.0f,
            ipdShift = 0.0f,
            eyeScale = 1.0f,
            vignetteStrength = 0.0f,
            sharpenStrength = 0.0f,
            screenCurvature = 0.0f,
            screenDistanceScale = 1.0f,
            depthIntensity = 0.010f,
            stereoSeparation = 0.006f,
        )
        val BUILT_IN_PROFILES = listOf(SAFE_SHINECON, FOLD6_INNER, MAGIC_V2_INNER, FLAT_NO_DISTORTION)
    }
}

@Serializable
data class XrMediaItem(
    val uriString: String,
    val displayName: String,
    val containerMime: String = "No reportado",
    val videoMime: String = "No reportado",
    val audioMime: String = "No reportado",
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val durationMs: Long = 0L,
    val bitrateBps: Long = 0L,
    val frameRateFps: Float = 0f,
    val audioTrackCount: Int = 0,
    val colorTransferHint: String = "No reportado",
    val rotationDeg: Int = 0,
    val sizeBytes: Long = 0L,
    val addedAtEpochMs: Long = 0L,
    val detectedLayoutHint: XrInputStereoLayout = XrInputStereoLayout.MONO_2D,
    val isHintHeuristic: Boolean = true,
)

@Serializable
data class XrRuntimeTelemetry(
    val gpuRenderer: String = "No capturado",
    val glVersion: String = "No capturado",
    val measuredFps: Float = 0f,
    val frameTimeP50Ms: Float = 0f,
    val frameTimeP95Ms: Float = 0f,
    val droppedFrames: Long = 0L,
    val totalFramesPresented: Long = 0L,
    val jvmHeapUsedMb: Float = 0f,
    val jvmHeapMaxMb: Float = 0f,
    val nativeHeapMb: Float = 0f,
    val thermalStatusLabel: String = "No disponible",
    val thermalSeverity: Int = -1,
    val gpuUtilizationLabel: String = "No expuesto por Android",
    val batteryPercent: Int = -1,
    val displayRefreshHz: Float = 0f,
    val displayWidthPx: Int = 0,
    val displayHeightPx: Int = 0,
    val aiDepthActive: Boolean = false,
    val aiDepthInferenceMs: Long = 0L,
    val aiDepthFrames: Long = 0L,
    val aiDepthSceneCuts: Int = 0,
    val sampleTimestampMs: Long = 0L,
)

@Serializable
data class XrDeviceCapabilities(
    val model: String,
    val manufacturer: String,
    val androidVersion: String,
    val apiLevel: Int,
    val primaryAbi: String,
    val totalRamMb: Long,
    val hasVulkan: Boolean,
    val vulkanVersionLabel: String,
    val openGlEsVersionLabel: String,
    val supportedRefreshRatesHz: List<Float>,
    val hardwareVideoDecoders: List<String>,
    val supportsAv1Hardware: Boolean,
    val supportsHevcHardware: Boolean,
    val supportsH264Hardware: Boolean,
    val hasGyroscope: Boolean,
    val hasRotationVector: Boolean,
    val maxDisplayWidthPx: Int,
    val maxDisplayHeightPx: Int,
)

@Serializable
data class XrGameEntry(
    val id: String,
    val title: String,
    val packageName: String,
    val stereoClassification: XrStereoClassification,
    val rendererHint: String,
    val honestNotes: String,
    val supportPackageName: String? = null,
    val releaseTagRef: String? = null,
)

data class XrInstalledGameStatus(
    val entry: XrGameEntry,
    val isInstalled: Boolean,
    val versionName: String? = null,
    val versionCode: Long = 0L,
    val apkSizeBytes: Long = 0L,
    val lastUpdatedMs: Long = 0L,
    val supportInstalled: Boolean? = null,
    val canLaunch: Boolean = false,
)

enum class XrTab(val label: String) {
    OVERVIEW("Centro"),
    CINEMA("Cine IMAX"),
    STEREO("Estudio 3D"),
    GAMING("Juegos VR"),
    MEDIA_LAB("Media Lab"),
    OPTICS("Óptica & Perf"),
}
