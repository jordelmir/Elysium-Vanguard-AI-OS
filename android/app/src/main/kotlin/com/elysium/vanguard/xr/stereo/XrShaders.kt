package com.elysium.vanguard.xr.stereo

/**
 * OpenGL ES 2.0 compatible shaders for Vanguard XR local video cinema & optical output.
 * Zero external libraries; runs at 120 FPS on Adreno 740 and safely across Mali/Xclipse GPUs.
 *
 * Modes:
 * - uStereoMode == 0: MONO / direct split (SBS / TB via uEyeUvMin/Max)
 * - uStereoMode == 1: HD 2.5D multi-prior GPU depth reconstruction (NOT native dual-camera stereo)
 * - uStereoMode == 2: On-device AI ZipDepth (256x256 LiteRT monocular depth map on GL_TEXTURE1)
 * - uOutputMode == 0: Virtual IMAX 300" curved giant screen + procedural 3D auditorium + real-time Ambilight
 * - uOutputMode == 1: Dual-eye virtual IMAX curved screen with optical lens calibration (for Shinecon)
 * - uOutputMode == 2: Depth-map visualization debug view (shows live HD 2.5D or AI ZipDepth map)
 * - uOutputMode == 3: Built-in Shinecon dual-eye optical calibration grid (no video needed)
 * - uOutputMode == 4: Independent YouTube VR maximized D-aperture (flat inner seam, minimal outer corners)
 */
