package com.elysium.vanguard.xr

import com.elysium.vanguard.xr.core.XrCinemaAspectMode
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.core.XrOpticalProfile
import com.elysium.vanguard.xr.gaming.XrGameCatalog
import com.elysium.vanguard.xr.stereo.XrFrameTimingBuffer
import com.elysium.vanguard.xr.stereo.XrStereoMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrStereoMathTest {

    @Test
    fun `sanitizeProfile clamps excessive optical and stereo parameters`() {
        val extreme = XrOpticalProfile(
            lensDistortionK1 = 5.0f,
            lensDistortionK2 = -5.0f,
            chromaticAberration = 2.0f,
            ipdShift = 3.0f,
            verticalOffset = -2.0f,
            eyeScale = 9.0f,
            vignetteStrength = 2.0f,
            sharpenStrength = 10.0f,
            screenCurvature = 5.0f,
            screenDistanceScale = 0.01f,
            depthIntensity = 1.0f,
            stereoSeparation = 1.0f,
        )
        val safe = XrStereoMath.sanitizeProfile(extreme)
        assertEquals(XrStereoMath.MAX_SAFE_DISTORTION_K, safe.lensDistortionK1, 1e-6f)
        assertEquals(-XrStereoMath.MAX_SAFE_DISTORTION_K, safe.lensDistortionK2, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_CA, safe.chromaticAberration, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_IPD_SHIFT, safe.ipdShift, 1e-6f)
        assertEquals(-XrStereoMath.MAX_SAFE_VERTICAL_OFFSET, safe.verticalOffset, 1e-6f)
        assertEquals(XrStereoMath.MAX_EYE_SCALE, safe.eyeScale, 1e-6f)
        assertEquals(1.0f, safe.vignetteStrength, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_SHARPEN, safe.sharpenStrength, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_CURVATURE, safe.screenCurvature, 1e-6f)
        assertEquals(XrStereoMath.MIN_DISTANCE_SCALE, safe.screenDistanceScale, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_DEPTH_INTENSITY, safe.depthIntensity, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_SEPARATION, safe.stereoSeparation, 1e-6f)
    }

    @Test
    fun `eyeSourceRect splits SBS and TB properly and respects swapEyes`() {
        val sbsLeft = XrStereoMath.eyeSourceRect(XrInputStereoLayout.SBS_HALF, eyeIndex = 0, swapEyes = false)
        val sbsRight = XrStereoMath.eyeSourceRect(XrInputStereoLayout.SBS_HALF, eyeIndex = 1, swapEyes = false)
        assertEquals(0f, sbsLeft.uMin, 1e-6f)
        assertEquals(0.5f, sbsLeft.uMax, 1e-6f)
        assertEquals(0.5f, sbsRight.uMin, 1e-6f)
        assertEquals(1f, sbsRight.uMax, 1e-6f)

        val swappedLeft = XrStereoMath.eyeSourceRect(XrInputStereoLayout.SBS_HALF, eyeIndex = 0, swapEyes = true)
        assertEquals(0.5f, swappedLeft.uMin, 1e-6f)
        assertEquals(1f, swappedLeft.uMax, 1e-6f)

        val tbLeft = XrStereoMath.eyeSourceRect(XrInputStereoLayout.TB_HALF, eyeIndex = 0, swapEyes = false)
        val tbRight = XrStereoMath.eyeSourceRect(XrInputStereoLayout.TB_HALF, eyeIndex = 1, swapEyes = false)
        assertEquals(0f, tbLeft.vMin, 1e-6f)
        assertEquals(0.5f, tbLeft.vMax, 1e-6f)
        assertEquals(0.5f, tbRight.vMin, 1e-6f)
        assertEquals(1f, tbRight.vMax, 1e-6f)
    }

    @Test
    fun `effectiveEyeAspect restores full vs half stereo geometry`() {
        // Half-SBS 1920x1080 unpacks to 16:9 per eye
        assertEquals(
            16f / 9f,
            XrStereoMath.effectiveEyeAspect(1920, 1080, XrInputStereoLayout.SBS_HALF),
            0.01f,
        )
        // Full-SBS 3840x1080 unpacks to 16:9 per eye
        assertEquals(
            16f / 9f,
            XrStereoMath.effectiveEyeAspect(3840, 1080, XrInputStereoLayout.SBS_FULL),
            0.01f,
        )
        // Full-TB 1920x2160 unpacks to 16:9 per eye
        assertEquals(
            16f / 9f,
            XrStereoMath.effectiveEyeAspect(1920, 2160, XrInputStereoLayout.TB_FULL),
            0.01f,
        )
    }

    @Test
    fun `computeSourceCropScale crops wider source to 1_43 IMAX-inspired framing without stretching`() {
        val (cx, cy) = XrStereoMath.computeSourceCropScale(16f / 9f, XrCinemaAspectMode.IMAX_INSPIRED_143)
        assertTrue("Expected horizontal crop < 1.0, got $cx", cx < 1.0f)
        assertEquals(1.0f, cy, 1e-6f)
        assertEquals(1.43f / (16f / 9f), cx, 0.005f)
    }

    @Test
    fun `guessLayoutFromFilename flags standard stereo tags heuristically`() {
        assertEquals(XrInputStereoLayout.SBS_HALF, XrStereoMath.guessLayoutFromFilename("demo_trailer_HSBS_1080p.mp4"))
        assertEquals(XrInputStereoLayout.SBS_FULL, XrStereoMath.guessLayoutFromFilename("sample.full-sbs.mkv"))
        assertEquals(XrInputStereoLayout.TB_HALF, XrStereoMath.guessLayoutFromFilename("clip_HTB.mp4"))
        assertEquals(XrInputStereoLayout.SBS_HALF, XrStereoMath.guessLayoutFromFilename("VanguardXR_SBS_Calibration_1080p.mp4"))
        assertEquals(XrInputStereoLayout.MONO_2D, XrStereoMath.guessLayoutFromFilename("family_vacation.mp4"))
    }

    @Test
    fun `frame timing buffer stays bounded and computes real fps and dropped count`() {
        val buffer = XrFrameTimingBuffer(capacity = 5)
        var t = 1_000_000_000L
        buffer.recordFrame(t, targetRefreshHz = 60f)
        // 5 smooth 16.66ms frames
        repeat(5) {
            t += 16_666_667L
            buffer.recordFrame(t, targetRefreshHz = 60f)
        }
        val smooth = buffer.snapshot()
        assertEquals(60f, smooth.fps, 1.5f)
        assertEquals(0L, smooth.droppedFrames)
        assertEquals(6L, buffer.totalFramesPresented())

        // Inject one 40ms frame drop (> 16.67 * 1.65)
        t += 40_000_000L
        buffer.recordFrame(t, targetRefreshHz = 60f)
        val afterDrop = buffer.snapshot()
        assertEquals(1L, afterDrop.droppedFrames)
        assertTrue(afterDrop.p95Ms >= 39f)
    }

    @Test
    fun `verified game catalog has unique package names and honest stereo labels`() {
        val entries = XrGameCatalog.VERIFIED_PACKAGES
        assertEquals(14, entries.size)
        assertEquals(entries.size, entries.map { it.packageName }.distinct().size)
        // No game may be falsely advertised as native dual-camera geometric stereo.
        assertFalse(entries.any { it.stereoClassification.isTrueDualCamera })
    }

    @Test
    fun `300 inch virtual cinema computes accurate physical dimensions and FOV`() {
        val (wM, hM) = XrStereoMath.cinemaScreenDimensionsMeters(300, 16f / 9f)
        assertEquals(6.64f, wM, 0.05f)
        assertEquals(3.74f, hM, 0.05f)
        val hfov = XrStereoMath.computeHorizontalFovDeg(wM, 5.2f)
        assertTrue("Expected immersive 300in HFOV ~65 deg, got $hfov", hfov in 60f..70f)
        val giantScale = XrStereoMath.computeCinemaScaleFactor(300, 5.2f)
        val smallScale = XrStereoMath.computeCinemaScaleFactor(120, 6.0f)
        assertTrue("300in screen scale ($giantScale) must exceed 120in ($smallScale)", giantScale > smallScale)
    }

    @Test
    fun `independent YT VR, IMAX seating row, and 3D enhancement bounds clamp safely`() {
        val safe = XrStereoMath.sanitizeProfile(
            XrOpticalProfile(depthContrast = 9.0f, edgePop = 5.0f, depthIntensity = 1.0f)
        )
        assertEquals(XrStereoMath.MAX_DEPTH_CONTRAST, safe.depthContrast, 1e-6f)
        assertEquals(XrStereoMath.MAX_EDGE_POP, safe.edgePop, 1e-6f)
        assertEquals(XrStereoMath.MAX_SAFE_DEPTH_INTENSITY, safe.depthIntensity, 1e-6f)

        assertEquals(XrStereoMath.MAX_YT_LENS_FILL, XrStereoMath.sanitizeYtVrLensFill(2.0f), 1e-6f)
        assertEquals(XrStereoMath.MIN_YT_LENS_FILL, XrStereoMath.sanitizeYtVrLensFill(0.1f), 1e-6f)
        assertEquals(XrStereoMath.MAX_YT_CORNER, XrStereoMath.sanitizeYtVrCorner(1.5f), 1e-6f)
        assertEquals(XrStereoMath.MAX_IMAX_CURVATURE, XrStereoMath.sanitizeImaxCurvature(2.0f), 1e-6f)

        val frontDist = XrStereoMath.computeImaxEffectiveDistance(5.2f, 0.78f)
        val backDist = XrStereoMath.computeImaxEffectiveDistance(5.2f, 1.24f)
        assertTrue("Front row ($frontDist) must be closer than balcony ($backDist)", frontDist < backDist)
    }
}
