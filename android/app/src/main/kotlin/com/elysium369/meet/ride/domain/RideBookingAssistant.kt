package com.elysium369.meet.ride.domain

import java.text.Normalizer

enum class RideBookingLocationTarget { PICKUP, DESTINATION }

enum class RideBookingAssistantStep {
    IDLE,
    ASKING_START_CONFIRMATION,
    ASKING_TRAVELER,
    WAITING_FOR_GUEST_DETAILS,
    ASKING_PICKUP,
    WAITING_FOR_PICKUP_SELECTION,
    ASKING_DESTINATION,
    WAITING_FOR_DESTINATION_SELECTION,
    ASKING_FARE_MODE,
    WAITING_FOR_FARE_AMOUNT,
    ASKING_PAYMENT,
    ASKING_VEHICLE_TYPE,
    CONFIRMING_MOTORCYCLE_CAPACITY,
    ASKING_CHILD_COUNT,
    ASKING_PET_TYPE,
    ASKING_FIVE_PASSENGERS,
    ASKING_COMPATIBLE_CAR_CONFIRMATION,
    CONFIRMING_REQUEST,
    WAITING_FOR_SERVER,
    WAITING_FOR_DRIVER,
    DRIVER_ASSIGNED,
    DRIVER_EN_ROUTE,
    DRIVER_ARRIVED,
    PASSENGER_ONBOARD,
    IN_PROGRESS,
    COMPLETED,
}

data class RideBookingAssistantState(
    val step: RideBookingAssistantStep = RideBookingAssistantStep.IDLE,
    val summaryReady: Boolean = false,
    val submittedAtEpochMs: Long = 0L,
    val submittedRequestId: String? = null,
) {
    val locksRequestForm: Boolean
        get() = step in setOf(
            RideBookingAssistantStep.ASKING_START_CONFIRMATION,
            RideBookingAssistantStep.ASKING_TRAVELER,
            RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS,
            RideBookingAssistantStep.ASKING_PICKUP,
            RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION,
            RideBookingAssistantStep.ASKING_DESTINATION,
            RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION,
            RideBookingAssistantStep.ASKING_FARE_MODE,
            RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT,
            RideBookingAssistantStep.ASKING_PAYMENT,
            RideBookingAssistantStep.ASKING_VEHICLE_TYPE,
            RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY,
            RideBookingAssistantStep.ASKING_CHILD_COUNT,
            RideBookingAssistantStep.ASKING_PET_TYPE,
            RideBookingAssistantStep.ASKING_FIVE_PASSENGERS,
            RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION,
            RideBookingAssistantStep.CONFIRMING_REQUEST,
            RideBookingAssistantStep.WAITING_FOR_SERVER,
            RideBookingAssistantStep.WAITING_FOR_DRIVER,
            RideBookingAssistantStep.DRIVER_ASSIGNED,
            RideBookingAssistantStep.DRIVER_EN_ROUTE,
            RideBookingAssistantStep.DRIVER_ARRIVED,
            RideBookingAssistantStep.PASSENGER_ONBOARD,
            RideBookingAssistantStep.IN_PROGRESS,
        )
}

data class RideRequestSubmissionResult(
    val queued: Boolean,
    val message: String? = null,
    val requestId: String? = null,
    val createdAtEpochMs: Long? = null,
    val canRetryWithoutReview: Boolean = false,
)

data class RideBookingQuickAction(val label: String, val command: String)

