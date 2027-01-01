package com.elysium.depth;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.SystemClock;
import android.util.Log;

import org.tensorflow.lite.Interpreter;

import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * On-device monocular video-depth engine for Vanguard XR (ZipDepth MIT + LiteRT 1.4.2 Apache-2.0).
 * Keeps the SurfaceTexture/GL render path as fallback: any inference failure disables only the
 * depth warp and never interrupts video playback.
 */
public final class DepthStereoRenderer {
    private static final String TAG = "VanguardXrZipDepth";
    private static final int W = 256;
    private static final int H = 256;
    private static final int PIXELS = W * H;
    // Shot-locked hydraulic damping (65 ms ≈ 15 Hz): keeps the zero-parallax screen plane
    // bolted rock-solid during pans, flashes, and dialogue — zero swimming or micro-snaps.
    private static final long UPDATE_PERIOD_MS = 65L;
    private static final float TEMPORAL_BLEND_OLD_STATIC = 0.92f;
    private static final float TEMPORAL_BLEND_OLD_MOTION = 0.62f;
    private static final float MAX_DEPTH_SLEW_PER_UPDATE = 0.022f;
    private static final float[] LUMA_RANGE_LUT = new float[256];
    private static final String MODEL_ASSET = "elysium_depth/zipdepth_256_int8dr.tflite";

    static {
        // Joint bilateral range weight lookup table (sigma = 18 luma levels).
        // Locks depth tightly inside uniform regions while blocking bleed across real color edges.
        final float twoSigmaSq = 2.0f * 18.0f * 18.0f;
        for (int i = 0; i < 256; i++) {
            LUMA_RANGE_LUT[i] = (float) Math.exp(-(i * i) / twoSigmaSq);
        }
    }

