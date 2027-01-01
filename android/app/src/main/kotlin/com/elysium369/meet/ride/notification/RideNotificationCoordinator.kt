package com.elysium369.meet.ride.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.elysium369.meet.MainActivity
import com.elysium369.meet.R
import com.elysium369.meet.ride.observability.RideObservability

enum class RideNotificationAudience { PASSENGER, DRIVER }

class RideNotificationCoordinator(private val context: Context, private val ownerUserId: String?) {
    private val preferences = context.getSharedPreferences(
        "elysium_ride_notifications_${ownerUserId ?: "signed_out"}",
        Context.MODE_PRIVATE,
    )

    init {
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        notificationManager?.createNotificationChannels(
            listOf(
                notificationChannel(
                    ACTION_CHANNEL_ID,
                    "Viajes · acciones importantes",
                    "Ofertas que requieren respuesta, llegada y cambios urgentes del viaje.",
                    NotificationManager.IMPORTANCE_HIGH,
                    R.raw.ride_dispatch,
                    longArrayOf(0, 120, 80, 220),
                ),
                notificationChannel(
                    PROGRESS_CHANNEL_ID,
                    "Viajes · progreso",
                    "Actualizaciones rutinarias sin sonido ni vibración.",
                    NotificationManager.IMPORTANCE_LOW,
                    null,
                    null,
                ),
                notificationChannel(
                    COMPLETION_CHANNEL_ID,
                    "Viajes · finalización",
                    "Recibos y cierres confirmados por el servidor.",
                    NotificationManager.IMPORTANCE_DEFAULT,
                    R.raw.ride_complete,
                    longArrayOf(0, 90, 80, 90),
                ),
                notificationChannel(
                    CHAT_CHANNEL_ID,
                    "Viajes · mensajes",
                    "Mensajes nuevos del pasajero o conductor.",
                    NotificationManager.IMPORTANCE_DEFAULT,
                    R.raw.ride_message,
                    longArrayOf(0, 70, 60, 70),
                ),
            ),
        )
    }

    fun notifyNewChatMessage(
        tripId: String,
        senderName: String,
        messageText: String,
        messageId: String,
    ): Boolean = synchronized(CHAT_NOTIFICATION_LOCK) {
        if (ownerUserId.isNullOrBlank()) return false
        val safeRideId = RideObservability.pseudonymizeIdentifier(tripId) ?: return false
        val safeMessageId = RideObservability.pseudonymizeIdentifier(messageId) ?: return false
        val key = "chat:$safeRideId:$safeMessageId"
        if (preferences.getBoolean(key, false)) return false
        val title = "💬 Nuevo mensaje de viaje"
        val posted = notify(
            id = notificationId(key),
            title = title,
            body = "Abre Elysium Viajes para leer el mensaje.",
            channelId = CHAT_CHANNEL_ID,
            category = NotificationCompat.CATEGORY_MESSAGE,
        )
        if (posted) preferences.edit { putBoolean(key, true) }
        posted
    }

    /** Local Android alert for a durable server projection; local drafts never notify as truth. */
    fun notifyAuthoritativeRideState(
        tripId: String,
        audience: RideNotificationAudience,
        serverState: String,
        serverVersion: Long,
    ): Boolean = synchronized(AUTHORITY_NOTIFICATION_LOCK) {
        notifyAuthoritativeRideStateLocked(tripId, audience, serverState, serverVersion)
    }

