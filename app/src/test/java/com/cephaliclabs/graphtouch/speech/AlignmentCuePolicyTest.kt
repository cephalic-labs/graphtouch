package com.cephaliclabs.graphtouch.speech

import com.cephaliclabs.graphtouch.camera.FramingCue
import com.cephaliclabs.graphtouch.camera.LiveFrameStatus
import com.cephaliclabs.graphtouch.camera.LiveSessionState
import com.cephaliclabs.graphtouch.camera.PageMoveDirection
import com.cephaliclabs.graphtouch.camera.PageOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlignmentCuePolicyTest {
    @Test
    fun beforeBaselineGivesFramingAndClarityCues() {
        assertEquals(
            FramingCue.CornersNotClear.text,
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(framingCue = FramingCue.CornersNotClear),
                state = LiveSessionState.SEARCHING,
                baselineActive = false,
            ),
        )
        assertEquals(
            "Move page right.",
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(
                    framingCue = FramingCue.MovePage(PageMoveDirection.RIGHT),
                ),
                state = LiveSessionState.SEARCHING,
                baselineActive = false,
            ),
        )
        assertEquals(
            "Rotate page upright.",
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(
                    framingCue = FramingCue.RotateUpright(PageOrientation.ROTATED_180),
                ),
                state = LiveSessionState.SEARCHING,
                baselineActive = false,
            ),
        )
        assertTrue(
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(blurry = true),
                state = LiveSessionState.SEARCHING,
                baselineActive = false,
            )!!.contains("blurry"),
        )
        assertEquals(
            "Page moving. Hold steady.",
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(motionDetected = true),
                state = LiveSessionState.CHANGE_OR_OCCLUSION,
                baselineActive = false,
            ),
        )
    }

    @Test
    fun afterBaselineCoveredMarkerIsLeftToTheOneShotTrackingLostEvent() {
        assertNull(
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(
                    framingCue = FramingCue.MovePage(PageMoveDirection.RIGHT),
                ),
                state = LiveSessionState.TRACKING_LOST,
                baselineActive = true,
            ),
        )
        assertNull(
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(
                    framingCue = FramingCue.RotateUpright(PageOrientation.ROTATED_90_CW),
                ),
                state = LiveSessionState.TRACKING_LOST,
                baselineActive = true,
            ),
        )
    }

    @Test
    fun afterBaselineRotationAndClarityStillSpeak() {
        assertEquals(
            "Rotate page upright.",
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(
                    framingCue = FramingCue.RotateUpright(PageOrientation.ROTATED_90_CW),
                ),
                state = LiveSessionState.CHANGE_OR_OCCLUSION,
                baselineActive = true,
            ),
        )
        assertEquals(
            "Hand covering page.",
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(largeForeground = true),
                state = LiveSessionState.CHANGE_OR_OCCLUSION,
                baselineActive = true,
            ),
        )
    }

    @Test
    fun baselineActiveClarityChangesAreDeferredToWritingGraceNotImmediateCues() {
        assertNull(
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(motionDetected = true),
                state = LiveSessionState.CHANGE_OR_OCCLUSION,
                baselineActive = true,
            ),
        )
        assertNull(
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(blurry = true),
                state = LiveSessionState.CHANGE_OR_OCCLUSION,
                baselineActive = true,
            ),
        )
        assertEquals(
            "Page moving. Hold steady.",
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(motionDetected = true),
                state = LiveSessionState.CHANGE_OR_OCCLUSION,
                baselineActive = false,
            ),
        )
    }

    @Test
    fun readyFullyFramedPageHasNoAlignmentCue() {
        assertNull(
            AlignmentCuePolicy.cueText(
                status = LiveFrameStatus(pageOrientation = PageOrientation.UPRIGHT),
                state = LiveSessionState.READY,
                baselineActive = true,
            ),
        )
        assertNull(
            AlignmentCuePolicy.cueText(
                status = null,
                state = LiveSessionState.SEARCHING,
                baselineActive = false,
            ),
        )
    }
}
