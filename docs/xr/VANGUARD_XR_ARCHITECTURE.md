# Vanguard XR Experience Center — Arquitectura, Inventario y Evidencia

**Fecha:** 2026-12-31  
**Rama:** `feat/vanguard-xr-center` → sincronizada en `main`  
**Punto de entrada:** `Elysium Vanguard AI OS → Acciones rápidas → Vanguard XR` (`MeetDestinations.VANGUARD_XR`)  
**Política:** 100 % local, sin nube obligatoria, aditivo (cero módulos eliminados), evidencia real separada de roadmap.

---

## 1. Inventario de capacidades

| Capacidad | Estado | Evidencia |
|---|---|---|
| Cine virtual local `120″` / `200″` / `300″` (2D, SBS, YT VR Óptico) | `VERIFIED_IMPLEMENTED` | `300″` = `6.64 × 3.74 m`, distancia `5.2 m`, FOV horizontal **`65°`** verificado en Fold6 |
| Modo **YT VR Óptico** (superelipse redondeada `|x|³ + |y|³ ≤ 1`, negro OLED) | `VERIFIED_IMPLEMENTED` | Renderizado en vivo en Fold6 (`2376×968`, `120.0 FPS GL`) sin errores de shader |
| **IA monocular `ZipDepth`** (`zipdepth_256_int8dr.tflite`, MIT + `litert:1.4.2`, Apache-2.0) | `VERIFIED_IMPLEMENTED` | Inicializado en **`34 ms`**, inferencia real **`76 ms`** en Fold6 mientras el GL corre a **`120.0 FPS`** |
| Modo **2.5D Heurístico** (GPU, zero CPU readback) | `VERIFIED_IMPLEMENTED` | Etiquetado explícitamente como no-IA y no estéreo nativo |
| Persistencia completa de configuración del reproductor | `VERIFIED_IMPLEMENTED` | Recuerda video, `300″`, distancia, `outputMode`, `inputLayout`, `aspectMode`, ambiente, `3DoF`, velocidad y perfil óptico tras cold restart |
| Catálogo y lanzador de 14 APKs VR/3D/SBS vía `PackageManager` | `VERIFIED_IMPLEMENTED` | **`14/14`** detectados con iconos reales en Fold6 |
| Barra inferior reactiva al scroll (`Inicio`, `Scanner`, `DTCs`, `Garage`, `PRO`) | `VERIFIED_IMPLEMENTED` | Visible en arranque limpio (ya no se oculta por `INSTITUTIONAL_DEPUTIES_SAFETY` fuera de rutas `safety*`); se oculta al deslizar arriba y reaparece al deslizar abajo |
| Estéreo geométrico de dos cámaras por APK | `DOCUMENTED_ONLY` | No universal; cada port declara su clasificación honesta |

---

## 2. Verificación en hardware real — Galaxy Z Fold6 (`SM-F956B`, Android 17)

- **Build & tests:** `:app:testDebugUnitTest --tests "com.elysium.vanguard.xr.XrStereoMathTest" --tests "com.elysium369.meet.safety.ui.SafetyPresentationModeStoreTest"` + `:app:assembleDebug` → **`BUILD SUCCESSFUL`**.
- **Video de calibración propio:** `/sdcard/Movies/VanguardXR_SBS_Calibration_1080p.mp4` (`1920×1080 @ 60 fps`, Half-SBS) → `119.7 FPS GL`.
- **Video real del usuario (`1280×720 · 23:17 · video/avc`):**
  - Persistencia verificada tras `am force-stop` y arranque en frío.
  - **`IA DEPTH · YT VR Óptico · 300″ (65° FOV) · 120.0 FPS GL · ZipDepth 76ms`** sin crashes ni errores GLSL.
  - `VanguardXrZipDepth: ZipDepth model initialized in 34 ms`.
