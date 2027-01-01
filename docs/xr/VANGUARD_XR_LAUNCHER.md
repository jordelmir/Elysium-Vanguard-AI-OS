# Vanguard XR Launcher — Universal Android App-to-SBS Architecture

**Estado:** `VERIFIED_IMPLEMENTED` (v1: descubrimiento Play-Store-safe, huella criptográfica `SHA-256` + `ABI` + `versionCode`, `XrCapabilityResolver`, registro Ruta A de 14 adaptadores, favoritos e historial/verificación física en visor).

> **Principio rector:** Universal en **descubrimiento, biblioteca, perfiles y experiencia de uso**. Basado en **capacidades y adaptadores verificados** en cuanto a transformación estereoscópica real.

---

## 1. Las cuatro barreras reales de Android (investigación técnica)

| Barrera | Realidad en Android | Decisión en Vanguard XR Launcher |
|---|---|---|
| **1. `ROLE_HOME`** | Concede rol de pantalla de inicio y lanzamiento de apps, **no** acceso a buffers gráficos de otras APKs. | Detección honesta vía `RoleManager.isRoleHeld(ROLE_HOME)`; **opt-in**, nunca secuestra el inicio del teléfono. Descubrimiento de APKs vía `<queries>` `MAIN`/`LAUNCHER` (**sin `QUERY_ALL_PACKAGES`**). |
| **2. `VirtualDisplay` privado** | Un APK convencional no puede crear un display confiable para alojar otras APKs (`SecurityException` en `setLaunchDisplayId()`). | **Descartado como base de producción.** |
| **3. `MediaProjection` (Ruta B)** | Desde Android 14 QPR2 permite capturar una ventana con consentimiento por sesión, pero enfrenta oclusión (`onCapturedContentVisibilityChanged`), suspensión de juegos, bloqueo táctil de overlays (Android 12+) y `FLAG_SECURE`. | Clasificado como **`EXPERIMENTAL`** (prototipo aislado), **nunca** prometido como motor universal. |
| **4. Mono vs 2.5D vs 3D nativo** | Duplicar un frame (`FLAT_SBS`) ≠ reproyección por profundidad (`DEPTH_BUFFER_25D` / `ESTIMATED_DEPTH_25D`) ≠ dos cámaras reales (`NATIVE_STEREO`). | `StereoCapability` y `XrCapabilityResolver` impiden inflar capacidades sobre lo demostrado. |

---

## 2. Tres rutas de arquitectura

- **Ruta A · Producción (`IN_PROCESS_ADAPTER`):** adaptador SBS / depth 2.5D compilado dentro de la variante compatible (ej. los 14 perfiles existentes en `XrGameCatalog.kt`: RE7, DOOM 2016, DOOM Eternal, RE2, Halo 4, Gears 3, GoW III, CoD Ghosts/AW, CyPort, Elden Native, Asterwake, NXNative, YouTube VR).
- **Ruta B · Experimental (`MEDIAPROJECTION_CAPTURE_EXPERIMENT`):** captura de ventana autorizada con consentimiento por sesión (pendiente de prototipo aislado; `FOREGROUND_SERVICE_MEDIA_PROJECTION` ya existe en el manifest para `ScreenMirror`).
- **Ruta C · I+D OEM (`OS_PRIVILEGED_RESEARCH`):** integración privilegiada en `SurfaceFlinger` / firmware (fuera de alcance de un APK estándar).

---

## 3. Implementación integrada (sin duplicar módulos)

| Archivo | Responsabilidad |
|---|---|
| `android/app/src/main/kotlin/com/elysium/vanguard/xr/launcher/XrLauncherContracts.kt` | `StereoCapability`, `XrAdapterStrategy`, `AppFingerprint`, `XrAdapterProfile`, `XrSessionRecord`, `XrDiscoveredApp`, `XrCapabilityResolver` (puro, testeable en JVM). |
| `android/app/src/main/kotlin/com/elysium/vanguard/xr/launcher/XrLauncherDiscovery.kt` | Descubrimiento `<queries>` `MAIN`/`LAUNCHER`, extracción real de firma `SHA-256` (`GET_SIGNING_CERTIFICATES`) + `ABI`, mapeo de los 14 adaptadores Ruta A de `XrGameCatalog`, `RoleManager.isRoleHeld(ROLE_HOME)`, y `XrLauncherSessionStore` (favoritos + evidencia física). |
| `android/app/src/main/kotlin/com/elysium/vanguard/xr/ui/VanguardXrViewModel.kt` | Búsqueda, filtros (`Adaptadores VR`, `Instalados`, `Todas las APKs`, `Favoritos`), favoritos, registro de sesión y verificación física en visor. |
| `android/app/src/main/kotlin/com/elysium/vanguard/xr/ui/VanguardXrScreen.kt` | Consola **Launcher XR** dentro de `Juegos VR` mostrando los **4 estados independientes**: (1) `INSTALADA`, (2) `ADAPTADOR ACTIVO`, (3) `CAPACIDAD REAL`, (4) `VERIFICADA VISOR`. |
| `android/app/src/test/kotlin/com/elysium/vanguard/xr/XrLauncherResolverTest.kt` | Unit tests de resolución honesta y degradación automática cuando cambia `versionCode`/firma/ABI. |
| `android/app/src/main/AndroidManifest.xml` | Solo `<queries>` `MAIN`/`LAUNCHER` para cumplimiento con Google Play (cero `QUERY_ALL_PACKAGES`). |