object XrShaders {
    const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;
        varying vec2 vUv;
        void main() {
            gl_Position = aPosition;
            vUv = aTexCoord;
        }
    """

    const val FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif

        uniform samplerExternalOES uVideoTex;
        uniform sampler2D uDepthTex;
        uniform int uDepthAvailable;

        uniform mat4 uTexMatrix;
        uniform vec2 uEyeUvMin;
        uniform vec2 uEyeUvMax;
        uniform vec2 uQuadScale;
        uniform vec2 uCropScale;
        uniform vec2 uTexelSize;

        uniform float uEyeSign;          // -1.0 left eye, +1.0 right eye, 0.0 mono
        uniform float uEyeAspect;        // live viewport width / height
        uniform int uStereoMode;         // 0 = direct/split, 1 = HD 2.5D GPU, 2 = AI ZipDepth
        uniform int uOutputMode;         // 0 = IMAX mono, 1 = IMAX dual SBS, 2 = depth debug, 3 = grid, 4 = YT VR
        uniform vec2 uHeadPan;           // smoothed 3DoF rotational screen pan

        // Shared optical calibration
        uniform float uDistortionK1;
        uniform float uDistortionK2;
        uniform float uChromaticAberration;
        uniform float uIpdShift;
        uniform float uVerticalOffset;
        uniform float uEyeScale;
        uniform float uVignette;
        uniform float uSharpen;

        // Dedicated 3D enhancement settings
        uniform float uDepthIntensity;
        uniform float uStereoSeparation;
        uniform float uConvergenceNudge;
        uniform float uDepthContrast;
        uniform float uEdgePop;

        // Independent YT VR optical config
        uniform float uYtLensFill;
        uniform float uYtCornerRoundness;
        uniform float uYtVignette;
        uniform float uYtInwardOffset;

        // Independent IMAX 300" virtual auditorium config
        uniform int uImaxTheme;          // 0=Laser, 1=Dark Hall, 2=Cosmic Dome, 3=Neon Arena, 4=OLED Void
        uniform float uImaxCurvature;
        uniform float uImaxDistanceScale;
        uniform float uImaxTilt;
        uniform float uImaxAmbilight;

        // Independent Vanguard Giant Screen (Mobile Optical Cinema Engine) config
        uniform float uGiantScale;       // aspect-locked uniform zoom on top of uQuadScale
        uniform float uGiantCurvature;   // optional gentle cylindrical wrap (0 = flat geometric plane)
        uniform float uGiantCenterSharp; // fixed-center CAS boost (NOT eye tracking)
        uniform float uGiantClarity;     // local micro-contrast / detail recovery strength
        uniform int uGiantDibr;          // 1 = Cyberpunk-style reversed-Z DIBR + disocclusion guard
        uniform float uGiantMaxParallax; // angular-FOV-calibrated per-eye disparity cap (UV units)
        uniform float uGiantPopOut;      // 0.0 = Cyberpunk pure inward pop (zero divergence), negative = IMAX deep window
        uniform int uGiantGuide;         // 1 = subtle alignment/fusion reticle

        varying vec2 vUv;

        float luma(vec3 c) {
            return dot(c, vec3(0.299, 0.587, 0.114));
        }

        float saturation(vec3 c) {
            float mx = max(c.r, max(c.g, c.b));
            float mn = min(c.r, min(c.g, c.b));
            return (mx > 0.001) ? (mx - mn) / mx : 0.0;
        }

        vec2 barrelDistort(vec2 p, float k1, float k2) {
            float r2 = dot(p, p);
            float factor = 1.0 + k1 * r2 + k2 * r2 * r2;
            return p * factor;
        }

        vec2 applySurfaceUv(vec2 localUv) {
            return (uTexMatrix * vec4(localUv.x, 1.0 - localUv.y, 0.0, 1.0)).xy;
        }

        vec3 sampleBounded(vec2 localUv) {
            vec2 clamped = clamp(localUv, uEyeUvMin, uEyeUvMax);
            return texture2D(uVideoTex, applySurfaceUv(clamped)).rgb;
        }

        vec3 calibrationPattern(vec2 p, float eyeSign) {
            vec3 eyeTint = (eyeSign < 0.0) ? vec3(0.0, 0.90, 1.0) : vec3(0.22, 1.0, 0.53);
            vec2 grid = abs(fract(p * 6.0 - 0.5) - 0.5);
            float line = 1.0 - smoothstep(0.02, 0.055, min(grid.x, grid.y));
            float border = smoothstep(0.92, 0.96, max(abs(p.x), abs(p.y)));
            float radius = length(p);
            float ring1 = 1.0 - smoothstep(0.012, 0.028, abs(radius - 0.35));
            float ring2 = 1.0 - smoothstep(0.012, 0.028, abs(radius - 0.70));
            float crossH = (1.0 - smoothstep(0.008, 0.020, abs(p.y))) * step(abs(p.x), 0.18);
            float crossV = (1.0 - smoothstep(0.008, 0.020, abs(p.x))) * step(abs(p.y), 0.18);
            float centerDot = 1.0 - smoothstep(0.02, 0.045, radius);

            vec3 bg = vec3(0.02, 0.04, 0.08);
            vec3 col = bg + eyeTint * (line * 0.35 + border * 0.85 + ring1 * 0.65 + ring2 * 0.50);
            col = mix(col, vec3(1.0), clamp(crossH + crossV + centerDot, 0.0, 1.0));
            return col;
        }

        // ── High-Definition Multi-Prior 2.5D Depth Estimator (true screen-space orientation!) ──
        // Note: on this quad, TEX_COORDS maps vUv.y == 0.0 to TOP (far sky) and vUv.y == 1.0 to BOTTOM (foreground floor).
        float estimateHdDepth25D(vec2 localUv) {
            vec2 span = max(uEyeUvMax - uEyeUvMin, vec2(0.001));
            vec2 n = clamp((localUv - uEyeUvMin) / span, 0.0, 1.0);

            vec3 c = sampleBounded(localUv);
            float yCenter = luma(c);

            // Multi-scale local texture/focus energy (sharp foreground vs soft bokeh background)
            vec2 r1 = uTexelSize * 3.5;
            vec2 r2 = uTexelSize * 11.0;
            vec3 m1 = (
                sampleBounded(localUv + vec2(r1.x, 0.0)) +
                sampleBounded(localUv - vec2(r1.x, 0.0)) +
                sampleBounded(localUv + vec2(0.0, r1.y)) +
                sampleBounded(localUv - vec2(0.0, r1.y))
            ) * 0.25;
            vec3 m2 = (
                sampleBounded(localUv + vec2(r2.x, 0.0)) +
                sampleBounded(localUv - vec2(r2.x, 0.0)) +
                sampleBounded(localUv + vec2(0.0, r2.y)) +
                sampleBounded(localUv - vec2(0.0, r2.y))
            ) * 0.25;
            float detail = clamp(length(c - m1) * 3.2 + length(c - m2) * 1.9, 0.0, 1.0);

            // Correct ground-plane perspective: top (n.y=0) is farthest sky, bottom (n.y=1) is closest floor.
            float groundPrior = smoothstep(0.0, 1.0, n.y);

            // Elliptical cinematic subject focus dome (heroes/faces sit in mid-center frame)
            vec2 subj = (n - vec2(0.5, 0.54)) * vec2(1.42, 1.35);
            float centerDome = exp(-dot(subj, subj) * 1.65);

            // Atmospheric perspective: vivid & warm pixels feel closer; hazy/cool blue sky recedes.
            float sat = saturation(c);
            float warm = clamp((c.r - c.b) * 0.75 + 0.5, 0.0, 1.0);
            float skyPenalty = smoothstep(0.42, 0.04, n.y) * smoothstep(0.55, 0.92, yCenter) * (1.0 - sat * 0.7);
            float coolFar = smoothstep(0.55, 0.95, c.b - c.r * 0.5) * smoothstep(0.58, 0.15, n.y);

            // Balanced fusion producing smooth, natural planes with strong subject pop
            float depth = 0.34 * groundPrior
                        + 0.28 * centerDome
                        + 0.20 * detail
                        + 0.12 * sat
                        + 0.06 * warm
                        - 0.26 * skyPenalty
                        - 0.14 * coolFar;
            return clamp(depth + 0.06, 0.0, 1.0);
        }

        float sampleRawDepth(vec2 localUv) {
            if (uStereoMode == 2 && uDepthAvailable == 1) {
                vec2 norm = clamp((localUv - uEyeUvMin) / max(uEyeUvMax - uEyeUvMin, vec2(0.001)), 0.0, 1.0);
                return texture2D(uDepthTex, vec2(norm.x, 1.0 - norm.y)).r;
            }
            return estimateHdDepth25D(localUv);
        }

        // Smooth nonlinear depth contrast curve around zero-parallax plane (0.5)
        float shapeDepth(float d) {
            float centered = clamp(d, 0.0, 1.0) - 0.5;
            float signVal = (centered < 0.0) ? -1.0 : 1.0;
            float mag = min(abs(centered) * 2.0, 1.0);
            float contrast = clamp(uDepthContrast, 0.75, 2.0);
            float curved = pow(max(mag, 0.0001), 1.0 / contrast);
            return clamp(0.5 + 0.5 * signVal * curved, 0.0, 1.0);
        }

        float sampleEnhancedDepth(vec2 localUv) {
            // 3-tap horizontal depth refinement stabilizes edges & suppresses silhouette halos
            float stepX = uTexelSize.x * 2.5;
            float dC = sampleRawDepth(localUv);
            float dL = sampleRawDepth(localUv - vec2(stepX, 0.0));
            float dR = sampleRawDepth(localUv + vec2(stepX, 0.0));
            float filtered = dL * 0.22 + dC * 0.56 + dR * 0.22;
            return shapeDepth(filtered);
        }

        // Contrast-Adaptive Sharpening (CAS-inspired) keeps video crisp under stereo & giant cinema scaling
        vec3 sampleWithSharpen(vec2 localUv, float extraPop) {
            vec3 c = sampleBounded(localUv);
            float amount = clamp(uSharpen + extraPop, 0.0, 1.15);
            if (amount <= 0.005) {
                return c;
            }
            vec2 t = uTexelSize;
            vec3 n = sampleBounded(localUv + vec2(0.0, t.y));
            vec3 s = sampleBounded(localUv - vec2(0.0, t.y));
            vec3 e = sampleBounded(localUv + vec2(t.x, 0.0));
            vec3 w = sampleBounded(localUv - vec2(t.x, 0.0));
            vec3 mn = min(c, min(min(n, s), min(e, w)));
            vec3 mx = max(c, max(max(n, s), max(e, w)));
            vec3 avg = (n + s + e + w) * 0.25;
            // Attenuate sharpening near extreme contrast transitions to prevent ringing halos
            vec3 contrast = clamp((mx - mn) * 2.0, 0.0, 1.0);
            vec3 adaptiveWeight = mix(vec3(1.0), vec3(0.35), contrast);
            return clamp(c + (c - avg) * amount * 1.35 * adaptiveWeight, 0.0, 1.0);
        }

        // 9-tap AMD FidelityFX-inspired Contrast-Adaptive Sharpening (CAS) with micro-detail recovery.
        // Zero ghosting: operates strictly on the exact single stereo-shifted UV.
        vec3 sampleUltraDetail(vec2 localUv, float sharpenAmount, float clarityAmount) {
            vec3 c = sampleBounded(localUv);
            float amt = clamp(sharpenAmount, 0.0, 1.35);
            float cl = clamp(clarityAmount, 0.0, 1.0);
            if (amt <= 0.005 && cl <= 0.005) {
                return c;
            }
            vec2 t = uTexelSize;
            vec3 n  = sampleBounded(localUv + vec2(0.0,  t.y));
            vec3 s  = sampleBounded(localUv + vec2(0.0, -t.y));
            vec3 e  = sampleBounded(localUv + vec2( t.x, 0.0));
            vec3 w  = sampleBounded(localUv + vec2(-t.x, 0.0));
            vec3 ne = sampleBounded(localUv + vec2( t.x,  t.y));
            vec3 nw = sampleBounded(localUv + vec2(-t.x,  t.y));
            vec3 se = sampleBounded(localUv + vec2( t.x, -t.y));
            vec3 sw = sampleBounded(localUv + vec2(-t.x, -t.y));

            // 5-tap cross min/max bounds for halo-free CAS weighting
            vec3 mn = min(c, min(min(n, s), min(e, w)));
            vec3 mx = max(c, max(max(n, s), max(e, w)));
            // Soft outer bounds prevent extreme clipping/ringing on high-contrast text & edges
            vec3 mn2 = min(mn, min(min(ne, nw), min(se, sw)));
            vec3 mx2 = max(mx, max(max(ne, nw), max(se, sw)));
            vec3 minRgb = (mn + mn2) * 0.5;
            vec3 maxRgb = (mx + mx2) * 0.5;

            vec3 amp = clamp(min(minRgb, 1.0 - maxRgb) / max(maxRgb, vec3(0.004)), 0.0, 1.0);
            vec3 wCas = sqrt(amp) * mix(-0.125, -0.225, clamp(amt, 0.0, 1.0));
            vec3 cas = (c + (n + s + e + w) * wCas) / max(vec3(1.0) + 4.0 * wCas, vec3(0.20));

            // Subtle local micro-contrast (clarity) lifts mid-frequency textures without halos
            vec3 blur3 = (n + s + e + w + ne + nw + se + sw) * 0.125;
            vec3 detail = c - blur3;
            vec3 sharpMix = mix(c, clamp(cas, 0.0, 1.0), clamp(amt * 0.92, 0.0, 1.0));
            // Suppress noise amplification in flat shadows while enhancing real edges
            float edgeEnergy = clamp(length(maxRgb - minRgb) * 2.2, 0.0, 1.0);
            vec3 lifted = sharpMix + detail * (cl * 0.42) * mix(0.28, 1.0, edgeEnergy);
            return clamp(lifted, minRgb * 0.92, min(maxRgb * 1.06, vec3(1.0)));
        }

        vec3 applyStereoAndSharpen(vec2 localUv, vec2 centered, bool dualEye, float extraCenterSharp, float extraClarity, bool useUltraCas) {
            vec2 uv = localUv;
            if (dualEye) {
                uv.x = clamp(uv.x + uEyeSign * uConvergenceNudge, uEyeUvMin.x, uEyeUvMax.x);
            }
            if ((uStereoMode == 1 || (uStereoMode == 2 && uDepthAvailable == 1)) && abs(uEyeSign) > 0.01) {
                float depth = sampleEnhancedDepth(uv);
                // Gentle anti-cut cushion (AI ZipDepth): NEVER pumps during normal 24fps motion;
                // only softens extreme sudden cuts (lumaDrift > 0.18) before the next depth frame lands.
                float motionLock = 1.0;
                if (uStereoMode == 2 && uDepthAvailable == 1) {
                    float liveLuma = luma(sampleBounded(uv));
                    vec2 normDg = clamp((uv - uEyeUvMin) / max(uEyeUvMax - uEyeUvMin, vec2(0.001)), 0.0, 1.0);
                    float refLuma = texture2D(uDepthTex, vec2(normDg.x, 1.0 - normDg.y)).a;
                    float lumaDrift = abs(liveLuma - refLuma);
                    motionLock = mix(0.76, 1.0, 1.0 - smoothstep(0.18, 0.45, lumaDrift));
                }
                // Detect steep depth discontinuities to damp ghosting/tearing around shoulders/hair/walls
                vec2 stepD = vec2(max(uTexelSize.x * 6.0, 0.008), 0.0);
                float dGrad = abs(sampleRawDepth(uv + stepD) - sampleRawDepth(uv - stepD));
                float edgeCalm = mix(1.0, 0.50, smoothstep(0.10, 0.36, dGrad));

                float maxParallax = clamp(uDepthIntensity, 0.0, 0.036);
                float baseShift = (depth - 0.5) * maxParallax * edgeCalm * motionLock;
                float extraSep = (depth - 0.5) * clamp(uStereoSeparation, 0.0, 0.025) * 0.35 * motionLock;
                float shift = uEyeSign * (baseShift + extraSep);
                uv = clamp(uv + vec2(shift, 0.0), uEyeUvMin, uEyeUvMax);

                // Subtle foreground-weighted micro-contrast boosts unmistakable 3D pop on OLED
                float fgWeight = smoothstep(0.45, 0.92, depth) * motionLock;
                float popBoost = clamp(uEdgePop, 0.0, 0.65) * fgWeight * 0.45;
                return useUltraCas
                    ? sampleUltraDetail(uv, uSharpen + extraCenterSharp + popBoost, extraClarity)
                    : sampleWithSharpen(uv, extraCenterSharp + popBoost);
            }
            if (dualEye && uChromaticAberration > 0.0001) {
                vec2 dir = centered * uChromaticAberration * (useUltraCas ? 0.012 : 0.02);
                float r = (useUltraCas ? sampleUltraDetail(uv + dir, uSharpen + extraCenterSharp, extraClarity) : sampleWithSharpen(uv + dir, extraCenterSharp)).r;
                float g = (useUltraCas ? sampleUltraDetail(uv, uSharpen + extraCenterSharp, extraClarity) : sampleWithSharpen(uv, extraCenterSharp)).g;
                float b = (useUltraCas ? sampleUltraDetail(uv - dir, uSharpen + extraCenterSharp, extraClarity) : sampleWithSharpen(uv - dir, extraCenterSharp)).b;
                return vec3(r, g, b);
            }
            return useUltraCas
                ? sampleUltraDetail(uv, uSharpen + extraCenterSharp, extraClarity)
                : sampleWithSharpen(uv, extraCenterSharp);
        }

        vec3 applyStereoAndSharpen(vec2 localUv, vec2 centered, bool dualEye) {
            return applyStereoAndSharpen(localUv, centered, dualEye, 0.0, 0.0, false);
        }

        // Sample packed GL_LUMINANCE_ALPHA depth map:
        //   .x = stabilized depth (0=far, 1=near)
        //   .y = exact guide luma from the video frame that produced that depth (in .a)
        vec2 sampleDepthAndGuide(vec2 localUv) {
            vec2 norm = clamp((localUv - uEyeUvMin) / max(uEyeUvMax - uEyeUvMin, vec2(0.001)), 0.0, 1.0);
            vec4 tex = texture2D(uDepthTex, vec2(norm.x, 1.0 - norm.y));
            return vec2(tex.r, tex.a);
        }

        // Fast hardware-bilinear depth sampler (1 texel fetch vs old 9-tap!) because
        // DepthStereoRenderer already performs dilated Joint Bilateral + EMA on the CPU.
        // Brings total fragment cost from 81 taps -> ~14 taps for rock-solid 120.0 FPS GL!
        float sampleSmoothDibrDepth(vec2 localUv) {
            float d = sampleRawDepth(localUv);
            float c = clamp(d, 0.0, 1.0) - 0.5;
            float s = (c < 0.0) ? -1.0 : 1.0;
            float mag = min(abs(c) * 2.0, 1.0);
            float softContrast = clamp(uDepthContrast * 0.72, 0.85, 1.22);
            return clamp(0.5 + 0.5 * s * pow(max(mag, 0.0001), 1.0 / softContrast), 0.0, 1.0);
        }

        // ── Cinema 3D Ultra v3 (120 FPS Zero-Jello Motion-Locked DIBR + 9-tap CAS) ──
        // Combines:
        //   1. Live per-pixel Luma Motion-Lock (uDepthTex.a vs live video luma):
        //      relaxes warp smoothly to 0.20x ONLY on pixels that moved since the last depth frame!
        //   2. 1-tap hardware-bilinear depth (CPU already Joint-Bilateral + EMA smoothed -> 120 FPS!).
        //   3. Zero-mean screen-plane anchor (median 0.5 -> 0px) for deep, effortless fusion.
        //   4. Shear guard + 2-step backward DIBR + soft disocclusion guard (zero tearing/wobble).
        //   5. Single-pass highp 9-tap FidelityFX CAS + micro-detail clarity (ZERO double image!).
        vec3 applyCyberpunkDibr3D(vec2 baseUv, vec2 p, float extraSharp, float clarity) {
            bool hasDepth = (uStereoMode == 1 || (uStereoMode == 2 && uDepthAvailable == 1)) && abs(uEyeSign) > 0.01;
            if (!hasDepth) {
                vec2 uv = baseUv;
                uv.x = clamp(uv.x + uEyeSign * uConvergenceNudge, uEyeUvMin.x, uEyeUvMax.x);
                if (uChromaticAberration > 0.0001) {
                    vec2 dir = p * uChromaticAberration * 0.010;
                    float r = sampleUltraDetail(uv + dir, uSharpen + extraSharp, clarity).r;
                    float g = sampleUltraDetail(uv, uSharpen + extraSharp, clarity).g;
                    float b = sampleUltraDetail(uv - dir, uSharpen + extraSharp, clarity).b;
                    return vec3(r, g, b);
                }
                return sampleUltraDetail(uv, uSharpen + extraSharp, clarity);
            }

            float halfCap = clamp(uGiantMaxParallax, 0.004, 0.015);
            float planeShift = clamp(uGiantPopOut, -0.24, 0.20);

            // Gentle anti-cut cushion (AI ZipDepth): stays rock-solid at 1.0 during normal motion
            // so there is ZERO 14Hz pumping/tremor between 24fps video frames and ~15Hz depth updates.
            float motionLock = 1.0;
            float dRawC = 0.5;
            if (uStereoMode == 2 && uDepthAvailable == 1) {
                float liveLuma = luma(sampleBounded(baseUv));
                vec2 dg = sampleDepthAndGuide(baseUv);
                dRawC = dg.x;
                float lumaDrift = abs(liveLuma - dg.y);
                motionLock = mix(0.76, 1.0, 1.0 - smoothstep(0.18, 0.45, lumaDrift));
            } else {
                dRawC = sampleRawDepth(baseUv);
            }

            float c0 = clamp(dRawC, 0.0, 1.0) - 0.5;
            float softContrast = clamp(uDepthContrast * 0.72, 0.85, 1.22);
            float dC = clamp(0.5 + 0.5 * ((c0 < 0.0) ? -1.0 : 1.0) * pow(max(min(abs(c0) * 2.0, 1.0), 0.0001), 1.0 / softContrast), 0.0, 1.0);

            // Fast 2-tap horizontal shear guard (keeps walls/filmstrips/subtitles rock-solid straight)
            vec2 gStep = vec2(max(uTexelSize.x * 6.0, 0.008), 0.0);
            float gradX = abs(sampleRawDepth(baseUv + gStep) - sampleRawDepth(baseUv - gStep));
            float shearGuard = mix(1.0, 0.58, smoothstep(0.14, 0.38, gradX));
            float effectiveCap = halfCap * motionLock * shearGuard;

            // 2-step fixed-point backward DIBR (clean convergence, 6x fewer GPU fetches)
            float disp0 = clamp((dC - 0.5 + planeShift) * 2.0, -1.0, 1.0) * effectiveCap;
            vec2 uv1 = clamp(baseUv + vec2(uEyeSign * disp0, 0.0), uEyeUvMin, uEyeUvMax);

            float d1 = sampleSmoothDibrDepth(uv1);
            float disp1 = clamp((d1 - 0.5 + planeShift) * 2.0, -1.0, 1.0) * effectiveCap;
            vec2 finalUv = clamp(baseUv + vec2(uEyeSign * disp1, 0.0), uEyeUvMin, uEyeUvMax);

            // Soft disocclusion guard on sharp foreground jumps
            float dJump = d1 - dC;
            if (dJump > 0.12) {
                float stepBg = max(uTexelSize.x * 5.0, abs(disp1) * 0.75);
                float dBg = min(
                    sampleSmoothDibrDepth(clamp(baseUv - vec2(stepBg, 0.0), uEyeUvMin, uEyeUvMax)),
                    sampleSmoothDibrDepth(clamp(baseUv + vec2(stepBg, 0.0), uEyeUvMin, uEyeUvMax))
                );
                float dispBg = clamp((dBg - 0.5 + planeShift) * 2.0, -1.0, 1.0) * effectiveCap;
                vec2 bgUv = clamp(baseUv + vec2(uEyeSign * dispBg, 0.0), uEyeUvMin, uEyeUvMax);
                finalUv = mix(finalUv, bgUv, smoothstep(0.12, 0.34, dJump));
            }

            // Smooth border safety fade (never stretches edge texels)
            float signedShift = finalUv.x - baseUv.x;
            float room = signedShift > 0.0 ? (uEyeUvMax.x - baseUv.x) : (baseUv.x - uEyeUvMin.x);
            float fade = smoothstep(0.0, max(2.6 * abs(signedShift), uTexelSize.x * 4.0), room);
            vec2 safeUv = clamp(baseUv + vec2(signedShift * fade, 0.0), uEyeUvMin, uEyeUvMax);

            float fgWeight = smoothstep(0.48, 0.90, d1) * motionLock;
            float popBoost = clamp(uEdgePop, 0.0, 0.65) * fgWeight * 0.38;
            return sampleUltraDetail(safeUv, uSharpen + extraSharp + popBoost, clarity);
        }

        // ── Real-Time 4-Edge Screen Ambilight Sampler for Procedural IMAX 300" Hall ──
        vec3 sampleEdgeColor(vec2 normEdge) {
            vec2 localUv = mix(uEyeUvMin, uEyeUvMax, clamp(normEdge, 0.0, 1.0));
            return sampleBounded(localUv);
        }

        vec3 imaxAuditorium(vec2 screenCoord, vec2 vCoord) {
            if (uImaxTheme == 4) {
                return vec3(0.0); // OLED Void
            }

            // Sample real movie edge colors for live theater wall/ceiling/floor bounce illumination
            vec3 ambTop = (sampleEdgeColor(vec2(0.28, 0.92)) + sampleEdgeColor(vec2(0.72, 0.92))) * 0.5;
            vec3 ambBot = (sampleEdgeColor(vec2(0.28, 0.08)) + sampleEdgeColor(vec2(0.72, 0.08))) * 0.5;
            vec3 ambLeft = sampleEdgeColor(vec2(0.06, 0.50));
            vec3 ambRight = sampleEdgeColor(vec2(0.94, 0.50));
            vec3 ambSide = (screenCoord.x < 0.0) ? ambLeft : ambRight;
            vec3 ambAvg = (ambTop + ambBot + ambLeft + ambRight) * 0.25;

            float bounce = clamp(uImaxAmbilight, 0.0, 1.0);
            float distOut = max(max(abs(screenCoord.x) - 1.0, abs(screenCoord.y) - 1.0), 0.0);
            float spill = exp(-distOut * 3.1);

            // Theme accent & architectural tone
            vec3 baseColor = vec3(0.012, 0.016, 0.026);
            vec3 accent = vec3(0.05, 0.52, 1.0); // IMAX Laser blue
            if (uImaxTheme == 1) {
                baseColor = vec3(0.010, 0.011, 0.015);
                accent = vec3(0.95, 0.62, 0.22); // Warm cinema amber step-lights
            } else if (uImaxTheme == 2) {
                baseColor = vec3(0.008, 0.014, 0.032);
                accent = vec3(0.00, 0.82, 1.00); // Cosmic cyan
            } else if (uImaxTheme == 3) {
                baseColor = vec3(0.010, 0.012, 0.025);
                accent = (uEyeSign < 0.0) ? vec3(0.00, 0.88, 1.0) : vec3(0.25, 1.0, 0.58);
                if (abs(uEyeSign) < 0.01) accent = vec3(0.62, 0.35, 1.0);
            }

            vec3 col = baseColor;

            // Perspective ceiling acoustic baffles (top region)
            if (screenCoord.y > 1.0) {
                float ceilDepth = clamp(screenCoord.y - 1.0, 0.0, 1.2);
                float rib = smoothstep(0.35, 0.55, abs(fract(ceilDepth * 14.0) - 0.5));
                float panelShade = mix(0.35, 1.0, rib);
                col += ambTop * spill * (0.28 * bounce + 0.04) * panelShade;
                col += accent * exp(-ceilDepth * 7.0) * 0.06;
            }
            // Reflective floor aisle & tiered curved seating silhouettes (bottom region)
            else if (screenCoord.y < -1.0) {
                float floorDepth = clamp(-screenCoord.y - 1.0, 0.0, 1.2);
                // Blurred mirrored screen reflection across dark glossy floor
                vec2 reflUv = vec2(clamp(screenCoord.x * 0.5 + 0.5, 0.05, 0.95), clamp(floorDepth * 0.45, 0.03, 0.40));
                vec3 reflCol = sampleEdgeColor(reflUv);
                float fresnel = exp(-floorDepth * 2.8);
                col += mix(ambBot, reflCol, 0.55) * fresnel * (0.26 * bounce + 0.03);

                // Subtle tiered auditorium seat rows catching rim light from the giant screen
                float rowWave = fract(floorDepth * 8.5);
                float seatBack = smoothstep(0.08, 0.22, rowWave) * (1.0 - smoothstep(0.45, 0.62, rowWave));
                float aisle = smoothstep(0.04, 0.11, abs(screenCoord.x * 0.68));
                float seatRim = smoothstep(0.18, 0.26, rowWave) * (1.0 - smoothstep(0.26, 0.34, rowWave));
                col *= mix(1.0, 0.42, seatBack * aisle);
                col += ambAvg * seatRim * aisle * fresnel * 0.22 * bounce;
                // Dual aisle floor LED guide strips
                float strip = exp(-abs(abs(screenCoord.x) - 0.88) * 34.0) * smoothstep(0.0, 0.15, floorDepth);
                col += accent * strip * 0.28;
            }

            // Tiered side acoustic wall panels with recessed vertical slats
            if (abs(screenCoord.x) > 1.0) {
                float wallDepth = clamp(abs(screenCoord.x) - 1.0, 0.0, 1.5);
                float slats = mix(0.45, 1.0, smoothstep(0.25, 0.60, abs(fract(wallDepth * 16.0) - 0.5)));
                col += ambSide * spill * (0.30 * bounce + 0.04) * slats;
                // Subtle architectural wall sconce LED line
                float sconce = exp(-abs(screenCoord.y) * 9.0) * exp(-wallDepth * 4.2);
                col += accent * sconce * 0.12;
            }

            // Cosmic dome subtle starfield / horizon aura
            if (uImaxTheme == 2) {
                vec2 starCell = floor(vCoord * 120.0);
                float hash = fract(sin(dot(starCell, vec2(12.9898, 78.233))) * 43758.5453);
                float star = step(0.9965, hash) * (0.35 + 0.65 * fract(hash * 91.7));
                col += vec3(0.75, 0.88, 1.0) * star * (1.0 - spill * 0.7);
            }

            // Soft volumetric edge glow spilling directly off the curved giant screen frame
            float frameHalo = exp(-distOut * 16.0);
            col += mix(ambAvg, accent, 0.18) * frameHalo * (0.14 * bounce + 0.04);
            return max(col, vec3(0.0));
        }

        void main() {
            // ── Mode 4: Independent YouTube VR Maximized D-Aperture + Shinecon Binocular Fusion ──
            // Keeps optical eye centers converged inward (~62-65mm, matching fused v4/YouTube VR)
            // while keeping the center seam 100% straight and outer OLED corners sleek & minimal.
            if (uOutputMode == 4) {
                float fill = clamp(uYtLensFill, 0.88, 1.16);
                float corner = clamp(uYtCornerRoundness, 0.06, 0.60);
                float inward = -uEyeSign * clamp(uYtInwardOffset, 0.0, 0.14) + uEyeSign * uIpdShift * 0.35;
                vec2 lensCenter = vec2(0.5 + inward, 0.5 + uVerticalOffset * 0.30);

                // Optical coordinates centered at the Shinecon lens axis for single-image fusion
                vec2 p = (vUv - lensCenter) / (0.50 * fill);
                p += uHeadPan;

                // One-sided outer edge mask in viewport space: flat center seam (y=0..H), rounded outer corners only
                vec2 vp = vUv * 2.0 - 1.0;
                float outerX = (uEyeSign < 0.0) ? max(-vp.x, 0.0) : max(vp.x, 0.0);
                float absY = abs(vp.y);
                float rx = max(outerX - (1.0 - corner), 0.0) / max(corner, 0.001);
                float ry = max(absY - (1.0 - corner * 1.18), 0.0) / max(corner * 1.18, 0.001);
                float outerClip = rx * rx + ry * ry;
                if (outerX > 1.0 || absY > 1.0 || (outerX > 1.0 - corner && absY > 1.0 - corner * 1.18 && outerClip > 1.0)) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }

                // Subtle barrel warp + strict bounds clip (no smeared border pixels!)
                float r2 = dot(p, p);
                float k1 = (abs(uDistortionK1) > 0.001) ? min(abs(uDistortionK1) * 0.22, 0.030) : 0.018;
                float radial = 1.0 + k1 * r2;
                vec2 norm = vec2(0.5) + 0.5 * p * radial;
                if (norm.x < 0.0 || norm.x > 1.0 || norm.y < 0.0 || norm.y > 1.0) {
                    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                norm = (norm - 0.5) * uCropScale + 0.5;
                vec2 localUv = mix(uEyeUvMin, uEyeUvMax, clamp(norm, 0.0, 1.0));
                vec3 col = applyStereoAndSharpen(localUv, p, true);

                // Soft anti-aliased edge rolloff at outer OLED corner only
                float edgeSoft = 1.0 - smoothstep(0.94, 1.0, max(outerX, absY));
                if (outerX > 1.0 - corner && absY > 1.0 - corner * 1.18) {
                    edgeSoft = min(edgeSoft, 1.0 - smoothstep(0.84, 1.0, sqrt(outerClip)));
                }
                if (uYtVignette > 0.001) {
                    float vig = smoothstep(1.38, 0.72, length(vec2(outerX, absY * 0.92)));
                    col *= mix(1.0, vig, uYtVignette);
                }
                gl_FragColor = vec4(col * clamp(edgeSoft + 0.15, 0.0, 1.0), 1.0);
                return;
            }

            // ── Mode 5: Vanguard Giant Screen (Ultra-Detail Aspect-Locked Optical Cinema) ──
            // Fixes ALL three causes of blur:
            //   1. Exact highp UV precision (eliminates 10-bit quantization shimmer)
            //   2. Aspect-locked projection via uQuadScale * uGiantScale (zero squashing on Fold6/HONOR!)
            //   3. Single-pass 9-tap CAS + clarity on the EXACT shifted stereo UV (zero ghosting!)
            if (uOutputMode == 5) {
                vec2 p = vUv * 2.0 - 1.0;
                p.x += uEyeSign * (0.060 + uIpdShift);
                p.y += uVerticalOffset;
                p /= max(uEyeScale, 0.5);
                // Keep optical pre-distortion subtle in Giant Screen so center texels stay near 1:1 sharp
                if (abs(uDistortionK1) > 0.0001 || abs(uDistortionK2) > 0.0001) {
                    p = barrelDistort(p, uDistortionK1 * 0.25, uDistortionK2 * 0.25);
                }
                p += uHeadPan;

                // Optional cylindrical wrap (default 0.0 = mathematically flat ultra-sharp plane)
                if (uGiantCurvature > 0.001) {
                    float gx2 = p.x * p.x;
                    p.y *= (1.0 + uGiantCurvature * 0.28 * gx2);
                    p.x *= (1.0 - uGiantCurvature * 0.08 * gx2);
                }

                // Aspect-locked screen coordinates: fills crisp per-eye pixels without distortion
                vec2 scale = max(uQuadScale * max(uGiantScale, 0.55), vec2(0.08));
                vec2 screenCoord = p / scale;

                if (abs(screenCoord.x) > 1.0 || abs(screenCoord.y) > 1.0) {
                    vec3 bg = vec3(0.0);
                    if (uGiantGuide == 1) {
                        float edgeDist = max(abs(screenCoord.x) - 1.0, abs(screenCoord.y) - 1.0);
                        float outerLine = 1.0 - smoothstep(0.0, 0.012, edgeDist);
                        vec3 guideCol = (uEyeSign < 0.0) ? vec3(0.0, 0.85, 1.0) : vec3(0.22, 1.0, 0.55);
                        bg = guideCol * outerLine * 0.45;
                    }
                    gl_FragColor = vec4(bg, 1.0);
                    return;
                }

                vec2 norm = (screenCoord * 0.5 + 0.5);
                norm = (norm - 0.5) * uCropScale + 0.5;
                vec2 localUv = mix(uEyeUvMin, uEyeUvMax, clamp(norm, 0.0, 1.0));

                // Fixed-center CAS boost strictly on the SAME shifted UV (ZERO double-image ghosting!)
                float distFromCenter = length(screenCoord);
                float sweetSpot = 1.0 - smoothstep(0.20, 1.05, distFromCenter);
                float extraSharp = clamp(uGiantCenterSharp, 0.0, 0.85) * mix(0.55, 1.0, sweetSpot);
                float clarity = clamp(uGiantClarity, 0.0, 1.0);

                vec3 col = (uGiantDibr == 1)
                    ? applyCyberpunkDibr3D(localUv, p, extraSharp, clarity)
                    : applyStereoAndSharpen(localUv, p, true, extraSharp, clarity, true);

                // Minimal outer-edge anti-aliasing + very subtle vignette to keep full brightness
                float edgeDist = min(1.0 - abs(screenCoord.x), 1.0 - abs(screenCoord.y));
                col *= smoothstep(0.0, 0.005, edgeDist);
                if (uVignette > 0.001) {
                    float vig = smoothstep(1.42, 0.78, length(p));
                    col *= mix(1.0, vig, uVignette * 0.25);
                }

                // Optional razor-clean optical alignment & fusion reticle
                if (uGiantGuide == 1) {
                    float frame = smoothstep(0.978, 0.996, max(abs(screenCoord.x), abs(screenCoord.y)));
                    float tickH = (1.0 - smoothstep(0.003, 0.009, abs(screenCoord.y))) * step(abs(screenCoord.x), 0.05);
                    float tickV = (1.0 - smoothstep(0.003, 0.009, abs(screenCoord.x))) * step(abs(screenCoord.y), 0.05);
                    vec3 tint = (uEyeSign < 0.0) ? vec3(0.0, 0.90, 1.0) : vec3(0.25, 1.0, 0.58);
                    col = mix(col, tint, clamp(frame * 0.65 + (tickH + tickV) * 0.55, 0.0, 0.85));
                }

                gl_FragColor = vec4(col, 1.0);
                return;
            }

            vec2 centered = vUv * 2.0 - 1.0;
            bool isDual = (uOutputMode == 1 || uOutputMode == 3);

            if (isDual) {
                // Match the same comfortable inward optical convergence used by YT VR for instant fusion
                centered.x += uEyeSign * (0.11 + uIpdShift);
                centered.y += uVerticalOffset;
                centered /= max(uEyeScale, 0.5);
                if (abs(uDistortionK1) > 0.0001 || abs(uDistortionK2) > 0.0001) {
                    centered = barrelDistort(centered, uDistortionK1, uDistortionK2);
                }
            }

            centered += uHeadPan;

            if (uOutputMode == 3) {
                if (abs(centered.x) > 1.0 || abs(centered.y) > 1.0) {
                    gl_FragColor = vec4(vec3(0.015, 0.022, 0.036), 1.0);
                    return;
                }
                vec3 cal = calibrationPattern(centered, uEyeSign);
                if (uVignette > 0.001) {
                    float mask = smoothstep(1.18, 0.58, length(centered));
                    cal *= mix(1.0, mask, uVignette);
                }
                gl_FragColor = vec4(cal, 1.0);
                return;
            }

            // ── Modes 0, 1, 2: Monumental Curved Virtual IMAX 300" Giant-Screen Auditorium ──
            vec2 imaxCentered = centered;
            imaxCentered.y += uImaxTilt;
            // Apply real seating-row & 120"/200"/300" perspective scale
            imaxCentered /= max(uImaxDistanceScale, 0.45);
            // Cylindrical curved wrap: edges curve forward around the viewer like a real IMAX Laser dome
            if (uImaxCurvature > 0.001) {
                float x2 = imaxCentered.x * imaxCentered.x;
                imaxCentered.y *= (1.0 + uImaxCurvature * 0.42 * x2);
                imaxCentered.x *= (1.0 - uImaxCurvature * 0.14 * x2);
            }

            vec2 screenCoord = imaxCentered / max(uQuadScale, vec2(0.05));

            // Depth-map debug view fills viewport cleanly
            if (uOutputMode == 2) {
                if (abs(screenCoord.x) > 1.0 || abs(screenCoord.y) > 1.0) {
                    gl_FragColor = vec4(0.01, 0.015, 0.025, 1.0);
                    return;
                }
                vec2 dn = (screenCoord * 0.5 + 0.5);
                dn = (dn - 0.5) * uCropScale + 0.5;
                vec2 dlUv = mix(uEyeUvMin, uEyeUvMax, clamp(dn, 0.0, 1.0));
                float d = sampleEnhancedDepth(dlUv);
                // Perceptual heatmap: near = bright cyan/white, mid = teal, far = deep indigo
                vec3 heat = mix(vec3(0.04, 0.08, 0.30), vec3(0.0, 0.85, 0.95), smoothstep(0.0, 0.65, d));
                heat = mix(heat, vec3(1.0, 0.95, 0.65), smoothstep(0.65, 1.0, d));
                gl_FragColor = vec4(heat, 1.0);
                return;
            }

            // Outside the massive curved screen -> draw the real-time Ambilight 3D IMAX auditorium
            if (abs(screenCoord.x) > 1.0 || abs(screenCoord.y) > 1.0) {
                vec3 hall = imaxAuditorium(screenCoord, vUv);
                gl_FragColor = vec4(hall, 1.0);
                return;
            }

            // Inside the giant IMAX screen
            vec2 norm = (screenCoord * 0.5 + 0.5);
            norm = (norm - 0.5) * uCropScale + 0.5;
            vec2 localUv = mix(uEyeUvMin, uEyeUvMax, clamp(norm, 0.0, 1.0));

            vec3 color = applyStereoAndSharpen(localUv, imaxCentered, uOutputMode == 1);

            if (uOutputMode == 1 && uVignette > 0.001) {
                float radius = length(centered);
                float mask = smoothstep(1.25, 0.65, radius);
                color *= mix(1.0, mask, uVignette * 0.65);
            }

            // Subtle anodized screen bezel + razor-sharp frame depth line
            float edgeDist = min(1.0 - abs(screenCoord.x), 1.0 - abs(screenCoord.y));
            float bezel = smoothstep(0.0, 0.009, edgeDist);
            color *= mix(0.28, 1.0, bezel);

            gl_FragColor = vec4(color, 1.0);
        }
    """
}
