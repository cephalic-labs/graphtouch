package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.GridClassification
import com.cephaliclabs.graphtouch.geometry.PageMm

enum class LiveSessionState {
    SEARCHING,
    STABILIZING,
    READY,
    CHANGE_OR_OCCLUSION,
    CLEAR_CANDIDATE,
    TRACKING_LOST,
    UNCERTAIN,
    NEEDS_RESET,
}

data class ObservedDot(
    val positionMm: PageMm,
    val classification: GridClassification,
)

sealed interface InkObservation {
    data object NotEvaluated : InkObservation
    data object NoNewInk : InkObservation
    data class OneDot(val dot: ObservedDot) : InkObservation
    data object Ambiguous : InkObservation
    data class Unreadable(
        val reason: String,
        val registrationReliable: Boolean = true,
    ) : InkObservation
}

/**
 * One timestamped analyzer observation. The session controller is pure Kotlin and consumes
 * only these measurements (never Android/CameraX/OpenCV objects), so state transitions are
 * fully testable from synthetic streams.
 */
data class SessionObservation(
    val frameId: Long,
    val timestampNanos: Long,
    val generation: Long,
    val geometryReliable: Boolean,
    val geometryStable: Boolean,
    val blurry: Boolean,
    val largeForeground: Boolean,
    val motionDetected: Boolean,
    val registrationReliable: Boolean = true,
    val orientationUpright: Boolean = true,
    val ink: InkObservation = InkObservation.NotEvaluated,
    val detail: String = "",
) {
    val clearForScoring: Boolean
        get() = geometryReliable &&
            geometryStable &&
            !blurry &&
            !largeForeground &&
            !motionDetected &&
            registrationReliable &&
            orientationUpright

    val clearForBaseline: Boolean
        get() = geometryReliable &&
            geometryStable &&
            !blurry &&
            !largeForeground &&
            !motionDetected &&
            orientationUpright
}

data class LiveSessionConfig(
    val baselineStableFrames: Int = 3,
    val candidateStableFrames: Int = 2,
    val candidatePositionToleranceMm: Double = 2.0,
    val geometryLostConfirmFrames: Int = 2,
    val registrationLostConfirmFrames: Int = 2,
    val maxTrackingLostFrames: Int = 8,
) {
    init {
        require(baselineStableFrames >= 1) { "baselineStableFrames must be >= 1" }
        require(candidateStableFrames >= 1) { "candidateStableFrames must be >= 1" }
        require(candidatePositionToleranceMm.isFinite() && candidatePositionToleranceMm >= 0.0) {
            "candidatePositionToleranceMm must be finite and non-negative"
        }
        require(geometryLostConfirmFrames >= 1) { "geometryLostConfirmFrames must be >= 1" }
        require(registrationLostConfirmFrames >= 1) {
            "registrationLostConfirmFrames must be >= 1"
        }
        require(maxTrackingLostFrames >= registrationLostConfirmFrames) {
            "maxTrackingLostFrames must be >= registrationLostConfirmFrames"
        }
    }
}

sealed interface LiveSessionEvent {
    data class PageReady(
        val frameId: Long,
        val timestampNanos: Long,
    ) : LiveSessionEvent

    data class DotAccepted(
        val frameId: Long,
        val timestampNanos: Long,
        val dot: ObservedDot,
    ) : LiveSessionEvent

    data class Uncertain(
        val frameId: Long,
        val timestampNanos: Long,
        val reason: String,
    ) : LiveSessionEvent

    data class TrackingLost(
        val frameId: Long,
        val timestampNanos: Long,
        val reason: String,
    ) : LiveSessionEvent

    data class ResetRequired(
        val frameId: Long,
        val timestampNanos: Long,
        val reason: String,
    ) : LiveSessionEvent

    data class BaselineReset(
        val generation: Long,
        val reason: String,
    ) : LiveSessionEvent

    data class CameraRestarted(
        val generation: Long,
        val reason: String,
    ) : LiveSessionEvent

    data class CheckNowNoInk(
        val frameId: Long,
        val timestampNanos: Long,
    ) : LiveSessionEvent

    data class CheckNowNotSafe(
        val frameId: Long,
        val timestampNanos: Long,
        val reason: String,
    ) : LiveSessionEvent
}
