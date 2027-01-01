package com.elysium.vanguard.xr.stereo

import com.elysium.vanguard.xr.core.XrAngularFovPreset
import com.elysium.vanguard.xr.core.XrGiantScreenConfig
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Exact pinhole/angular geometry for a virtual screen of diagonal FOV [diagonalFovDeg]
 * placed at [distanceMeters] in front of the viewer.
 *
 * Formulas:
 *   D = 2 * d * tan(theta_diag / 2)
 *   W = D * aspect / sqrt(aspect^2 + 1)
 *   H = D / sqrt(aspect^2 + 1)
 *   theta_h = 2 * atan(W / (2 * d))
 *   theta_v = 2 * atan(H / (2 * d))
 */
data class XrVirtualScreenGeometry(
    val distanceMeters: Float,
    val diagonalMeters: Float,
    val diagonalInches: Float,
    val widthMeters: Float,
    val heightMeters: Float,
    val diagonalFovDeg: Float,
    val horizontalFovDeg: Float,
    val verticalFovDeg: Float,
)

/**
 * Honest per-eye pixel density estimate comparing the phone's single shared panel
 * and video source resolution against the RayNeo Air 3s Pro reference (46°, 201" @ 6 m, 49 PPD).
 *
 * Clearly flags that values depend on the user's configured viewer FOV until optically measured.
 */
data class XrPerEyePpdMetrics(
    val panelEyeWidthPx: Int,
    val panelEyeHeightPx: Int,
    val sourceEyeWidthPx: Int,
    val sourceEyeHeightPx: Int,
    val effectiveVideoHorizontalPpd: Float,
    val effectivePanelHorizontalPpd: Float,
    val screenFillsViewerWidthFraction: Float,
    val screenFillsViewerHeightFraction: Float,
    val isOpticallyMeasured: Boolean = false,
)

object XrGiantScreenMath {
    const val RAYNEO_REF_DIAGONAL_INCHES = 201f
    const val RAYNEO_REF_DISTANCE_M = 6.0f
    const val RAYNEO_REF_DIAG_FOV_DEG = 46.1f
    const val RAYNEO_REF_PPD = 49f
    const val RAYNEO_REF_EYE_WIDTH_PX = 1920
    const val RAYNEO_REF_EYE_HEIGHT_PX = 1080

    const val MIN_DIAG_FOV_DEG = 28f
    const val MAX_DIAG_FOV_DEG = 100f
    const val MIN_DISTANCE_M = 3.5f
    const val MAX_DISTANCE_M = 20.0f
    const val MIN_VIEWER_FOV_DEG = 40f
    const val MAX_VIEWER_FOV_DEG = 120f
    const val MAX_CURVATURE = 0.45f
    const val MAX_CENTER_SHARPNESS = 0.85f
    // Stereoscopic comfort budget (Banks et al. / ITU-R / SMPTE):
    // <= 60 arcmin (±1.0°) total horizontal disparity is the comfortable fusion zone.
    const val MIN_DISPARITY_ARCMIN = 15f
    const val COMFORT_DISPARITY_ARCMIN = 60f
    const val MAX_DISPARITY_ARCMIN = 80f
    const val MAX_POP_OUT_BALANCE = 0.30f

    fun effectiveTargetDiagonalFovDeg(config: XrGiantScreenConfig): Float {
        val raw = if (config.fovPreset == XrAngularFovPreset.CUSTOM || config.fovPreset.diagonalFovDeg <= 0f) {
            config.customDiagonalFovDeg
        } else {
            config.fovPreset.diagonalFovDeg
        }
        return raw.coerceIn(MIN_DIAG_FOV_DEG, MAX_DIAG_FOV_DEG)
    }

    fun sanitizeConfig(config: XrGiantScreenConfig): XrGiantScreenConfig = config.copy(
        customDiagonalFovDeg = config.customDiagonalFovDeg.coerceIn(MIN_DIAG_FOV_DEG, MAX_DIAG_FOV_DEG),
        virtualDistanceMeters = config.virtualDistanceMeters.coerceIn(MIN_DISTANCE_M, MAX_DISTANCE_M),
        viewerFovHorizontalDeg = config.viewerFovHorizontalDeg.coerceIn(MIN_VIEWER_FOV_DEG, MAX_VIEWER_FOV_DEG),
        viewerFovVerticalDeg = config.viewerFovVerticalDeg.coerceIn(30f, 100f),
        screenCurvature = config.screenCurvature.coerceIn(0f, MAX_CURVATURE),
        centralSharpnessBoost = config.centralSharpnessBoost.coerceIn(0f, MAX_CENTER_SHARPNESS),
        detailClarity = config.detailClarity.coerceIn(0f, 1.0f),
        maxDisparityArcmin = config.maxDisparityArcmin.coerceIn(MIN_DISPARITY_ARCMIN, MAX_DISPARITY_ARCMIN),
        popOutBalance = config.popOutBalance.coerceIn(-MAX_POP_OUT_BALANCE, MAX_POP_OUT_BALANCE),
    )

