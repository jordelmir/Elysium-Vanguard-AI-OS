package com.elysium.vanguard.xr.renderer

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import com.elysium.depth.DepthStereoRenderer
import com.elysium.vanguard.xr.core.XrCinemaAspectMode
import com.elysium.vanguard.xr.core.XrCinemaEnvironment
import com.elysium.vanguard.xr.core.XrCinemaScreenSize
import com.elysium.vanguard.xr.core.XrError
import com.elysium.vanguard.xr.core.XrErrorCode
import com.elysium.vanguard.xr.core.XrGiantScreenConfig
import com.elysium.vanguard.xr.core.XrImaxConfig
import com.elysium.vanguard.xr.core.XrInputStereoLayout
import com.elysium.vanguard.xr.core.XrOpticalProfile
import com.elysium.vanguard.xr.core.XrOutputMode
import com.elysium.vanguard.xr.core.XrPerformanceProfile
import com.elysium.vanguard.xr.core.XrYtVrConfig
import com.elysium.vanguard.xr.stereo.XrFrameStats
import com.elysium.vanguard.xr.stereo.XrFrameTimingBuffer
import com.elysium.vanguard.xr.stereo.XrGiantScreenMath
import com.elysium.vanguard.xr.stereo.XrShaders
import com.elysium.vanguard.xr.stereo.XrStereoMath
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class XrRenderParams(
    val inputLayout: XrInputStereoLayout = XrInputStereoLayout.MONO_2D,
    val outputMode: XrOutputMode = XrOutputMode.SBS_DUAL_EYE,
    val aspectMode: XrCinemaAspectMode = XrCinemaAspectMode.FIT,
    val environment: XrCinemaEnvironment = XrCinemaEnvironment.DEEP_SPACE,
    val screenSize: XrCinemaScreenSize = XrCinemaScreenSize.GIANT_300,
    val virtualDistanceMeters: Float = XrCinemaScreenSize.GIANT_300.defaultDistanceMeters,
    val opticalProfile: XrOpticalProfile = XrOpticalProfile.SAFE_SHINECON,
    val ytVrConfig: XrYtVrConfig = XrYtVrConfig(),
    val imaxConfig: XrImaxConfig = XrImaxConfig(),
    val giantScreenConfig: XrGiantScreenConfig = XrGiantScreenConfig(),
    val performanceProfile: XrPerformanceProfile = XrPerformanceProfile.BALANCED,
    val targetRefreshHz: Float = 60f,
    val headTracking3Dof: Boolean = false,
    val playbackSpeed: Float = 1.0f,
)

data class XrPlaybackSnapshot(
    val isPrepared: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
    val thermalFallbackActive: Boolean = false,
    val aiDepthActive: Boolean = false,
    val aiDepthInferenceMs: Long = 0L,
    val aiDepthFrames: Long = 0L,
    val aiDepthSceneCuts: Int = 0,
)

/**
 * Hardware-decoded local video renderer using MediaPlayer -> SurfaceTexture -> OpenGL ES 2.0.
 * Supports:
 * - Standard 2D, Half/Full SBS, Half/Full Top-Bottom
 * - Heuristic 2.5D GPU depth OR on-device AI ZipDepth (LiteRT 1.4.2, MIT model)
 * - YouTube VR rounded superellipse lens aperture mode
 * - 120" / 200" / 300" virtual cinema screen sizing with angular FOV math
 * - Built-in Shinecon optical calibration grid, 3DoF head-pan, playback speed & thermal guard
 */