    private fun notifyAuthoritativeRideStateLocked(
        tripId: String,
        audience: RideNotificationAudience,
        serverState: String,
        serverVersion: Long,
    ): Boolean {
        if (serverVersion <= 0L) {
            RideObservability.event("notification_authority_blocked", outcome = "REJECTED", detail = "non_authoritative")
            return false
        }
        if (ownerUserId.isNullOrBlank()) {
            RideObservability.event("notification_authority_blocked", outcome = "REJECTED", detail = "authentication_required")
            return false
        }
        val state = serverState.uppercase().takeIf { it.matches(Regex("[A-Z_]{1,40}")) } ?: "UNKNOWN"
        val stableRideKey = RideObservability.pseudonymizeIdentifier(tripId)
        if (stableRideKey == null) {
            RideObservability.event("notification_authority_blocked", outcome = "REJECTED", detail = "request_missing")
            return false
        }
        val copy = when (state) {
            "OPEN", "SEARCHING" -> if (audience == RideNotificationAudience.DRIVER) {
                "Nueva solicitud de viaje" to "Hay una solicitud disponible. Abre Elysium Viajes para revisar sus detalles."
            } else {
                "Solicitud publicada" to "Elysium está buscando un conductor para tu viaje."
            }
            "OFFERED" -> if (audience == RideNotificationAudience.PASSENGER) {
                "Nueva oferta de viaje" to "El servidor confirmó una oferta. Compara sus detalles antes de elegir."
            } else {
                "Oferta enviada" to "El servidor recibió una oferta. Espera la decisión del pasajero."
            }
            "ASSIGNED", "ACCEPTED", "DRIVER_ASSIGNED" -> "Conductor asignado" to "El servidor confirmó la asignación. Revisa los detalles en Elysium Viajes."
            "DRIVER_EN_ROUTE" -> "Conductor en camino" to "El servidor confirmó que el conductor va hacia la recogida."
            "ARRIVED" -> if (audience == RideNotificationAudience.PASSENGER) {
                "Tu conductor llegó" to "Verifica el vehículo y al conductor antes de compartir el PIN."
            } else {
                "Llegada confirmada" to "La proyección del servidor confirma tu llegada. Sigue el paso de abordaje en la app."
            }
            "PASSENGER_ONBOARD", "IN_PROGRESS" -> "Viaje en curso" to "El servidor confirmó que el viaje está en curso."
            "COMPLETED" -> "Viaje completado" to "El servidor confirmó la finalización. Revisa el recibo desde la app."
            "CANCELLED" -> "Viaje cancelado" to "El servidor confirmó la cancelación. Revisa el estado desde la app."
            "EXPIRED" -> "Solicitud vencida" to "La solicitud venció. Puedes revisar Viajes para iniciar otra."
            "SAFETY_HOLD" -> "Revisión de seguridad" to "El servidor activó una revisión. Sigue las instrucciones en Elysium Viajes."
            else -> {
                RideObservability.event("notification_state_ignored", detail = "unknown_event")
                return false
            }
        }
        val projectionKey = "projection:${audience.name}:$stableRideKey"
        val lastVersion = preferences.getLong("$projectionKey:version", 0L)
        val lastState = preferences.getString("$projectionKey:state", null)
        if (!RideNotificationPolicy.shouldNotifyProjectionTransition(lastState, lastVersion, state, serverVersion)) {
            if (serverVersion > lastVersion && lastState.equals(state, ignoreCase = true)) {
                preferences.edit { putLong("$projectionKey:version", serverVersion) }
            }
            RideObservability.event("notification_deduplicated", detail = "notification_deduplicated")
            return false
        }
        val notificationId = notificationId("state:${audience.name}:$stableRideKey")
        val posted = notify(
            id = notificationId,
            title = copy.first,
            body = copy.second,
            channelId = channelForState(state, audience),
            category = NotificationCompat.CATEGORY_STATUS,
        )
        if (posted) {
            preferences.edit {
                putString("$projectionKey:state", state)
                putLong("$projectionKey:version", serverVersion)
            }
        }
        return posted
    }

    /** Notify a passenger only after Room has applied the server offer projection. */
    fun notifyAuthoritativeOffer(
        tripId: String,
        offerId: String,
        status: String,
        serverProjectionConfirmed: Boolean,
    ): Boolean {
        if (!serverProjectionConfirmed) {
            RideObservability.event("notification_authority_blocked", outcome = "REJECTED", detail = "non_authoritative")
            return false
        }
        if (ownerUserId.isNullOrBlank()) {
            RideObservability.event("notification_authority_blocked", outcome = "REJECTED", detail = "authentication_required")
            return false
        }
        if (status != "PENDING") return false
        val safeRideId = RideObservability.pseudonymizeIdentifier(tripId)
        val safeOfferId = RideObservability.pseudonymizeIdentifier(offerId)
        if (safeRideId == null || safeOfferId == null) {
            RideObservability.event("notification_authority_blocked", outcome = "REJECTED", detail = "request_missing")
            return false
        }
        val dedupeKey = "offer:$safeRideId:$safeOfferId"
        if (preferences.getBoolean(dedupeKey, false)) {
            RideObservability.event("notification_deduplicated", detail = "notification_deduplicated")
            return false
        }
        val posted = notify(
            id = notificationId("offer:$safeRideId:$safeOfferId"),
            title = "Nueva oferta de viaje",
            body = "El servidor confirmó una oferta. Abre Elysium Viajes para revisar los detalles.",
            channelId = ACTION_CHANNEL_ID,
            category = NotificationCompat.CATEGORY_EVENT,
        )
        if (posted) preferences.edit { putBoolean(dedupeKey, true) }
        RideObservability.event(
            "notification_offer_observed",
            outcome = if (posted) "SUCCEEDED" else "SKIPPED",
            requestId = tripId,
            detail = if (posted) "ride_offer" else "notification_not_allowed",
        )
        return posted
    }

