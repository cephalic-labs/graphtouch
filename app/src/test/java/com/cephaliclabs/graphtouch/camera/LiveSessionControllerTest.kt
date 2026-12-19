package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSessionControllerTest {
    private val config = LiveSessionConfig(
        baselineStableFrames = 3,
        candidateStableFrames = 2,
        candidatePositionToleranceMm = 2.0,
        geometryLostConfirmFrames = 1,
        maxTrackingLostFrames = 3,
    )

    private fun controller() = LiveSessionController(config)

    private fun obs(
        frameId: Long,
        generation: Long,
        geometryReliable: Boolean = true,
        geometryStable: Boolean = true,
        blurry: Boolean = false,
        largeForeground: Boolean = false,
        motionDetected: Boolean = false,
        registrationReliable: Boolean = true,
        orientationUpright: Boolean = true,
        ink: InkObservation = InkObservation.NoNewInk,
        timestampNanos: Long = frameId * 1_000_000L,
        detail: String = "",
    ) = SessionObservation(
        frameId = frameId,
        timestampNanos = timestampNanos,
        generation = generation,
        geometryReliable = geometryReliable,
        geometryStable = geometryStable,
        blurry = blurry,
        largeForeground = largeForeground,
        motionDetected = motionDetected,
        registrationReliable = registrationReliable,
        orientationUpright = orientationUpright,
        ink = ink,
        detail = detail,
    )

    private fun dot(gx: Double, gy: Double): ObservedDot {
        val page = Grid01.graphToPage(GraphPoint(gx, gy))
        return ObservedDot(page, Grid01.classify(page))
    }

    private fun establishBaseline(
        controller: LiveSessionController,
        startFrameId: Long = 1L,
    ): Long {
        var frame = startFrameId
        for (i in 0 until config.baselineStableFrames) {
            val events = controller.onObservation(
                obs(frame, controller.generation, ink = InkObservation.NotEvaluated),
            )
            if (i < config.baselineStableFrames - 1) {
                assertTrue(events.isEmpty())
            } else {
                assertEquals(1, events.size)
                assertTrue(events.single() is LiveSessionEvent.PageReady)
            }
            frame++
        }
        assertEquals(LiveSessionState.READY, controller.state)
        return frame
    }

    @Test
    fun baselineRequiresConsecutiveStableClearFramesAndIgnoresStaleFrames() {
        val controller = controller()
        var events = controller.onObservation(
            obs(1, controller.generation, ink = InkObservation.NotEvaluated),
        )
        assertTrue(events.isEmpty())
        assertEquals(LiveSessionState.STABILIZING, controller.state)

        // Duplicate/older frame callback is ignored without resetting or advancing.
        assertTrue(
            controller.onObservation(
                obs(1, controller.generation, ink = InkObservation.NotEvaluated),
            ).isEmpty(),
        )
        events = controller.onObservation(
            obs(2, controller.generation, blurry = true, ink = InkObservation.NotEvaluated),
        )
        assertTrue(events.isEmpty())
        assertEquals(LiveSessionState.SEARCHING, controller.state)

        // Large elapsed time alone does not capture a baseline from unstable frames.
        events = controller.onObservation(
            obs(
                3,
                controller.generation,
                ink = InkObservation.NotEvaluated,
                timestampNanos = 100_000_000_000L,
            ),
        )
        assertTrue(events.isEmpty())
        events = controller.onObservation(
            obs(
                4,
                controller.generation,
                ink = InkObservation.NotEvaluated,
                timestampNanos = 200_000_000_000L,
            ),
        )
        assertTrue(events.isEmpty())
        assertEquals(LiveSessionState.STABILIZING, controller.state)
        events = controller.onObservation(
            obs(
                5,
                controller.generation,
                ink = InkObservation.NotEvaluated,
                timestampNanos = 300_000_000_000L,
            ),
        )
        assertEquals(1, events.size)
        assertTrue(events.single() is LiveSessionEvent.PageReady)
        assertEquals(LiveSessionState.READY, controller.state)
    }

    @Test
    fun oneStableDotIsAcceptedOnceAndIdenticalFramesDoNotRepeat() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val target = dot(-1.0, 4.0)

        // Quiet ready frame.
        assertTrue(controller.onObservation(obs(frame++, controller.generation)).isEmpty())
        // First candidate frame does not accept yet.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CLEAR_CANDIDATE, controller.state)
        // Second consistent clear frame accepts exactly once.
        val acceptEvents = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
        )
        assertEquals(1, acceptEvents.size)
        val accepted = acceptEvents.single() as LiveSessionEvent.DotAccepted
        assertEquals(target.positionMm, accepted.dot.positionMm)
        assertEquals(target, accepted.dot)
        assertEquals(LiveSessionState.READY, controller.state)

        // New baseline is assumed by coordinator: identical clear frames report NoNewInk.
        for (i in 0 until 3) {
            assertTrue(
                controller.onObservation(
                    obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
                ).isEmpty(),
            )
        }
        // Stale duplicate of accepted frame is ignored.
        assertTrue(
            controller.onObservation(
                obs(accepted.frameId, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
    }

    @Test
    fun flickerAndInconsistentCandidatesAreNotAccepted() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val dotA = dot(-1.0, 4.0)
        val dotB = dot(-2.0, 4.0)

        // Single-frame flicker followed by NoNewInk resets candidate stability.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(dotA)),
            ).isEmpty(),
        )
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.READY, controller.state)

        // Inconsistent second frame starts a new candidate count.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(dotA)),
            ).isEmpty(),
        )
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(dotB)),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CLEAR_CANDIDATE, controller.state)
        val events = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(dotB)),
        )
        assertEquals(1, events.size)
        assertEquals(dotB, (events.single() as LiveSessionEvent.DotAccepted).dot)
    }

    @Test
    fun occlusionAndStationaryHandOrPenRejectScoring() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val target = dot(-1.0, 4.0)

        // Even if analyzer mistakenly sees a dot-like change, covered/unclear frames never accept.
        assertTrue(
            controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    largeForeground = true,
                    ink = InkObservation.OneDot(target),
                ),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CHANGE_OR_OCCLUSION, controller.state)
        assertTrue(
            controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    blurry = true,
                    ink = InkObservation.OneDot(target),
                ),
            ).isEmpty(),
        )
        assertTrue(
            controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    motionDetected = true,
                    ink = InkObservation.OneDot(target),
                ),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CHANGE_OR_OCCLUSION, controller.state)

        // Clear stable candidate after hand clears accepts once.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        val accepted = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
        )
        assertEquals(1, accepted.size)
        assertTrue(accepted.single() is LiveSessionEvent.DotAccepted)
        assertTrue(controller.onObservation(obs(frame++, controller.generation)).isEmpty())
    }

    @Test
    fun ambiguousAndUnreadableInkWithholdConfirmation() {
        val controller = controller()
        var frame = establishBaseline(controller)

        val firstUncertain = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.Ambiguous),
        )
        assertEquals(1, firstUncertain.size)
        assertTrue(firstUncertain.single() is LiveSessionEvent.Uncertain)
        assertEquals(LiveSessionState.UNCERTAIN, controller.state)

        // Repeated ambiguous frames do not spam duplicate events and never confirm.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.Ambiguous),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.UNCERTAIN, controller.state)

        val unreadable = controller.onObservation(
            obs(
                frame++,
                controller.generation,
                ink = InkObservation.Unreadable("Broad shadow"),
            ),
        )
        assertTrue(unreadable.isEmpty())
        assertEquals(LiveSessionState.UNCERTAIN, controller.state)

        // Manual Check now forces explicit uncertain feedback again.
        controller.requestCheckNow()
        val manualUncertain = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.Ambiguous),
        )
        assertEquals(1, manualUncertain.size)
        assertTrue(manualUncertain.single() is LiveSessionEvent.Uncertain)

        // Clear frame with no new ink recovers to READY without confirmation.
        val recovery = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
        )
        assertTrue(recovery.isEmpty())
        assertEquals(LiveSessionState.READY, controller.state)
    }

    @Test
    fun trackingLossSuspendsScoringThenReacquiresOrRequiresReset() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val target = dot(-1.0, 4.0)

        var events = controller.onObservation(
            obs(frame++, controller.generation, geometryReliable = false),
        )
        assertEquals(1, events.size)
        assertTrue(events.single() is LiveSessionEvent.TrackingLost)
        assertEquals(LiveSessionState.TRACKING_LOST, controller.state)
        // No second spam while still lost.
        events = controller.onObservation(
            obs(frame++, controller.generation, registrationReliable = false),
        )
        assertTrue(events.isEmpty())
        assertEquals(LiveSessionState.TRACKING_LOST, controller.state)

        // Reacquire with reliable registration before reset threshold.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.READY, controller.state)
        // Scoring resumes and can accept a stable dot.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        val accepted = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
        )
        assertTrue(accepted.single() is LiveSessionEvent.DotAccepted)

        // Persistent tracking loss asks for explicit reset and suspends scoring.
        val second = controller()
        var secondFrame = establishBaseline(second)
        var resetEvents: List<LiveSessionEvent> = emptyList()
        for (i in 0 until config.maxTrackingLostFrames) {
            resetEvents = second.onObservation(
                obs(
                    secondFrame++,
                    second.generation,
                    registrationReliable = false,
                    ink = InkObservation.OneDot(target),
                ),
            )
        }
        assertTrue(resetEvents.any { it is LiveSessionEvent.ResetRequired })
        assertEquals(LiveSessionState.NEEDS_RESET, second.state)
        // While NEEDS_RESET even a clear dot frame is ignored (never silently absorbed).
        assertTrue(
            second.onObservation(
                obs(secondFrame++, second.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        second.requestCheckNow()
        val manualRejected = second.onObservation(
            obs(secondFrame++, second.generation, ink = InkObservation.OneDot(target)),
        )
        assertTrue(manualRejected.single() is LiveSessionEvent.CheckNowNotSafe)
    }

    @Test
    fun singleFrameGeometryGlitchDoesNotEmitTrackingLost() {
        val controller = LiveSessionController(
            LiveSessionConfig(
                baselineStableFrames = 3,
                candidateStableFrames = 2,
                candidatePositionToleranceMm = 2.0,
                geometryLostConfirmFrames = 2,
                maxTrackingLostFrames = 8,
            ),
        )
        var frame = establishBaseline(controller)
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, geometryReliable = false),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CHANGE_OR_OCCLUSION, controller.state)
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.READY, controller.state)
    }

    @Test
    fun transientRegistrationGlitchDoesNotEmitTrackingLostOrFlapVoice() {
        val controller = LiveSessionController(
            LiveSessionConfig(
                baselineStableFrames = 3,
                candidateStableFrames = 2,
                candidatePositionToleranceMm = 2.0,
                registrationLostConfirmFrames = 2,
                maxTrackingLostFrames = 8,
            ),
        )
        var frame = establishBaseline(controller)
        repeat(4) {
            assertTrue(
                controller.onObservation(
                    obs(frame++, controller.generation, registrationReliable = false),
                ).isEmpty(),
            )
            assertEquals(LiveSessionState.CHANGE_OR_OCCLUSION, controller.state)
            assertTrue(
                controller.onObservation(
                    obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
                ).isEmpty(),
            )
            assertEquals(LiveSessionState.READY, controller.state)
        }

        // Two consecutive failures confirm tracking loss once; persistent failures stay quiet
        // until the explicit reset threshold.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, registrationReliable = false),
            ).isEmpty(),
        )
        val confirmed = controller.onObservation(
            obs(frame++, controller.generation, registrationReliable = false),
        )
        assertEquals(1, confirmed.size)
        assertTrue(confirmed.single() is LiveSessionEvent.TrackingLost)
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, registrationReliable = false),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.TRACKING_LOST, controller.state)
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.READY, controller.state)
    }

    @Test
    fun handOccludingMarkersIsReacquirableAndNeverForcesReset() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val target = dot(-1.0, 4.0)

        // Simulate hand/pen covering markers while writing for far longer than reset threshold.
        for (i in 0 until 12) {
            val events = controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    geometryReliable = false,
                    detail = "Missing marker IDs [2, 3]",
                ),
            )
            if (i == 0) {
                assertTrue(events.single() is LiveSessionEvent.TrackingLost)
            } else {
                assertTrue(events.isEmpty())
            }
            assertEquals(LiveSessionState.TRACKING_LOST, controller.state)
        }

        // Hand clears: stable clear frames resume scoring against the frozen baseline.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.READY, controller.state)

        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        val accepted = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
        )
        assertEquals(1, accepted.size)
        assertTrue(accepted.single() is LiveSessionEvent.DotAccepted)
    }

    @Test
    fun rotatedWorksheetDoesNotStartBaselineOrAcceptDotsUntilUpright() {
        val controller = controller()
        var frame = 1L
        for (i in 0 until 4) {
            assertTrue(
                controller.onObservation(
                    obs(
                        frame++,
                        controller.generation,
                        orientationUpright = false,
                        ink = InkObservation.NotEvaluated,
                    ),
                ).isEmpty(),
            )
            assertEquals(LiveSessionState.SEARCHING, controller.state)
        }
        val ready = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.NotEvaluated),
        )
        assertTrue(ready.isEmpty())
        val readyEvents = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.NotEvaluated),
        )
        assertTrue(ready.isEmpty())
        val pageReady = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.NotEvaluated),
        )
        assertEquals(1, pageReady.size)
        assertTrue(pageReady.single() is LiveSessionEvent.PageReady)

        val target = dot(-1.0, 4.0)
        assertTrue(
            controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    orientationUpright = false,
                    ink = InkObservation.OneDot(target),
                ),
            ).isEmpty(),
        )
        assertTrue(
            controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    orientationUpright = false,
                    ink = InkObservation.OneDot(target),
                ),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CHANGE_OR_OCCLUSION, controller.state)

        // Once upright and stable clear, dot acceptance resumes against frozen baseline.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        val accepted = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
        )
        assertEquals(1, accepted.size)
        assertTrue(accepted.single() is LiveSessionEvent.DotAccepted)
    }

    @Test
    fun resetAndCameraRestartIncrementGenerationAndIgnoreStaleCallbacks() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val oldGeneration = controller.generation
        val oldDot = dot(-1.0, 4.0)

        val resetEvents = controller.resetBaseline("User reset")
        assertEquals(1, resetEvents.size)
        val reset = resetEvents.single() as LiveSessionEvent.BaselineReset
        assertEquals(oldGeneration + 1, reset.generation)
        assertEquals(LiveSessionState.SEARCHING, controller.state)

        // Old-generation result is stale and ignored.
        assertTrue(
            controller.onObservation(
                obs(frame++, oldGeneration, ink = InkObservation.OneDot(oldDot)),
            ).isEmpty(),
        )
        // Re-capture baseline under new generation.
        var nextFrame = establishBaseline(controller, startFrameId = frame)
        assertEquals(controller.generation, reset.generation)

        // Camera restart/background clears baseline and ignores old generation.
        val genBeforeRestart = controller.generation
        val restartEvents = controller.onCameraRestart("App backgrounded")
        assertEquals(1, restartEvents.size)
        assertTrue(restartEvents.single() is LiveSessionEvent.CameraRestarted)
        assertEquals(genBeforeRestart + 1, controller.generation)
        assertEquals(LiveSessionState.SEARCHING, controller.state)
        assertTrue(
            controller.onObservation(
                obs(nextFrame++, genBeforeRestart, ink = InkObservation.OneDot(oldDot)),
            ).isEmpty(),
        )
        establishBaseline(controller, startFrameId = nextFrame)
    }

    @Test
    fun manualCheckNowAcceptsClearDotImmediatelyButStillRejectsUnsafeViews() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val target = dot(-1.0, 4.0)

        // One clear candidate frame is not enough automatically.
        assertTrue(
            controller.onObservation(
                obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        assertEquals(LiveSessionState.CLEAR_CANDIDATE, controller.state)
        controller.requestCheckNow()
        val accepted = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.OneDot(target)),
        )
        assertEquals(1, accepted.size)
        assertTrue(accepted.single() is LiveSessionEvent.DotAccepted)

        controller.requestCheckNow()
        val noInk = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
        )
        assertEquals(1, noInk.size)
        assertTrue(noInk.single() is LiveSessionEvent.CheckNowNoInk)

        controller.requestCheckNow()
        val unsafe = controller.onObservation(
            obs(
                frame++,
                controller.generation,
                largeForeground = true,
                ink = InkObservation.OneDot(target),
            ),
        )
        assertEquals(1, unsafe.size)
        assertTrue(unsafe.single() is LiveSessionEvent.CheckNowNotSafe)
        assertFalse(unsafe.any { it is LiveSessionEvent.DotAccepted })

        controller.requestCheckNow()
        val unreadable = controller.onObservation(
            obs(
                frame++,
                controller.generation,
                ink = InkObservation.Unreadable("Blurry candidate"),
            ),
        )
        assertTrue(unreadable.single() is LiveSessionEvent.Uncertain)
        assertEquals(LiveSessionState.UNCERTAIN, controller.state)
    }

    @Test
    fun staleOutOfOrderTimestampsAndDuplicatesAreIgnored() {
        val controller = controller()
        var frame = establishBaseline(controller)
        val target = dot(-1.0, 4.0)
        val acceptedFrame = frame++
        controller.onObservation(
            obs(acceptedFrame, controller.generation, ink = InkObservation.OneDot(target)),
        )
        val secondFrame = frame++
        controller.onObservation(
            obs(secondFrame, controller.generation, ink = InkObservation.OneDot(target)),
        )

        assertTrue(
            controller.onObservation(
                obs(secondFrame, controller.generation, ink = InkObservation.OneDot(target)),
            ).isEmpty(),
        )
        // Older timestamp with larger frame id still ignored.
        assertTrue(
            controller.onObservation(
                obs(
                    frame++,
                    controller.generation,
                    ink = InkObservation.OneDot(target),
                    timestampNanos = 1L,
                ),
            ).isEmpty(),
        )
        // Next valid frame works.
        val nextResult = controller.onObservation(
            obs(frame++, controller.generation, ink = InkObservation.NoNewInk),
        )
        assertTrue(nextResult.isEmpty())
    }
}
