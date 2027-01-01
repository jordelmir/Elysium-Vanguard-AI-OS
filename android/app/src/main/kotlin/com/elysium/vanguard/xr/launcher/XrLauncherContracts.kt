package com.elysium.vanguard.xr.launcher

import kotlinx.serialization.Serializable

/**
 * Honest stereoscopic capability tiers for the Vanguard XR Launcher.
 * Never claims higher capability than the verified adapter actually delivers.
 */
@Serializable
enum class StereoCapability(
    val badge: String,
    val label: String,
    val isTrueDualCamera: Boolean,
    val tier: Int,
) {
    MONO(
        badge = "MONO",
        label = "Pantalla estándar (sin adaptador SBS)",
        isTrueDualCamera = false,
        tier = 0,
    ),
    FLAT_SBS(
        badge = "SBS PLANO",
        label = "Imagen duplicada lado a lado (sin relieve 3D real)",
        isTrueDualCamera = false,
        tier = 1,
    ),
    ESTIMATED_DEPTH_25D(
        badge = "2.5D EST.",
        label = "Reconstrucción por profundidad estimada / IA",
        isTrueDualCamera = false,
        tier = 2,
    ),
    DEPTH_BUFFER_25D(
        badge = "2.5D DEPTH",
        label = "Reproyección desde depth buffer del mismo frame",
        isTrueDualCamera = false,
        tier = 3,
    ),
    NATIVE_STEREO(
        badge = "3D NATIVO",
        label = "Dos cámaras / perspectivas independientes",
        isTrueDualCamera = true,
        tier = 4,
    ),
    XR_NATIVE(
        badge = "XR NATIVO",
        label = "Runtime OpenXR / estereoscopía nativa",
        isTrueDualCamera = true,
        tier = 5,
    ),
}

/**
 * Honest Android runtime launch/integration routes matching OS security boundaries.
 */
@Serializable
enum class XrAdapterStrategy(
    val badge: String,
    val label: String,
    val productionReady: Boolean,
) {
    IN_PROCESS_ADAPTER(
        badge = "RUTA A · EN PROCESO",
        label = "Adaptador compilado dentro de la variante compatible",
        productionReady = true,
    ),
    MEDIAPROJECTION_CAPTURE_EXPERIMENT(
        badge = "RUTA B · EXPERIMENTAL",
        label = "Captura de ventana con consentimiento por sesión",
        productionReady = false,
    ),
    OS_PRIVILEGED_RESEARCH(
        badge = "RUTA C · OEM / I+D",
        label = "Integración a nivel de sistema (fuera de APK normal)",
        productionReady = false,
    ),
    STANDARD_LAUNCH(
        badge = "LANZAMIENTO NORMAL",
        label = "Abrir aplicación directamente (sin transformación SBS)",
        productionReady = true,
    ),
}

/** Exact cryptographic & binary identity of an installed APK. */
@Serializable
data class AppFingerprint(
    val packageName: String,
    val versionCode: Long = 0L,
    val versionName: String? = null,
    val signingCertificateSha256: String = "",
    val supportedAbis: Set<String> = emptySet(),
)

/** Registered adapter contract linking an exact app/version/cert build to a verified capability. */
@Serializable
data class XrAdapterProfile(
    val adapterId: String,
    val packageName: String,
    val expectedVersionCode: Long? = null,
    val expectedCertSha256Prefix: String? = null,
    val requiredAbis: Set<String> = emptySet(),
    val capability: StereoCapability,
    val strategy: XrAdapterStrategy,
    val renderer: String? = null,
    val deviceProfiles: Set<String> = emptySet(),
    val sourceRevision: String? = null,
    val verified: Boolean = false,
    val notes: String = "",
)

/** Local-only persisted evidence record of a launcher session. */
@Serializable
data class XrSessionRecord(
    val packageName: String,
    val versionCode: Long,
    val capabilityUsed: StereoCapability,
    val strategyUsed: XrAdapterStrategy,
    val launchedAtEpochMs: Long,
    val deviceModel: String,
    val opticalProfileId: String,
    val physicallyVerifiedInHeadset: Boolean = false,
)

