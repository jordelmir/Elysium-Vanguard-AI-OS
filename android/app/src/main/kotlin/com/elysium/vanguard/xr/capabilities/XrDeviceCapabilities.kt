package com.elysium.vanguard.xr.capabilities

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.media.MediaCodecList
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.view.Display
import com.elysium.vanguard.xr.core.XrDeviceCapabilities
import com.elysium.vanguard.xr.core.XrRuntimeTelemetry
import com.elysium.vanguard.xr.stereo.XrFrameStats

/**
 * Probes real Android hardware capabilities and runtime telemetry.
 * Never fabricates GPU utilization or missing sensor metrics.
 */
object XrDeviceCapabilitiesProbe {

    fun probe(context: Context): XrDeviceCapabilities {
        val pm = context.packageManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val hasVulkan = pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION)
        val vulkanVersion = if (hasVulkan) {
            val feature = pm.systemAvailableFeatures.firstOrNull {
                it.name == PackageManager.FEATURE_VULKAN_HARDWARE_VERSION
            }
            feature?.version?.let { formatVulkanVersion(it) } ?: "Soportado (versión no reportada)"
        } else {
            "No soportado"
        }

        val configInfo = activityManager.deviceConfigurationInfo
        val glEsLabel = configInfo?.glEsVersion?.let { "OpenGL ES $it" } ?: "No reportado"

        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        val refreshRates = defaultDisplay?.supportedModes
            ?.map { it.refreshRate }
            ?.distinct()
            ?.sortedDescending()
            .orEmpty()
        val maxMode = defaultDisplay?.supportedModes?.maxByOrNull { it.physicalWidth.toLong() * it.physicalHeight }

        val hwDecoders = discoverHardwareVideoDecoders()
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

        return XrDeviceCapabilities(
            model = Build.MODEL.orEmpty().ifBlank { "No reportado" },
            manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "No reportado" },
            androidVersion = Build.VERSION.RELEASE.orEmpty().ifBlank { "No reportado" },
            apiLevel = Build.VERSION.SDK_INT,
            primaryAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "No reportado",
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            hasVulkan = hasVulkan,
            vulkanVersionLabel = vulkanVersion,
            openGlEsVersionLabel = glEsLabel,
            supportedRefreshRatesHz = refreshRates,
            hardwareVideoDecoders = hwDecoders,
            supportsAv1Hardware = hwDecoders.any { it.contains("av01", ignoreCase = true) },
            supportsHevcHardware = hwDecoders.any { it.contains("hevc", ignoreCase = true) },
            supportsH264Hardware = hwDecoders.any { it.contains("avc", ignoreCase = true) },
            hasGyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null,
            hasRotationVector = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null,
            maxDisplayWidthPx = maxMode?.physicalWidth ?: 0,
            maxDisplayHeightPx = maxMode?.physicalHeight ?: 0,
        )
    }

    fun sampleTelemetry(
        context: Context,
        gpuRenderer: String,
        glVersion: String,
        frameStats: XrFrameStats,
        totalFrames: Long,
    ): XrRuntimeTelemetry {
        val runtime = Runtime.getRuntime()
        val jvmUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024f * 1024f)
        val jvmMaxMb = runtime.maxMemory() / (1024f * 1024f)
        val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024f * 1024f)

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val thermalSeverity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.currentThermalStatus
        } else {
            -1
        }
        val thermalLabel = thermalStatusName(thermalSeverity)

        val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else -1

        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        val mode = display?.mode

        return XrRuntimeTelemetry(
            gpuRenderer = gpuRenderer.ifBlank { "No capturado" },
            glVersion = glVersion.ifBlank { "No capturado" },
            measuredFps = frameStats.fps,
            frameTimeP50Ms = frameStats.p50Ms,
            frameTimeP95Ms = frameStats.p95Ms,
            droppedFrames = frameStats.droppedFrames,
            totalFramesPresented = totalFrames,
            jvmHeapUsedMb = jvmUsedMb,
            jvmHeapMaxMb = jvmMaxMb,
            nativeHeapMb = nativeMb,
            thermalStatusLabel = thermalLabel,
            thermalSeverity = thermalSeverity,
            gpuUtilizationLabel = "No expuesto por API pública Android",
            batteryPercent = batteryPct,
            displayRefreshHz = mode?.refreshRate ?: 0f,
            displayWidthPx = mode?.physicalWidth ?: 0,
            displayHeightPx = mode?.physicalHeight ?: 0,
            sampleTimestampMs = System.currentTimeMillis(),
        )
    }

    private fun discoverHardwareVideoDecoders(): List<String> = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .asSequence()
            .filter { !it.isEncoder }
            .filter { info ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    !info.name.startsWith("OMX.google.", ignoreCase = true)
                }
            }
            .flatMap { info -> info.supportedTypes.asSequence().filter { it.startsWith("video/") } }
            .distinct()
            .sorted()
            .toList()
    }.getOrDefault(emptyList())

    private fun formatVulkanVersion(version: Int): String {
        val major = (version ushr 22) and 0x3FF
        val minor = (version ushr 12) and 0x3FF
        val patch = version and 0xFFF
        return "Vulkan $major.$minor.$patch"
    }

    private fun thermalStatusName(status: Int): String = when (status) {
        PowerManager.THERMAL_STATUS_NONE -> "Nominal (NONE)"
        PowerManager.THERMAL_STATUS_LIGHT -> "Ligero (LIGHT)"
        PowerManager.THERMAL_STATUS_MODERATE -> "Moderado (MODERATE)"
        PowerManager.THERMAL_STATUS_SEVERE -> "Severo (SEVERE)"
        PowerManager.THERMAL_STATUS_CRITICAL -> "Crítico (CRITICAL)"
        PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergencia (EMERGENCY)"
        PowerManager.THERMAL_STATUS_SHUTDOWN -> "Apagado (SHUTDOWN)"
        else -> "No disponible"
    }
}
