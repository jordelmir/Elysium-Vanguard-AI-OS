package com.elysium.vanguard.xr.gaming

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.elysium.vanguard.xr.core.XrGameEntry
import com.elysium.vanguard.xr.core.XrInstalledGameStatus
import com.elysium.vanguard.xr.core.XrStereoClassification
import java.io.File

/**
 * Registry and real PackageManager discovery for the 14 verified VR/3D/SBS APKs.
 * Zero fake install states, zero DRM bypass, zero modification of external APKs.
 */
object XrGameCatalog {

    val VERIFIED_PACKAGES: List<XrGameEntry> = listOf(
        XrGameEntry(
            id = "re7_sbs",
            title = "Resident Evil 7 SBS VR",
            packageName = "ch.plum.re7recomp.sbsclone",
            stereoClassification = XrStereoClassification.DEPTH_REPROJECTION_2_5D,
            rendererHint = "Vulkan / Recompilado SBS 2.5D",
            honestNotes = "Composición 2.5D desde una cámara; no es estéreo geométrico ni 6DoF.",
            releaseTagRef = "re7-sbs-v0.4.16-2026-12-25",
        ),
        XrGameEntry(
            id = "doom_2016_sbs",
            title = "DOOM (2016) Stereo",
            packageName = "org.doom.port.magicv2stereo",
            stereoClassification = XrStereoClassification.DEPTH_REPROJECTION_2_5D,
            rendererHint = "Vulkan + SGSR2 / AdrenoTools",
            honestNotes = "Reproyección por profundidad a SBS; verificar fusión y driver en runtime.",
            releaseTagRef = "doom-sbs-v0.5.8-2026-12-25",
        ),
        XrGameEntry(
            id = "doom_eternal_sbs",
            title = "DOOM Eternal 3D Max",
            packageName = "org.doometernal.port.magicv2stereo3dmax",
            stereoClassification = XrStereoClassification.DEPTH_REPROJECTION_2_5D,
            rendererHint = "Vulkan compute stereo_sbs.comp",
            honestNotes = "Perfil 3D Max experimental; distinguir tag por SHA-256.",
            releaseTagRef = "doom-eternal-sbs-v0.1.1-2026-12-25",
        ),
        XrGameEntry(
            id = "halo4_vr",
            title = "Halo 4 VR SBS",
            packageName = "com.xport.halo4vr",
            stereoClassification = XrStereoClassification.DUPLICATED_MONO_SBS,
            rendererHint = "ReXGlue / HDR present shader",
            honestNotes = "Prototipo SBS documentado: duplica color, no es estéreo de dos cámaras.",
            releaseTagRef = "halo4-sbs-v1.2.0-2026-12-26",
        ),
        XrGameEntry(
            id = "gears3_vr",
            title = "Gears of War 3 VR SBS",
            packageName = "com.xport.gears_of_war_3_vr",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "XPort / Recompilado SBS",
            honestNotes = "Confirmar fusión y FPS sostenidos en visor antes de calificarlo.",
            releaseTagRef = "gears3-sbs-v1.0.0-sbs.4-2026-12-26",
        ),
        XrGameEntry(
            id = "gow3_bionic_vr",
            title = "God of War III Bionic",
            packageName = "com.gow3.android.bionic.vrsbs",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "Bionic SBS VR",
            honestNotes = "Build experimental; validar rendimiento térmico y alineación óptica.",
            releaseTagRef = "god-of-war-iii-vr-sbs-v3.0.0-2026-12-25",
        ),
        XrGameEntry(
            id = "re2_sbs",
            title = "Resident Evil 2 SBS",
            packageName = "ch.plum.re2recomp.sharedclone",
            stereoClassification = XrStereoClassification.DEPTH_REPROJECTION_2_5D,
            rendererHint = "DXVK / stereo_present.frag",
            honestNotes = "Clon compartido; requiere acceso legítimo a los datos del juego.",
            releaseTagRef = "re2-sbs-v0.3.8-2026-12-25",
        ),
        XrGameEntry(
            id = "cod_ghosts_vr",
            title = "Call of Duty: Ghosts VR",
            packageName = "com.ghosts.recomp.vr",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "Vulkan / sharpen + depth",
            honestNotes = "Build experimental; validar shader activo en el mismo proceso.",
            releaseTagRef = "cod-ghosts-vr-sbs-v0.1.8-2026-12-25",
        ),
        XrGameEntry(
            id = "cod_aw_vr",
            title = "Call of Duty: AW VR",
            packageName = "com.aw.recomp.vr",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "Recompilado Vulkan VR",
            honestNotes = "Build vr-visual-guard; validar escena y fusión en visor.",
            releaseTagRef = "advanced-warfare-vr-sbs-v0.1.9-2026-12-25",
        ),
        XrGameEntry(
            id = "cyport_vr",
            title = "Cyberpunk 2077 CyPort VR",
            packageName = "com.cyport.android.vr",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "CyPort Bring-up",
            honestNotes = "Bring-up inicial experimental; no garantiza gameplay sostenido.",
            releaseTagRef = "cyport-vr-sbs-v0.1.261-2026-12-25",
        ),
        XrGameEntry(
            id = "elden_native_vr",
            title = "Elden Native VR",
            packageName = "dev.nxnative.android.eldenvr",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "NXNative VR preview",
            honestNotes = "Preview sin parche fuente adjunto en la Release pública.",
            releaseTagRef = "elden-native-vr-sbs-v0.31-preview-2026-12-25",
        ),
        XrGameEntry(
            id = "asterwake_vr",
            title = "Asterwake VR",
            packageName = "dev.asterwake.android",
            stereoClassification = XrStereoClassification.EXPERIMENTAL_BRINGUP,
            rendererHint = "Asterwake Native VR",
            honestNotes = "Verifica si la versión instalada coincide con el tag público.",
            supportPackageName = "dev.asterwake.support",
            releaseTagRef = "asterwake-vr-sbs-v0.1-bringup-2026-12-25",
        ),
        XrGameEntry(
            id = "nxnative_vr_extra",
            title = "NXNative VR (ShaderFix)",
            packageName = "dev.nxnative.android.vr",
            stereoClassification = XrStereoClassification.UNVERIFIED_EXTERNAL,
            rendererHint = "NXNative VR local",
            honestNotes = "Instalado fuera de carpeta Vr; pendiente de ficha técnica individual.",
        ),
        XrGameEntry(
            id = "youtube_vr_sbs",
            title = "YouTube VR Synthetic Depth",
            packageName = "app.rvx.android.youtube.v3",
            stereoClassification = XrStereoClassification.SYNTHETIC_DEPTH_VIDEO,
            rendererHint = "Video sintético 3D/SBS",
            honestNotes = "Cliente de video con profundidad sintética local.",
        ),
    )

    fun discoverInstalled(context: Context): List<XrInstalledGameStatus> {
        val pm = context.packageManager
        return VERIFIED_PACKAGES.map { entry ->
            val info = getPackageInfoSafe(pm, entry.packageName)
            val supportInfo = entry.supportPackageName?.let { getPackageInfoSafe(pm, it) }
            val launchIntent = pm.getLaunchIntentForPackage(entry.packageName)
            val apkSize = info?.applicationInfo?.sourceDir
                ?.let { runCatching { File(it).length() }.getOrDefault(0L) }
                ?: 0L

            XrInstalledGameStatus(
                entry = entry,
                isInstalled = info != null,
                versionName = info?.versionName,
                versionCode = info?.let { extractVersionCode(it) } ?: 0L,
                apkSizeBytes = apkSize,
                lastUpdatedMs = info?.lastUpdateTime ?: 0L,
                supportInstalled = entry.supportPackageName?.let { supportInfo != null },
                canLaunch = launchIntent != null,
            )
        }
    }

    fun launchGame(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openAppDetails(context: Context, packageName: String): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun getPackageInfoSafe(pm: PackageManager, pkg: String): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
        }
    }.getOrNull()

    private fun extractVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
}