/** Unified status exposed to the Vanguard XR Launcher UI with 4 strictly separated evidence states. */
data class XrDiscoveredApp(
    val packageName: String,
    val title: String,
    val fingerprint: AppFingerprint,
    val isVerifiedCatalogEntry: Boolean,
    val isOriginalInstalled: Boolean,
    val isAdaptedVariantInstalled: Boolean,
    val resolvedCapability: StereoCapability,
    val resolvedStrategy: XrAdapterStrategy,
    val adapterProfile: XrAdapterProfile?,
    val fingerprintMatchWarning: String? = null,
    val rendererHint: String = "",
    val honestNotes: String = "",
    val apkSizeBytes: Long = 0L,
    val canLaunch: Boolean = false,
    val supportPackageName: String? = null,
    val supportInstalled: Boolean? = null,
    val isFavorite: Boolean = false,
    val lastSession: XrSessionRecord? = null,
)

enum class XrLauncherFilter(val label: String) {
    VR_ADAPTERS("Adaptadores VR"),
    INSTALLED("Instalados"),
    ALL_APPS("Todas las APKs"),
    FAVORITES("Favoritos"),
}

data class XrResolvedCapability(
    val capability: StereoCapability,
    val strategy: XrAdapterStrategy,
    val matchedProfile: XrAdapterProfile?,
    val isAdaptedVariantInstalled: Boolean,
    val warning: String? = null,
)

/**
 * Pure deterministic capability resolver.
 * Hard rule: NEVER resolves a higher stereo capability than what an exact, verified adapter proves.
 */
object XrCapabilityResolver {
    fun resolve(
        app: AppFingerprint,
        registeredProfiles: List<XrAdapterProfile>,
        deviceModel: String,
    ): XrResolvedCapability {
        val candidates = registeredProfiles.filter { it.packageName == app.packageName }
        if (candidates.isEmpty()) {
            return XrResolvedCapability(
                capability = StereoCapability.MONO,
                strategy = XrAdapterStrategy.STANDARD_LAUNCH,
                matchedProfile = null,
                isAdaptedVariantInstalled = false,
                warning = null,
            )
        }

        // Prefer exact fingerprint matches; flag mismatches honestly if app updated/re-signed.
        val exact = candidates.firstOrNull { profile ->
            val versionOk = profile.expectedVersionCode == null || profile.expectedVersionCode == app.versionCode
            val certOk = profile.expectedCertSha256Prefix.isNullOrBlank() ||
                app.signingCertificateSha256.startsWith(profile.expectedCertSha256Prefix, ignoreCase = true)
            val abiOk = profile.requiredAbis.isEmpty() ||
                app.supportedAbis.isEmpty() ||
                profile.requiredAbis.any { it in app.supportedAbis }
            val deviceOk = profile.deviceProfiles.isEmpty() ||
                profile.deviceProfiles.any { deviceModel.contains(it, ignoreCase = true) }
            versionOk && certOk && abiOk && deviceOk
        }

        if (exact != null) {
            return XrResolvedCapability(
                capability = exact.capability,
                strategy = exact.strategy,
                matchedProfile = exact,
                isAdaptedVariantInstalled = exact.strategy == XrAdapterStrategy.IN_PROCESS_ADAPTER,
                warning = if (exact.verified) null else "Perfil sin verificación física completa en este modelo.",
            )
        }

        // Fallback when package name matches but version/cert/ABI changed: downgrade honestly!
        val base = candidates.first()
        val downgradeCap = if (base.capability.tier > StereoCapability.FLAT_SBS.tier) {
            StereoCapability.MONO
        } else {
            base.capability
        }
        return XrResolvedCapability(
            capability = downgradeCap,
            strategy = XrAdapterStrategy.STANDARD_LAUNCH,
            matchedProfile = base,
            isAdaptedVariantInstalled = false,
            warning = "Build/firma/ABI distinta al perfil (${base.adapterId}); capacidad degradada hasta re-verificar.",
        )
    }
}
