package com.elysium.vanguard.recordshield.service

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.*
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import com.elysium.vanguard.recordshield.data.cloud.VideoQualityPreset
import com.elysium.vanguard.recordshield.util.SafeLog as Log
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Simultaneous Front + Rear Camera2 recording producing **two independent MP4 files**
 * in parallel:
 * - `rearOutput` (REAR camera — video + microphone audio when permission granted)
 * - `frontOutput` (FRONT camera — video only, since Android mic is exclusive)
 *
 * Improvements:
 * - Negotiates real supported `MediaRecorder` sizes per camera (prevents `onConfigureFailed`
 *   on foldables / concurrent pairs that cap stream sizes).
 * - Applies correct `SENSOR_ORIENTATION` rotation hints so both videos play upright.
 * - Continuous recording (no 10-second teardown/reopen dropouts).
 * - Fixes double `rearSurface.release()` / leaked `frontSurface` bug.
 */
class DualCameraManager(private val context: Context) {

    companion object {
        private const val TAG = "DualCameraManager"
        private const val OPEN_TIMEOUT_MS = 6_000L

        /**
         * Returns candidate (rearId, frontId) pairs.
         * Official `concurrentCameraIds` pairs come first; if the device leaves that list empty,
         * we also return the standard back + front pair so callers can attempt a real public
         * Camera2 open (some flagships omit entries from `concurrentCameraIds` or differ by ID).
         */
        fun queryCandidatePairs(context: Context): List<Pair<String, String>> {
            return try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val result = mutableListOf<Pair<String, String>>()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pairs = cm.concurrentCameraIds.orEmpty()
                    for (set in pairs) {
                        val rear = set.firstOrNull { id ->
                            runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }.getOrDefault(false)
                        }
                        val front = set.firstOrNull { id ->
                            runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT }.getOrDefault(false)
                        }
                        if (rear != null && front != null) {
                            result.add(rear to front)
                        }
                    }
                }
                val backId = findCameraId(cm, CameraCharacteristics.LENS_FACING_BACK)
                val frontId = findCameraId(cm, CameraCharacteristics.LENS_FACING_FRONT)
                if (backId != null && frontId != null) {
                    val fallbackPair = backId to frontId
                    if (fallbackPair !in result) result.add(fallbackPair)
                }
                result
            } catch (_: Exception) {
                emptyList()
            }
        }

        /** Lightweight platform query without spawning a Camera2 HandlerThread. */
        fun queryConcurrentSupport(context: Context): ConcurrentSupport {
            return try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val backId = findCameraId(cm, CameraCharacteristics.LENS_FACING_BACK)
                val frontId = findCameraId(cm, CameraCharacteristics.LENS_FACING_FRONT)
                if (backId == null || frontId == null) {
                    return ConcurrentSupport(false, null, null, "Este dispositivo no expone cámara frontal y trasera.")
                }
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    return ConcurrentSupport(false, backId, frontId, "La cámara dual simultánea requiere Android 11 o superior.")
                }
                val pairs = cm.concurrentCameraIds
                if (pairs.isNullOrEmpty()) {
                    return ConcurrentSupport(false, backId, frontId, "HAL no declara pares concurrentes; al grabar DUAL se intentará apertura directa y si Android la bloquea usará modo alternado REAR ⇄ FRONT.")
                }
                val match = pairs.firstOrNull { it.contains(backId) && it.contains(frontId) }
                if (match == null) {
                    ConcurrentSupport(false, backId, frontId, "Este hardware no declara el par REAR+FRONT como concurrente; se intentará modo alternado.")
                } else {
                    ConcurrentSupport(true, backId, frontId, "OK")
                }
            } catch (e: Exception) {
                ConcurrentSupport(false, null, null, "Error al consultar cámaras concurrentes: ${e.message}")
            }
        }

        private fun findCameraId(cm: CameraManager, facing: Int): String? = try {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == facing
            }
        } catch (_: Exception) {
            null
        }
    }

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var rearCamera: CameraDevice? = null
    private var frontCamera: CameraDevice? = null
    private var rearSession: CameraCaptureSession? = null
    private var frontSession: CameraCaptureSession? = null
    private var rearRecorder: MediaRecorder? = null
    private var frontRecorder: MediaRecorder? = null
    private var rearSurface: Surface? = null
    private var frontSurface: Surface? = null

    private val cameraThread = HandlerThread("DualCameraThread").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)

    private val openLock = Semaphore(1, true)
    private val isRecording = AtomicBoolean(false)
    private val released = AtomicBoolean(false)

    data class ConcurrentSupport(
        val supported: Boolean,
        val rearCameraId: String?,
        val frontCameraId: String?,
        val reason: String,
    )

    data class DualRecordingInfo(
        val rearSize: Size,
        val frontSize: Size,
        val rearHasAudio: Boolean,
        val frontHasAudio: Boolean = false,
    )

    fun queryConcurrentSupport(): ConcurrentSupport = queryConcurrentSupport(context)

    @SuppressLint("MissingPermission")
    fun startDualRecording(
        preset: VideoQualityPreset,
        rearOutput: File,
        frontOutput: File,
        includeAudioOnRear: Boolean,
        onReady: (DualRecordingInfo) -> Unit,
        onError: (Exception) -> Unit,
    ) {
        if (isRecording.get()) {
            onError(IllegalStateException("Ya hay una grabación dual activa."))
            return
        }

        val candidates = queryCandidatePairs(context)
        if (candidates.isEmpty()) {
            onError(IllegalStateException("Este dispositivo no expone cámara trasera y frontal."))
            return
        }
        val (rearCameraId, frontCameraId) = candidates.first()
        val declared = queryConcurrentSupport().supported
        Log.i(TAG, "Attempting dual Camera2 open rear=$rearCameraId front=$frontCameraId (declaredConcurrent=$declared)")

        val rearSize = pickSupportedVideoSize(rearCameraId, preset)
        val frontSize = pickSupportedVideoSize(frontCameraId, preset)
        val rearOrientation = getOrientationHint(rearCameraId, isFront = false)
        val frontOrientation = getOrientationHint(frontCameraId, isFront = true)
        Log.i(TAG, "Dual sizes: rear=${rearSize.width}x${rearSize.height}@${rearOrientation}°, front=${frontSize.width}x${frontSize.height}@${frontOrientation}°, audio=$includeAudioOnRear")

        val info = DualRecordingInfo(
            rearSize = rearSize,
            frontSize = frontSize,
            rearHasAudio = includeAudioOnRear,
            frontHasAudio = false,
        )

        val failedOnce = AtomicBoolean(false)
        val fail: (Exception) -> Unit = { ex ->
            if (failedOnce.compareAndSet(false, true)) {
                isRecording.set(false)
                cleanupResources()
                onError(ex)
            }
        }

        try {
            rearRecorder = createMediaRecorder(rearSize, preset.videoBitrate, rearOutput, includeAudioOnRear, rearOrientation)
            frontRecorder = createMediaRecorder(frontSize, (preset.videoBitrate * 0.85f).toInt().coerceAtLeast(500_000), frontOutput, false, frontOrientation)

            rearSurface = rearRecorder?.surface
            frontSurface = frontRecorder?.surface
            if (rearSurface == null || frontSurface == null) {
                fail(IllegalStateException("No se pudieron crear las superficies de grabación."))
                return
            }

            isRecording.set(true)
            val opened = AtomicInteger(0)
            val onOpenedBoth = {
                if (opened.incrementAndGet() == 2 && !failedOnce.get()) {
                    createCaptureSessions(info, onReady, fail)
                }
            }

            openCamera(rearCameraId, { device ->
                rearCamera = device
                onOpenedBoth()
            }, fail)

            openCamera(frontCameraId, { device ->
                frontCamera = device
                onOpenedBoth()
            }, fail)
        } catch (e: Exception) {
            fail(e)
        }
    }

    fun stopDualRecording(onComplete: () -> Unit) {
        if (!isRecording.compareAndSet(true, false)) {
            cleanupResources()
            onComplete()
            return
        }
        try {
            try { rearSession?.stopRepeating() } catch (_: Exception) {}
            try { frontSession?.stopRepeating() } catch (_: Exception) {}
            try { rearSession?.abortCaptures() } catch (_: Exception) {}
            try { frontSession?.abortCaptures() } catch (_: Exception) {}
            try { rearRecorder?.stop() } catch (e: Exception) { Log.e(TAG, "rearRecorder.stop failed", e) }
            try { frontRecorder?.stop() } catch (e: Exception) { Log.e(TAG, "frontRecorder.stop failed", e) }
        } finally {
            cleanupResources()
            onComplete()
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        stopDualRecording {
            runCatching { cameraThread.quitSafely() }
        }
    }

    private fun pickSupportedVideoSize(cameraId: String, preset: VideoQualityPreset): Size {
        return try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
            if (sizes.isEmpty()) return Size(640, 480)
            // Concurrent camera pairs on most Android phones reliably allow up to 1280x720 (or 1920x1080 on flagships)
            val targetW = preset.width.coerceAtMost(1280)
            val targetH = preset.height.coerceAtMost(720)
            val targetPixels = targetW * targetH
            val exact = sizes.firstOrNull { it.width == targetW && it.height == targetH }
            if (exact != null) return exact
            sizes.filter { it.width * it.height <= targetPixels && it.width >= 320 && it.height >= 240 }
                .maxByOrNull { it.width * it.height }
                ?: sizes.minByOrNull { kotlin.math.abs(it.width * it.height - targetPixels) }
                ?: Size(640, 480)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query video sizes for $cameraId", e)
            Size(640, 480)
        }
    }

    private fun getOrientationHint(cameraId: String, isFront: Boolean): Int {
        return try {
            val chars = cameraManager.getCameraCharacteristics(cameraId)
            val sensor = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: if (isFront) 270 else 90
            sensor % 360
        } catch (_: Exception) {
            if (isFront) 270 else 90
        }
    }

    private fun createMediaRecorder(
        size: Size,
        videoBitrate: Int,
        outputFile: File,
        withAudio: Boolean,
        orientationHint: Int,
    ): MediaRecorder {
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return recorder.apply {
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            if (withAudio) {
                setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            if (withAudio) {
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(44_100)
            }
            setVideoSize(size.width, size.height)
            setVideoEncodingBitRate(videoBitrate)
            setVideoFrameRate(30)
            setOrientationHint(orientationHint)
            setMaxDuration(0) // Continuous individual recording until user taps STOP
            setOutputFile(outputFile.absolutePath)
            setOnErrorListener { _, what, extra ->
                Log.e(TAG, "MediaRecorder error what=$what extra=$extra file=${outputFile.name}")
            }
            prepare()
        }
    }

    private fun getCameraId(facing: Int): String? {
        return try {
            cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == facing
            }
        } catch (_: Exception) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private fun openCamera(
        cameraId: String,
        onOpened: (CameraDevice) -> Unit,
        onError: (Exception) -> Unit,
    ) {
        val acquired = openLock.tryAcquire(OPEN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        if (!acquired) {
            onError(IllegalStateException("Tiempo agotado abriendo cámara $cameraId."))
            return
        }
        try {
            cameraManager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    openLock.release()
                    onOpened(camera)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    openLock.release()
                    camera.close()
                    onError(IllegalStateException("Cámara $cameraId desconectada."))
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    openLock.release()
                    camera.close()
                    onError(IllegalStateException("Error de cámara $cameraId (código $error)."))
                }
            }, cameraHandler)
        } catch (e: Exception) {
            openLock.release()
            onError(e)
        }
    }

    @Suppress("DEPRECATION")
    private fun createCaptureSessions(
        info: DualRecordingInfo,
        onReady: (DualRecordingInfo) -> Unit,
        onError: (Exception) -> Unit,
    ) {
        val sessionsCreated = AtomicInteger(0)
        val onSessionReady = {
            if (sessionsCreated.incrementAndGet() == 2) {
                try {
                    rearRecorder?.start()
                    frontRecorder?.start()
                    Log.i(TAG, "Dual continuous recording started (rear=${info.rearHasAudio}, front=video only)")
                    onReady(info)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start MediaRecorders", e)
                    onError(e)
                }
            }
        }

        val rCam = rearCamera
        val fCam = frontCamera
        val rSurf = rearSurface
        val fSurf = frontSurface
        if (rCam == null || fCam == null || rSurf == null || fSurf == null) {
            onError(IllegalStateException("Cámaras o superficies nulas al crear sesiones."))
            return
        }

        val rearReq = rCam.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            addTarget(rSurf)
            set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }
        rCam.createCaptureSession(
            listOf(rSurf),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    rearSession = session
                    try {
                        session.setRepeatingRequest(rearReq.build(), null, cameraHandler)
                        onSessionReady()
                    } catch (e: Exception) {
                        onError(e)
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onError(IllegalStateException("Falló la configuración de la cámara trasera (rear)."))
                }
            },
            cameraHandler,
        )

        val frontReq = fCam.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
            addTarget(fSurf)
            set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }
        fCam.createCaptureSession(
            listOf(fSurf),
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    frontSession = session
                    try {
                        session.setRepeatingRequest(frontReq.build(), null, cameraHandler)
                        onSessionReady()
                    } catch (e: Exception) {
                        onError(e)
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    onError(IllegalStateException("Falló la configuración de la cámara frontal (front)."))
                }
            },
            cameraHandler,
        )
    }

    private fun cleanupResources() {
        runCatching { rearSession?.close() }
        runCatching { frontSession?.close() }
        rearSession = null
        frontSession = null

        runCatching { rearCamera?.close() }
        runCatching { frontCamera?.close() }
        rearCamera = null
        frontCamera = null

        runCatching { rearRecorder?.release() }
        runCatching { frontRecorder?.release() }
        rearRecorder = null
        frontRecorder = null

        runCatching { rearSurface?.release() }
        runCatching { frontSurface?.release() }
        rearSurface = null
        frontSurface = null
    }
}
