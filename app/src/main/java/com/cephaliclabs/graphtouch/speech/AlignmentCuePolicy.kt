package com.cephaliclabs.graphtouch.speech

import com.cephaliclabs.graphtouch.camera.FramingCue
import com.cephaliclabs.graphtouch.camera.LiveFrameStatus
import com.cephaliclabs.graphtouch.camera.LiveSessionState

/**
 * Pure alignment/clarity cue selection for the live screen. Before the baseline is
 * captured, clean missing-marker framing cues may guide page placement. Once a baseline
 * exists, a covered marker must not be mistaken for a request to move the whole page:
 * physical movement directions are suppressed except for an upright-orientation request.
 */
object AlignmentCuePolicy {
    fun cueText(
        status: LiveFrameStatus?,
        state: LiveSessionState,
        baselineActive: Boolean,
    ): String? {
        if (status == null) return null
        val framingCue = status.framingCue
        if (framingCue != null) {
            if (!baselineActive || framingCue is FramingCue.RotateUpright) {
                return framingCue.text
            }
            if (baselineActive && state == LiveSessionState.TRACKING_LOST) {
                return TRACKING_LOST_GUIDANCE
            }
        }
        return when {
            status.largeForeground ->
                "Hand, pen, or object is covering the page. Clear the page and keep the " +
                    "whole sheet visible."
            status.motionDetected -> "Page is moving. Hold steady."
            status.blurry -> "Image is blurry or low light. Hold steady and keep the page flat."
            state == LiveSessionState.TRACKING_LOST && baselineActive -> TRACKING_LOST_GUIDANCE
            else -> null
        }
    }

    private const val TRACKING_LOST_GUIDANCE =
        "Part of the page is covered or out of view. Clear your hand or centre the page so " +
            "the whole sheet is visible. No reset is needed."
}
