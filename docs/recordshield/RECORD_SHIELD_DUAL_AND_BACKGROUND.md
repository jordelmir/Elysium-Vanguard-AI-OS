# Elysium Record Shield — Grabación Dual, Exportación Local y Persistencia en Background

**Integración:** `Elysium Vanguard AI OS → Acciones rápidas → Elysium RecordShield` (`MeetDestinations.RECORD_SHIELD`)  
**Módulo Android:** `android/integrations/recordshield/`  
**Política:** evidencia honesta, almacenamiento local privado en bóveda, exportación explícita del usuario vía `MediaStore` y persistencia real en primer plano.

---

## 1. Arquitectura de grabación dual (`REAR` + `FRONT`)

`DualCameraManager.kt` y `RecordingService.kt` implementan un flujo de dos niveles sobre APIs públicas de `Camera2`:

1. **Nivel 1 — Apertura dual simultánea directa (`captureMode: "simultaneous_dual"`):**
   - Consulta primero `CameraManager.concurrentCameraIds`. Si el HAL lo deja vacío, también prueba el par público `LENS_FACING_BACK` + `LENS_FACING_FRONT` con `CameraManager.openCamera(...)` y bloquea `CameraX` en `updateCameraBinding()` para que no retenga la cámara `0`.
   - Graba **dos archivos MP4 continuos e independientes** en paralelo (vinculados por `sessionId`):
     - `REAR`: video + audio de micrófono (si `RECORD_AUDIO` está concedido; el micrófono es exclusivo en Android).
     - `FRONT`: solo video.
   - Negocia resoluciones reales soportadas por `MediaRecorder` (tope `1280×720` para pares concurrentes) y aplica `SENSOR_ORIENTATION` para orientación correcta.
2. **Nivel 2 — Fallback automático alternado (`captureMode: "alternating_dual"`):**
   - Si el HAL del dispositivo rechaza abrir ambas cámaras simultáneamente, `RecordingService` alterna automáticamente en segmentos de 6 s (`REAR ⇄ FRONT`) manteniendo dos registros independientes y sin cerrar la grabación.

### Metadatos y esquema Room (`v1 → v2`)

- Migración segura `MIGRATION_1_2` (esquema exportado `schemas/.../RecordShieldDatabase/2.json`):
  - `camera_role` (`single` / `rear` / `front`, default `'single'`)
  - `session_id` (UUID compartido entre `REAR` y `FRONT`)
  - `description` (rol, audio, preset y sesión corta)
- Junto a cada grabación dual se genera un archivo lateral **`metadata_rear.json`** y **`metadata_front.json`** con `recordingId`, `sessionId`, `captureMode`, `camera`, `cameraLabel`, `description`, `fileName`, `sizeBytes`, `resolution`, `hasAudio`, `sha256`, `startedAtMs` y `endedAtMs`.

---

## 2. Descarga local al teléfono y compartir

- **`LocalVideoExporter.kt` (`GUARDAR EN TEL.`):** exporta vía `MediaStore` (`Scoped Storage`) a `Movies/ElysiumRecordShield` (o `Music/ElysiumRecordShield` para audio) con nombres explícitos `Elysium_REAR_...mp4` / `Elysium_FRONT_...mp4` y metadatos `TITLE` + `DESCRIPTION` (`camera=rear|front`, `audio=...`, `session=...`, `sha256=...`). En Android 9 o inferior usa `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`).
- **`SharingManager.kt` (`COMPARTIR`):** utiliza `FileProvider` con rutas declaradas en `android/app/src/main/res/xml/file_paths.xml` (`recordshield_recordings` y `recordshield_share`), copia recursivamente archivos `.mp4`/`.m4a` reales con nombre `REAR`/`FRONT`, adjunta `ClipData` + `FLAG_GRANT_READ_URI_PERMISSION` e incluye los metadatos en el texto compartido.
- Disponible tanto en **`GalleryScreen`** (por tarjeta) como en la barra superior de **`PlayerScreen`**.

---

## 3. Permisos, batería y persistencia en segundo plano

- **Permisos en vivo (`HomeScreen.kt`):** tarjeta **`PERMISOS Y CÁMARA DUAL`** actualizada en `ON_RESUME` mostrando estado real de `Cámara`, `Micrófono`, `Notif.` y soporte dual, con botones **`CONCEDER PERMISOS`** y **`AJUSTES`**.
- **Optimización de batería (1 toque):** permiso `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` declarado en `recordshield/src/main/AndroidManifest.xml`; tocar **`BATTERY OPTIMIZATION ACTIVE`** abre directamente `RequestIgnoreBatteryOptimizations` (con fallback a `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` y detalles de la app).
- **Supervivencia en background y retorno sin reinicio:**
  - `android:stopWithTask="false"` en `RecordingService`, `CommunicationCallForegroundService`, `ObdForegroundService`, `RideLocationTrackingService` y `ElysiumTerminalService`.
  - `RecordingService.onTaskRemoved()` mantiene vivo el foreground service mientras `_isRecording.value` es `true`.
  - `MainActivity` principal usa `launchMode="singleTop"`, `alwaysRetainTaskState="true"` y `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode"`; `onNewIntent()` ignora intents del launcher sin URI.
  - Record Shield reanuda directo en `home` (sin repetir splash) cuando hay una grabación activa, con ventana de gracia de 60 s antes de re-bloquear el PIN de bóveda.

---

## 4. Verificación real en hardware — Galaxy Z Fold6 (`SM-F956B`, Android 17)

- **Unit tests:** `:integrations:recordshield:testDebugUnitTest` (`LocalVideoExporterTest` + `RecordShieldIdentityTest`) → **`4/4 PASS`**.
- **Grabación dual simultánea real (`logcat` + `find files/recordings`):**
  - Aunque `dumpsys media.camera` reporta `Concurrent ID combinations: None` (`resourceCost`: `camera 0 = 66`, `camera 1 = 51`), la apertura pública `openCamera` abrió **`cameraId=0` y `cameraId=1` a la vez**.
  - Resultado verificado: **`Grabando 2 videos: REAR 640×480 (+ audio) + FRONT 640×480`** → `recordshield_rear_20261231_004106_SE17C73.mp4` (`773,754 B`, `hasAudio: true`, `metadata_rear.json`) y `recordshield_front_20261231_004106_SE17C73.mp4` (`metadata_front.json`) vinculados por `sessionId = e17c73ef-3e0b-45ef-8d91-5676a8c584d7`.
  - *(Nota honesta: el tamaño exacto y SHA-256 de `front` quedaron truncados al desconectarse ADB antes del segundo `ls`.)*
- **Background real (`KEYCODE_HOME` durante grabación):** `dumpsys activity services` confirmó `RecordingService` con `isForeground=true`, `foregroundId=1001`, `types=0x000000C0` (`CAMERA | MICROPHONE`). Al volver desde el launcher retomó directo `00:00:27 · RECORDING IN PROGRESS` sin reiniciar ni repetir splash.
- **Batería 1 toque:** `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: granted=true`; al tocar la tarjeta roja abrió `com.android.settings/com.android.settings.fuelgauge.RequestIgnoreBatteryOptimizations`.
- **UI limpia:** la barra global `DESCONECTADO` y la burbuja de Draco se ocultan en `MeetDestinations.RECORD_SHIELD` y `MeetDestinations.VANGUARD_XR`.
