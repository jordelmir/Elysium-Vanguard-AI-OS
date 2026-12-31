# MEET ELITE — Technical Architecture & Documentation

## 1. System Overview

The MEET platform operates on a localized edge-to-cloud architecture. The **Android Application** functions as the edge device, running computationally heavy tasks (protocol negotiation, stream decoding) locally. The **Web Application** serves as the administrative cloud interface, consuming data synchronized via **Supabase**.

---

## 2. Android OBD2 Engine Architecture

The core of the Android application is a highly resilient OBD2 communication engine, designed to handle extreme variance in hardware quality (specifically ELM327 clones).

### 2.1. Bluetooth Transport Layer (`BtClassicTransport.kt`)
Cloned ELM327 devices often feature corrupted or non-standard Bluetooth firmware. To ensure a connection, MEET implements a **Multi-Method Fallback Strategy**:
1. **Standard SPP (Serial Port Profile)**: Uses standard `UUID 00001101-0000-1000-8000-00805F9B34FB`.
2. **Channel 1 Reflection**: Uses Java Reflection to force connection on Bluetooth Channel 1 (highest success rate for Chinese clones).
3. **Insecure RFCOMM**: Bypasses strict Android pairing requirements for legacy adapters.

### 2.2. Session & Queue Management (`ObdSession.kt`)
The session manages state (`DISCONNECTED`, `CONNECTING`, `NEGOTIATING`, `CONNECTED`, `ERROR`) using Kotlin `StateFlow`.
- **Command Queue (`ObdCommandQueue`)**: Commands are queued asynchronously. A dedicated background coroutine processes them sequentially to prevent bus collisions.
- **Strict I/O Handling**: Bluetooth sockets on clones often report `available() == 0` even when data is in transit. The engine uses a custom blocking-read loop with 15ms-25ms CPU yields to prevent dropping bytes.
- **Fatal Error Recovery**: If an `IOException` occurs on write (Broken Pipe), the session immediately triggers `notifyChannelDead()`, gracefully halting the queue and updating the UI instead of endlessly retrying.

### 2.3. Protocol Negotiation (`ElmNegotiator.kt` & `ObdSession.kt`)
When a generic `ATSP0` (Auto Search) command fails on low-end adapters, MEET performs an aggressive manual protocol forcing:
- **Attempt 1 & 2**: Standard automatic handshake.
- **Attempt 3**: Forced `ATSP6` (CAN 11-bit / 500K) — The standard for >90% of post-2008 vehicles.
- **Attempt 4**: Forced `ATSP7` (CAN 29-bit / 500K) — Heavy-duty and specific OEM protocols.
- **Fallback**: Iterates through ISO and SAE legacy protocols.

### 2.4. Anti-Timeout Protection (`KeepAliveManager.kt`)
Many ECUs and ELM chips enter a sleep state if no commands are sent for 2-3 seconds. The `KeepAliveManager` monitors the read buffer. If 1800ms pass without traffic, it injects an `0100` ping directly into the transmission stream, bypassing the queue to keep the CAN bus awake.

### 2.5. Cyber-Termux & Local API Server Integration (`LocalShellManager.kt`)
MEET v3.6.0 introduces the **Cyber-Termux Android Terminal**, a 100% real interactive `/system/bin/sh` shell sandbox (`context.filesDir/home`) that runs completely offline:
1. **Pre-packaged BusyBox**: Bundles static `libbusybox.so` inside native libraries (`jniLibs/arm64-v8a/`), which is automatically extracted by the OS package manager to `nativeLibraryDir` with execute permissions, bypassing Android 10+ W^X policies.
2. **Dynamic Symlink Engine**: Rebuilds utility symlinks in the virtual `bin/` directory on application startup, avoiding stale references when package hash directories change on update.
3. **Local Control API Server (Port 8082)**: Runs a local Ktor web server that exposes:
   - `GET /api/telemetry`: Current OBD-II values and sensor fusion data.
   - `POST /api/db`: Performs direct SQL queries on the local SQLite database (`meet_dtc.db`).
   - `POST /api/ai`: Queries Gemini Pro with live telemetry context.
   - `POST /api/obd`: Transmits raw commands directly to the OBD-II adapter.
4. **Relocatable CLI Scripts**: Injects helper scripts (`db`, `ai`, `telemetry`, `obd-send`, and guides for `node`/`npm`/`npx`) into the virtual shell path (`context.filesDir/bin`).

---

## 3. Data Flow & Persistence

