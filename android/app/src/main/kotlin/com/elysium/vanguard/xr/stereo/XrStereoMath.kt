package com.elysium.vanguard.xr.stereo

import com.elysium.vanguard.xr.core.XrCinemaAspectMode
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.core.XrOpticalProfile
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin math for Vanguard XR stereo geometry, cinema framing, optical safety clamping,
 * and bounded frame-time percentile telemetry. Zero Android dependencies for fast JVM unit tests.
 */
data class XrUvRect(
    val uMin: Float,
    val vMin: Float,
    val uMax: Float,
    val vMax: Float,
)

data class XrFrameStats(
    val fps: Float,
    val p50Ms: Float,
    val p95Ms: Float,
    val droppedFrames: Long,
)

object XrStereoMath {
    const val MAX_SAFE_DEPTH_INTENSITY = 0.036f
    const val MAX_SAFE_SEPARATION = 0.025f
    const val MAX_SAFE_CONVERGENCE = 0.025f
    const val MIN_DEPTH_CONTRAST = 0.75f
    const val MAX_DEPTH_CONTRAST = 2.00f
    const val MAX_EDGE_POP = 0.65f
    const val MIN_YT_LENS_FILL = 0.88f
    const val MAX_YT_LENS_FILL = 1.16f
    const val MIN_YT_CORNER = 0.06f
    const val MAX_YT_CORNER = 0.60f
    const val MAX_IMAX_CURVATURE = 0.48f
    const val MAX_SAFE_DISTORTION_K = 0.35f
    const val MAX_SAFE_IPD_SHIFT = 0.12f
    const val MAX_SAFE_VERTICAL_OFFSET = 0.10f
    const val MIN_EYE_SCALE = 0.65f
    const val MAX_EYE_SCALE = 1.25f
    const val MAX_SAFE_CA = 0.020f
    const val MAX_SAFE_SHARPEN = 1.0f
    const val MAX_SAFE_CURVATURE = 0.48f
    const val MIN_DISTANCE_SCALE = 0.55f
    const val MAX_DISTANCE_SCALE = 1.35f
    const val MIN_VIRTUAL_DISTANCE_M = 3.5f
    const val MAX_VIRTUAL_DISTANCE_M = 12.0f

    /** Clamp every optical and stereoscopic parameter to comfort-safe bounds. */
    fun sanitizeProfile(profile: XrOpticalProfile): XrOpticalProfile = profile.copy(
        lensDistortionK1 = profile.lensDistortionK1.coerceIn(-MAX_SAFE_DISTORTION_K, MAX_SAFE_DISTORTION_K),
        lensDistortionK2 = profile.lensDistortionK2.coerceIn(-MAX_SAFE_DISTORTION_K, MAX_SAFE_DISTORTION_K),
        chromaticAberration = profile.chromaticAberration.coerceIn(0f, MAX_SAFE_CA),
        ipdShift = profile.ipdShift.coerceIn(-MAX_SAFE_IPD_SHIFT, MAX_SAFE_IPD_SHIFT),
        verticalOffset = profile.verticalOffset.coerceIn(-MAX_SAFE_VERTICAL_OFFSET, MAX_SAFE_VERTICAL_OFFSET),
        eyeScale = profile.eyeScale.coerceIn(MIN_EYE_SCALE, MAX_EYE_SCALE),
        vignetteStrength = profile.vignetteStrength.coerceIn(0f, 1f),
        sharpenStrength = profile.sharpenStrength.coerceIn(0f, MAX_SAFE_SHARPEN),
        screenCurvature = profile.screenCurvature.coerceIn(0f, MAX_SAFE_CURVATURE),
        screenDistanceScale = profile.screenDistanceScale.coerceIn(MIN_DISTANCE_SCALE, MAX_DISTANCE_SCALE),
        depthIntensity = profile.depthIntensity.coerceIn(0f, MAX_SAFE_DEPTH_INTENSITY),
        stereoSeparation = profile.stereoSeparation.coerceIn(0f, MAX_SAFE_SEPARATION),
        convergenceNudge = profile.convergenceNudge.coerceIn(-MAX_SAFE_CONVERGENCE, MAX_SAFE_CONVERGENCE),
        depthContrast = profile.depthContrast.coerceIn(MIN_DEPTH_CONTRAST, MAX_DEPTH_CONTRAST),
        edgePop = profile.edgePop.coerceIn(0f, MAX_EDGE_POP),
    )

    fun sanitizeYtVrLensFill(fill: Float): Float = fill.coerceIn(MIN_YT_LENS_FILL, MAX_YT_LENS_FILL)
    fun sanitizeYtVrCorner(roundness: Float): Float = roundness.coerceIn(MIN_YT_CORNER, MAX_YT_CORNER)
    fun sanitizeImaxCurvature(curve: Float): Float = curve.coerceIn(0f, MAX_IMAX_CURVATURE)

