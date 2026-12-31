---
name: vanguard-xr-and-recordshield
description: Operational guardrails and verified architecture notes for Vanguard XR (local VR/SBS/IMAX/ZipDepth) and Elysium Record Shield (dual REAR/FRONT camera, MediaStore export, background foreground services) in Elysium Vanguard AI OS.
---

# Vanguard XR & Record Shield Operating Guide

Use this skill whenever editing `android/app/src/main/kotlin/com/elysium/vanguard/xr/`, `android/app/src/main/java/com/elysium/depth/`, `android/integrations/recordshield/`, or `MainActivity.kt` lifecycle/navigation.

## Hard constraints

1. **Preserve `useLegacyPackaging = true`** in `android/app/build.gradle.kts`. `LocalShellManager` and `ElysiumInteractivePtySession` execute `libproot.so`, `libproot_loader.so`, and `libbusybox.so` directly from `applicationInfo.nativeLibraryDir`.
2. **Never claim 2.5D GPU or ZipDepth is native dual-camera stereo.** Keep honest labels in UI and docs.
3. **Never delete existing features or `.so` libraries** without explicit user consent.
4. **Always use `--no-daemon`** for Gradle on 8 GB RAM M1 hosts.
5. **Never break `tests/parity/ci-verify.sh`** (TS ↔ Kotlin hash parity).

## Vanguard XR notes

- **Two independent persisted configs** in `XrPreferencesStore`:
  - `XrYtVrConfig` (`lensFill`, `cornerRoundness`, `vignetteStrength`, `inwardOffset`). Keep the center seam flat (`y = 0..H`) and preserve `inwardOffset = 0.06f` default so binocular fusion stays comfortable (`~1046 px` on `2376×968`, adjustable via `IPD- / IPD 06 / IPD 08 / IPD 10`).
  - `XrImaxConfig` (`screenSize`, `seatingRow`, `curvature`, `theme`, `ambilightBounce`, `dualEyeSbs`). Procedural curved 300″ auditorium with real 4-edge Ambilight bounce.
- **Anti-jitter invariants:**
  - `DepthStereoRenderer.java`: `UPDATE_PERIOD_MS = 200L`, weighted 3×3 spatial blur, temporal EMA `TEMPORAL_BLEND_OLD = 0.75f` (reset on scene cuts).
  - `VanguardXrGlView.kt`: 3DoF `TYPE_ROTATION_VECTOR` low-pass `alpha = 0.10f` + deadzone `0.0012f`.
- **Edge-to-edge:** `MainActivity.kt` skips `Scaffold` `padding(paddingValues)` when `activeRoute == MeetDestinations.VANGUARD_XR`, and `VanguardXrPlayerOverlay.kt` sets `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS` + `WindowCompat.setDecorFitsSystemWindows(window, false)`.
- **Verification command:**
  ```bash
  ./gradlew --no-daemon :app:testDebugUnitTest --tests "com.elysium.vanguard.xr.XrStereoMathTest" :app:assembleDebug
  ```
- **Reference doc:** `docs/xr/VANGUARD_XR_ARCHITECTURE.md`.

## Elysium Record Shield notes

- **Dual camera 2-tier flow:**
  - Level 1 tries public `CameraManager.openCamera(...)` on `(backId, frontId)` even when `concurrentCameraIds` is empty (verified working on Galaxy Z Fold6 `SM-F956B`, opening `cameraId=0` and `cameraId=1` simultaneously).
  - Level 2 falls back to alternating `REAR ⇄ FRONT` 6 s segments if the HAL refuses simultaneous open.
  - Mic is exclusive on Android: `REAR` carries audio, `FRONT` is video-only.
- **Room schema v2:** `MIGRATION_1_2` adds `camera_role` (`'single'` default), `session_id`, and `description`. Keep `schemas/.../RecordShieldDatabase/2.json` committed.
- **Export & Share:**
  - `LocalVideoExporter` uses `MediaStore` (`Movies/ElysiumRecordShield`) with `REAR`/`FRONT` filenames and metadata.
  - `SharingManager` uses `FileProvider` backed by `recordshield_recordings` and `recordshield_share` in `android/app/src/main/res/xml/file_paths.xml`.
- **Background survival & no task reset:**
  - Keep `android:stopWithTask="false"` on `RecordingService` and core FGS services (`ObdForegroundService`, `CommunicationCallForegroundService`, `RideLocationTrackingService`, `ElysiumTerminalService`).
  - Keep `launchMode="singleTop"`, `alwaysRetainTaskState="true"`, and `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode"` on `MainActivity`.
  - Keep `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` declared so the 1-tap battery card launches the system exemption dialog directly.
  - Hide `ElysiumLivingCompanionOverlay` on `MeetDestinations.VANGUARD_XR` and `MeetDestinations.RECORD_SHIELD` (`"elysium_record_shield"`).
- **Verification command:**
  ```bash
  ./gradlew --no-daemon :integrations:recordshield:testDebugUnitTest :app:assembleDebug
  ```
- **Reference doc:** `docs/recordshield/RECORD_SHIELD_DUAL_AND_BACKGROUND.md`.
