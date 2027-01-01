# Elysium Rides — Guided Booking and Observability (2026-11-13)

## Alcance

- Guía paso a paso para pedir viajes desde el agente, con captura de intención,
  resolución de recogida/destino, resumen y paso de confirmación explícito.
- Acción de ubicación GPS actual conectada a una captura reciente y válida del
  dispositivo; los logs registran categorías de precisión/antigüedad sin
  coordenadas ni direcciones.
- Instrumentación central de búsqueda de lugares, rutas, outbox, reintentos,
  proyección del servidor, tracking, evidencias, notificaciones y sincronización.
- Telemetría de Rides con nombres y categorías allowlist, identificadores
  seudonimizados y rechazo de texto libre.
- Notificaciones con contenido genérico y bloqueo de avisos de estado sin
  `serverVersion` positivo o de oferta sin proyección confirmada.
- El agente pausa el micrófono mientras habla y reanuda la escucha al recibir
  `onDone` del TTS. Los callbacks de preguntas anteriores no pueden reabrir el
  micrófono después de avanzar a otra etapa.
- Migración Room 91 → 92 para guardar si una oferta procede de una proyección
  confirmada por el servidor.

## Verificación

- Pruebas Android focalizadas para parser del agente, privacidad de logs,
  observabilidad, búsqueda/lugares guardados, mapper de proyección y reintentos.
- Prueba de regresión del bloqueo de audio: callback TTS obsoleto, cancelación,
  respuesta no interactiva y activación solicitada durante la locución.
- Contratos de autoridad Android y migración de Room aprobados.
- Paridad TypeScript/Kotlin de tarifas y contratos SHA-256 aprobada.
- Repetición en un Honor Magic V2 con Android 16 y APK `4.30.1`/`versionCode=65`:
  el agente inició la guía, preguntó por pasajero y recogida, fijó GPS con
  precisión observada de 9 m, aceptó un destino escrito manualmente y seleccionado
  en el mapa, y guio tarifa, pago, vehículo, mascota, niños y capacidad. La
  búsqueda manual devolvió candidatos reales; la ruta OSRM mostró 4,3 km, 7 min
  y una estimación de ₡1.667.
- La pregunta de vehículo permaneció visible durante una espera de 7 segundos
  después de la locución. No volvió a saltar a preferencias. El resumen final
  quedó en “Enviar solicitud” / “Cancelar”.
- No se envió la solicitud: el backend configurado no es un sandbox y enviar
  podría despachar conductores reales. Por eso no se comprobó la aceptación de
  conductor, el abordaje, el PIN ni la finalización autorizada por el servidor.
- Se revisó logcat después del recorrido: no apareció `FATAL EXCEPTION` ni un
  cierre del proceso de la app en la ventana inspeccionada. Los detalles de
  `ElysiumRidesEvent` no pudieron decodificarse de forma suficiente, así que no
  se declara validada la telemetría de eventos en runtime.
- Pruebas de dominio de Rides, incluida la regresión de audio, y `assembleDebug`
  aprobaron. También aprobó `tests/parity/ci-verify.sh`. `lintDebug` se inició,
  pero se detuvo tras análisis prolongado de Compose; no se cuenta como aprobado.
- Se guardaron capturas redactadas de las 18 transiciones principales del flujo
  en `/tmp/elysium-rides-final/evidence-01.png` … `evidence-05.png`; se ocultó la
  dirección derivada del GPS.

## Diagnóstico

```sh
adb logcat -s ElysiumRidesEvent:I
```

Los eventos reportan categorías operativas; no deben contener texto de comandos,
direcciones, coordenadas, teléfonos, PIN, mensajes, tarifas ni excepciones crudas.

## Claridad de tarifas y liquidaciones (2026-11-14)

- La presentación de importes de Rides prioriza unidades menores canónicas y
  convierte filas Room antiguas desde unidades mayores solo como compatibilidad.
  CRC y USD conservan sus decimales al mostrar ofertas, contraofertas, importes
  finales, propinas y recibos.
- **Tiempo + Distancia** muestra un cálculo provisional de distancia vial y
  duración estimada. El monto final sigue dependiendo de los valores que valide
  el servidor al completar el viaje. El conductor puede revisar el desglose y
  aceptar; no se ofrece contraoferta para esta modalidad.
- **Pon tu precio** sigue siendo una oferta total que el pasajero revisa antes
  de publicar. El ajuste de la oferta y las contraofertas respetan el paso
  configurado por moneda (₡300 en CRC y $1 en USD); el conductor puede aceptar
  o proponer otro monto.
