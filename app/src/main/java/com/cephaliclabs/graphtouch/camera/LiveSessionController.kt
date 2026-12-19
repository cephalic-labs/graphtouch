package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.GridClassification
import kotlin.math.hypot

/**
 * Pure, timestamped live-camera session state machine.
 *
 * Flow: SEARCHING/STABILIZING -> READY (baseline captured, PageReady event emitted once)
 * -> CHANGE_OR_OCCLUSION -> CLEAR_CANDIDATE -> DotAccepted -> READY, with UNCERTAIN,
 * TRACKING_LOST and NEEDS_RESET safety branches. It never receives a target coordinate.
 * Time is used for stale/out-of-order rejection and diagnostics; stability is proven by
 * consecutive clear, geometrically stable observations, not elapsed time alone.
 */
class LiveSessionController(
    private val config: LiveSessionConfig = LiveSessionConfig(),
    initialGeneration: Long = 0L,
) {
    var state: LiveSessionState = LiveSessionState.SEARCHING
        private set

    var generation: Long = initialGeneration
        private set

    private var lastFrameId: Long = Long.MIN_VALUE
    private var lastTimestampNanos: Long = Long.MIN_VALUE
    private var stableBaselineFrames: Int = 0
    private var candidateFrames: Int = 0
    private var candidateDot: ObservedDot? = null
    private var trackingLostFrames: Int = 0
    private var geometryLostFrames: Int = 0
    private var manualCheckPending: Boolean = false
    private var baselineActive: Boolean = false
    private var uncertaintyEmitted: Boolean = false

    @Synchronized
    fun requestCheckNow() {
        manualCheckPending = true
    }

    @Synchronized
    fun resetBaseline(reason: String): List<LiveSessionEvent> {
        generation += 1
        resetSessionInternals()
        return listOf(LiveSessionEvent.BaselineReset(generation, reason))
    }

    @Synchronized
    fun onCameraRestart(reason: String): List<LiveSessionEvent> {
        generation += 1
        resetSessionInternals()
        return listOf(LiveSessionEvent.CameraRestarted(generation, reason))
    }

    @Synchronized
    fun onObservation(observation: SessionObservation): List<LiveSessionEvent> {
        if (observation.generation != generation) return emptyList()
        if (observation.frameId <= lastFrameId) return emptyList()
        if (observation.timestampNanos < lastTimestampNanos) return emptyList()
        lastFrameId = observation.frameId
        lastTimestampNanos = observation.timestampNanos

        val manualCheck = manualCheckPending
        manualCheckPending = false
        val events = ArrayList<LiveSessionEvent>()

        if (state == LiveSessionState.NEEDS_RESET) {
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "Baseline reset is required before checking ink.",
                    ),
                )
            }
            return events
        }

        if (!baselineActive) {
            handleBeforeBaseline(observation, manualCheck, events)
        } else {
            handleActiveBaseline(observation, manualCheck, events)
        }
        return events
    }

    private fun handleBeforeBaseline(
        observation: SessionObservation,
        manualCheck: Boolean,
        events: MutableList<LiveSessionEvent>,
    ) {
        if (!observation.clearForBaseline) {
            stableBaselineFrames = 0
            state = LiveSessionState.SEARCHING
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "Page is not clear and stable yet: ${baselineProblem(observation)}",
                    ),
                )
            }
            return
        }

        stableBaselineFrames++
        if (manualCheck) {
            stableBaselineFrames = maxOf(stableBaselineFrames, config.baselineStableFrames)
        }
        if (stableBaselineFrames >= config.baselineStableFrames) {
            stableBaselineFrames = 0
            baselineActive = true
            trackingLostFrames = 0
            candidateFrames = 0
            candidateDot = null
            uncertaintyEmitted = false
            state = LiveSessionState.READY
            events.add(
                LiveSessionEvent.PageReady(
                    observation.frameId,
                    observation.timestampNanos,
                ),
            )
        } else {
            state = LiveSessionState.STABILIZING
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "Page is clear but needs a few stable frames before capture.",
                    ),
                )
            }
        }
    }

    private fun handleActiveBaseline(
        observation: SessionObservation,
        manualCheck: Boolean,
        events: MutableList<LiveSessionEvent>,
    ) {
        if (!observation.geometryReliable) {
            candidateFrames = 0
            candidateDot = null
            stableBaselineFrames = 0
            trackingLostFrames = 0
            geometryLostFrames++
            val wasTrackingLost = state == LiveSessionState.TRACKING_LOST
            if (!wasTrackingLost &&
                geometryLostFrames < config.geometryLostConfirmFrames
            ) {
                state = LiveSessionState.CHANGE_OR_OCCLUSION
                if (manualCheck) {
                    events.add(
                        LiveSessionEvent.CheckNowNotSafe(
                            observation.frameId,
                            observation.timestampNanos,
                            "Page markers are missing or occluded. Keep the whole sheet visible.",
                        ),
                    )
                }
                return
            }
            state = LiveSessionState.TRACKING_LOST
            if (!wasTrackingLost) {
                events.add(
                    LiveSessionEvent.TrackingLost(
                        observation.frameId,
                        observation.timestampNanos,
                        observation.detail.ifBlank { "Page markers are missing or occluded." },
                    ),
                )
            }
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "Page markers are missing or occluded. Keep the whole sheet visible.",
                    ),
                )
            }
            return
        }
        geometryLostFrames = 0

        if (!observation.orientationUpright ||
            !observation.geometryStable ||
            observation.blurry ||
            observation.largeForeground ||
            observation.motionDetected
        ) {
            candidateFrames = 0
            candidateDot = null
            trackingLostFrames = 0
            state = LiveSessionState.CHANGE_OR_OCCLUSION
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "View is not clear: ${activeProblem(observation)}",
                    ),
                )
            }
            return
        }

        if (!observation.registrationReliable) {
            candidateFrames = 0
            candidateDot = null
            trackingLostFrames++
            val wasTrackingLost = state == LiveSessionState.TRACKING_LOST
            if (!wasTrackingLost &&
                trackingLostFrames < config.registrationLostConfirmFrames
            ) {
                // Hold transient registration jitter silently instead of flapping into a
                // spoken tracking-loss warning on a single noisy frame.
                state = LiveSessionState.CHANGE_OR_OCCLUSION
                if (manualCheck) {
                    events.add(
                        LiveSessionEvent.CheckNowNotSafe(
                            observation.frameId,
                            observation.timestampNanos,
                            "Baseline registration is not reliable.",
                        ),
                    )
                }
                return
            }
            state = LiveSessionState.TRACKING_LOST
            if (!wasTrackingLost) {
                events.add(
                    LiveSessionEvent.TrackingLost(
                        observation.frameId,
                        observation.timestampNanos,
                        observation.detail.ifBlank { "Baseline registration is unreliable." },
                    ),
                )
            }
            if (trackingLostFrames >= config.maxTrackingLostFrames) {
                state = LiveSessionState.NEEDS_RESET
                events.add(
                    LiveSessionEvent.ResetRequired(
                        observation.frameId,
                        observation.timestampNanos,
                        "Page moved or stayed out of registration. Reset baseline; existing dots will become background.",
                    ),
                )
                if (manualCheck) {
                    events.add(
                        LiveSessionEvent.CheckNowNotSafe(
                            observation.frameId,
                            observation.timestampNanos,
                            "Reset baseline before checking ink.",
                        ),
                    )
                }
                return
            }
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "Baseline registration is not reliable.",
                    ),
                )
            }
            return
        }

        trackingLostFrames = 0
        if (state == LiveSessionState.TRACKING_LOST) {
            state = LiveSessionState.CHANGE_OR_OCCLUSION
        }

        if (!observation.clearForScoring) {
            candidateFrames = 0
            candidateDot = null
            state = LiveSessionState.CHANGE_OR_OCCLUSION
            if (manualCheck) {
                events.add(
                    LiveSessionEvent.CheckNowNotSafe(
                        observation.frameId,
                        observation.timestampNanos,
                        "View is not clear: ${activeProblem(observation)}",
                    ),
                )
            }
            return
        }

        when (val ink = observation.ink) {
            InkObservation.NotEvaluated -> {
                candidateFrames = 0
                candidateDot = null
                state = LiveSessionState.READY
                if (manualCheck) {
                    events.add(
                        LiveSessionEvent.CheckNowNotSafe(
                            observation.frameId,
                            observation.timestampNanos,
                            "Ink comparison was not evaluated for this frame.",
                        ),
                    )
                }
            }

            InkObservation.NoNewInk -> {
                candidateFrames = 0
                candidateDot = null
                uncertaintyEmitted = false
                state = LiveSessionState.READY
                if (manualCheck) {
                    events.add(
                        LiveSessionEvent.CheckNowNoInk(
                            observation.frameId,
                            observation.timestampNanos,
                        ),
                    )
                }
            }

            InkObservation.Ambiguous -> {
                candidateFrames = 0
                candidateDot = null
                state = LiveSessionState.UNCERTAIN
                if (manualCheck || !uncertaintyEmitted) {
                    uncertaintyEmitted = true
                    events.add(
                        LiveSessionEvent.Uncertain(
                            observation.frameId,
                            observation.timestampNanos,
                            "Multiple competing ink candidates; confirmation withheld.",
                        ),
                    )
                }
            }

            is InkObservation.Unreadable -> {
                candidateFrames = 0
                candidateDot = null
                state = LiveSessionState.UNCERTAIN
                if (manualCheck || !uncertaintyEmitted) {
                    uncertaintyEmitted = true
                    events.add(
                        LiveSessionEvent.Uncertain(
                            observation.frameId,
                            observation.timestampNanos,
                            ink.reason,
                        ),
                    )
                }
            }

            is InkObservation.OneDot -> {
                val dot = ink.dot
                val previous = candidateDot
                val consistent = previous != null &&
                    sameClassification(previous.classification, dot.classification) &&
                    hypot(
                        previous.positionMm.x - dot.positionMm.x,
                        previous.positionMm.y - dot.positionMm.y,
                    ) <= config.candidatePositionToleranceMm
                if (consistent) {
                    candidateFrames++
                } else {
                    candidateFrames = 1
                    candidateDot = dot
                }
                if (manualCheck || candidateFrames >= config.candidateStableFrames) {
                    candidateFrames = 0
                    candidateDot = null
                    uncertaintyEmitted = false
                    state = LiveSessionState.READY
                    events.add(
                        LiveSessionEvent.DotAccepted(
                            observation.frameId,
                            observation.timestampNanos,
                            dot,
                        ),
                    )
                } else {
                    state = LiveSessionState.CLEAR_CANDIDATE
                }
            }
        }
    }

    private fun baselineProblem(observation: SessionObservation): String = when {
        !observation.geometryReliable -> observation.detail.ifBlank { "Page geometry is not reliable." }
        !observation.orientationUpright -> "Rotate the page upright before physical directions."
        observation.blurry -> "Image is blurry or low quality."
        observation.largeForeground -> "Hand, pen, or large foreground is covering the page."
        observation.motionDetected -> "Page is moving. Hold steady."
        !observation.geometryStable -> "Page geometry is not stable yet."
        else -> observation.detail.ifBlank { "View is not clear." }
    }

    private fun activeProblem(observation: SessionObservation): String = baselineProblem(observation)

    private fun sameClassification(
        first: GridClassification,
        second: GridClassification,
    ): Boolean = when (first) {
        is GridClassification.OnIntersection ->
            second is GridClassification.OnIntersection &&
                first.intersection == second.intersection
        is GridClassification.BetweenIntersections ->
            second is GridClassification.BetweenIntersections
        is GridClassification.Outside ->
            second is GridClassification.Outside
    }

    private fun resetSessionInternals() {
        state = LiveSessionState.SEARCHING
        baselineActive = false
        stableBaselineFrames = 0
        candidateFrames = 0
        candidateDot = null
        trackingLostFrames = 0
        geometryLostFrames = 0
        manualCheckPending = false
        uncertaintyEmitted = false
        lastFrameId = Long.MIN_VALUE
        lastTimestampNanos = Long.MIN_VALUE
    }
}