class VanguardXrGlView(
    context: Context,
    private val onPlaybackStateChanged: (XrPlaybackSnapshot) -> Unit = {},
    private val onError: (XrError) -> Unit = {},
    private val onGpuReady: (renderer: String, version: String) -> Unit = { _, _ -> },
) : GLSurfaceView(context), SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private var sensorRegistered = false
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var baselineYaw = Float.NaN
    private var baselinePitch = Float.NaN
    private var smoothedPanX = 0f
    private var smoothedPanY = 0f

    private val renderer = XrVideoRenderer(
        context = appContext,
        onPlaybackStateChanged = onPlaybackStateChanged,
        onError = onError,
        onGpuReady = onGpuReady,
    )

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = false
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun updateRenderParams(params: XrRenderParams) {
        renderer.updateParams(params)
        updateSensorSubscription(params.headTracking3Dof)
    }

    fun recenterHeadTracking() {
        baselineYaw = Float.NaN
        baselinePitch = Float.NaN
        smoothedPanX = 0f
        smoothedPanY = 0f
        renderer.setHeadPan(0f, 0f)
    }

    fun loadVideo(uri: Uri, autoPlay: Boolean = true) = renderer.loadVideo(uri, autoPlay)
    fun togglePlayPause() = renderer.togglePlayPause()
    fun pausePlayback() = renderer.pausePlayback()
    fun seekTo(positionMs: Long) = renderer.seekTo(positionMs)
    fun setLooping(loop: Boolean) = renderer.setLooping(loop)
    fun getFrameStats(): XrFrameStats = renderer.getFrameStats()
    fun getTotalFrames(): Long = renderer.getTotalFrames()
    fun getGpuRenderer(): String = renderer.gpuRenderer
    fun getGlVersion(): String = renderer.glVersion
    fun getPlaybackSnapshot(): XrPlaybackSnapshot = renderer.getPlaybackSnapshot()

    fun release() {
        updateSensorSubscription(false)
        renderer.releasePlayer()
        queueEvent { renderer.releaseGlResources() }
    }

    override fun onPause() {
        updateSensorSubscription(false)
        renderer.pausePlayback()
        super.onPause()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientationAngles)
        val yaw = orientationAngles[0]
        val pitch = orientationAngles[1]
        if (baselineYaw.isNaN() || baselinePitch.isNaN()) {
            baselineYaw = yaw
            baselinePitch = pitch
        }
        val dYaw = normalizeAngle(yaw - baselineYaw)
        val dPitch = normalizeAngle(pitch - baselinePitch)
        val targetX = (dYaw * 0.45f).coerceIn(-0.42f, 0.42f)
        val targetY = (dPitch * 0.35f).coerceIn(-0.28f, 0.28f)
        // Low-pass filter + deadzone eliminates hand/head micro-tremor in 3DoF mode.
        val alpha = 0.10f
        val nextX = smoothedPanX + (targetX - smoothedPanX) * alpha
        val nextY = smoothedPanY + (targetY - smoothedPanY) * alpha
        if (kotlin.math.abs(nextX - smoothedPanX) > 0.0012f || kotlin.math.abs(nextY - smoothedPanY) > 0.0012f) {
            smoothedPanX = nextX
            smoothedPanY = nextY
            renderer.setHeadPan(smoothedPanX, smoothedPanY)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun updateSensorSubscription(enable: Boolean) {
        if (enable && !sensorRegistered && rotationSensor != null) {
            baselineYaw = Float.NaN
            baselinePitch = Float.NaN
            sensorRegistered = sensorManager.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME)
        } else if (!enable && sensorRegistered) {
            sensorManager.unregisterListener(this)
            sensorRegistered = false
            renderer.setHeadPan(0f, 0f)
        }
    }

    private fun normalizeAngle(angle: Float): Float {
        var a = angle
        while (a > Math.PI) a -= (2.0 * Math.PI).toFloat()
        while (a < -Math.PI) a += (2.0 * Math.PI).toFloat()
        return a
    }
}