- **Avances adicionales:** iconos reales `PackageManager`, `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`, patrón óptico interno sin video, 4 ambientes virtuales (`Espacio`, `Sala Oscura`, `Neón XR`, `OLED Puro`), `3DoF` rotacional opcional (`TYPE_ROTATION_VECTOR` con recentrado), velocidad `0.5×–2.0×`, y guardia térmica automática (`THERMAL_STATUS_SEVERE`).

---

## 3. Diagnóstico real de compatibilidad 16 KB en Android 17

- **Estado ELF actual (verificado sobre el APK compilado):** **`30/30` librerías `arm64-v8a` alineadas a 16 KB (`FAIL = 0`)**.
  - Se actualizaron `com.google.mlkit:text-recognition:16.0.1`, `com.google.mlkit:barcode-scanning:17.3.0` y CameraX `1.4.2`, y se eliminaron las copias antiguas de 4 KB en `jniLibs/arm64-v8a/` (`libbarhopper_v3.so`, `libimage_processing_util_jni.so`).
  - Se eliminó `libnode.so` (Node.js v18.20.4 EOL, ~60 MB en disco / 47.23 MB en APK, sin referencias en código; el subsistema Linux instala `nodejs` vía `apk add` dentro del contenedor cuando se solicita).
- **Por qué puede aparecer aún el aviso en builds `debuggable`:**
  - `useLegacyPackaging = true` (necesario hoy porque `LocalShellManager` y `ElysiumInteractivePtySession` ejecutan `libproot.so`, `libproot_loader.so` y `libbusybox.so` desde `applicationInfo.nativeLibraryDir`) comprime las `.so` dentro del APK; el verificador de Android 17 exige librerías sin comprimir en builds `debuggable` y en envíos de Google Play que declaren soporte completo sin extracción.
- **Mitigación aplicada:** `android:pageSizeCompat="enabled"` en `AndroidManifest.xml`.
- **Siguiente paso opcional para Google Play 16 KB total:** evaluar `useLegacyPackaging = false` separando la ejecución de `proot`/`busybox` o publicando ese subsistema en un flavor de sideload.

---

## 4. Calibración óptica y anti-temblor verificada en v4 (`SM-F956B`, `2376×968`)

- **Modo `YT VR Óptico` (`XrShaders.kt`):**
  - Empatado a los píxeles medidos en `app.rvx.android.youtube.v3` (`yt_vr_front.png` y `yt_vr_live_now.png`): `inward = -uEyeSign * 0.06` (`lensCenter.x = 0.56` izq / `0.44` der), `lensRadius = 0.53 * clamp(uEyeScale, 0.88, 1.15)`, superelipse cúbica segura GLES 2.0 (`ax³ + ay³ ≤ 1.0`, sin `pow(0,3)`), sin aplastamiento horizontal `uEyeAspect`, viñeta sutil (`×0.35`), borde central recto y sin barra de estado ni desplazamiento por recorte de cámara (`mBounds=Rect(0, 0 - 2376, 968)`).
  - Medición real en captura `v4_cur_screen.png` (`2376×968`, con `eyeScale = 0.94` guardado por el usuario):
    - Ojo izquierdo: `90..1186 × 16..952` (`1096×936 px`)
    - Ojo derecho: `1188..2286 × 16..952` (`1098×936 px`)
    - Brecha central: **`2 px`** (idéntica a YouTube VR)
    - Cobertura: **`92.4 %` ancho × `96.7 %` alto** (simetría lateral **`90 px` vs `89 px`**, delta `1 px`; YouTube VR mide `95.7 % × 99.8 %`). Con `eyeScale = 1.00` (nuevo default en `XrContracts.kt`) cubre `~96 % × 100 %`.
  - Telemetría en vivo (`v4_yt_vr_hud.png`): **`IA DEPTH · YT VR Óptico · 300" (65° FOV) · 120.3 FPS GL · ZipDepth 82ms`**, inicialización ZipDepth en **`47 ms`**, cero errores GLSL ni crashes.