    fun notifyIdleDriver(nowEpochMs: Long = System.currentTimeMillis()) {
        if (ownerUserId.isNullOrBlank()) return
        val last = preferences.getLong(KEY_IDLE_LAST, 0L)
        if (nowEpochMs - last < IDLE_COOLDOWN_MS) return
        if (notify(
                id = 7_001,
                title = "Sigues disponible",
                body = "No tienes un viaje activo. Elysium seguirá buscando solicitudes cercanas.",
            )
        ) {
            preferences.edit { putLong(KEY_IDLE_LAST, nowEpochMs) }
        }
    }

    fun notifyDestinationEtaSevenMinutes(tripId: String, etaSeconds: Long) {
        if (ownerUserId.isNullOrBlank()) return
        if (etaSeconds !in 360L..480L) return
        val safeRideId = RideObservability.pseudonymizeIdentifier(tripId) ?: return
        val key = "eta7:$safeRideId"
        if (preferences.getBoolean(key, false)) return
        if (notify(
                // Keep the complete 31-bit hash space; a 12-bit mask caused
                // unrelated trips to replace each other's notifications.
                id = notificationId("eta:$safeRideId"),
                title = "Destino a unos 7 minutos",
                body = "Prepárate para finalizar. Este aviso corresponde al destino final, no a una parada.",
            )
        ) {
            preferences.edit { putBoolean(key, true) }
        }
    }

    private fun notify(
        id: Int,
        title: String,
        body: String,
        channelId: String = PROGRESS_CHANNEL_ID,
        category: String? = null,
    ): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            RideObservability.event("notification_permission_blocked", outcome = "DENIED", detail = "notification_permission_missing")
            return false
        }

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_map)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(
                if (channelId == ACTION_CHANNEL_ID) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT,
            )
            .setOnlyAlertOnce(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)

        if (category != null) {
            builder.setCategory(category)
        }

        NotificationManagerCompat.from(context).notify(id, builder.build())
        RideObservability.event("notification_posted", detail = "notification_delivered")
        return true
    }

    private fun notificationChannel(
        id: String,
        name: String,
        description: String,
        importance: Int,
        soundId: Int?,
        vibration: LongArray?,
    ): NotificationChannel = NotificationChannel(id, name, importance).apply {
        this.description = description
        lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        setSound(
            soundId?.let { Uri.parse("android.resource://${context.packageName}/$it") },
            if (soundId == null) null else audioAttributes,
        )
        enableVibration(vibration != null)
        if (vibration != null) vibrationPattern = vibration
    }

    private fun channelForState(state: String, audience: RideNotificationAudience): String = when (state) {
        "OPEN", "SEARCHING" -> if (audience == RideNotificationAudience.DRIVER) ACTION_CHANNEL_ID else PROGRESS_CHANNEL_ID
        "OFFERED", "ASSIGNED", "ACCEPTED", "DRIVER_ASSIGNED", "ARRIVED", "CANCELLED", "SAFETY_HOLD" -> ACTION_CHANNEL_ID
        "COMPLETED" -> COMPLETION_CHANNEL_ID
        else -> PROGRESS_CHANNEL_ID
    }

    private fun notificationId(key: String): Int = 8_100 + (key.hashCode() and 0x3FFF_FFFF)

    private companion object {
        val AUTHORITY_NOTIFICATION_LOCK = Any()
        val CHAT_NOTIFICATION_LOCK = Any()
        const val ACTION_CHANNEL_ID = "elysium_rides_actions_v2"
        const val PROGRESS_CHANNEL_ID = "elysium_rides_progress_v2"
        const val COMPLETION_CHANNEL_ID = "elysium_rides_completion_v2"
        const val CHAT_CHANNEL_ID = "elysium_rides_messages_v2"
        const val KEY_IDLE_LAST = "idle_driver_last"
        const val IDLE_COOLDOWN_MS = 30 * 60 * 1000L
    }
}