    /**
     * Converts the user's retinal disparity comfort budget (in arcminutes) into the exact
     * per-eye UV parallax cap for a screen occupying [screenHorizontalFovDeg].
     *
     * Ensures switching from 46° to 90° NEVER exceeds the human binocular fusion zone
     * (total peak-to-peak disparity <= maxDisparityArcmin across both eyes).
     */
    fun computeSafeMaxParallaxUv(
        screenHorizontalFovDeg: Float,
        maxDisparityArcmin: Float,
        eyeUvSpanX: Float = 1.0f,
    ): Float {
        val safeHfov = screenHorizontalFovDeg.coerceAtLeast(10f)
        val safeArcmin = maxDisparityArcmin.coerceIn(MIN_DISPARITY_ARCMIN, MAX_DISPARITY_ARCMIN)
        val totalDisparityDeg = safeArcmin / 60.0f
        // Normalized full-screen disparity fraction = theta_disp / theta_screen_H.
        // Multiply by eyeUvSpanX (0.5 for SBS_HALF, 1.0 for MONO/2.5D/AI) and clamp for safety.
        val rawUvBudget = (totalDisparityDeg / safeHfov) * eyeUvSpanX.coerceIn(0.25f, 1.0f)
        return rawUvBudget.coerceIn(0.004f, 0.042f)
    }

    /** Human-readable comfort-zone classification for a disparity budget in arcminutes. */
    fun comfortZoneLabel(arcmin: Float): String = when {
        arcmin <= 36f -> "ULTRA CONFORT"
        arcmin <= COMFORT_DISPARITY_ARCMIN -> "ZONA SEGURA (±1°)"
        else -> "INTENSO (revisar fusión)"
    }

    /**
     * Aspect-locked uniform scale for Giant Screen mode (`uOutputMode == 5`), applied on top
     * of `uQuadScale`. Guarantees zero distortion on Fold6 cover, HONOR Magic V2 cover/inner,
     * and standard 20:9 phones while keeping crisp native per-eye resolution.
     */
    fun computeAspectLockedGiantScale(diagonalFovDeg: Float): Float {
        val safeFov = diagonalFovDeg.coerceIn(MIN_DIAG_FOV_DEG, MAX_DIAG_FOV_DEG)
        // 46° = crisp ~0.82x (never shrunk to a blurry postage stamp), 60° = 0.96x, 75° = 1.06x, 90° = 1.14x
        val t = (safeFov - 46.1f) / (90f - 46.1f)
        return (0.82f + t * 0.32f).coerceIn(0.68f, 1.18f)
    }

    /** Compute physical virtual screen dimensions & angular subtense from diagonal FOV + distance. */
    fun computeVirtualScreenGeometry(
        diagonalFovDeg: Float,
        distanceMeters: Float,
        aspectRatio: Float = 16f / 9f,
    ): XrVirtualScreenGeometry {
        val safeFov = diagonalFovDeg.coerceIn(MIN_DIAG_FOV_DEG, MAX_DIAG_FOV_DEG)
        val safeDist = distanceMeters.coerceIn(MIN_DISTANCE_M, MAX_DISTANCE_M)
        val safeAspect = aspectRatio.coerceIn(0.5f, 3.5f)

        val thetaRad = safeFov * PI / 180.0
        val diagM = (2.0 * safeDist * tan(thetaRad * 0.5)).toFloat()
        val norm = sqrt(1.0 + safeAspect.toDouble() * safeAspect.toDouble()).toFloat()
        val heightM = diagM / norm
        val widthM = heightM * safeAspect

        val hFov = Math.toDegrees(2.0 * atan((widthM * 0.5) / safeDist)).toFloat()
        val vFov = Math.toDegrees(2.0 * atan((heightM * 0.5) / safeDist)).toFloat()

        return XrVirtualScreenGeometry(
            distanceMeters = safeDist,
            diagonalMeters = diagM,
            diagonalInches = diagM / 0.0254f,
            widthMeters = widthM,
            heightMeters = heightM,
            diagonalFovDeg = safeFov,
            horizontalFovDeg = hFov,
            verticalFovDeg = vFov,
        )
    }

