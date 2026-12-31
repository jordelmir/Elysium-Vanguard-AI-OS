# MEET (Elysium Vanguard AI OS) — DECLARACIÓN DE SERVICIOS EN PRIMER PLANO (FGS) Y PERMISOS SENSIBLES
## Google Play Console FGS Policy Compliance (Android 14+ / API 34–37)

**Package:** `com.elysium369.meet`  
**Version:** `4.30.1` (`versionCode = 65`)  
**Updated:** 2026-12-31

---

### 1. `connectedDevice` — Escáner OBD-II (`ObdForegroundService`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE`
* **Componente:** `com.elysium369.meet.core.obd.ObdForegroundService`
* **Justificación Play Console:**
  > "Maintains a continuous Bluetooth/WiFi connection to physical OBD-II adapters (ELM327/STN) plugged into the vehicle's diagnostic port while the user switches to navigation or locks the screen, preventing disconnects during active engine diagnostics and emissions scans."
* **Control de usuario:** Notificación persistente con estado de conexión y botón para detener.

### 2. `location` — Seguimiento de Viaje y Asistencia Vial (`RideLocationTrackingService`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_LOCATION`
* **Componente:** `com.elysium369.meet.ride.location.RideLocationTrackingService`
* **Justificación Play Console:**
  > "Started strictly while an assigned driver or roadside responder executes an active trip (`DRIVER_EN_ROUTE`, `ARRIVED`, `IN_PROGRESS`). Provides live GPS coordinates to the ride counterparty, accurate route metering, and navigation continuity when using Waze or Google Maps. Stops immediately upon completion or cancellation."
* **Control de usuario:** Notificación persistente de viaje activo; se detiene al concluir el viaje.

### 3. `camera|microphone` — Elysium RecordShield (`RecordingService`)
* **Permisos:** `android.permission.FOREGROUND_SERVICE_CAMERA`, `android.permission.FOREGROUND_SERVICE_MICROPHONE`, `android.permission.CAMERA`, `android.permission.RECORD_AUDIO`
* **Componente:** `com.elysium.vanguard.recordshield.service.RecordingService`
* **Justificación Play Console:**
  > "User-initiated personal dashcam / safety video recording tool (RecordShield). Keeps local rear/front video and audio recording alive if the user minimizes the app or turns the screen off during a drive or incident. Files are stored exclusively on-device; nothing is uploaded automatically."
* **Control de usuario:** Botón explícito Iniciar/Detener y notificación persistente con cronómetro activo.

### 4. `microphone` — Comunicación de Voz / Llamada PTT (`CommunicationCallForegroundService`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_MICROPHONE`
* **Componente:** `com.elysium369.meet.communications.CommunicationCallForegroundService`
* **Justificación Play Console:**
  > "Keeps an active user-initiated voice call or fleet Push-to-Talk session connected when the user switches to another app (e.g., navigation during roadside dispatch)."

### 5. `mediaPlayback` — Motor de Audio (`SupremeBassService`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK`
* **Componente:** `com.elysium369.meet.audio.supreme.SupremeBassService`
* **Justificación Play Console:**
  > "Provides uninterrupted user-initiated audio playback and equalizer controls when the app moves to the background."

### 6. `mediaProjection` — Espejo de Pantalla / Diagnóstico Remoto (`ScreenMirror` en `:integrations:nexus`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION`
* **Módulo:** `:integrations:nexus`
* **Justificación Play Console:**
  > "Captures the device screen strictly after the user approves Android's explicit MediaProjection consent dialog, used for user-initiated screen mirroring or assisted diagnostics. Stops immediately when the user stops sharing."

### 7. `dataSync` — Transferencias de Archivos (`:integrations:filemanager`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_DATA_SYNC`
* **Módulo:** `:integrations:filemanager`
* **Justificación Play Console:**
  > "Completes user-initiated local/backup file copy and transfer operations reliably without silent truncation if the app is backgrounded."

### 8. `specialUse` — Terminal Técnica (`ElysiumTerminalService`)
* **Permiso:** `android.permission.FOREGROUND_SERVICE_SPECIAL_USE`
* **Componente:** `com.elysium369.meet.core.terminal.ElysiumTerminalService`
* **Justificación Play Console:**
  > "Maintains an interactive automotive engineering terminal daemon for user-initiated local diagnostic scripting while the technician briefly switches to service manuals or wiring diagrams."

### 9. Permiso Sensible: `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`
* **Módulo:** `:integrations:recordshield` (y helper en Rides)
* **Justificación Play Console:**
  > "Only triggered by explicit user tap inside RecordShield / Driver settings to prevent Android Doze from killing an active safety dashcam recording or active driver trip GPS service. Never requested automatically on app startup."
* **Nota de revisión:** Si Google Play exige reducir su alcance, la app ya cuenta con fallback directo hacia `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` / detalles de la app.

---

### Guión de Video Demostrativo (Obligatorio para Revisión Play Console)
1. Mostrar **OBD Scanner** conectado → bajar barra de notificaciones → salir al home → sigue activo.
2. Mostrar **Elysium Rides** (chofer en viaje activo) → tocar **Navegar con Waze** → notificación de ubicación activa → finalizar viaje y mostrar que desaparece.
3. Mostrar **RecordShield** → otorgar permisos Cámara/Micrófono → iniciar grabación → salir al home → notificación activa → volver y detener (2 archivos locales `rear`/`front`).
4. Mostrar **MediaProjection** (diálogo nativo de consentimiento Android) y botón de detener.
