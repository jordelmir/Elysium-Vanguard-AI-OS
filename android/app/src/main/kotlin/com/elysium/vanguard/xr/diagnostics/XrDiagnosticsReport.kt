package com.elysium.vanguard.xr.diagnostics

import com.elysium.vanguard.xr.core.XrDeviceCapabilities
import com.elysium.vanguard.xr.core.XrInstalledGameStatus
import com.elysium.vanguard.xr.core.XrOpticalProfile
import com.elysium.vanguard.xr.core.XrRuntimeTelemetry
import java.util.Locale

/**
 * Generates a redacted, local-only diagnostic snapshot suitable for engineering notes.
 * Never includes private file paths, content URIs, or account data.
 */
object XrDiagnosticsReport {
    fun buildTextReport(
        capabilities: XrDeviceCapabilities?,
        telemetry: XrRuntimeTelemetry,
        profile: XrOpticalProfile,
        games: List<XrInstalledGameStatus>,
        lastError: String?,
    ): String = buildString {
        appendLine("=== VANGUARD XR LOCAL DIAGNOSTICS ===")
        appendLine("Modo: 100% local (sin nube)")
        capabilities?.let { cap ->
            appendLine("Dispositivo: ${cap.manufacturer} ${cap.model} | Android ${cap.androidVersion} (API ${cap.apiLevel}) | ${cap.primaryAbi}")
            appendLine("RAM total: ${cap.totalRamMb} MB | Pantalla máx: ${cap.maxDisplayWidthPx}x${cap.maxDisplayHeightPx}")
            appendLine("Gráficos: ${cap.openGlEsVersionLabel} | Vulkan: ${cap.vulkanVersionLabel}")
            appendLine("Decoders HW: H.264=${cap.supportsH264Hardware}, HEVC=${cap.supportsHevcHardware}, AV1=${cap.supportsAv1Hardware}")
            appendLine("Sensores: Gyro=${cap.hasGyroscope}, RotationVector=${cap.hasRotationVector}")
        }
        appendLine()
        appendLine("Renderer GL: ${telemetry.gpuRenderer} (${telemetry.glVersion})")
        appendLine(
            "Rendimiento: FPS=%.1f | p50=%.2f ms | p95=%.2f ms | Dropped=%d".format(
                Locale.US,
                telemetry.measuredFps,
                telemetry.frameTimeP50Ms,
                telemetry.frameTimeP95Ms,
                telemetry.droppedFrames,
            )
        )
        appendLine(
            "Memoria: JVM=%.1f/%.1f MB | Native=%.1f MB | Térmico=%s | Batería=%s".format(
                Locale.US,
                telemetry.jvmHeapUsedMb,
                telemetry.jvmHeapMaxMb,
                telemetry.nativeHeapMb,
                telemetry.thermalStatusLabel,
                if (telemetry.batteryPercent >= 0) "${telemetry.batteryPercent}%" else "No disponible",
            )
        )
        appendLine("GPU %: ${telemetry.gpuUtilizationLabel}")
        appendLine()
        appendLine("Perfil óptico: ${profile.name} (${profile.id}) · Visor: ${profile.viewerModelLabel}")
        appendLine(
            "  screenToLens=%.1f mm interLens=%.1f mm k1=%.3f k2=%.3f ca=%.4f ipd=%.3f scale=%.2f swap=%s curve=%.2f depth=%.3f sep=%.3f".format(
                Locale.US,
                profile.screenToLensMm,
                profile.interLensMm,
                profile.lensDistortionK1,
                profile.lensDistortionK2,
                profile.chromaticAberration,
                profile.ipdShift,
                profile.eyeScale,
                profile.swapEyes,
                profile.screenCurvature,
                profile.depthIntensity,
                profile.stereoSeparation,
            )
        )
        appendLine()
        val installed = games.count { it.isInstalled }
        appendLine("Catálogo VR/3D/SBS: $installed/${games.size} instalados")
        games.filter { it.isInstalled }.forEach { status ->
            appendLine("  - ${status.entry.title} (${status.entry.packageName}) v=${status.versionName ?: "?"} [${status.entry.stereoClassification.label}]")
        }
        if (!lastError.isNullOrBlank()) {
            appendLine()
            appendLine("Último error: $lastError")
        }
    }
}