### 3.1. Live Telemetry Pipeline
- Commands are dispatched to request PIDs (e.g., `01 0C` for RPM).
- Responses are cleaned (removing `\r`, `>`, and `SEARCHING` artifacts).
- The hex payloads are routed to `DtcDecoder` and emitted to the `ObdSession.liveData` map as `Float` values.
- `ObdForegroundService` collects this `StateFlow` to update the Android Notification bar in real-time, even when the app is backgrounded.

### 3.2. Trip Analytics (`TripManager.kt`)
The `TripManager` listens to the telemetry stream and tracks:
- **Duration & Distance**
- **Peak Metrics** (Max RPM, Max Speed, Max Temperature).
- **Eco-Score Engine**: Analyzes harsh accelerations (speed delta > 10km/h per 2s) and high RPM percentages to grade driving behavior mathematically.

### 3.3. Database & Cloud Synchronization
- **Local (Room DB)**: Vehicles and Sessions are immediately written to an encrypted local SQLite database.
- **Remote (Supabase)**: `SupabaseClient` manages the synchronization layer. When a trip ends, the `SessionLogRepository` marshals the JSON snapshot of the diagnostic data and pushes it to PostgreSQL via the PostgREST API.

---

## 4. UI/UX Design System (MEET ELITE)

Both platforms strictly adhere to the "Neon Cyan" futuristic design language.
- **Color Palette**: Dark charcoal backgrounds (`#0a0a0a`), deep blues (`#111827`), and striking cyan accents (`#00f0ff` / `rgb(6, 182, 212)`).
- **Glassmorphism**: Translucent panels with background blur to convey a sophisticated, high-tech interface.
- **Feedback**: Immediate visual reactivity. Buttons feature glow-on-hover, and connection statuses pulse (Connecting: Yellow, Connected: Green/Cyan, Error: Red).

---
 
## 5. PDF Report Generation & AI Diagnostics (v2.2.0)
 
MEET v2.2.0 introduces the **Elite Diagnostic Report**, a professional-grade PDF document generated directly on the device using the Android `PdfDocument` API.
 
### 5.1. Waveform Analysis Engine
- **Real-time Plotting**: The engine converts telemetry history into high-fidelity SVG-like paths on the PDF canvas.
- **AI-Driven Anomaly Highlighting**: If MEET AI detects a non-linear behavior or sensor drift, the specific graph is automatically rendered in **Neon Red** with an "AI DETECTED" tag and a predictive insight summary.
- **Multi-Page Management**: A dynamic pagination system ensures that long telemetry streams and multiple detected DTCs are gracefully distributed across pages with consistent headers and footers.
 
### 5.2. MEET AI Elite Predictor
- **Predictive Health Score**: A weighted algorithm calculates a score from 0-100 based on active DTCs, pending codes, and live sensor anomalies.
- **Anomalous PID Detection**: Using Gemini-integrated analysis, the system identifies "silent" failures (e.g., fuel trims trending lean before a P0171 is set) and provides actionable repair recommendations.
 
---
 
## 6. Production Workflow & Deployment
 
### 6.1. Build & Versioning
- **Android Build**: Compiled via `./gradlew assembleRelease` for signed production APKs and `./gradlew assembleDebug` for testing.
- **Binary Storage**: Latest stable APKs are archived in the `/releases` directory of the repository for internal distribution.
- **Version Sync**: Current production: Android `4.23.1` (`versionCode 51`).
 
### 6.2. CI/CD Integration
- **Git Flow**: All feature patches are synchronized to the `main` branch.
- **Verification**: Every production-grade build undergoes a local compilation check to ensure logic integrity before being pushed to the global repository.

---

## 7. Account Isolation & MEET Rides Security (v4.23.1)

### 7.1. Session Identity Policy (`AuthSessionIdentityPolicy`)
Multi-device testing exposed a critical session leak: login only verified that *some* session existed, not that the session matched the requested email. v4.23.1 enforces:
- **Exact email match**: Normalized comparison between the requested email and the authenticated session's email.
- **Stale session invalidation**: If a previous session belongs to a different account, it is signed out and local provisioning is cleared *before* attempting authentication.
- **Fail-closed on mismatch**: Post-login exceptions only grant access if the authenticated session's email matches; otherwise the session is destroyed.

### 7.2. Ride Actor Ownership by Principal
Ride verification records (driver and passenger) were previously indexed by `localDeviceId`, meaning two accounts on the same phone could inherit each other's verification status. Now:
- **Records keyed by `activePrincipal.id`**: The authenticated Supabase user ID, not the device fingerprint.
- **Trust Center sync by actor**: `refreshOwnTrustDecisions()` and `syncPendingTrustApplications()` query and update by the authenticated principal.
- **No automatic reassignment**: Ambiguous legacy records indexed by device ID are not silently reassigned to a new account.