/** Passenger actions follow the active question and only expose configured saved places. */
object RideBookingAssistantQuickActions {
    fun passenger(
        step: RideBookingAssistantStep,
        hasHome: Boolean,
        hasWork: Boolean,
        summaryReady: Boolean = false,
        offersAvailable: Boolean = false,
        ratingAvailable: Boolean = false,
    ): List<RideBookingQuickAction> = when (step) {
        RideBookingAssistantStep.IDLE -> listOf(RideBookingQuickAction("Pedir viaje", "pedir viaje"))
        RideBookingAssistantStep.COMPLETED -> completed(isDriver = false, ratingAvailable = ratingAvailable)
        RideBookingAssistantStep.ASKING_START_CONFIRMATION -> listOf(
            RideBookingQuickAction("Sí, continuar", "sí"),
            RideBookingQuickAction("Ahora no", "no"),
        )
        RideBookingAssistantStep.ASKING_TRAVELER -> listOf(
            RideBookingQuickAction("Para mí", "para mí"),
            RideBookingQuickAction("Otra persona", "para otra persona"),
        )
        RideBookingAssistantStep.ASKING_PICKUP -> buildList {
            add(RideBookingQuickAction("GPS actual", "ubicación actual"))
            if (hasHome) add(RideBookingQuickAction("Casa", "Casa"))
            if (hasWork) add(RideBookingQuickAction("Trabajo", "Trabajo"))
        }
        RideBookingAssistantStep.WAITING_FOR_PICKUP_SELECTION -> listOf(
            RideBookingQuickAction("Primera opción", "primera"),
            RideBookingQuickAction("Segunda opción", "segunda"),
            RideBookingQuickAction("Tercera opción", "tercera"),
            RideBookingQuickAction("GPS actual", "GPS actual"),
        )
        RideBookingAssistantStep.WAITING_FOR_DESTINATION_SELECTION -> listOf(
            RideBookingQuickAction("Primera opción", "primera"),
            RideBookingQuickAction("Segunda opción", "segunda"),
            RideBookingQuickAction("Tercera opción", "tercera"),
        )
        RideBookingAssistantStep.ASKING_DESTINATION -> buildList {
            if (hasHome) add(RideBookingQuickAction("Casa", "Casa"))
            if (hasWork) add(RideBookingQuickAction("Trabajo", "Trabajo"))
        }
        RideBookingAssistantStep.ASKING_FARE_MODE -> listOf(
            RideBookingQuickAction("Tiempo y distancia", "tiempo y distancia"),
            RideBookingQuickAction("Proponer precio", "proponer precio"),
        )
        RideBookingAssistantStep.WAITING_FOR_FARE_AMOUNT -> listOf(
            RideBookingQuickAction("Confirmar monto", "confirmar tarifa"),
        )
        RideBookingAssistantStep.ASKING_PAYMENT -> listOf(
            RideBookingQuickAction("Efectivo", "efectivo"),
            RideBookingQuickAction("SINPE Móvil", "SINPE Móvil"),
        )
        RideBookingAssistantStep.ASKING_VEHICLE_TYPE -> listOf(
            RideBookingQuickAction("Automóvil", "automóvil"),
            RideBookingQuickAction("Motocicleta", "motocicleta"),
        )
        RideBookingAssistantStep.CONFIRMING_MOTORCYCLE_CAPACITY -> listOf(
            RideBookingQuickAction("Confirmar capacidad", "sí"),
            RideBookingQuickAction("Elegir automóvil", "automóvil"),
        )
        RideBookingAssistantStep.ASKING_COMPATIBLE_CAR_CONFIRMATION -> listOf(
            RideBookingQuickAction("Cambiar a automóvil", "sí"),
            RideBookingQuickAction("Cancelar solicitud", "cancelar viaje"),
        )
        RideBookingAssistantStep.ASKING_PET_TYPE -> listOf(
            RideBookingQuickAction("Sin mascota", "sin mascota"),
            RideBookingQuickAction("Perro", "perro"),
            RideBookingQuickAction("Gato", "gato"),
        )
        RideBookingAssistantStep.ASKING_CHILD_COUNT -> (0..4).map { count ->
            RideBookingQuickAction("$count niños", count.toString())
        }
        RideBookingAssistantStep.ASKING_FIVE_PASSENGERS -> listOf(
            RideBookingQuickAction("No", "no"),
            RideBookingQuickAction("Sí, somos cinco", "somos cinco"),
        )
        RideBookingAssistantStep.CONFIRMING_REQUEST -> if (summaryReady) {
            listOf(
                RideBookingQuickAction("Enviar solicitud", "sí"),
                RideBookingQuickAction("Cancelar", "cancelar viaje"),
            )
        } else {
            listOf(
                RideBookingQuickAction("Revisar resumen", "revisar resumen"),
                RideBookingQuickAction("Cancelar", "cancelar viaje"),
            )
        }
        RideBookingAssistantStep.WAITING_FOR_GUEST_DETAILS -> emptyList()
        RideBookingAssistantStep.WAITING_FOR_SERVER -> emptyList()
        RideBookingAssistantStep.WAITING_FOR_DRIVER -> if (offersAvailable) {
            listOf(RideBookingQuickAction("Revisar ofertas", "revisar ofertas"))
        } else {
            listOf(RideBookingQuickAction("Ver estado", "estado del viaje"))
        }
        
        RideBookingAssistantStep.DRIVER_ASSIGNED,
        RideBookingAssistantStep.DRIVER_EN_ROUTE,
        RideBookingAssistantStep.DRIVER_ARRIVED,
        RideBookingAssistantStep.PASSENGER_ONBOARD,
        RideBookingAssistantStep.IN_PROGRESS -> emptyList()
    }

