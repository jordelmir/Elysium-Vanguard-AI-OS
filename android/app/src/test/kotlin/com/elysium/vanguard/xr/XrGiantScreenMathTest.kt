package com.elysium.vanguard.xr

import com.elysium.vanguard.xr.core.XrAngularFovPreset
import com.elysium.vanguard.xr.core.XrGiantScreenConfig
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.stereo.XrGiantScreenMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XrGiantScreenMathTest {

    @Test
    fun `rayneo air 3s pro 201 inches at 6 meters matches 46_1 degrees diagonal FOV`() {
        val diagFov = XrGiantScreenMath.diagonalFovFromInchesAndDistance(
            diagonalInches = XrGiantScreenMath.RAYNEO_REF_DIAGONAL_INCHES,
            distanceMeters = XrGiantScreenMath.RAYNEO_REF_DISTANCE_M,
        )
        assertEquals(46.1f, diagFov, 0.15f)

        val geom = XrGiantScreenMath.computeVirtualScreenGeometry(
            diagonalFovDeg = 46.1f,
            distanceMeters = 6.0f,
            aspectRatio = 16f / 9f,
        )
        assertEquals(5.105f, geom.diagonalMeters, 0.02f)
        assertEquals(201f, geom.diagonalInches, 1.0f)
        assertEquals(4.45f, geom.widthMeters, 0.03f)
        assertEquals(2.50f, geom.heightMeters, 0.03f)
    }

    @Test
    fun `doubling virtual distance at same angular FOV doubles screen dimensions`() {
        val g6 = XrGiantScreenMath.computeVirtualScreenGeometry(60f, 6.0f, 16f / 9f)
        val g12 = XrGiantScreenMath.computeVirtualScreenGeometry(60f, 12.0f, 16f / 9f)
        assertEquals(g6.diagonalMeters * 2f, g12.diagonalMeters, 0.01f)
        assertEquals(g6.widthMeters * 2f, g12.widthMeters, 0.01f)
        assertEquals(g6.horizontalFovDeg, g12.horizontalFovDeg, 0.05f)
    }

    @Test
    fun `panel PPD is constant per lens FOV while source-limited SBS drops at wider angle`() {
        val g46 = XrGiantScreenMath.computeVirtualScreenGeometry(46.1f, 6.0f, 16f / 9f)
        val g90 = XrGiantScreenMath.computeVirtualScreenGeometry(90f, 6.0f, 16f / 9f)

        // With 1920 px MONO source and 1188 px phone half-panel across 85° lens FOV:
        // panel PPD is optically fixed (~14.0 PPD); 46° renders fewer total pixels than 90°.
        val mono46 = XrGiantScreenMath.computePerEyePpd(
            displayWidthPx = 2376,
            displayHeightPx = 968,
            sourceVideoWidthPx = 1920,
            sourceVideoHeightPx = 1080,
            inputLayout = XrInputStereoLayout.MONO_2D,
            geometry = g46,
            viewerFovHorizontalDeg = 85f,
            viewerFovVerticalDeg = 56f,
        )
        val mono90 = XrGiantScreenMath.computePerEyePpd(
            displayWidthPx = 2376,
            displayHeightPx = 968,
            sourceVideoWidthPx = 1920,
            sourceVideoHeightPx = 1080,
            inputLayout = XrInputStereoLayout.MONO_2D,
            geometry = g90,
            viewerFovHorizontalDeg = 85f,
            viewerFovVerticalDeg = 56f,
        )
        assertEquals(mono46.effectivePanelHorizontalPpd, mono90.effectivePanelHorizontalPpd, 0.01f)
        assertTrue(mono90.screenFillsViewerWidthFraction > mono46.screenFillsViewerWidthFraction)
        assertFalse(mono46.isOpticallyMeasured)

        // With 1920 px SBS_HALF (960 px/eye), stretching across a wide 90° screen becomes
        // source-limited and drops below the panel's optical PPD ceiling.
        val sbs46 = XrGiantScreenMath.computePerEyePpd(
            displayWidthPx = 2376,
            displayHeightPx = 968,
            sourceVideoWidthPx = 1920,
            sourceVideoHeightPx = 1080,
            inputLayout = XrInputStereoLayout.SBS_HALF,
            geometry = g46,
            viewerFovHorizontalDeg = 85f,
            viewerFovVerticalDeg = 56f,
        )
        val sbs90 = XrGiantScreenMath.computePerEyePpd(
            displayWidthPx = 2376,
            displayHeightPx = 968,
            sourceVideoWidthPx = 1920,
            sourceVideoHeightPx = 1080,
            inputLayout = XrInputStereoLayout.SBS_HALF,
            geometry = g90,
            viewerFovHorizontalDeg = 85f,
            viewerFovVerticalDeg = 56f,
        )
        assertTrue(
            "Source-limited SBS_HALF PPD at 90° (${sbs90.effectiveVideoHorizontalPpd}) must be lower than at 46° (${sbs46.effectiveVideoHorizontalPpd})",
            sbs90.effectiveVideoHorizontalPpd < sbs46.effectiveVideoHorizontalPpd,
        )
    }

    @Test
    fun `half SBS accurately halves effective horizontal source pixels per eye`() {
        val g46 = XrGiantScreenMath.computeVirtualScreenGeometry(46.1f, 6.0f, 16f / 9f)
        val sbs = XrGiantScreenMath.computePerEyePpd(
            displayWidthPx = 2376,
            displayHeightPx = 968,
            sourceVideoWidthPx = 1920,
            sourceVideoHeightPx = 1080,
            inputLayout = XrInputStereoLayout.SBS_HALF,
            geometry = g46,
            viewerFovHorizontalDeg = 85f,
            viewerFovVerticalDeg = 56f,
        )
        assertEquals(960, sbs.sourceEyeWidthPx)
        assertEquals(1080, sbs.sourceEyeHeightPx)
        assertEquals(1188, sbs.panelEyeWidthPx)
    }

    @Test
    fun `sanitizeConfig clamps out-of-range values safely`() {
        val safe = XrGiantScreenMath.sanitizeConfig(
            XrGiantScreenConfig(
                fovPreset = XrAngularFovPreset.CUSTOM,
                customDiagonalFovDeg = 200f,
                virtualDistanceMeters = 100f,
                viewerFovHorizontalDeg = 10f,
                viewerFovVerticalDeg = 150f,
                screenCurvature = 5f,
                centralSharpnessBoost = 9f,
            ),
        )
        assertEquals(XrGiantScreenMath.MAX_DIAG_FOV_DEG, safe.customDiagonalFovDeg, 1e-6f)
        assertEquals(XrGiantScreenMath.MAX_DISTANCE_M, safe.virtualDistanceMeters, 1e-6f)
        assertEquals(XrGiantScreenMath.MIN_VIEWER_FOV_DEG, safe.viewerFovHorizontalDeg, 1e-6f)
        assertEquals(100f, safe.viewerFovVerticalDeg, 1e-6f)
        assertEquals(XrGiantScreenMath.MAX_CURVATURE, safe.screenCurvature, 1e-6f)
        assertEquals(XrGiantScreenMath.MAX_CENTER_SHARPNESS, safe.centralSharpnessBoost, 1e-6f)
    }

    @Test
    fun `computeAngularViewportFill preserves aspect ratio when clamped to viewer lens FOV`() {
        val g90 = XrGiantScreenMath.computeVirtualScreenGeometry(90f, 6.0f, 16f / 9f)
        val (fx, fy) = XrGiantScreenMath.computeAngularViewportFill(
            geometry = g90,
            viewerFovHorizontalDeg = 85f,
            viewerFovVerticalDeg = 56f,
        )
        assertTrue(fx in 0.15f..1.0f)
        assertTrue(fy in 0.15f..1.0f)
        val expectedRatio = g90.horizontalFovDeg / 85f / (g90.verticalFovDeg / 56f)
        assertEquals(expectedRatio, fx / fy, 0.01f)
    }

    @Test
    fun `aspect-locked giant scale keeps 46 deg crisp and scales monotonically`() {
        val s46 = XrGiantScreenMath.computeAspectLockedGiantScale(46.1f)
        val s60 = XrGiantScreenMath.computeAspectLockedGiantScale(60f)
        val s75 = XrGiantScreenMath.computeAspectLockedGiantScale(75f)
        val s90 = XrGiantScreenMath.computeAspectLockedGiantScale(90f)
        assertTrue("46° scale ($s46) must stay >= 0.80 to prevent blurry postage-stamp video", s46 >= 0.80f)
        assertTrue(s46 < s60 && s60 < s75 && s75 < s90)
        assertTrue(s90 <= 1.18f)
    }

    @Test
    fun `angular disparity budget stays inside comfort zone and adapts across FOV`() {
        val uv46 = XrGiantScreenMath.computeSafeMaxParallaxUv(
            screenHorizontalFovDeg = 40.6f,
            maxDisparityArcmin = 48f,
        )
        val uv90 = XrGiantScreenMath.computeSafeMaxParallaxUv(
            screenHorizontalFovDeg = 82.0f,
            maxDisparityArcmin = 48f,
        )
        // Same retinal arcminute cap requires SMALLER UV shift on a wider FOV screen
        assertTrue("90° UV cap ($uv90) must be smaller than 46° UV cap ($uv46) to protect binocular fusion", uv90 < uv46)
        assertTrue(uv46 in 0.004f..0.042f && uv90 in 0.004f..0.042f)
        assertEquals("ZONA SEGURA (±1°)", XrGiantScreenMath.comfortZoneLabel(48f))
        assertEquals("ULTRA CONFORT", XrGiantScreenMath.comfortZoneLabel(30f))
        assertEquals("INTENSO (revisar fusión)", XrGiantScreenMath.comfortZoneLabel(72f))
    }
}