### 7.3. Responsive Rides Gateway
The `RideFirstAccessGateway` uses `BoxWithConstraints` to adapt to screen dimensions:
- **Compact mode** (`< 600dp height` or `< 360dp width`): Reduced padding (16dp), smaller icons (60dp/31dp), tighter spacing (10dp), smaller title (17sp).
- **Standard mode**: Full padding (22dp/26dp), large icons (82dp/42dp), 14dp spacing, 20sp title.
- **Scrollable content**: The card column uses `verticalScroll` to prevent content clipping on small screens.
- **Max width cap**: 560dp prevents the card from stretching absurdly on tablets.

### 7.4. Legacy Schema Guard (`MarketplaceCloudSyncPolicy`)
The marketplace sync loop previously polled `service_requests` / `service_bids` tables every 10 seconds. If the remote database doesn't have these legacy tables, the policy now:
- Detects the "relation does not exist" error pattern.
- Disables cloud polling for the remainder of the session.
- Preserves local data availability without repeated error logging.

---

## 8. Release History

| Version | Code | Date | Highlights |
|---------|------|------|------------|
| 4.23.1 | 51 | 2026-08-31 | Account isolation, responsive Rides, legacy schema guard |
| 4.23.0 | 50 | 2026-08-31 | Operational continuity, navigation preservation |
| 4.18.2 | — | — | Active principal offline ownership |
| 4.18.1 | — | — | Authenticated ride roles |
| 4.16.0 | — | — | CI Android verification |

---

## 9. Vanguard XR Experience Center & Elysium Record Shield Dual/Background (2026-12-31)

- **Vanguard XR (`android/app/src/main/kotlin/com/elysium/vanguard/xr/` + `android/app/src/main/java/com/elysium/depth/DepthStereoRenderer.java`):**
  - 100 % local, zero mandatory cloud; accessed from **Acciones rápidas → Vanguard XR** (`MeetDestinations.VANGUARD_XR`).
  - Independent persisted configurations for **`YT VR Óptico`** (`XrYtVrConfig`: flat center seam, outer OLED corner roundness, `lensFill` `88%–116%`, `inwardOffset` binocular IPD convergence) and **`Sala IMAX Virtual 300″`** (`XrImaxConfig`: curved screen `120″/200″/300″`, seating row, 5 procedural themes, live 4-edge Ambilight bounce, dual-eye SBS or 2D).
  - Hybrid stereo engine: native Half/Full SBS & Top-Bottom, on-device **`ZipDepth` LiteRT 1.4.2** (`200 ms`, 3×3 spatial blur, EMA `old = 0.75`), and upgraded **HD `2.5D GPU`** (`estimateHdDepth25D` + CAS sharpening).
  - Full details and Fold6 metrics: [docs/xr/VANGUARD_XR_ARCHITECTURE.md](docs/xr/VANGUARD_XR_ARCHITECTURE.md).
- **Elysium Record Shield (`android/integrations/recordshield/`):**
  - 2-tier dual-camera capture: direct simultaneous `Camera2` open (`REAR` + `FRONT` individual MP4s + `metadata_rear.json`/`metadata_front.json` + SHA-256) with automatic alternating `REAR ⇄ FRONT` fallback when a HAL rejects simultaneous open.
  - Room `v1 → v2` migration (`MIGRATION_1_2`) adding `camera_role`, `session_id`, and `description`.
  - `LocalVideoExporter` (`MediaStore` export to `Movies/ElysiumRecordShield`) and repaired `SharingManager` (`FileProvider` paths in `file_paths.xml`).
  - `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 1-tap redirect, `stopWithTask="false"` across foreground services, `onTaskRemoved()`, and `launchMode="singleTop"` + `alwaysRetainTaskState="true"` + `configChanges` on `MainActivity`.
  - Full details and Fold6 evidence: [docs/recordshield/RECORD_SHIELD_DUAL_AND_BACKGROUND.md](docs/recordshield/RECORD_SHIELD_DUAL_AND_BACKGROUND.md).
- **Scroll-reactive bottom bar (`MainActivity.kt`):**
  - Scoped `hideForInstitutionalChrome` strictly to `safety*` routes so `Inicio`, `Scanner`, `DTCs`, `Garage`, and `PRO` remain reachable on compact screens, sliding in on scroll-down and out on scroll-up.