- **Anti-temblor aplicado y compilado:**
  - `DepthStereoRenderer.java`: cadencia **`200 ms`**, desenfoque espacial ponderado **3×3** antes de subir la textura, y suavizado temporal **EMA (`old = 0.75`, `new = 0.25`)** con reinicio limpio en corte de escena (mismo perfil temporal `old=0.75, cadence=200ms` observado en `ElysiumDepth` de YouTube VR).
  - `VanguardXrGlView.kt`: filtro paso-bajos (`alpha = 0.10f`) y zona muerta (`0.0012f`) sobre `headPanX/Y` en modo `3DoF` para eliminar micro-temblor de mano/cabeza.
  - `XrShaders.kt`: disparidad acotada (`0.012` en AI ZipDepth / `0.014` en heurístico) y eliminado el término extra `uStereoSeparation * 0.12` en modo de profundidad para evitar oscilación horizontal.
## 5. Evolución v5 / v6 — Dos configuraciones independientes, HD 2.5D y fusión binocular verificada

- **Configuración 1 — `YT VR Óptico` (`XrYtVrConfig`, independiente):**
  - Costura central 100 % recta de `y = 0..H` (sin muesca negra arriba/abajo) + esquinas exteriores OLED redondeadas suaves.
  - Controles propios persistidos: `lensFill` (`88%–116%`, default `108%`), `cornerRoundness` (`0.06–0.60`, default `0.22`), `vignetteStrength`, **`inwardOffset`** (`0.00–0.14`, default **`0.06`**).
  - **Fix de fusión binocular (`v6`):** la medición en píxeles de las capturas mostró por qué `v5` perdió fusión en el Shinecon:
    - YouTube VR (`yt_vr_front.png`): separación entre ojos **`930 px` (`39.1 %`)**
    - Nuestra `v4`: **`1050 px` (`44.2 %`)**
    - Nuestra `v5` sin `inwardOffset`: **`1164 px` (`49.0 %`)** (+114 px demasiado abierto → doble imagen)
    - Restaurar `inwardOffset = 0.06` devuelve **`~1046 px` (`44.0 %`)** y expone chips rápidos `IPD- / IPD 06 / IPD 08 / IPD 10` (`~950 px` en `IPD 10`) dentro del reproductor.
- **Configuración 2 — `Sala IMAX Virtual 300″` (`XrImaxConfig`, independiente):**
  - Auditorio 3D procedural en tiempo real (`XrShaders.kt`) sin assets pesados ni nube: pantalla gigante curva cilíndrica, techo con bafles acústicos, paneles laterales acanalados, butacas escalonadas, suelo reflectante con tiras LED de pasillo e iluminación **Ambilight real muestreada de los 4 bordes del video**.
  - Controles propios persistidos: `screenSize` (`120″/200″/300″`), `seatingRow` (`Primera Fila / Centro / Balcón`), `theme` (`IMAX Láser / Sala Oscura / Cúpula Espacio / Arena Neón XR / Negro OLED`), `curvature`, `ambilightBounce` y `dualEyeSbs`.
  - **Fix de fusión en `IMAX Dual SBS` (`v6`):** convergencia `0.11` en coords `[-1, +1]` (mismo punto focal `~1050 px` que `YT VR Óptico`).
- **Mejora del efecto 3D y reconstrucción total de `2.5D GPU` (`XrDepthPreset` + `estimateHdDepth25D`):**
  - **Bug corregido en `v5`:** el `vertPrior` previo estaba invertido (ponía el cielo cerca y el piso lejos).
  - Nuevo estimador multi-prior a 120 FPS: perspectiva suelo/cielo corregida, domo focal central, contraste de textura multiescala (foco vs bokeh), saturación/calidez atmosférica con penalización de cielo frío, refinamiento horizontal de 3 muestras, amortiguación de halos en siluetas y **Contrast-Adaptive Sharpening (`CAS`)**.
  - Presets persistidos con 1 toque en el HUD (`3D SUAVE`, `3D BAL`, `3D PLUS`, `3D MAX`) + sliders de `depthIntensity`, `depthContrast` y `edgePop`.
- Toda confirmación final de fusión binocular y comodidad ocular requiere prueba física dentro del visor **Shinecon**.