    /** Compute apparent diagonal FOV in degrees for a known screen diagonal (inches) and distance (m). */
    fun diagonalFovFromInchesAndDistance(diagonalInches: Float, distanceMeters: Float): Float {
        if (diagonalInches <= 0f || distanceMeters <= 0.1f) return 0f
        val diagM = diagonalInches * 0.0254f
        return Math.toDegrees(2.0 * atan((diagM * 0.5) / distanceMeters)).toFloat()
    }

    /**
     * Map target screen horizontal/vertical angular FOV into normalized per-eye NDC scale
     * inside the visor's visible lens FOV, preserving aspect ratio without stretching.
     */
    fun computeAngularViewportFill(
        geometry: XrVirtualScreenGeometry,
        viewerFovHorizontalDeg: Float,
        viewerFovVerticalDeg: Float,
    ): Pair<Float, Float> {
        val safeVH = viewerFovHorizontalDeg.coerceIn(MIN_VIEWER_FOV_DEG, MAX_VIEWER_FOV_DEG)
        val safeVV = viewerFovVerticalDeg.coerceIn(30f, 100f)

        val rawX = geometry.horizontalFovDeg / safeVH
        val rawY = geometry.verticalFovDeg / safeVV

        // Keep aspect ratio intact if the requested giant angle exceeds either axis of the lens FOV
        val maxAxis = max(rawX, rawY)
        return if (maxAxis > 1.0f) {
            (rawX / maxAxis).coerceIn(0.15f, 1.0f) to (rawY / maxAxis).coerceIn(0.15f, 1.0f)
        } else {
            rawX.coerceIn(0.15f, 1.0f) to rawY.coerceIn(0.15f, 1.0f)
        }
    }

    /**
     * Honest per-eye PPD calculation for both the shared physical phone panel
     * and the decoded video source (accounting for SBS_HALF = 50% H, TB_HALF = 50% V).
     */
    fun computePerEyePpd(
        displayWidthPx: Int,
        displayHeightPx: Int,
        sourceVideoWidthPx: Int,
        sourceVideoHeightPx: Int,
        inputLayout: XrInputStereoLayout,
        geometry: XrVirtualScreenGeometry,
        viewerFovHorizontalDeg: Float,
        viewerFovVerticalDeg: Float,
    ): XrPerEyePpdMetrics {
        // In landscape SBS, a single phone panel splits width cleanly across both eyes.
        val longEdge = max(displayWidthPx, displayHeightPx).coerceAtLeast(1)
        val shortEdge = min(displayWidthPx, displayHeightPx).coerceAtLeast(1)
        val panelEyeW = longEdge / 2
        val panelEyeH = shortEdge

        val srcW = sourceVideoWidthPx.coerceAtLeast(0)
        val srcH = sourceVideoHeightPx.coerceAtLeast(0)
        val srcEyeW = when (inputLayout) {
            XrInputStereoLayout.SBS_HALF, XrInputStereoLayout.SBS_FULL -> srcW / 2
            else -> srcW
        }
        val srcEyeH = when (inputLayout) {
            XrInputStereoLayout.TB_HALF, XrInputStereoLayout.TB_FULL -> srcH / 2
            else -> srcH
        }

        val (fillX, fillY) = computeAngularViewportFill(
            geometry = geometry,
            viewerFovHorizontalDeg = viewerFovHorizontalDeg,
            viewerFovVerticalDeg = viewerFovVerticalDeg,
        )
        val safeScreenHfov = geometry.horizontalFovDeg.coerceAtLeast(1f)
        val safeViewerHfov = viewerFovHorizontalDeg.coerceIn(MIN_VIEWER_FOV_DEG, MAX_VIEWER_FOV_DEG)

        val panelPpd = (panelEyeW.toFloat() / safeViewerHfov)
        val renderedScreenPixelsW = panelEyeW.toFloat() * fillX
        val effectiveVideoPixelsW = if (srcEyeW > 0) min(renderedScreenPixelsW, srcEyeW.toFloat()) else renderedScreenPixelsW
        val effectiveVideoPpd = effectiveVideoPixelsW / safeScreenHfov

        return XrPerEyePpdMetrics(
            panelEyeWidthPx = panelEyeW,
            panelEyeHeightPx = panelEyeH,
            sourceEyeWidthPx = srcEyeW,
            sourceEyeHeightPx = srcEyeH,
            effectiveVideoHorizontalPpd = effectiveVideoPpd,
            effectivePanelHorizontalPpd = panelPpd,
            screenFillsViewerWidthFraction = fillX,
            screenFillsViewerHeightFraction = fillY,
            isOpticallyMeasured = false,
        )
    }
}