- Las vistas de chofer presentan ingreso neto estimado tras comisión, separado
  por moneda y antes de combustible u otros costos del vehículo. El panel diario
  suma viajes completados con proyección del servidor, versión positiva y monto
  final confirmado. No replica el total del día como historial semanal o mensual.
- La migración `20261114090000_ride_counteroffers_only_open_bid.sql` limita
  `SUBMIT_OFFER` al modo `OPEN_BID`. Está preparada en el repo y **no se ha
  desplegado**; la validación de Android no incluye cambios remotos.

## Verificación adicional en dispositivo (2026-11-14)

- Se instaló con ADB el APK debug `4.30.1` / `versionCode=65` en el Honor Magic
  V2, conservando los datos de la app. La ruta quedó encuadrada en calles locales
  cuando MapLibre terminó de cargar, con los puntos y la ruta OSRM visibles:
  4,3 km y 7 min.
- La pantalla mostró **₡1.668 estimados** para Tiempo + Distancia y un total de
  oferta para Pon tu precio. El control cambió el total en pasos de ₡300; luego
  se restauró el borrador original de ₡7.200 y se dejó seleccionada la modalidad
  Tiempo + Distancia.
- Las capturas adicionales están en `/tmp/meet_rides_metered_quote.png`,
  `/tmp/meet_rides_open_bid_form2.png`, `/tmp/meet_rides_open_bid_adjusted.png`,
  `/tmp/meet_rides_restore_price_exact2.png` y
  `/tmp/meet_rides_restored_final.png`.
- No se publicó una solicitud ni se contactaron conductores. No se verificaron
  aceptación, abordaje, PIN ni finalización del lado servidor. Durante la
  ventana revisada, el proceso seguía activo y Logcat no reportó fatal
  exception, ANR ni cierre del proceso de MEET.
- `assembleDebug` completó correctamente y `git diff --check` no reportó errores.
  Esta verificación adicional no volvió a ejecutar la suite de pruebas.

## Tarifa mínima y visibilidad de solicitudes (2026-11-14)

- La tarifa de Tiempo + Distancia parte de ₡0: ₡300/km + ₡60/min. Primero se
  suma distancia y tiempo; solo después se aplica el mínimo de ₡900. Así, una
  suma calculada de ₡360 cobra ₡900, mientras ₡901 cobra ₡901. Los ₡900 no son
  una tarifa base que se sume al recorrido.
- En Pon tu precio, ₡900 es el mínimo de la oferta y el pasajero puede ofrecer
  más. Para la conversión de referencia existente de ₡500/USD, el mínimo es
  $1,80.
- Android, el fixture de paridad y la migración preparan la tarjeta CRC v4 con
  base ₡0 y los dos mínimos en ₡900. La migración
  `20261114100000_ride_floor_900_and_live_viewers.sql` no se ha desplegado;
  hasta desplegarla, el servidor remoto no aplicará esta tarjeta ni el conteo
  en vivo.
- El conteo usa leases temporales por chofer distinto y requiere una solicitud
  visible al menos 50% durante 500 ms, presencia activa y verificación de
  chofer. La app muestra conteo no disponible si falla la consulta; no inventa
  cero ni conserva un conteo vencido.
- La cronología y la guía usan eventos de servidor. Los sonidos y patrones de
  vibración están separados para acciones, progreso, mensajes y finalización;
  el haptic local también exige una versión confirmada positiva.
- Tras la corrección del contrato de paridad, `tests/parity/ci-verify.sh`
  aprobó TypeScript/Kotlin para tarifas CRC v4 y hash SHA-256. Pasaron las
  pruebas focalizadas de motor y oferta tarifaria, guía, agente, exposición,
  política de notificaciones y privacidad; también los contratos de autoridad y
  migración de Rides. `:app:assembleDebug` completó sin errores.
- Se instaló por ADB en el Honor Magic V2 (Android 16) sobre la instalación
  `4.30.1` existente, conservando los datos. El proceso quedó activo. En la
  pantalla se confirmó el rótulo `Ubicación actual`, el estimado
  `₡1.276 + ₡391 = ₡1.667` desde ₡0, y el mínimo de ₡900 en Pon tu precio. Se
  restauró el formulario a Tiempo + Distancia y no se publicó la solicitud.
