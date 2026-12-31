package com.elysium369.meet.ride.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RideRatingPromptPolicyTest {
    private val now = 1_800_000_000_000L

    @Test
    fun `recent completed ride auto-prompts eligible participant`() {
        assertTrue(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 3L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = now - 2 * 60_000L,
                nowEpochMs = now,
            ),
        )
    }

    @Test
    fun `historical completed ride does not ambush user on screen open`() {
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 5L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = now - 3 * 60 * 60_000L, // 3 hours ago
                nowEpochMs = now,
            ),
        )
    }

    @Test
    fun `missing or zero completedAt never auto-prompts`() {
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 4L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = null,
                nowEpochMs = now,
            ),
        )
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 4L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = 0L,
                nowEpochMs = now,
            ),
        )
    }

    @Test
    fun `live transition to completed prompts even with null completedAt`() {
        assertTrue(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 4L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = null,
                nowEpochMs = now,
                transitionedLiveToCompleted = true,
            ),
        )
    }

    @Test
    fun `already rated, dismissed, wrong participant, or unconfirmed server state never prompt`() {
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 3L,
                serverState = "COMPLETED",
                existingRating = 5.0,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = now - 60_000L,
                nowEpochMs = now,
            ),
        )
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 3L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = true,
                isParticipant = true,
                completedAtEpochMs = now - 60_000L,
                nowEpochMs = now,
            ),
        )
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 3L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = false,
                completedAtEpochMs = now - 60_000L,
                nowEpochMs = now,
            ),
        )
        assertFalse(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 0L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = now - 60_000L,
                nowEpochMs = now,
            ),
        )
    }

    @Test
    fun `small future clock skew still prompts recent completion`() {
        assertTrue(
            RideRatingPromptPolicy.shouldAutoPrompt(
                serverVersion = 2L,
                serverState = "COMPLETED",
                existingRating = null,
                isSettled = false,
                isParticipant = true,
                completedAtEpochMs = now + 2 * 60_000L,
                nowEpochMs = now,
            ),
        )
    }
}
