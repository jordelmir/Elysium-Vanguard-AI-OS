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
    private static final long UPDATE_PERIOD_MS = 200L;
    private static final float TEMPORAL_BLEND_OLD_STATIC = 0.78f;
    private static final float TEMPORAL_BLEND_OLD_MOTION = 0.22f;
    private static final float[] LUMA_RANGE_LUT = new float[256];
    private static final String MODEL_ASSET = "elysium_depth/zipdepth_256_int8dr.tflite";

    static {
        // Joint bilateral range weight lookup table (sigma = 22 luma levels).
        // Smooths flat surfaces while locking depth boundaries to real color edges.
        final float twoSigmaSq = 2.0f * 22.0f * 22.0f;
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
    private final ByteBuffer depthUpload = ByteBuffer.allocateDirect(PIXELS);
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
            byte[] flat = new byte[PIXELS];
            Arrays.fill(flat, (byte) 128);
            ByteBuffer initial = ByteBuffer.allocateDirect(PIXELS);
            initial.put(flat).position(0);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, W, H, 0,
                    GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, initial);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
            glReady = true;
            Log.i(TAG, "ZipDepth capture resources ready; SBS fallback retained");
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
                        GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, depthUpload);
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
        byte[] rgba = new byte[W * H * 4];
        pixels.get(rgba);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebufferBinding[0]);
        GLES20.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        return rgba;
    }

    private void infer(byte[] rgba) {
        long startNs = SystemClock.elapsedRealtime();
        try {
            Interpreter target = getInterpreter();
            // Build top-down guiding luminance buffer aligned pixel-for-pixel with `norm`.
            int[] guideLuma = new int[PIXELS];
            ByteBuffer input = ByteBuffer.allocateDirect(PIXELS * 3 * 4).order(ByteOrder.nativeOrder());
            ByteBuffer output = ByteBuffer.allocateDirect(PIXELS * 4).order(ByteOrder.nativeOrder());
            for (int y = 0; y < H; y++) {
                int sourceY = H - 1 - y;
                int rowOut = y * W;
                for (int x = 0; x < W; x++) {
                    int offset = (sourceY * W + x) * 4;
                    int r = rgba[offset] & 0xff;
                    int g = rgba[offset + 1] & 0xff;
                    int b = rgba[offset + 2] & 0xff;
                    guideLuma[rowOut + x] = (77 * r + 150 * g + 29 * b) >> 8;
                    input.putFloat(r / 255.0f);
                    input.putFloat(g / 255.0f);
                    input.putFloat(b / 255.0f);
                }
            }
            input.position(0);
            output.position(0);
            target.run(input, output);
            output.position(0);
            float[] raw = new float[PIXELS];
            float min = Float.POSITIVE_INFINITY;
            float max = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < PIXELS; i++) {
                float v = output.getFloat();
                raw[i] = v;
                if (Float.isFinite(v)) {
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
            }
            if (!Float.isFinite(min) || !Float.isFinite(max) || max - min < 1e-5f) {
                throw new IllegalStateException("Depth model returned a flat or invalid map");
            }
            float[] sorted = raw.clone();
            Arrays.sort(sorted);
            float low = sorted[(int)(PIXELS * 0.02f)];
            float median = sorted[PIXELS / 2];
            float high = sorted[(int)(PIXELS * 0.98f)];
            if (high - low < 1e-5f) { low = min; median = (min + max) * 0.5f; high = max; }

            boolean sceneCut = detectSceneCut(rgba);
            if (sceneCut) sceneCutCount.incrementAndGet();
            long nowMs = SystemClock.elapsedRealtime();
            if (calibrationUpdatedMs == 0L || sceneCut) {
                stableLow = low;
                stableMedian = median;
                stableHigh = high;
            } else {
                long elapsedMs = Math.max(1L, nowMs - calibrationUpdatedMs);
                float alpha = (float)(1.0 - Math.exp(-elapsedMs / 900.0));
                alpha = Math.max(0.04f, Math.min(0.22f, alpha));
                stableLow += alpha * (low - stableLow);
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

            // 1) Normalize raw depth relative to shot-locked zero-parallax median.
            float[] norm = new float[PIXELS];
            for (int i = 0; i < PIXELS; i++) {
                float span = raw[i] >= stableMedian ? Math.max(stableHigh - stableMedian, 1e-5f)
                        : Math.max(stableMedian - stableLow, 1e-5f);
                float normalized = raw[i] >= stableMedian
                        ? 0.5f + 0.5f * (raw[i] - stableMedian) / span
                        : 0.5f - 0.5f * (stableMedian - raw[i]) / span;
                float depth = Math.max(0f, Math.min(1f, normalized));
                float centered = depth - 0.5f;
                norm[i] = 0.5f + (float)Math.copySign(Math.pow(Math.abs(centered), 0.92), centered);
            }

            // 2) Edge-preserving Joint Bilateral Filter (3x3, guided by high-contrast luma).
            //    Eliminates depth flicker inside flat surfaces WITHOUT bleeding across silhouettes.
            float[] refined = new float[PIXELS];
            for (int y = 0; y < H; y++) {
                int yUp = Math.max(0, y - 1) * W;
                int yMid = y * W;
                int yDn = Math.min(H - 1, y + 1) * W;
                for (int x = 0; x < W; x++) {
                    int xL = Math.max(0, x - 1);
                    int xR = Math.min(W - 1, x + 1);
                    int centerIdx = yMid + x;
                    int lC = guideLuma[centerIdx];

                    float wSum = 1.0f;
                    float dSum = norm[centerIdx];

                    int iN = yUp + x;
                    float w = 0.78f * LUMA_RANGE_LUT[Math.abs(guideLuma[iN] - lC)];
                    dSum += norm[iN] * w; wSum += w;

                    int iS = yDn + x;
                    w = 0.78f * LUMA_RANGE_LUT[Math.abs(guideLuma[iS] - lC)];
                    dSum += norm[iS] * w; wSum += w;

                    int iW = yMid + xL;
                    w = 0.78f * LUMA_RANGE_LUT[Math.abs(guideLuma[iW] - lC)];
                    dSum += norm[iW] * w; wSum += w;

                    int iE = yMid + xR;
                    w = 0.78f * LUMA_RANGE_LUT[Math.abs(guideLuma[iE] - lC)];
                    dSum += norm[iE] * w; wSum += w;

                    int iNW = yUp + xL;
                    w = 0.55f * LUMA_RANGE_LUT[Math.abs(guideLuma[iNW] - lC)];
                    dSum += norm[iNW] * w; wSum += w;

                    int iNE = yUp + xR;
                    w = 0.55f * LUMA_RANGE_LUT[Math.abs(guideLuma[iNE] - lC)];
                    dSum += norm[iNE] * w; wSum += w;

                    int iSW = yDn + xL;
                    w = 0.55f * LUMA_RANGE_LUT[Math.abs(guideLuma[iSW] - lC)];
                    dSum += norm[iSW] * w; wSum += w;

                    int iSE = yDn + xR;
                    w = 0.55f * LUMA_RANGE_LUT[Math.abs(guideLuma[iSE] - lC)];
                    dSum += norm[iSE] * w; wSum += w;

                    refined[centerIdx] = dSum / wSum;
                }
            }

            // 3) Motion-adaptive temporal EMA stabilization:
            //    Static pixels lock tightly (keep=0.78 -> zero flicker); moving silhouettes snap
            //    instantly (keep=0.22 -> zero lagging 3D ghost trail). Resets cleanly on scene cuts.
            float[] prev = previousDepthSmoothed;
            int[] prevLuma = previousFullLuma;
            if (prev == null || prevLuma == null || sceneCut) {
                prev = refined;
            } else {
                for (int i = 0; i < PIXELS; i++) {
                    int diff = Math.abs(guideLuma[i] - prevLuma[i]);
                    float motion = Math.max(0f, Math.min(1f, (diff - 6f) / 26f));
                    float keep = TEMPORAL_BLEND_OLD_STATIC + motion * (TEMPORAL_BLEND_OLD_MOTION - TEMPORAL_BLEND_OLD_STATIC);
                    prev[i] = prev[i] * keep + refined[i] * (1.0f - keep);
                }
            }
            previousDepthSmoothed = prev;
            previousFullLuma = guideLuma;

            byte[] map = new byte[PIXELS];
            for (int i = 0; i < PIXELS; i++) {
                map[i] = (byte)Math.max(0, Math.min(255, Math.round(prev[i] * 255f)));
            }
            byte[] glRows = new byte[PIXELS];
            for (int y = 0; y < H; y++) {
                System.arraycopy(map, (H - 1 - y) * W, glRows, y * W, W);
            }
            completedDepth.set(glRows);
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

    private boolean detectSceneCut(byte[] rgba) {
        final int sampleStep = 4;
        final int samplesPerAxis = W / sampleStep;
        byte[] luma = new byte[samplesPerAxis * (H / sampleStep)];
        byte[] old = previousLuma;
        long totalDifference = 0L;
        int index = 0;
        for (int y = 0; y < H; y += sampleStep) {
            for (int x = 0; x < W; x += sampleStep) {
                int offset = (y * W + x) * 4;
                int r = rgba[offset] & 0xff;
                int g = rgba[offset + 1] & 0xff;
                int b = rgba[offset + 2] & 0xff;
                int value = (77 * r + 150 * g + 29 * b) >> 8;
                luma[index] = (byte)value;
                if (old != null) totalDifference += Math.abs(value - (old[index] & 0xff));
                index++;
            }
        }
        previousLuma = luma;
        return old != null && totalDifference / (float)luma.length > 58.0f;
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