private class XrVideoRenderer(
    private val context: Context,
    private val onPlaybackStateChanged: (XrPlaybackSnapshot) -> Unit,
    private val onError: (XrError) -> Unit,
    private val onGpuReady: (String, String) -> Unit,
) : GLSurfaceView.Renderer, SurfaceTexture.OnFrameAvailableListener {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val frameAvailable = AtomicBoolean(false)
    private val timingBuffer = XrFrameTimingBuffer(120)

    @Volatile private var renderParams = XrRenderParams()
    @Volatile private var pendingUri: Uri? = null
    @Volatile private var pendingAutoPlay: Boolean = true
    @Volatile private var looping: Boolean = true
    @Volatile private var isPrepared: Boolean = false
    @Volatile private var videoWidth: Int = 1280
    @Volatile private var videoHeight: Int = 720
    @Volatile private var headPanX: Float = 0f
    @Volatile private var headPanY: Float = 0f
    @Volatile private var thermalFallbackActive: Boolean = false
    @Volatile private var lastThermalCheckMs: Long = 0L
    @Volatile private var lastAppliedSpeed: Float = 1.0f
    @Volatile var gpuRenderer: String = ""
        private set
    @Volatile var glVersion: String = ""
        private set

    private var surfaceWidth: Int = 1
    private var surfaceHeight: Int = 1

    private var programId: Int = 0
    private var textureId: Int = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var mediaPlayer: MediaPlayer? = null
    private var depthEngine: DepthStereoRenderer? = null

    private val texMatrix = FloatArray(16)

    // Uniform/attribute handles
    private var aPosition = -1
    private var aTexCoord = -1
    private var uVideoTex = -1
    private var uDepthTex = -1
    private var uDepthAvailable = -1
    private var uTexMatrix = -1
    private var uEyeUvMin = -1
    private var uEyeUvMax = -1
    private var uQuadScale = -1
    private var uCropScale = -1
    private var uTexelSize = -1
    private var uEyeSign = -1
    private var uEyeAspect = -1
    private var uStereoMode = -1
    private var uOutputMode = -1
    private var uHeadPan = -1
    private var uDistortionK1 = -1
    private var uDistortionK2 = -1
    private var uChromaticAberration = -1
    private var uIpdShift = -1
    private var uVerticalOffset = -1
    private var uEyeScale = -1
    private var uVignette = -1
    private var uSharpen = -1
    private var uDepthIntensity = -1
    private var uStereoSeparation = -1
    private var uConvergenceNudge = -1
    private var uDepthContrast = -1
    private var uEdgePop = -1
    private var uYtLensFill = -1
    private var uYtCornerRoundness = -1
    private var uYtVignette = -1
    private var uYtInwardOffset = -1
    private var uImaxTheme = -1
    private var uImaxCurvature = -1
    private var uImaxDistanceScale = -1
    private var uImaxTilt = -1
    private var uImaxAmbilight = -1
    private var uGiantScale = -1
    private var uGiantCurvature = -1
    private var uGiantCenterSharp = -1
    private var uGiantClarity = -1
    private var uGiantDibr = -1
    private var uGiantMaxParallax = -1
    private var uGiantPopOut = -1
    private var uGiantGuide = -1

    private val quadVertices: FloatBuffer = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(QUAD_COORDS); position(0) }

    private val quadTexCoords: FloatBuffer = ByteBuffer.allocateDirect(TEX_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply { put(TEX_COORDS); position(0) }

    init {
        Matrix.setIdentityM(texMatrix, 0)
    }

    fun updateParams(params: XrRenderParams) {
        val safeSpeed = params.playbackSpeed.coerceIn(0.5f, 2.0f)
        renderParams = params.copy(
            opticalProfile = XrStereoMath.sanitizeProfile(params.opticalProfile),
            playbackSpeed = safeSpeed,
            virtualDistanceMeters = params.virtualDistanceMeters.coerceIn(
                XrStereoMath.MIN_VIRTUAL_DISTANCE_M,
                XrStereoMath.MAX_VIRTUAL_DISTANCE_M,
            ),
        )
        if (kotlin.math.abs(safeSpeed - lastAppliedSpeed) > 0.01f) {
            lastAppliedSpeed = safeSpeed
            mainHandler.post { applySpeed(safeSpeed) }
        }
    }

    fun setHeadPan(x: Float, y: Float) {
        headPanX = x
        headPanY = y
    }

    fun loadVideo(uri: Uri, autoPlay: Boolean) {
        pendingUri = uri
        pendingAutoPlay = autoPlay
        mainHandler.post {
            val surface = videoSurface ?: return@post
            prepareMediaPlayer(uri, surface, autoPlay)
        }
    }

    fun togglePlayPause() {
        mainHandler.post {
            val player = mediaPlayer ?: return@post
            if (!isPrepared) return@post
            runCatching {
                if (player.isPlaying) player.pause() else player.start()
                emitPlaybackState()
            }
        }
    }

    fun pausePlayback() {
        mainHandler.post {
            val player = mediaPlayer ?: return@post
            if (isPrepared) {
                runCatching {
                    if (player.isPlaying) player.pause()
                    emitPlaybackState()
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        mainHandler.post {
            val player = mediaPlayer ?: return@post
            if (isPrepared) {
                runCatching {
                    player.seekTo(positionMs.coerceIn(0L, player.duration.toLong().coerceAtLeast(0L)).toInt())
                    emitPlaybackState()
                }
            }
        }
    }

    fun setLooping(loop: Boolean) {
        looping = loop
        mainHandler.post { runCatching { mediaPlayer?.isLooping = loop } }
    }

    fun getFrameStats(): XrFrameStats = timingBuffer.snapshot()
    fun getTotalFrames(): Long = timingBuffer.totalFramesPresented()

    fun getPlaybackSnapshot(): XrPlaybackSnapshot {
        val de = depthEngine
        val player = mediaPlayer
        return if (player != null && isPrepared) {
            runCatching {
                XrPlaybackSnapshot(
                    isPrepared = true,
                    isPlaying = player.isPlaying,
                    positionMs = player.currentPosition.toLong(),
                    durationMs = player.duration.toLong().coerceAtLeast(0L),
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    thermalFallbackActive = thermalFallbackActive,
                    aiDepthActive = de?.isDepthReady == true,
                    aiDepthInferenceMs = de?.lastInferenceMs ?: 0L,
                    aiDepthFrames = de?.completedFrames ?: 0L,
                    aiDepthSceneCuts = de?.sceneCutCount ?: 0,
                )
            }.getOrDefault(XrPlaybackSnapshot(thermalFallbackActive = thermalFallbackActive))
        } else {
            XrPlaybackSnapshot(thermalFallbackActive = thermalFallbackActive)
        }
    }

    fun releasePlayer() {
        mainHandler.post {
            isPrepared = false
            runCatching {
                mediaPlayer?.reset()
                mediaPlayer?.release()
            }
            mediaPlayer = null
            emitPlaybackState()
        }
    }

    fun releaseGlResources() {
        runCatching {
            depthEngine?.releaseGl()
            depthEngine?.release()
            depthEngine = null
            videoSurface?.release()
            videoSurface = null
            surfaceTexture?.setOnFrameAvailableListener(null)
            surfaceTexture?.release()
            surfaceTexture = null
            if (textureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
                textureId = 0
            }
            if (programId != 0) {
                GLES20.glDeleteProgram(programId)
                programId = 0
            }
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        gpuRenderer = GLES20.glGetString(GLES20.GL_RENDERER).orEmpty()
        glVersion = GLES20.glGetString(GLES20.GL_VERSION).orEmpty()
        mainHandler.post { onGpuReady(gpuRenderer, glVersion) }

        GLES20.glClearColor(0.0f, 0.0f, 0.0f, 1.0f)
        timingBuffer.reset()

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, XrShaders.VERTEX_SHADER)
        if (vs == 0) return
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, XrShaders.FRAGMENT_SHADER)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return
        }

        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)

        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            emitError(XrErrorCode.GL_PROGRAM_LINK_FAILED, "Error al enlazar shader XR: $log")
            return
        }
        programId = program
        bindLocations(program)

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        val st = SurfaceTexture(textureId)
        st.setOnFrameAvailableListener(this)
        surfaceTexture = st
        val surface = Surface(st)
        videoSurface = surface

        val uriToLoad = pendingUri
        if (uriToLoad != null) {
            mainHandler.post { prepareMediaPlayer(uriToLoad, surface, pendingAutoPlay) }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
    }

    override fun onFrameAvailable(surfaceTexture: SurfaceTexture?) {
        frameAvailable.set(true)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastThermalCheckMs > 3000L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            lastThermalCheckMs = nowMs
            thermalFallbackActive = powerManager.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        }

        val params = renderParams
        timingBuffer.recordFrame(System.nanoTime(), params.targetRefreshHz)

        val st = surfaceTexture
        if (st != null && frameAvailable.compareAndSet(true, false)) {
            runCatching {
                st.updateTexImage()
                st.getTransformMatrix(texMatrix)
            }
        }

        val isCalibration = params.outputMode == XrOutputMode.CALIBRATION_GRID
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (programId == 0 || (!isCalibration && (textureId == 0 || !isPrepared))) return

        // Lazily spin up on-device ZipDepth LiteRT engine only when AI depth is selected.
        val wantsAiDepth = params.inputLayout == XrInputStereoLayout.AI_ZIPDEPTH && !isCalibration && !thermalFallbackActive
        if (wantsAiDepth) {
            val engine = depthEngine ?: DepthStereoRenderer(context).also {
                it.initializeGl()
                depthEngine = it
            }
            if (!engine.isFailed) {
                engine.onFrame(textureId, texMatrix)
            }
        }

        val aiDepthReady = wantsAiDepth && depthEngine?.isDepthReady == true

        GLES20.glUseProgram(programId)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(uVideoTex, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        val depthTexId = depthEngine?.depthTexture ?: 0
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (aiDepthReady && depthTexId != 0) depthTexId else 0)
        GLES20.glUniform1i(uDepthTex, 1)
        GLES20.glUniform1i(uDepthAvailable, if (aiDepthReady) 1 else 0)

        GLES20.glUniformMatrix4fv(uTexMatrix, 1, false, texMatrix, 0)

        val profile = params.opticalProfile
        val ytCfg = params.ytVrConfig
        val imaxCfg = params.imaxConfig
        val giantCfg = XrGiantScreenMath.sanitizeConfig(params.giantScreenConfig)
        val eco = params.performanceProfile == XrPerformanceProfile.ECO || thermalFallbackActive
        val imaxEffectiveDist = XrStereoMath.computeImaxEffectiveDistance(
            baseDistanceM = params.virtualDistanceMeters,
            rowMultiplier = imaxCfg.seatingRow.distanceMultiplier,
        )
        val cinemaScale = XrStereoMath.computeCinemaScaleFactor(
            diagonalInches = imaxCfg.screenSize.diagonalInches,
            distanceMeters = imaxEffectiveDist,
        )
        // Monumental giant screen defaults slightly larger inside the 3D auditorium so 300" feels truly huge
        val combinedDistanceScale = (profile.screenDistanceScale * cinemaScale * 0.90f)
            .coerceIn(XrStereoMath.MIN_DISTANCE_SCALE, 1.18f)

        GLES20.glUniform1f(uDistortionK1, if (eco && !isCalibration) 0f else profile.lensDistortionK1)
        GLES20.glUniform1f(uDistortionK2, if (eco && !isCalibration) 0f else profile.lensDistortionK2)
        GLES20.glUniform1f(uChromaticAberration, if (eco) 0f else profile.chromaticAberration)
        GLES20.glUniform1f(uIpdShift, profile.ipdShift)
        GLES20.glUniform1f(uVerticalOffset, profile.verticalOffset)
        GLES20.glUniform1f(uEyeScale, profile.eyeScale)
        GLES20.glUniform1f(uVignette, profile.vignetteStrength)
        GLES20.glUniform1f(uSharpen, if (eco) 0f else profile.sharpenStrength)
        GLES20.glUniform1f(uDepthIntensity, profile.depthIntensity)
        GLES20.glUniform1f(uStereoSeparation, profile.stereoSeparation)
        GLES20.glUniform1f(uConvergenceNudge, profile.convergenceNudge)
        GLES20.glUniform1f(uDepthContrast, profile.depthContrast)
        GLES20.glUniform1f(uEdgePop, if (eco) 0f else profile.edgePop)

        // Independent YT VR optical mode uniforms
        GLES20.glUniform1f(uYtLensFill, XrStereoMath.sanitizeYtVrLensFill(ytCfg.lensFill))
        GLES20.glUniform1f(uYtCornerRoundness, XrStereoMath.sanitizeYtVrCorner(ytCfg.cornerRoundness))
        GLES20.glUniform1f(uYtVignette, ytCfg.vignetteStrength.coerceIn(0f, 0.6f))
        GLES20.glUniform1f(uYtInwardOffset, ytCfg.inwardOffset.coerceIn(0f, 0.14f))

        // Independent IMAX 300" procedural auditorium uniforms
        GLES20.glUniform1i(uImaxTheme, imaxCfg.theme.shaderId)
        GLES20.glUniform1f(uImaxCurvature, if (eco && !isCalibration) 0f else XrStereoMath.sanitizeImaxCurvature(imaxCfg.curvature))
        GLES20.glUniform1f(uImaxDistanceScale, combinedDistanceScale)
        GLES20.glUniform1f(uImaxTilt, imaxCfg.seatingRow.verticalTilt)
        GLES20.glUniform1f(uImaxAmbilight, if (eco) 0f else imaxCfg.ambilightBounce.coerceIn(0f, 1f))

        // Independent Vanguard Giant Screen (Ultra-Detail Aspect-Locked Optical Cinema + CyPort DIBR 3D) uniforms
        val targetDiagFov = XrGiantScreenMath.effectiveTargetDiagonalFovDeg(giantCfg)
        val giantScale = XrGiantScreenMath.computeAspectLockedGiantScale(targetDiagFov)
        val eyeAspectForGiant = XrStereoMath.effectiveEyeAspect(videoWidth, videoHeight, params.inputLayout)
        val giantAspect = params.aspectMode.targetRatio ?: eyeAspectForGiant
        val giantGeom = XrGiantScreenMath.computeVirtualScreenGeometry(
            diagonalFovDeg = targetDiagFov,
            distanceMeters = giantCfg.virtualDistanceMeters,
            aspectRatio = giantAspect,
        )
        // Combine user's depth preset intensity with the angular-FOV comfort budget (<= maxDisparityArcmin)
        val budgetCapUv = XrGiantScreenMath.computeSafeMaxParallaxUv(
            screenHorizontalFovDeg = giantGeom.horizontalFovDeg,
            maxDisparityArcmin = giantCfg.maxDisparityArcmin,
            eyeUvSpanX = 1.0f,
        )
        // Scale to balanced zero-mean screen-plane half-disparity (<= 0.018 => ±18px per eye on 1080p)
        // so foreground pops OUT and background recedes DEEP without painful constant offset.
        val presetGain = (profile.depthIntensity / 0.022f).coerceIn(0.45f, 1.35f)
        val safeMaxParallax = (budgetCapUv * 0.52f * presetGain).coerceIn(0.005f, 0.018f)

        GLES20.glUniform1f(uGiantScale, giantScale)
        GLES20.glUniform1f(uGiantCurvature, if (eco) 0f else giantCfg.screenCurvature)
        GLES20.glUniform1f(uGiantCenterSharp, if (eco) 0f else giantCfg.centralSharpnessBoost)
        GLES20.glUniform1f(uGiantClarity, if (eco) 0f else giantCfg.detailClarity)
        GLES20.glUniform1i(uGiantDibr, if (giantCfg.dibrPrecision && !eco) 1 else 0)
        GLES20.glUniform1f(uGiantMaxParallax, safeMaxParallax)
        GLES20.glUniform1f(uGiantPopOut, giantCfg.popOutBalance)
        GLES20.glUniform1i(uGiantGuide, if (giantCfg.showOpticalGuide) 1 else 0)
        GLES20.glUniform2f(uHeadPan, headPanX, headPanY)
        GLES20.glUniform2f(
            uTexelSize,
            1f / videoWidth.coerceAtLeast(1),
            1f / videoHeight.coerceAtLeast(1),
        )

        val stereoMode = when (params.inputLayout) {
            XrInputStereoLayout.RECONSTRUCTED_2_5D -> 1
            XrInputStereoLayout.AI_ZIPDEPTH -> 2
            else -> 0
        }
        GLES20.glUniform1i(uStereoMode, stereoMode)

        val outputCode = when (params.outputMode) {
            XrOutputMode.FLAT_CINEMA -> 0
            XrOutputMode.SBS_DUAL_EYE -> 1
            XrOutputMode.DEPTH_MAP_DEBUG -> 2
            XrOutputMode.CALIBRATION_GRID -> 3
            XrOutputMode.YOUTUBE_VR_APERTURE -> 4
            XrOutputMode.GIANT_SCREEN -> 5
        }
        GLES20.glUniform1i(uOutputMode, outputCode)

        val eyeAspect = XrStereoMath.effectiveEyeAspect(videoWidth, videoHeight, params.inputLayout)
        val (cropX, cropY) = XrStereoMath.computeSourceCropScale(eyeAspect, params.aspectMode)
        GLES20.glUniform2f(uCropScale, cropX, cropY)

        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glVertexAttribPointer(aPosition, 2, GLES20.GL_FLOAT, false, 0, quadVertices)
        GLES20.glEnableVertexAttribArray(aTexCoord)
        GLES20.glVertexAttribPointer(aTexCoord, 2, GLES20.GL_FLOAT, false, 0, quadTexCoords)

        if (params.outputMode.isDualEye) {
            val halfW = (surfaceWidth / 2).coerceAtLeast(1)
            val liveEyeAspect = halfW.toFloat() / surfaceHeight.coerceAtLeast(1).toFloat()
            GLES20.glUniform1f(uEyeAspect, liveEyeAspect)
            val (sx, sy) = XrStereoMath.computeQuadScale(eyeAspect, halfW, surfaceHeight, params.aspectMode)
            GLES20.glUniform2f(uQuadScale, sx, sy)

            GLES20.glViewport(0, 0, halfW, surfaceHeight)
            val leftUv = XrStereoMath.eyeSourceRect(params.inputLayout, 0, profile.swapEyes)
            GLES20.glUniform2f(uEyeUvMin, leftUv.uMin, leftUv.vMin)
            GLES20.glUniform2f(uEyeUvMax, leftUv.uMax, leftUv.vMax)
            GLES20.glUniform1f(uEyeSign, -1.0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            GLES20.glViewport(halfW, 0, (surfaceWidth - halfW).coerceAtLeast(1), surfaceHeight)
            val rightUv = XrStereoMath.eyeSourceRect(params.inputLayout, 1, profile.swapEyes)
            GLES20.glUniform2f(uEyeUvMin, rightUv.uMin, rightUv.vMin)
            GLES20.glUniform2f(uEyeUvMax, rightUv.uMax, rightUv.vMax)
            GLES20.glUniform1f(uEyeSign, 1.0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } else {
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
            GLES20.glUniform1f(uEyeAspect, surfaceWidth.toFloat() / surfaceHeight.coerceAtLeast(1).toFloat())
            val (sx, sy) = XrStereoMath.computeQuadScale(eyeAspect, surfaceWidth, surfaceHeight, params.aspectMode)
            GLES20.glUniform2f(uQuadScale, sx, sy)
            val monoUv = XrStereoMath.eyeSourceRect(params.inputLayout, 0, profile.swapEyes)
            GLES20.glUniform2f(uEyeUvMin, monoUv.uMin, monoUv.vMin)
            GLES20.glUniform2f(uEyeUvMax, monoUv.uMax, monoUv.vMax)
            GLES20.glUniform1f(uEyeSign, 0.0f)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        GLES20.glDisableVertexAttribArray(aPosition)
        GLES20.glDisableVertexAttribArray(aTexCoord)
    }

    private fun applySpeed(speed: Float) {
        val player = mediaPlayer ?: return
        if (!isPrepared) return
        runCatching {
            val wasPlaying = player.isPlaying
            player.playbackParams = PlaybackParams().setSpeed(speed)
            if (!wasPlaying) player.pause()
        }
    }

    private fun prepareMediaPlayer(uri: Uri, surface: Surface, autoPlay: Boolean) {
        isPrepared = false
        runCatching {
            mediaPlayer?.reset()
            mediaPlayer?.release()
        }
        val player = MediaPlayer()
        mediaPlayer = player
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            player.setDataSource(context, uri)
            player.setSurface(surface)
            player.isLooping = looping
            player.setOnVideoSizeChangedListener { _, width, height ->
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                    emitPlaybackState()
                }
            }
            player.setOnPreparedListener { mp ->
                isPrepared = true
                if (mp.videoWidth > 0) videoWidth = mp.videoWidth
                if (mp.videoHeight > 0) videoHeight = mp.videoHeight
                if (kotlin.math.abs(renderParams.playbackSpeed - 1.0f) > 0.01f) {
                    applySpeed(renderParams.playbackSpeed)
                }
                if (autoPlay) mp.start()
                emitPlaybackState()
            }
            player.setOnCompletionListener { emitPlaybackState() }
            player.setOnErrorListener { _, what, extra ->
                isPrepared = false
                emitError(
                    XrErrorCode.MEDIA_DECODER_ERROR,
                    "Error de decodificación MediaPlayer (what=$what, extra=$extra).",
                )
                emitPlaybackState()
                true
            }
            player.prepareAsync()
        } catch (se: SecurityException) {
            emitError(XrErrorCode.MEDIA_PERMISSION_REVOKED, "Permiso revocado para el archivo local: ${se.message}")
        } catch (ex: Exception) {
            emitError(XrErrorCode.MEDIA_OPEN_FAILED, "No se pudo abrir el video local: ${ex.message}")
        }
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compiled = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
        if (compiled[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            emitError(XrErrorCode.GL_SHADER_COMPILE_FAILED, "Error compilando shader GLSL: $log")
            return 0
        }
        return shader
    }

    private fun bindLocations(program: Int) {
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aTexCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
        uVideoTex = GLES20.glGetUniformLocation(program, "uVideoTex")
        uDepthTex = GLES20.glGetUniformLocation(program, "uDepthTex")
        uDepthAvailable = GLES20.glGetUniformLocation(program, "uDepthAvailable")
        uTexMatrix = GLES20.glGetUniformLocation(program, "uTexMatrix")
        uEyeUvMin = GLES20.glGetUniformLocation(program, "uEyeUvMin")
        uEyeUvMax = GLES20.glGetUniformLocation(program, "uEyeUvMax")
        uQuadScale = GLES20.glGetUniformLocation(program, "uQuadScale")
        uCropScale = GLES20.glGetUniformLocation(program, "uCropScale")
        uTexelSize = GLES20.glGetUniformLocation(program, "uTexelSize")
        uEyeSign = GLES20.glGetUniformLocation(program, "uEyeSign")
        uEyeAspect = GLES20.glGetUniformLocation(program, "uEyeAspect")
        uStereoMode = GLES20.glGetUniformLocation(program, "uStereoMode")
        uOutputMode = GLES20.glGetUniformLocation(program, "uOutputMode")
        uHeadPan = GLES20.glGetUniformLocation(program, "uHeadPan")
        uDistortionK1 = GLES20.glGetUniformLocation(program, "uDistortionK1")
        uDistortionK2 = GLES20.glGetUniformLocation(program, "uDistortionK2")
        uChromaticAberration = GLES20.glGetUniformLocation(program, "uChromaticAberration")
        uIpdShift = GLES20.glGetUniformLocation(program, "uIpdShift")
        uVerticalOffset = GLES20.glGetUniformLocation(program, "uVerticalOffset")
        uEyeScale = GLES20.glGetUniformLocation(program, "uEyeScale")
        uVignette = GLES20.glGetUniformLocation(program, "uVignette")
        uSharpen = GLES20.glGetUniformLocation(program, "uSharpen")
        uDepthIntensity = GLES20.glGetUniformLocation(program, "uDepthIntensity")
        uStereoSeparation = GLES20.glGetUniformLocation(program, "uStereoSeparation")
        uConvergenceNudge = GLES20.glGetUniformLocation(program, "uConvergenceNudge")
        uDepthContrast = GLES20.glGetUniformLocation(program, "uDepthContrast")
        uEdgePop = GLES20.glGetUniformLocation(program, "uEdgePop")
        uYtLensFill = GLES20.glGetUniformLocation(program, "uYtLensFill")
        uYtCornerRoundness = GLES20.glGetUniformLocation(program, "uYtCornerRoundness")
        uYtVignette = GLES20.glGetUniformLocation(program, "uYtVignette")
        uYtInwardOffset = GLES20.glGetUniformLocation(program, "uYtInwardOffset")
        uImaxTheme = GLES20.glGetUniformLocation(program, "uImaxTheme")
        uImaxCurvature = GLES20.glGetUniformLocation(program, "uImaxCurvature")
        uImaxDistanceScale = GLES20.glGetUniformLocation(program, "uImaxDistanceScale")
        uImaxTilt = GLES20.glGetUniformLocation(program, "uImaxTilt")
        uImaxAmbilight = GLES20.glGetUniformLocation(program, "uImaxAmbilight")
        uGiantScale = GLES20.glGetUniformLocation(program, "uGiantScale")
        uGiantCurvature = GLES20.glGetUniformLocation(program, "uGiantCurvature")
        uGiantCenterSharp = GLES20.glGetUniformLocation(program, "uGiantCenterSharp")
        uGiantClarity = GLES20.glGetUniformLocation(program, "uGiantClarity")
        uGiantDibr = GLES20.glGetUniformLocation(program, "uGiantDibr")
        uGiantMaxParallax = GLES20.glGetUniformLocation(program, "uGiantMaxParallax")
        uGiantPopOut = GLES20.glGetUniformLocation(program, "uGiantPopOut")
        uGiantGuide = GLES20.glGetUniformLocation(program, "uGiantGuide")
    }

    private fun emitPlaybackState() {
        mainHandler.post { onPlaybackStateChanged(getPlaybackSnapshot()) }
    }

    private fun emitError(code: XrErrorCode, message: String) {
        mainHandler.post { onError(XrError(code, message)) }
    }

    companion object {
        private val QUAD_COORDS = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f,
        )
        private val TEX_COORDS = floatArrayOf(
            0f, 1f,
            1f, 1f,
            0f, 0f,
            1f, 0f,
        )
    }
}
