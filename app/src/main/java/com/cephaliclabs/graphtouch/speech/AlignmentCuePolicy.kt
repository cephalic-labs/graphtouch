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
        // Once a baseline exists, the one-shot TrackingLost safety event owns the voice cue
        // for a lost/covered page. Repeating it as alignment chatter would loop.
        if (baselineActive && state == LiveSessionState.TRACKING_LOST) return null
        val framingCue = status.framingCue
        if (framingCue != null) {
            if (!baselineActive || framingCue is FramingCue.RotateUpright) {
                return framingCue.text
            }
        }
        return when {
            status.largeForeground -> "Hand covering page."
            status.motionDetected -> if (baselineActive) null else "Page moving. Hold steady."
            status.blurry -> if (baselineActive) null else "Image blurry. Hold steady."
            else -> null
        }
    }
}
