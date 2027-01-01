# Observabilidad de Elysium Rides

La app concentra los eventos de diagnóstico de Viajes en `RideObservability`.
En Android se pueden inspeccionar con:

```sh
adb logcat -s ElysiumRidesEvent:I
```

Los eventos usan categorías de baja cardinalidad: `event`, `outcome`, `detail`,
`count` y `latency_ms`. Cuando se requiere correlacionar una solicitud, el campo
`request` contiene un seudónimo SHA-256 truncado; nunca contiene el identificador
original. Los eventos de ciclo de vida de comandos conservan versión y latencia
en el registro estructurado.

## Cobertura

- `booking_*`: pasos guiados y entrada de comandos del agente.
- `gps_*`, `place_*`, `route_*`: ubicación, resolución de lugares y ruta.
- `ride_outbox_*`, `ride_snapshot_reconciled`, `ride_authoritative_projection`:
  encolado durable, intentos, errores de sincronización y proyección del servidor.
- `driver_presence_*`, `driver_tracking_*`, `ride_location_sample_*`,
  `ride_breadcrumb_*`, `ride_trail_*`: presencia, tracking visible y cola cifrada.
- `notification_*`, `ride_push_*`: permisos, deduplicación, entrega y
  observación de avisos.
- `ride_viewer_count_sync`, `ride_viewer_heartbeat`, `ride_viewer_stop`:
  disponibilidad y latencia del conteo de choferes con una solicitud visible.
- `ride_timeline_refresh`: actualización de eventos confirmados para la guía de
  pasajero y chofer.
- `ride_verification_*`, `ride_chat_*`, `ride_audio_*`,
  `ride_road_report_sync`, `ride_speed_observation_sync`,
  `ride_schedule_created` y `ride_trail_pdf_export`: flujos de apoyo del viaje.

Las notificaciones de estado solo salen de proyecciones Room con `serverVersion`
positivo. Las notificaciones de oferta necesitan `serverProjectionConfirmed`.
Un aviso push puede despertar la sincronización y no cambia por sí mismo el estado
visible del viaje.

## Privacidad

`RideObservability` permite únicamente nombres de evento, resultados y detalles
predefinidos. Un valor libre se reemplaza por `redacted`; un nombre no reconocido
se convierte en `unknown`. No registrar coordenadas, direcciones, teléfonos,
nombres, mensajes del agente/chat, PIN, tarifa, texto de respuesta del servidor,
rutas locales de archivos ni excepciones. GPS solo se resume con bandas de edad y
precisión. Los valores exactos necesarios para el producto permanecen en sus
canales de datos protegidos y nunca se copian a logcat o atributos de telemetría.

Los eventos de cliente describen lo que observó el dispositivo. No prueban por sí
solos la aceptación, asignación, llegada, abordaje ni finalización de un viaje.

El conteo de solicitudes visibles usa leases del servidor por conductor distinto.
Solo se renueva con una tarjeta que alcanza 50 % de visibilidad durante al menos
500 ms y con sesión, verificación y presencia de conductor válidas. El cliente
informa `UNAVAILABLE` si falla la RPC; nunca transforma el error en cero. Los
leases vencen a los 45 segundos y se eliminan al ocultar la tarjeta o salir la
solicitud de búsqueda. La migración que agrega el contrato debe aplicarse al
backend antes de que el conteo en vivo esté disponible.