---

## 6. Vanguard Giant Screen — Mobile Optical Cinema Engine (`uOutputMode == 5`)

- **Objetivo:** reproducir la geometría angular exacta de pantallas virtuales de gran formato (incluyendo la referencia **RayNeo Air 3s Pro**: `201"` a `6 m` = `5.105 m` diagonal ≈ **`46.1°` diagonal**) usando el panel del teléfono + lentes SHINECON, manteniendo **independientes** el tamaño angular de pantalla y la disparidad estereoscópica 3D.
- **Archivos:** `XrGiantScreenMath.kt` (geometría pura + PPD honesto por ojo), `XrAngularFovPreset` / `XrGiantScreenConfig` en `XrContracts.kt`, persistencia independiente en `XrPreferencesStore.kt`, shader `uOutputMode == 5` en `XrShaders.kt`, uniforms en `VanguardXrGlView.kt`, controles en `VanguardXrScreen.kt` (tercera configuración independiente en pestaña Cine), chips rápidos en `VanguardXrPlayerOverlay.kt` y campos físicos en `XrDiagnosticsReport.kt`.
- **Modos angulares:** `46° RayNeo Ref`, `60° Cine Amplio`, `75° Envolvente`, `90° Panorámico` y `Personalizado (28°–100°)` a distancias virtuales de `3.5–20 m` (chips rápidos `6 / 10 / 15 / 20 m`).
- **Benchmark honesto de PPD (ley física real):**
  - El panel físico del teléfono y la lente fijan el techo de `PPD` (`panelEyeWidthPx / viewerFovHorizontalDeg`). Por ejemplo, un panel cover `2376×968` dividido por ojo (`1188 px`) a `85°` H da **`~14.0 PPD`** (estimación sin medición óptica física), frente a `49 PPD` en los dos paneles micro-OLED `1920×1080` de RayNeo Air 3s Pro.
  - En fuentes `SBS_HALF` (`960 px/ojo` desde `1920×1080`), ampliar a `90°` vuelve el video *source-limited* y reduce aún más el PPD efectivo frente a `46°`.
- **Nitidez central fija:** el realce CAS central (`centralSharpnessBoost`) opera alrededor del eje óptico fijo de la lente; **no** es *foveated rendering* con seguimiento ocular.
- **Calibración física SHINECON pendiente:** los perfiles incluyen ahora `viewerModelLabel` (`SKU por confirmar`), `screenToLensMm` e `interLensMm` para registrar la medición real cuando se confirme el SKU exacto de las SHINECON de segunda generación.
- **Cinema 3D Ultra (DIBR Reversed-Z inspirado en CyPort/Cyberpunk VR, cero blur):**
  - `DepthStereoRenderer.java`: el desenfoque 3×3 ciego fue reemplazado por un **filtro Joint Bilateral 3×3 guiado por luma** (LUT `sigma = 22`) que suaviza áreas planas sin sangrar bordes sobre siluetas, más **EMA temporal adaptativo al movimiento** (`keep = 0.78` estático → `0.22` en movimiento) para evitar estelas/ghosting.
  - `XrShaders.kt` (`applyCyberpunkDibr3D` en `uOutputMode == 5`): precisión **`highp float`**, muestreo de **1 solo texel de profundidad** (*reversed-Z*, mismo principio de `CyPort-Android-VR/runtime/graphics/metal/shaders/present_sbs.frag`), paralaje convergente puro (`far = 0` sin divergencia ocular), **3 iteraciones DIBR backward fixed-point**, guardia de desoclusión (`bgUv`), *edge room fade* y **CAS de 9 muestras + micro-contraste** sobre el UV final (cero doble imagen).
  - `XrGiantScreenMath.kt`: presupuesto retiniano angular (`maxDisparityArcmin`, default `48' = ±0.40°`, zona segura `≤ 60' / ±1.0°`) que ajusta el tope UV automáticamente al cambiar entre `46° / 60° / 75° / 90°`.