    /** Effective viewing distance combining user slider with chosen IMAX seating row. */
    fun computeImaxEffectiveDistance(baseDistanceM: Float, rowMultiplier: Float): Float =
        (baseDistanceM * rowMultiplier.coerceIn(0.65f, 1.5f)).coerceIn(MIN_VIRTUAL_DISTANCE_M, MAX_VIRTUAL_DISTANCE_M)

    /** Physical width & height in meters for a virtual screen diagonal (inches) at a given aspect ratio. */
    fun cinemaScreenDimensionsMeters(diagonalInches: Int, aspectRatio: Float = 16f / 9f): Pair<Float, Float> {
        val diagMeters = diagonalInches.coerceAtLeast(30) * 0.0254f
        val safeAspect = aspectRatio.coerceAtLeast(0.5f)
        val height = (diagMeters / kotlin.math.sqrt(1f + safeAspect * safeAspect))
        return (height * safeAspect) to height
    }

    /** Horizontal angular FOV in degrees subtended by a virtual screen of widthM at viewing distanceM. */
    fun computeHorizontalFovDeg(screenWidthM: Float, distanceM: Float): Float {
        if (screenWidthM <= 0f || distanceM <= 0.1f) return 0f
        return Math.toDegrees(2.0 * kotlin.math.atan((screenWidthM * 0.5 / distanceM))).toFloat()
    }

    /**
     * Map physical virtual cinema geometry (120" / 200" / 300" at distanceM) into a shader scale
     * multiplier normalized against a 60° reference comfortable viewing angle.
     */
    fun computeCinemaScaleFactor(diagonalInches: Int, distanceMeters: Float, aspectRatio: Float = 16f / 9f): Float {
        val (widthM, _) = cinemaScreenDimensionsMeters(diagonalInches, aspectRatio)
        val hfov = computeHorizontalFovDeg(widthM, distanceMeters.coerceIn(MIN_VIRTUAL_DISTANCE_M, MAX_VIRTUAL_DISTANCE_M))
        return (hfov / 62f).coerceIn(MIN_DISTANCE_SCALE, MAX_DISTANCE_SCALE)
    }

    /** Compute source UV sub-rectangle for a given eye index (0 = left, 1 = right). */
    fun eyeSourceRect(layout: XrInputStereoLayout, eyeIndex: Int, swapEyes: Boolean): XrUvRect {
        val logicalEye = if (swapEyes) 1 - eyeIndex.coerceIn(0, 1) else eyeIndex.coerceIn(0, 1)
        return when (layout) {
            XrInputStereoLayout.SBS_HALF, XrInputStereoLayout.SBS_FULL ->
                if (logicalEye == 0) XrUvRect(0f, 0f, 0.5f, 1f) else XrUvRect(0.5f, 0f, 1f, 1f)
            XrInputStereoLayout.TB_HALF, XrInputStereoLayout.TB_FULL ->
                if (logicalEye == 0) XrUvRect(0f, 0f, 1f, 0.5f) else XrUvRect(0f, 0.5f, 1f, 1f)
            XrInputStereoLayout.MONO_2D,
            XrInputStereoLayout.RECONSTRUCTED_2_5D,
            XrInputStereoLayout.AI_ZIPDEPTH,
            -> XrUvRect(0f, 0f, 1f, 1f)
        }
    }

    /** Compute effective aspect ratio of a single eye frame before cinema framing. */
    fun effectiveEyeAspect(sourceWidth: Int, sourceHeight: Int, layout: XrInputStereoLayout): Float {
        if (sourceWidth <= 0 || sourceHeight <= 0) return 16f / 9f
        val raw = sourceWidth.toFloat() / sourceHeight.toFloat()
        return when (layout) {
            XrInputStereoLayout.SBS_FULL -> raw * 0.5f
            XrInputStereoLayout.TB_FULL -> raw * 2f
            // Half-SBS and Half-TB are anamorphically squeezed in standard video containers
            // so each unpacked eye restores the original container display aspect ratio.
            XrInputStereoLayout.SBS_HALF,
            XrInputStereoLayout.TB_HALF,
            XrInputStereoLayout.MONO_2D,
            XrInputStereoLayout.RECONSTRUCTED_2_5D,
            XrInputStereoLayout.AI_ZIPDEPTH,
            -> raw
        }.coerceAtLeast(0.1f)
    }

