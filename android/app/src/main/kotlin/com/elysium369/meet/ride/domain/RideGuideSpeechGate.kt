package com.elysium369.meet.ride.domain

/** Prevents stale TTS callbacks from reopening the microphone for a newer ride prompt. */
class RideGuideSpeechGate {
    private var generation = 0L
    private var activeUtterance: String? = null
    private var resumeAfterSpeech = false
    private var speechCompleted = false
    private var resumeConsumed = false

    @Synchronized
    fun beginUtterance(label: String, resumeListening: Boolean): String {
        generation += 1
        val utteranceId = "ride-guide:$label:$generation"
        activeUtterance = utteranceId
        resumeAfterSpeech = resumeListening
        speechCompleted = false
        resumeConsumed = false
        return utteranceId
    }

    @Synchronized
    fun onUtteranceDone(utteranceId: String): Boolean {
        if (activeUtterance != utteranceId || !resumeAfterSpeech) return false
        speechCompleted = true
        return true
    }

    @Synchronized
    fun requestResumeAfterCurrentUtterance(): String? {
        val utteranceId = activeUtterance ?: return null
        resumeAfterSpeech = true
        return utteranceId.takeIf { speechCompleted }
    }

    @Synchronized
    fun consumeResume(utteranceId: String): Boolean {
        if (
            activeUtterance != utteranceId ||
            !resumeAfterSpeech ||
            !speechCompleted ||
            resumeConsumed
        ) return false

        resumeConsumed = true
        return true
    }

    @Synchronized
    fun cancel() {
        generation += 1
        activeUtterance = null
        resumeAfterSpeech = false
        speechCompleted = false
        resumeConsumed = false
    }
}
