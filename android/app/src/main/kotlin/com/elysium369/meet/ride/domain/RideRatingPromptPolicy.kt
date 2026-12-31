package com.elysium369.meet.ride.domain

/**
 * Decides whether the full-screen "¡VIAJE COMPLETADO!" rating modal may
 * interrupt the user automatically.
 *
 * Historical or undated completed rides (e.g. old test trips or synced history)
 * must NEVER ambush the user upon opening Rides — they remain calmly ratable
 * from the "FINALIZADOS" tab instead.
 */
object RideRatingPromptPolicy {
    /** Only auto-prompt for trips completed within the last 30 minutes. */
    const val AUTO_PROMPT_WINDOW_MS: Long = 30L * 60L * 1000L

    /** Small tolerance for minor device/server clock skew on a live completion. */
    private const val MAX_FUTURE_SKEW_MS: Long = 5L * 60L * 1000L

    fun shouldAutoPrompt(
        serverVersion: Long,
        serverState: String?,
        existingRating: Double?,
        isSettled: Boolean,
        isParticipant: Boolean,
        completedAtEpochMs: Long?,
        nowEpochMs: Long,
        transitionedLiveToCompleted: Boolean = false,
    ): Boolean {
        if (serverVersion <= 0L) return false
        if (serverState != "COMPLETED") return false
        if (existingRating != null) return false
        if (isSettled) return false
        if (!isParticipant) return false
        if (transitionedLiveToCompleted) return true

        val completedAt = completedAtEpochMs ?: return false
        if (completedAt <= 0L) return false
        val ageMs = nowEpochMs - completedAt
        return ageMs in -MAX_FUTURE_SKEW_MS..AUTO_PROMPT_WINDOW_MS
    }
}