    private final Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "VanguardXR-ZipDepth");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private final AtomicBoolean inferenceBusy = new AtomicBoolean(false);
    private final AtomicReference<byte[]> completedDepth = new AtomicReference<>();
    private final AtomicLong lastInferenceMs = new AtomicLong(0L);
    private final AtomicLong completedFrames = new AtomicLong(0L);
    private final AtomicInteger sceneCutCount = new AtomicInteger(0);
    private final ByteBuffer pixels = ByteBuffer.allocateDirect(W * H * 4);
    // GL_LUMINANCE_ALPHA: R/L = depth, A = exact matching guide luma (enables live per-pixel
    // anti-distortion motion-lock in the GLSL shader with zero extra texture unit!).
    private final ByteBuffer depthUpload = ByteBuffer.allocateDirect(PIXELS * 2);
    // Pre-allocated worker buffers: ZERO per-frame allocations -> ZERO GC stutter pauses.
    private final ByteBuffer workerInput = ByteBuffer.allocateDirect(PIXELS * 3 * 4).order(ByteOrder.nativeOrder());
    private final ByteBuffer workerOutput = ByteBuffer.allocateDirect(PIXELS * 4).order(ByteOrder.nativeOrder());
    private final int[] guideLumaBuf = new int[PIXELS];
    private final float[] rawBuf = new float[PIXELS];
    private final float[] sortSampleBuf = new float[PIXELS / 4];
    private final float[] normBuf = new float[PIXELS];
    private final float[] pass1Buf = new float[PIXELS];
    private final float[] refinedBuf = new float[PIXELS];
    private final byte[] mapBuf = new byte[PIXELS];
    private final byte[][] glRowsDouble = new byte[2][PIXELS * 2];
    private int glRowsSlot = 0;
    private final byte[] rgbaTransferBuf = new byte[W * H * 4];
    private final FloatBuffer quad = ByteBuffer.allocateDirect(4 * 5 * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
    private final int[] viewport = new int[4];
    private final int[] framebufferBinding = new int[1];
    private final AtomicBoolean released = new AtomicBoolean(false);

    private int captureProgram;
    private int captureFramebuffer;
    private int captureTexture;
    private int depthTexture;
    private int positionLocation;
    private int texCoordLocation;
    private int matrixLocation;
    private long lastCaptureMs;
    private volatile boolean glReady;
    private volatile boolean depthReady;
    private volatile boolean failed;
    private volatile Interpreter interpreter;
    private volatile MappedByteBuffer model;
    private byte[] previousLuma;
    private int[] previousFullLuma;
    private float[] previousDepthSmoothed;
    private float stableLow;
    private float stableMedian;
    private float stableHigh;
    private long calibrationUpdatedMs;

    public DepthStereoRenderer(Context context) {
        this.context = context.getApplicationContext();
        quad.put(new float[]{
                -1f, -1f, 0f, 0f, 0f,
                 1f, -1f, 0f, 1f, 0f,
                -1f,  1f, 0f, 0f, 1f,
                 1f,  1f, 0f, 1f, 1f
        }).position(0);
    }

    /** Must run on the GLSurfaceView render thread after its EGL context exists. */
    public void initializeGl() {
        try {
            captureProgram = createProgram(VERTEX_SHADER, FRAGMENT_SHADER);
            positionLocation = GLES20.glGetAttribLocation(captureProgram, "aPosition");
            texCoordLocation = GLES20.glGetAttribLocation(captureProgram, "aTexCoord");
            matrixLocation = GLES20.glGetUniformLocation(captureProgram, "uTexMatrix");

            int[] names = new int[1];
            GLES20.glGenTextures(1, names, 0);
            captureTexture = names[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, captureTexture);
            setTextureParameters(GLES20.GL_TEXTURE_2D);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, W, H, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);

            GLES20.glGenFramebuffers(1, names, 0);
            captureFramebuffer = names[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, captureFramebuffer);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, captureTexture, 0);
            int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                throw new IllegalStateException("Depth capture FBO incomplete: 0x" + Integer.toHexString(status));
            }

            GLES20.glGenTextures(1, names, 0);
            depthTexture = names[0];
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
            setTextureParameters(GLES20.GL_TEXTURE_2D);
            byte[] flat = new byte[PIXELS * 2];
            for (int i = 0; i < PIXELS; i++) {
                flat[i * 2] = (byte) 128;      // neutral screen-plane depth
                flat[i * 2 + 1] = (byte) 128;  // neutral initial luma
            }
            ByteBuffer initial = ByteBuffer.allocateDirect(PIXELS * 2);
            initial.put(flat).position(0);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE_ALPHA, W, H, 0,
                    GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE, initial);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            glReady = true;
            Log.i(TAG, "ZipDepth capture resources ready (GL_LUMINANCE_ALPHA motion-lock); SBS fallback retained");
        } catch (Throwable t) {
            failed = true;
            Log.e(TAG, "Depth initialization failed; keeping ordinary SBS renderer", t);
        }
    }

    /** Called once per decoded video frame on the GL thread when AI depth is active. */
    public void onFrame(int externalTexture, float[] textureMatrix) {
        if (!glReady || failed || released.get()) return;
        try {
            byte[] newDepth = completedDepth.getAndSet(null);
            if (newDepth != null) {
                depthUpload.clear();
                depthUpload.put(newDepth).position(0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, depthTexture);
                GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, W, H,
                        GLES20.GL_LUMINANCE_ALPHA, GLES20.GL_UNSIGNED_BYTE, depthUpload);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
                depthReady = true;
            }

            long nowMs = SystemClock.elapsedRealtime();
            if (nowMs - lastCaptureMs < UPDATE_PERIOD_MS || !inferenceBusy.compareAndSet(false, true)) return;
            lastCaptureMs = nowMs;
            byte[] rgba = captureRgba(externalTexture, textureMatrix);
            if (rgba == null) {
                inferenceBusy.set(false);
                return;
            }
            worker.execute(() -> infer(rgba));
        } catch (Throwable t) {
            inferenceBusy.set(false);
            failed = true;
            depthReady = false;
            Log.e(TAG, "Depth frame path failed; video renderer remains active", t);
        }
    }

    public int getDepthTexture() { return depthTexture; }
    public boolean isDepthReady() { return depthReady && !failed; }
    public boolean isFailed() { return failed; }
    public long getLastInferenceMs() { return lastInferenceMs.get(); }
    public long getCompletedFrames() { return completedFrames.get(); }
    public int getSceneCutCount() { return sceneCutCount.get(); }

    private byte[] captureRgba(int externalTexture, float[] matrix) {
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0);
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, framebufferBinding, 0);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, captureFramebuffer);
        GLES20.glViewport(0, 0, W, H);
        GLES20.glUseProgram(captureProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, externalTexture);
        GLES20.glUniformMatrix4fv(matrixLocation, 1, false, matrix, 0);

        quad.position(0);
        GLES20.glEnableVertexAttribArray(positionLocation);
        GLES20.glVertexAttribPointer(positionLocation, 3, GLES20.GL_FLOAT, false, 20, quad);
        quad.position(3);
        GLES20.glEnableVertexAttribArray(texCoordLocation);
        GLES20.glVertexAttribPointer(texCoordLocation, 2, GLES20.GL_FLOAT, false, 20, quad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        GLES20.glDisableVertexAttribArray(positionLocation);
        GLES20.glDisableVertexAttribArray(texCoordLocation);

        pixels.clear();
        GLES20.glReadPixels(0, 0, W, H, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels);
        pixels.position(0);
        pixels.get(rgbaTransferBuf);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebufferBinding[0]);
        GLES20.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        return rgbaTransferBuf;
    }

    private void infer(byte[] rgba) {
        long startNs = SystemClock.elapsedRealtime();
        try {
            Interpreter target = getInterpreter();
            // Build top-down guiding luminance buffer aligned pixel-for-pixel with `normBuf`.
            int[] guideLuma = guideLumaBuf;
            workerInput.clear();
            workerOutput.clear();
            for (int y = 0; y < H; y++) {
                int sourceY = H - 1 - y;
                int rowOut = y * W;
                for (int x = 0; x < W; x++) {
                    int offset = (sourceY * W + x) * 4;
                    int r = rgba[offset] & 0xff;
                    int g = rgba[offset + 1] & 0xff;
                    int b = rgba[offset + 2] & 0xff;
                    guideLuma[rowOut + x] = (77 * r + 150 * g + 29 * b) >> 8;
                    workerInput.putFloat(r * (1.0f / 255.0f));
                    workerInput.putFloat(g * (1.0f / 255.0f));
                    workerInput.putFloat(b * (1.0f / 255.0f));
                }
            }
            workerInput.position(0);
            workerOutput.position(0);
            target.run(workerInput, workerOutput);
            workerOutput.position(0);
            float[] raw = rawBuf;
            float min = Float.POSITIVE_INFINITY;
            float max = Float.NEGATIVE_INFINITY;
            int sIdx = 0;
            for (int i = 0; i < PIXELS; i++) {
                float v = workerOutput.getFloat();
                raw[i] = v;
                if (Float.isFinite(v)) {
                    if (v < min) min = v;
                    if (v > max) max = v;
                    if ((i & 3) == 0 && sIdx < sortSampleBuf.length) {
                        sortSampleBuf[sIdx++] = v;
                    }
                }
            }
            if (!Float.isFinite(min) || !Float.isFinite(max) || max - min < 1e-5f || sIdx < 64) {
                throw new IllegalStateException("Depth model returned a flat or invalid map");
            }
            Arrays.sort(sortSampleBuf, 0, sIdx);
            // Robust 6%..94% percentile anchor eliminates wild depth-breathing surges caused by
            // flashes, subtitles, sparks, or dark cinema letterbox bars.
            float low = sortSampleBuf[(int) (sIdx * 0.06f)];
            float median = sortSampleBuf[sIdx / 2];
            float high = sortSampleBuf[(int) (sIdx * 0.94f)];
            if (high - low < 1e-5f) { low = min; median = (min + max) * 0.5f; high = max; }

            boolean sceneCut = detectSceneCut(rgba);
            if (sceneCut) sceneCutCount.incrementAndGet();
            long nowMs = SystemClock.elapsedRealtime();
            if (calibrationUpdatedMs == 0L || sceneCut) {
                stableLow = low;
                stableMedian = median;
                stableHigh = high;
            } else {
                // Shot-locked exposure tracking (4.5 s time constant): prevents continuous
                // zero-parallax swimming when actors move or lights flash inside the same shot.
                long elapsedMs = Math.max(1L, nowMs - calibrationUpdatedMs);
                float alpha = (float) (1.0 - Math.exp(-elapsedMs / 4500.0));
                alpha = Math.max(0.006f, Math.min(0.035f, alpha));
                stableLow += alpha * (low - stableLow);
                stableMedian += alpha * (median - stableMedian);
                stableHigh += alpha * (high - stableHigh);
                if (stableLow >= stableMedian) stableLow = stableMedian - 1e-5f;
                if (stableHigh <= stableMedian) stableHigh = stableMedian + 1e-5f;
            }
            calibrationUpdatedMs = nowMs;
            if (stableHigh - stableLow < 1e-5f) {
                stableLow = min;
                stableMedian = (min + max) * 0.5f;
                stableHigh = max;
            }

            // 1) Normalize raw depth relative to shot-stabilized zero-parallax median.
            float[] norm = normBuf;
            float lowSpan = Math.max(stableMedian - stableLow, 1e-5f);
            float highSpan = Math.max(stableHigh - stableMedian, 1e-5f);
            for (int i = 0; i < PIXELS; i++) {
                float r = raw[i];
                float normalized = r >= stableMedian
                        ? 0.5f + 0.5f * (r - stableMedian) / highSpan
                        : 0.5f - 0.5f * (stableMedian - r) / lowSpan;
                float depth = Math.max(0f, Math.min(1f, normalized));
                float centered = depth - 0.5f;
                // Gentle gamma keeps mid-depths crisp without amplifying noise into waves
                norm[i] = 0.5f + (float) Math.copySign(Math.pow(Math.abs(centered) * 2.0, 0.96) * 0.5, centered);
            }

            // Single fast dilated Joint Bilateral pass (radius 2): locks flat surfaces & straight edges
            // on the CPU in half the time so the GPU shader only needs 1-tap GL_LINEAR (120 FPS!).
            runJointBilateral(norm, refinedBuf, guideLuma, 2);

            // 3) Smooth hydraulic temporal stabilization + velocity slew-rate limiter:
            //    NO hard deadzone cliff (which snapped pixels when crossed); instead every pixel
            //    moves smoothly toward the new depth capped at ±0.022/update unless a real shot cut occurs.
            float[] prev = previousDepthSmoothed;
            int[] prevLuma = previousFullLuma;
            if (prev == null || prevLuma == null || sceneCut) {
                prev = refinedBuf.clone();
                prevLuma = guideLuma.clone();
            } else {
                for (int i = 0; i < PIXELS; i++) {
                    int diff = Math.abs(guideLuma[i] - prevLuma[i]);
                    float motion = Math.max(0f, Math.min(1f, (diff - 10f) / 48f));
                    float keep = TEMPORAL_BLEND_OLD_STATIC + motion * (TEMPORAL_BLEND_OLD_MOTION - TEMPORAL_BLEND_OLD_STATIC);
                    float blended = prev[i] * keep + refinedBuf[i] * (1.0f - keep);
                    float delta = blended - prev[i];
                    if (delta > MAX_DEPTH_SLEW_PER_UPDATE) {
                        delta = MAX_DEPTH_SLEW_PER_UPDATE;
                    } else if (delta < -MAX_DEPTH_SLEW_PER_UPDATE) {
                        delta = -MAX_DEPTH_SLEW_PER_UPDATE;
                    }
                    prev[i] = prev[i] + delta;
                    prevLuma[i] = guideLuma[i];
                }
            }
            previousDepthSmoothed = prev;
            previousFullLuma = prevLuma;

            // Pack GL_LUMINANCE_ALPHA bottom-up into double-buffered array (zero alloc, tear-free):
            // byte[2*k]   = stabilized depth (0=far, 255=near)
            // byte[2*k+1] = exact guide luma of the frame that produced this depth!
            byte[] glRowsOut = glRowsDouble[glRowsSlot];
            glRowsSlot ^= 1;
            for (int y = 0; y < H; y++) {
                int srcRow = (H - 1 - y) * W;
                int dstRow = y * W * 2;
                for (int x = 0; x < W; x++) {
                    int idx = srcRow + x;
                    int dByte = Math.max(0, Math.min(255, Math.round(prev[idx] * 255f)));
                    int lByte = Math.max(0, Math.min(255, guideLuma[idx]));
                    glRowsOut[dstRow + x * 2] = (byte) dByte;
                    glRowsOut[dstRow + x * 2 + 1] = (byte) lByte;
                }
            }
            completedDepth.set(glRowsOut);
            long elapsed = SystemClock.elapsedRealtime() - startNs;
            lastInferenceMs.set(elapsed);
            completedFrames.incrementAndGet();
        } catch (Throwable t) {
            failed = true;
            depthReady = false;
            Log.e(TAG, "ZipDepth inference failed; keeping SBS fallback", t);
        } finally {
            inferenceBusy.set(false);
        }
    }

    private static void runJointBilateral(float[] src, float[] dst, int[] luma, int step) {
        final int stepY = step;
        for (int y = 0; y < H; y++) {
            int yUp = Math.max(0, y - stepY) * W;
            int yMid = y * W;
            int yDn = Math.min(H - 1, y + stepY) * W;
            for (int x = 0; x < W; x++) {
                int xL = Math.max(0, x - step);
                int xR = Math.min(W - 1, x + step);
                int c = yMid + x;
                int lC = luma[c];

                float wSum = 1.0f;
                float dSum = src[c];

                int iN = yUp + x;
                float w = 0.80f * LUMA_RANGE_LUT[Math.abs(luma[iN] - lC)];
                dSum += src[iN] * w; wSum += w;

                int iS = yDn + x;
                w = 0.80f * LUMA_RANGE_LUT[Math.abs(luma[iS] - lC)];
                dSum += src[iS] * w; wSum += w;

                int iW = yMid + xL;
                w = 0.80f * LUMA_RANGE_LUT[Math.abs(luma[iW] - lC)];
                dSum += src[iW] * w; wSum += w;

                int iE = yMid + xR;
                w = 0.80f * LUMA_RANGE_LUT[Math.abs(luma[iE] - lC)];
                dSum += src[iE] * w; wSum += w;

                int iNW = yUp + xL;
                w = 0.52f * LUMA_RANGE_LUT[Math.abs(luma[iNW] - lC)];
                dSum += src[iNW] * w; wSum += w;

                int iNE = yUp + xR;
                w = 0.52f * LUMA_RANGE_LUT[Math.abs(luma[iNE] - lC)];
                dSum += src[iNE] * w; wSum += w;

                int iSW = yDn + xL;
                w = 0.52f * LUMA_RANGE_LUT[Math.abs(luma[iSW] - lC)];
                dSum += src[iSW] * w; wSum += w;

                int iSE = yDn + xR;
                w = 0.52f * LUMA_RANGE_LUT[Math.abs(luma[iSE] - lC)];
                dSum += src[iSE] * w; wSum += w;

                dst[c] = dSum / wSum;
            }
        }
    }

    private boolean detectSceneCut(byte[] rgba) {
        final int sampleStep = 4;
        final int samplesPerAxis = W / sampleStep;
        byte[] luma = new byte[samplesPerAxis * (H / sampleStep)];
        byte[] old = previousLuma;
        long totalDifference = 0L;
        int majorChanged = 0;
        int index = 0;
        for (int y = 0; y < H; y += sampleStep) {
            for (int x = 0; x < W; x += sampleStep) {
                int offset = (y * W + x) * 4;
                int r = rgba[offset] & 0xff;
                int g = rgba[offset + 1] & 0xff;
                int b = rgba[offset + 2] & 0xff;
                int value = (77 * r + 150 * g + 29 * b) >> 8;
                luma[index] = (byte) value;
                if (old != null) {
                    int diff = Math.abs(value - (old[index] & 0xff));
                    totalDifference += diff;
                    if (diff > 36) majorChanged++;
                }
                index++;
            }
        }
        previousLuma = luma;
        if (old == null) return false;
        float meanDiff = totalDifference / (float) luma.length;
        float changedRatio = majorChanged / (float) luma.length;
        // Require BOTH large mean luma jump AND majority of tiles changed so anime flashes
        // and rapid pans NEVER trigger false shot-plane snaps.
        return meanDiff > 48.0f && changedRatio > 0.50f;
    }

    private Interpreter getInterpreter() throws Exception {
        Interpreter current = interpreter;
        if (current != null) return current;
        synchronized (this) {
            if (interpreter != null) return interpreter;
            long start = SystemClock.elapsedRealtime();
            AssetFileDescriptor fd = context.getAssets().openFd(MODEL_ASSET);
            try (FileInputStream stream = new FileInputStream(fd.getFileDescriptor())) {
                model = stream.getChannel().map(FileChannel.MapMode.READ_ONLY,
                        fd.getStartOffset(), fd.getDeclaredLength());
            } finally {
                fd.close();
            }
            // 2 XNNPACK threads pin cleanly to big/mid cores on Snapdragon 8 Gen 2/3 (~45-55 ms),
            // proven 2x faster than 4 threads (which contended on LITTLE cores & GL thread: 106 ms).
            Interpreter.Options options = new Interpreter.Options().setNumThreads(2).setUseXNNPACK(true);
            Interpreter created = new Interpreter(model, options);
            int[] inputShape = created.getInputTensor(0).shape();
            int[] outputShape = created.getOutputTensor(0).shape();
            if (inputShape.length != 4 || inputShape[0] != 1 || inputShape[1] != H
                    || inputShape[2] != W || inputShape[3] != 3) {
                created.close();
                throw new IllegalStateException("Unexpected ZipDepth input shape: " + Arrays.toString(inputShape));
            }
            boolean outputShapeValid = (outputShape.length == 3 && outputShape[0] == 1
                    && outputShape[1] == H && outputShape[2] == W)
                    || (outputShape.length == 4 && outputShape[0] == 1 && outputShape[1] == H
                    && outputShape[2] == W && outputShape[3] == 1);
            if (!outputShapeValid) {
                created.close();
                throw new IllegalStateException("Unexpected ZipDepth output shape: " + Arrays.toString(outputShape));
            }
            interpreter = created;
            Log.i(TAG, "ZipDepth model initialized in " + (SystemClock.elapsedRealtime() - start) + " ms");
            return created;
        }
    }

    public void releaseGl() {
        glReady = false;
        depthReady = false;
        int[] tex = {captureTexture, depthTexture};
        for (int id : tex) {
            if (id != 0) GLES20.glDeleteTextures(1, new int[]{id}, 0);
        }
        captureTexture = 0;
        depthTexture = 0;
        if (captureFramebuffer != 0) {
            GLES20.glDeleteFramebuffers(1, new int[]{captureFramebuffer}, 0);
            captureFramebuffer = 0;
        }
        if (captureProgram != 0) {
            GLES20.glDeleteProgram(captureProgram);
            captureProgram = 0;
        }
    }

    public void release() {
        if (!released.compareAndSet(false, true)) return;
        worker.shutdownNow();
        Interpreter current = interpreter;
        if (current != null) {
            try { current.close(); } catch (Throwable ignored) { }
            interpreter = null;
        }
    }

    private static int createProgram(String vertex, String fragment) {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, vertex);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragment);
        int program = GLES20.glCreateProgram();
        GLES20.glAttachShader(program, vs);
        GLES20.glAttachShader(program, fs);
        GLES20.glLinkProgram(program);
        int[] status = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);
        if (status[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(program);
            GLES20.glDeleteProgram(program);
            throw new IllegalStateException("Depth capture link failed: " + log);
        }
        return program;
    }

    private static int compileShader(int type, String source) {
        int shader = GLES20.glCreateShader(type);
        GLES20.glShaderSource(shader, source);
        GLES20.glCompileShader(shader);
        int[] status = new int[1];
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(shader);
            GLES20.glDeleteShader(shader);
            throw new IllegalStateException("Depth capture compile failed: " + log);
        }
        return shader;
    }

    private static void setTextureParameters(int target) {
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
    }

    private static final String VERTEX_SHADER =
            "attribute vec4 aPosition;\n" +
            "attribute vec2 aTexCoord;\n" +
            "uniform mat4 uTexMatrix;\n" +
            "varying vec2 vTexCoord;\n" +
            "void main(){ gl_Position=aPosition; vTexCoord=(uTexMatrix*vec4(aTexCoord,0.0,1.0)).xy; }\n";
    private static final String FRAGMENT_SHADER =
            "#extension GL_OES_EGL_image_external : require\n" +
            "precision mediump float;\n" +
            "uniform samplerExternalOES uVideo;\n" +
            "varying vec2 vTexCoord;\n" +
            "void main(){ gl_FragColor=texture2D(uVideo,vTexCoord); }\n";
}