    fun completed(isDriver: Boolean, ratingAvailable: Boolean): List<RideBookingQuickAction> = buildList {
        if (ratingAvailable) {
            val label = if (isDriver) "Calificar pasajero" else "Calificar conductor"
            val command = if (isDriver) "calificar pasajero" else "calificar conductor"
            add(RideBookingQuickAction(label, command))
        }
        if (!isDriver) add(RideBookingQuickAction("Pedir otro viaje", "pedir viaje"))
    }
}

/** Keep short answers in the active ride guide away from generic form dictation. */
object RideGuideVoiceRoutingPolicy {
    fun prioritizeRideGuide(step: RideBookingAssistantStep, isExplicitUiCommand: Boolean): Boolean =
        step !in setOf(RideBookingAssistantStep.IDLE, RideBookingAssistantStep.COMPLETED) &&
            !isExplicitUiCommand
}

sealed interface RideBookingAssistantAction {
    data class SetPassengerIsOther(val isOther: Boolean) : RideBookingAssistantAction
    data class SearchPlace(val target: RideBookingLocationTarget, val query: String) : RideBookingAssistantAction
    data class UseSavedPlace(val target: RideBookingLocationTarget, val slot: String) : RideBookingAssistantAction
    data object UseCurrentGpsPickup : RideBookingAssistantAction
    data class SelectPlaceCandidate(
        val target: RideBookingLocationTarget,
        val ordinal: Int?,
        val spokenQuery: String,
    ) : RideBookingAssistantAction
    data class SetFareMode(val fareMode: RideFareMode) : RideBookingAssistantAction
    data object ConfirmCurrentFare : RideBookingAssistantAction
    data class SetPaymentMethod(val paymentMethod: String) : RideBookingAssistantAction
    data class SetPreferences(val preferences: RidePassengerPreferences) : RideBookingAssistantAction
    data object BuildRequestSummary : RideBookingAssistantAction
    data object SubmitRequest : RideBookingAssistantAction
}

