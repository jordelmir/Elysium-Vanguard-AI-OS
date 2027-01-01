package com.elysium.vanguard.xr

import com.elysium.vanguard.xr.launcher.AppFingerprint
import com.elysium.vanguard.xr.launcher.StereoCapability
import com.elysium.vanguard.xr.launcher.XrAdapterProfile
import com.elysium.vanguard.xr.launcher.XrAdapterStrategy
import com.elysium.vanguard.xr.launcher.XrCapabilityResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XrLauncherResolverTest {

    private val sampleProfiles = listOf(
        XrAdapterProfile(
            adapterId = "re7_sbs",
            packageName = "ch.plum.re7recomp.sbsclone",
            expectedVersionCode = 416L,
            expectedCertSha256Prefix = "abcdef12",
            requiredAbis = setOf("arm64-v8a"),
            capability = StereoCapability.DEPTH_BUFFER_25D,
            strategy = XrAdapterStrategy.IN_PROCESS_ADAPTER,
            renderer = "Vulkan / Recompilado SBS 2.5D",
            deviceProfiles = setOf("VER-N49", "SM-F956B"),
            verified = true,
        ),
        XrAdapterProfile(
            adapterId = "halo4_vr",
            packageName = "com.xport.halo4vr",
            capability = StereoCapability.FLAT_SBS,
            strategy = XrAdapterStrategy.IN_PROCESS_ADAPTER,
            renderer = "ReXGlue",
            verified = false,
        ),
    )

    @Test
    fun `unknown apk resolves honestly to MONO standard launch without inflating capability`() {
        val unknown = AppFingerprint(
            packageName = "com.example.randomgame",
            versionCode = 12L,
            signingCertificateSha256 = "00001111",
            supportedAbis = setOf("arm64-v8a"),
        )
        val res = XrCapabilityResolver.resolve(unknown, sampleProfiles, "HONOR VER-N49")
        assertEquals(StereoCapability.MONO, res.capability)
        assertEquals(XrAdapterStrategy.STANDARD_LAUNCH, res.strategy)
        assertFalse(res.isAdaptedVariantInstalled)
        assertNull(res.matchedProfile)
    }

    @Test
    fun `exact fingerprint match unlocks verified in-process depth 2_5D adapter`() {
        val re7 = AppFingerprint(
            packageName = "ch.plum.re7recomp.sbsclone",
            versionCode = 416L,
            signingCertificateSha256 = "abcdef1234567890",
            supportedAbis = setOf("arm64-v8a"),
        )
        val res = XrCapabilityResolver.resolve(re7, sampleProfiles, "HONOR VER-N49")
        assertEquals(StereoCapability.DEPTH_BUFFER_25D, res.capability)
        assertEquals(XrAdapterStrategy.IN_PROCESS_ADAPTER, res.strategy)
        assertTrue(res.isAdaptedVariantInstalled)
        assertFalse(res.capability.isTrueDualCamera)
        assertNull(res.warning)
    }

    @Test
    fun `updated or re-signed apk downgrades safely instead of trusting stale depth adapter`() {
        val re7WrongCert = AppFingerprint(
            packageName = "ch.plum.re7recomp.sbsclone",
            versionCode = 999L,
            signingCertificateSha256 = "deadbeef0000",
            supportedAbis = setOf("arm64-v8a"),
        )
        val res = XrCapabilityResolver.resolve(re7WrongCert, sampleProfiles, "HONOR VER-N49")
        assertEquals(StereoCapability.MONO, res.capability)
        assertEquals(XrAdapterStrategy.STANDARD_LAUNCH, res.strategy)
        assertFalse(res.isAdaptedVariantInstalled)
        assertNotNull(res.warning)
    }

    @Test
    fun `duplicated mono SBS adapter never masquerades as native dual-camera stereo`() {
        val halo = AppFingerprint(
            packageName = "com.xport.halo4vr",
            versionCode = 120L,
            signingCertificateSha256 = "9999aaaa",
            supportedAbis = setOf("arm64-v8a"),
        )
        val res = XrCapabilityResolver.resolve(halo, sampleProfiles, "Samsung SM-F956B")
        assertEquals(StereoCapability.FLAT_SBS, res.capability)
        assertFalse(res.capability.isTrueDualCamera)
        assertTrue(res.isAdaptedVariantInstalled)
        assertNotNull(res.warning) // unverified profile carries honest warning
    }
}
