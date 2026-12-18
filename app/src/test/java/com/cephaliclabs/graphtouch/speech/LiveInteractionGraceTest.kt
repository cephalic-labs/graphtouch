package com.cephaliclabs.graphtouch.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveInteractionGraceTest {
    @Test
    fun briefHandMovementProducesNoHintAndRearmsAfterClear() {
        val grace = LiveInteractionGrace()
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 0L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 9_999_999_999L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 10_000_000_000L, handActive = false, unclearActive = false),
        )

        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 20_000_000_000L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.HAND_HIDING,
            grace.update(nowNanos = 30_000_000_000L, handActive = true, unclearActive = false),
        )
    }

    @Test
    fun longHandGivesHandHintOnceThenPageNotClearHintOnce() {
        val grace = LiveInteractionGrace()
        grace.update(nowNanos = 0L, handActive = true, unclearActive = false)
        assertEquals(
            LiveInteractionGrace.Decision.HAND_HIDING,
            grace.update(nowNanos = 10_000_000_000L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 12_000_000_000L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.PAGE_NOT_CLEAR_AFTER_HAND,
            grace.update(nowNanos = 18_000_000_000L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 30_000_000_000L, handActive = true, unclearActive = false),
        )
    }

    @Test
    fun unclearChangeWaitsForDrawingTimeBeforeOneHint() {
        val grace = LiveInteractionGrace()
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 0L, handActive = false, unclearActive = true),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 9_000_000_000L, handActive = false, unclearActive = true),
        )
        assertEquals(
            LiveInteractionGrace.Decision.UNCLEAR,
            grace.update(nowNanos = 10_000_000_000L, handActive = false, unclearActive = true),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 15_000_000_000L, handActive = false, unclearActive = true),
        )
        // Clear page resets the episode and allows a later new hint.
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 16_000_000_000L, handActive = false, unclearActive = false),
        )
        grace.update(nowNanos = 20_000_000_000L, handActive = false, unclearActive = true)
        assertEquals(
            LiveInteractionGrace.Decision.UNCLEAR,
            grace.update(nowNanos = 30_000_000_000L, handActive = false, unclearActive = true),
        )
    }

    @Test
    fun handHintTakesPriorityAndUnclearClearsAfterHand() {
        val grace = LiveInteractionGrace()
        grace.update(nowNanos = 0L, handActive = true, unclearActive = true)
        assertEquals(
            LiveInteractionGrace.Decision.HAND_HIDING,
            grace.update(nowNanos = 10_000_000_000L, handActive = true, unclearActive = true),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 11_000_000_000L, handActive = true, unclearActive = true),
        )
        // Hand clear but page still unclear: explain after total 10 s of unclear change.
        assertEquals(
            LiveInteractionGrace.Decision.UNCLEAR,
            grace.update(nowNanos = 12_000_000_000L, handActive = false, unclearActive = true),
        )
    }

    @Test
    fun blockedVisibilityWaitsBrieflyThenGivesOneCentreCue() {
        val grace = LiveInteractionGrace()
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(
                nowNanos = 0L,
                handActive = false,
                unclearActive = false,
                visibilityActive = true,
            ),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(
                nowNanos = 3_999_999_999L,
                handActive = false,
                unclearActive = false,
                visibilityActive = true,
            ),
        )
        assertEquals(
            LiveInteractionGrace.Decision.VISIBILITY_BLOCKED,
            grace.update(
                nowNanos = 4_000_000_000L,
                handActive = false,
                unclearActive = false,
                visibilityActive = true,
            ),
        )
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(
                nowNanos = 5_000_000_000L,
                handActive = false,
                unclearActive = false,
                visibilityActive = true,
            ),
        )
        // Markers visible again resets, so a later visibility loss gets a fresh cue.
        grace.update(
            nowNanos = 6_000_000_000L,
            handActive = false,
            unclearActive = false,
            visibilityActive = false,
        )
        grace.update(
            nowNanos = 7_000_000_000L,
            handActive = false,
            unclearActive = false,
            visibilityActive = true,
        )
        assertEquals(
            LiveInteractionGrace.Decision.VISIBILITY_BLOCKED,
            grace.update(
                nowNanos = 11_000_000_000L,
                handActive = false,
                unclearActive = false,
                visibilityActive = true,
            ),
        )
    }

    @Test
    fun resetClearsEpisodeState() {
        val grace = LiveInteractionGrace()
        grace.update(nowNanos = 0L, handActive = true, unclearActive = false)
        grace.update(nowNanos = 10_000_000_000L, handActive = true, unclearActive = false)
        grace.reset()
        assertEquals(
            LiveInteractionGrace.Decision.NONE,
            grace.update(nowNanos = 11_000_000_000L, handActive = true, unclearActive = false),
        )
        assertEquals(
            LiveInteractionGrace.Decision.HAND_HIDING,
            grace.update(nowNanos = 21_000_000_000L, handActive = true, unclearActive = false),
        )
    }
}
