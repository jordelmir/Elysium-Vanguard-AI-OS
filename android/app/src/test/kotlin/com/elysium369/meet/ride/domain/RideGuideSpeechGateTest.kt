package com.elysium369.meet.ride.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideGuideSpeechGateTest {
    @Test
    fun onlyTheCurrentPromptCanResumeListeningAfterSpeechEnds() {
        val gate = RideGuideSpeechGate()
        val firstPrompt = gate.beginUtterance("ask_payment", resumeListening = true)
        val currentPrompt = gate.beginUtterance("ask_vehicle", resumeListening = true)

        assertFalse(gate.onUtteranceDone(firstPrompt))
        assertFalse(gate.consumeResume(currentPrompt))
        assertTrue(gate.onUtteranceDone(currentPrompt))
        assertTrue(gate.consumeResume(currentPrompt))
        assertFalse(gate.consumeResume(currentPrompt))
    }

    @Test
    fun completedNonInteractiveSpeechDoesNotRestartTheMicrophone() {
        val gate = RideGuideSpeechGate()
        val utterance = gate.beginUtterance("ride_cancelled", resumeListening = false)

        assertFalse(gate.onUtteranceDone(utterance))
        assertFalse(gate.consumeResume(utterance))
    }

    @Test
    fun cancellingSpeechInvalidatesPendingResume() {
        val gate = RideGuideSpeechGate()
        val utterance = gate.beginUtterance("ask_destination", resumeListening = true)

        gate.cancel()

        assertFalse(gate.onUtteranceDone(utterance))
        assertFalse(gate.consumeResume(utterance))
    }

    @Test
    fun tappingMicrophoneWhilePromptSpeaksQueuesListeningUntilSpeechEnds() {
        val gate = RideGuideSpeechGate()
        val utterance = gate.beginUtterance("ask_destination", resumeListening = false)

        assertNull(gate.requestResumeAfterCurrentUtterance())
        assertTrue(gate.onUtteranceDone(utterance))
        assertTrue(gate.consumeResume(utterance))
    }
}