- Evidencia visual redactada: `/tmp/elysium-rides-v4-evidence/01-metered-mode.png`,
  `02-current-location-label.png`, `03-metered-fare-from-zero.png` y
  `04-open-bid-minimum.png`. Se omitieron la dirección de origen/destino y las
  coordenadas del dispositivo.
- El backend no recibió migraciones. Por ello, el contador de conductores y la
  guía de eventos no se probaron contra solicitudes reales; el conteo requiere
  aplicar la migración y los eventos requieren un viaje con proyección del
  servidor. No se inició despacho ni se contactó a conductores.

## Cierre de release y correcciones preproducción (2026-11-15)

- La revisión independiente encontró y se corrigieron: el envío de solicitudes
  heredadas al RPC de invitado con argumentos extra; el cálculo desde cero que
  antes podía rechazar la tarifa mínima del servidor; y la incompatibilidad con
  APKs que aún envían tarjetas v2/v3. El RPC v3 y el de invitado conservan sus
  firmas y delegan en la autoridad v4; tarifas medidas heredadas se guardan con
  el mínimo autoritativo.
- La oferta de conductor valida ₡900 CRC / 180 centavos USD también en la base
  de datos, incluida la aceptación y solicitudes heredadas con `fare_mode NULL`.
  El dashboard registra solicitudes `SEARCHING`/`OFFERED`, el reintento de
  leases queda limitado al intervalo y las alertas de chat deduplican por ID de
  mensaje. La guía reconoce negaciones de GPS sin descartar una instrucción
  positiva posterior como “no estoy aquí, usa mi GPS”.
- La revisión cruzada terminó **APPROVE WITH NOTES**: sin P0/P1 en los flujos
  revisados. Nota pendiente: aún falta ejecutar los caminos de oferta contra una
  base Supabase de prueba conectada.
- El proyecto Supabase enlazado se verificó como `MEET`
  (`kluumjhzncitjayvvwtj`). La lista remota muestra pendientes solo
  `20261114090000` y `20261114100000`. `supabase db push --dry-run` falló porque
  este entorno no tiene el password Postgres; no se desplegó ninguna migración.
- La rama local de trabajo parte del mismo commit que `origin/main`. El remoto
  exige tres checks de GitHub para fusionar cambios a `main`; la publicación
  queda sujeta a que esos checks terminen correctamente.

## Recuperación e idempotencia (2026-11-15)

- Al restaurar una selección de viaje de Room, el agente recupera el paso solo
  para una solicitud del pasajero autenticado. Una fila local `PENDING` vuelve
  como “esperando confirmación del servidor”; una etapa de viaje se restaura
  solo desde una proyección con `serverVersion > 0`. Los estados locales no
  pueden simular asignación, abordaje, viaje en curso ni finalización.
- Si el servidor registró ofertas, la guía indica compararlas en Elysium Rides.
  Las solicitudes completadas pueden restaurar el recibo/estado del pasajero
  solo desde una proyección confirmada; canceladas y otros viajes ajenos siguen
  sin reactivarse.
- La clave idempotente de `ride_create_request_v4` ahora incluye todos los
  campos semánticos del RPC: pasajero visible/país, origen y destino, precio,
  moneda, pago, modalidad, tarjeta tarifaria, paradas, preferencias, mercado y
  categoría. Reutilizar una clave con datos distintos debe devolver conflicto,
  no reproducir el recibo de otra ruta.
- La entrega push en segundo plano sigue sin estar conectada: la app no tiene
  receptor FCM/token registrado y la base exige un worker para despachar
  `ride_push_outbox`. Se mantiene la notificación local basada en proyección,
  pero no se declara entrega en segundo plano hasta integrar y configurar ese
  worker con el proveedor de push.

## Paso final: calificar el viaje (2026-11-16)

- Al recibir una proyección `COMPLETED`, el agente ofrece una acción directa
  para abrir la calificación del conductor (o del pasajero en el modo chofer)
  cuando corresponde al mismo `submittedRequestId` y esa parte aún no calificó.
- La acción vuelve a validar identidad, `serverVersion > 0` y cierre confirmado
  antes de abrir el diálogo. El guardado sigue dependiendo de la respuesta
  positiva del servicio remoto; un diálogo abierto no cuenta como calificación
  enviada.
- Sin una solicitud real completada por el servidor, el flujo se verifica solo
  hasta el resumen previo al envío. No se simulan conductor, viaje, cierre ni
  calificación para completar la prueba local.