    /**
     * Compute normalized quad scaling (scaleX, scaleY) inside a viewport so content honors
     * FIT, COVER, or IMAX-inspired / widescreen / scope framing without unintended stretching.
     */
    fun computeQuadScale(
        sourceEyeAspect: Float,
        viewportWidth: Int,
        viewportHeight: Int,
        aspectMode: XrCinemaAspectMode,
    ): Pair<Float, Float> {
        if (viewportWidth <= 0 || viewportHeight <= 0 || sourceEyeAspect <= 0f) return 1f to 1f
        val viewportAspect = viewportWidth.toFloat() / viewportHeight.toFloat()
        val displayAspect = aspectMode.targetRatio ?: sourceEyeAspect
        val targetFit = if (aspectMode == XrCinemaAspectMode.COVER) {
            max(viewportAspect / sourceEyeAspect, 1f) to max(sourceEyeAspect / viewportAspect, 1f)
        } else {
            val sx = min(displayAspect / viewportAspect, 1f)
            val sy = min(viewportAspect / displayAspect, 1f)
            sx to sy
        }
        return targetFit
    }

    /**
     * Compute UV crop scale inside the virtual screen when a fixed cinema aspect ratio
     * (e.g. 1.43:1, 16:9, 2.39:1) intentionally crops a wider/taller source without stretching.
     */
    fun computeSourceCropScale(
        sourceEyeAspect: Float,
        aspectMode: XrCinemaAspectMode,
    ): Pair<Float, Float> {
        val target = aspectMode.targetRatio ?: return 1f to 1f
        if (sourceEyeAspect <= 0f) return 1f to 1f
        return if (sourceEyeAspect > target) {
            (target / sourceEyeAspect).coerceIn(0.2f, 1f) to 1f
        } else {
            1f to (sourceEyeAspect / target).coerceIn(0.2f, 1f)
        }
    }

    /** Heuristic layout hint from local filename only. Always flagged as heuristic, never truth. */
    fun guessLayoutFromFilename(name: String): XrInputStereoLayout {
        val lower = name.lowercase()
        fun hasTag(pattern: String): Boolean =
            Regex("""(?:^|[^a-z0-9])(?:$pattern)(?:$|[^a-z0-9])""").containsMatchIn(lower)
        return when {
            hasTag("hsbs|half[-_ ]?sbs|sbs[-_ ]?half") -> XrInputStereoLayout.SBS_HALF
            hasTag("fsbs|full[-_ ]?sbs|sbs[-_ ]?full") -> XrInputStereoLayout.SBS_FULL
            hasTag("sbs|lr|3d[-_ ]?sbs") -> XrInputStereoLayout.SBS_HALF
            hasTag("hou|htb|half[-_ ]?(?:ou|tb)|tab") -> XrInputStereoLayout.TB_HALF
            hasTag("fou|ftb|full[-_ ]?(?:ou|tb)|top[-_ ]?bottom") -> XrInputStereoLayout.TB_FULL
            else -> XrInputStereoLayout.MONO_2D
        }
    }
}

/**
 * Bounded ring buffer for measuring real frame presentation timings on the GL render thread.
 * Zero unbounded allocations.
 */
class XrFrameTimingBuffer(private val capacity: Int = 120) {
    private val deltasMs = FloatArray(capacity)
    private var count = 0
    private var cursor = 0
    private var lastFrameNs = 0L
    private var droppedFrames = 0L
    private var totalFrames = 0L

    fun recordFrame(timestampNs: Long, targetRefreshHz: Float = 60f) {
        totalFrames++
        if (lastFrameNs != 0L && timestampNs > lastFrameNs) {
            val dtMs = (timestampNs - lastFrameNs) / 1_000_000f
            if (dtMs in 0.1f..1000f) {
                deltasMs[cursor] = dtMs
                cursor = (cursor + 1) % capacity
                if (count < capacity) count++
                val budgetMs = (1000f / targetRefreshHz.coerceAtLeast(24f)) * 1.65f
                if (dtMs > budgetMs) {
                    droppedFrames++
                }
            }
        }
        lastFrameNs = timestampNs
    }

    fun totalFramesPresented(): Long = totalFrames

    fun reset() {
        count = 0
        cursor = 0
        lastFrameNs = 0L
        droppedFrames = 0L
        totalFrames = 0L
    }

    fun snapshot(): XrFrameStats {
        if (count == 0) return XrFrameStats(0f, 0f, 0f, droppedFrames)
        val sorted = FloatArray(count)
        System.arraycopy(deltasMs, 0, sorted, 0, count)
        sorted.sort()
        val p50 = sorted[kotlin.math.ceil((count - 1) * 0.50).toInt().coerceIn(0, count - 1)]
        val p95 = sorted[kotlin.math.ceil((count - 1) * 0.95).toInt().coerceIn(0, count - 1)]
        val sum = sorted.sum()
        val avg = sum / count
        val fps = if (avg > 0f) 1000f / avg else 0f
        return XrFrameStats(
            fps = fps,
            p50Ms = p50,
            p95Ms = p95,
            droppedFrames = droppedFrames,
        )
    }
}