sealed interface RideBookingAssistantFeedback {
    data class PlaceSelected(val target: RideBookingLocationTarget, val address: String) : RideBookingAssistantFeedback
    data class SavedPlaceUnavailable(val target: RideBookingLocationTarget, val slot: String) : RideBookingAssistantFeedback
    data class PlaceOptions(val target: RideBookingLocationTarget, val labels: List<String>) : RideBookingAssistantFeedback
    data class PlaceSelectionUnavailable(val target: RideBookingLocationTarget, val message: String) : RideBookingAssistantFeedback
    data object GuestDetailsReady : RideBookingAssistantFeedback
    data class FareAmountReady(val amount: String) : RideBookingAssistantFeedback
    data class FareAmountUnavailable(val message: String) : RideBookingAssistantFeedback
    data class RequestSummaryReady(val ready: Boolean, val message: String) : RideBookingAssistantFeedback
    data class SubmissionBlocked(val message: String, val canRetryWithoutReview: Boolean = false) : RideBookingAssistantFeedback
    data object SubmissionStarted : RideBookingAssistantFeedback
}

/** Small, deterministic parser for spoken answers in the passenger booking guide. */
object RideBookingAssistantParser {
    fun normalize(text: String): String = Normalizer.normalize(text.lowercase().trim(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9+ ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun isAffirmative(text: String): Boolean {
        val value = normalize(text)
        return value in setOf("si", "claro", "dale", "ok", "okay", "correcto", "confirmo", "adelante", "listo") ||
            value.startsWith("si ") || value.startsWith("claro ") || value.startsWith("confirmo ")
    }

    fun isNegative(text: String): Boolean {
        val value = normalize(text)
        return value in setOf("no", "no cancelar", "no cancela", "cancelar", "cancela", "espera", "detener", "alto", "ahora no") ||
            value.startsWith("no cancelar ") || value.startsWith("cancela")
    }

    fun passengerIsOther(text: String): Boolean? {
        val value = normalize(text)
        return when {
            listOf(
                "otra persona", "alguien mas", "mi mama", "mi papa", "mi madre", "mi padre",
                "mi hijo", "mi hija", "mi esposa", "mi esposo", "mi pareja", "mi hermano",
                "mi hermana", "un familiar", "un invitado",
            ).any(value::contains) -> true
            listOf("para mi", "soy yo", "yo viajo", "viajo yo", "para uno mismo").any(value::contains) -> false
            else -> null
        }
    }

    fun savedPlaceSlot(text: String): String? {
        val value = normalize(text)
        return when {
            Regex("\\bcasa\\b").containsMatchIn(value) -> "HOME"
            Regex("\\btrabajo\\b|\\boficina\\b").containsMatchIn(value) -> "WORK"
            else -> null
        }
    }

    fun isCurrentGps(text: String): Boolean {
        val value = normalize(text)
        val locationTerms = Regex(
            "\\b(gps|ubicacion actual|localizacion actual|ubicacion satelital|mi ubicacion|aqui|donde estoy)\\b",
        )
        val negationChain = Regex(
            "\\b(no|sin|evita)\\b(?:\\s+(?:quiero|quieras|usar|uses|usando|mi|el|la|actual|satelital)){0,5}\\s*$",
        )
        val hasExplicitLocationRejection = locationTerms.findAll(value).any { term ->
            negationChain.containsMatchIn(value.substring(0, term.range.first).takeLast(48))
        }
        if (hasExplicitLocationRejection) return false
        return listOf(
            "gps", "ubicacion actual", "localizacion actual", "aqui", "donde estoy",
            "donde me encuentro", "mi ubicacion", "mi ubicacion actual", "usar mi ubicacion",
            "usa mi gps", "recogeme aqui", "recogerme aqui", "buscame aqui",
            "ubicacion satelital",
        ).any(value::contains)
    }

    fun selectionOrdinal(text: String): Int? {
        val value = normalize(text)
        return when {
            Regex("\\b(1|primera|primero|opcion uno|opcion 1)\\b").containsMatchIn(value) -> 0
            Regex("\\b(2|segunda|segundo|opcion dos|opcion 2)\\b").containsMatchIn(value) -> 1
            Regex("\\b(3|tercera|tercero|opcion tres|opcion 3)\\b").containsMatchIn(value) -> 2
            else -> null
        }
    }

    fun fareMode(text: String): RideFareMode? {
        val value = normalize(text)
        return when {
            listOf("tiempo y distancia", "por tiempo", "tarifa medida", "recomendado", "calculada").any(value::contains) -> RideFareMode.METERED_TIME_DISTANCE
            listOf("proponer", "pon tu precio", "precio fijo", "oferta fija", "mi precio").any(value::contains) -> RideFareMode.OPEN_BID
            else -> null
        }
    }

    fun paymentMethod(text: String): String? {
        val value = normalize(text)
        return when {
            listOf("sinpe", "transferencia", "sinpe movil").any(value::contains) -> "SINPE_MOVIL"
            listOf("efectivo", "cash", "en efectivo").any(value::contains) -> "CASH"
            else -> null
        }
    }

    fun childCount(text: String): Int? {
        val value = normalize(text)
        if (value in setOf(
                "no", "ninguno", "ninguna", "ningun nino", "ninguna nina", "cero", "0",
                "sin ninos", "sin hijos", "no llevo ninos", "no hay ninos", "no tengo hijos",
            )
        ) return 0
        Regex("^(?:somos |llevo )?([1-4])(?: ninos?| ninas?| bebes?)?$")
            .matchEntire(value)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return when {
            value in setOf("uno", "una", "un nino", "una nina", "un bebe") -> 1
            value in setOf("dos", "dos ninos", "dos ninas", "dos bebes") -> 2
            value in setOf("tres", "tres ninos", "tres ninas", "tres bebes") -> 3
            value in setOf("cuatro", "cuatro ninos", "cuatro ninas", "cuatro bebes") -> 4
            else -> null
        }
    }

    fun petType(text: String): RidePetType? {
        val value = normalize(text)
        val dogMentioned = listOf("perro", "perrita", "perrito", "perros", "perritas", "perritos")
            .any(value::contains)
        val catMentioned = listOf("gato", "gatita", "gatito", "gatos", "gatitas", "gatitos")
            .any(value::contains)
        val petMentioned = listOf("mascota", "animal", "mascotas", "animales").any(value::contains)
        val dogNegated = hasNegatedPetMention(value, "perros?|perrit[oa]s?")
        val catNegated = hasNegatedPetMention(value, "gatos?|gatit[oa]s?")
        val petNegated = hasNegatedPetMention(value, "mascotas?|animales?")
        return when {
            dogMentioned && !dogNegated && catMentioned && !catNegated -> null
            dogMentioned && !dogNegated -> RidePetType.DOG
            catMentioned && !catNegated -> RidePetType.CAT
            (dogMentioned && dogNegated || catMentioned && catNegated || petMentioned && petNegated) ||
                value in setOf("no", "ninguna", "ninguno") ||
                listOf(
                    "sin mascota", "no llevo mascota", "no tengo mascota", "ninguna mascota",
                    "no mascota", "no llevo animales", "no tengo animales", "sin animales",
                ).any(value::contains) -> RidePetType.NONE
            else -> null
        }
    }

    private fun hasNegatedPetMention(value: String, animalPattern: String): Boolean =
        Regex("\\b(?:no\\s+(?:llevo|tengo|hay|traigo|viajo\\s+con|voy\\s+con|viene\\s+con)?|sin|ni|tampoco)\\s+(?:un|una)?\\s*(?:$animalPattern)\\b")
            .containsMatchIn(value)

    fun fivePassengers(text: String): Boolean? {
        val value = normalize(text)
        if (value in setOf("no se", "no estoy seguro", "no estoy segura")) return null
        if (isNegative(text)) return false
        if (isAffirmative(text)) return true
        return when {
            value in setOf("4", "somos 4", "4 personas", "4 pasajeros") ||
                listOf("menos de cinco", "cuatro", "voy solo", "somos cuatro").any(value::contains) -> false
            value in setOf("5", "somos 5", "5 personas", "5 pasajeros") ||
                listOf("cinco", "somos cinco").any(value::contains) -> true
            else -> null
        }
    }
}
