package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveFrameTimingTest {
    private val ms = 1_000_000L

    private fun sample(
        frameId: Long,
        entryMs: Long,
        cameraTimestampMs: Long = entryMs - 20L,
        dispatchStartOffsetMs: Long = 10L,
        dispatchEndOffsetMs: Long = 12L,
        markerMs: Long = 1L,
        rectificationMs: Long = 3L,
        registrationMs: Long = 4L,
        inkMs: Long = 5L,
        penMs: Long = 0L,
        penTrackingEnabled: Boolean = false,
        rectificationFailed: Boolean = false,
        registrationFailed: Boolean = false,
    ) = LiveFrameTimingSample(
        frameId = frameId,
        cameraTimestampNanos = cameraTimestampMs * ms,
        entryElapsedNanos = entryMs * ms,
        markerDetectionNanos = markerMs * ms,
        rectificationNanos = rectificationMs * ms,
        registrationNanos = registrationMs * ms,
        inkDetectionNanos = inkMs * ms,
        dispatchStartElapsedNanos = (entryMs + dispatchStartOffsetMs) * ms,
        dispatchEndElapsedNanos = (entryMs + dispatchEndOffsetMs) * ms,
        penObservationNanos = penMs * ms,
        penTrackingEnabled = penTrackingEnabled,
        rectificationFailed = rectificationFailed,
        registrationFailed = registrationFailed,
    )

    @Test
    fun aggregatesActualFpsLatencyStagesGapsAndEventsAtMostOncePerSecond() {
        val aggregator = LiveFrameTimingAggregator(summaryIntervalNanos = 1_000_000_000L)
        var summary: LiveFrameTimingSummary? = null
        for (index in 0..10) {
            val events = when (index) {
                0 -> listOf(
                    LiveSessionEvent.PageReady(frameId = 1, timestampNanos = 1),
                )
                3 -> listOf(
                    LiveSessionEvent.DotAccepted(
                        frameId = 4,
                        timestampNanos = 4,
                        dot = com.cephaliclabs.graphtouch.camera.ObservedDot(
                            Grid01.graphToPage(GraphPoint(-1.0, 4.0)),
                            Grid01.classify(Grid01.graphToPage(GraphPoint(-1.0, 4.0))),
                        ),
                    ),
                )
                7 -> listOf(
                    LiveSessionEvent.ResetRequired(frameId = 8, timestampNanos = 8, reason = "x"),
                )
                else -> emptyList()
            }
            aggregator.recordEvents(events)
            val result = aggregator.record(
                sample(frameId = (index + 1).toLong(), entryMs = (index + 1) * 100L),
            )
            if (index < 10) assertNull("summary must not exceed once per second", result)
            summary = result
        }
        assertNotNull(summary)
        val actual = summary!!
        assertEquals(11, actual.frameCount)
        assertEquals(10.0, actual.analyzedFps!!, 1e-6)
        assertEquals(12.0, actual.processingP50Ms, 1e-9)
        assertEquals(12.0, actual.processingP95Ms, 1e-9)
        assertEquals(10.0, actual.entryToDispatchP50Ms, 1e-9)
        assertEquals(2.0, actual.dispatchP50Ms, 1e-9)
        assertEquals(1.0, actual.markerDetectionP50Ms, 1e-9)
        assertEquals(3.0, actual.rectificationP50Ms, 1e-9)
        assertEquals(4.0, actual.registrationP50Ms, 1e-9)
        assertEquals(5.0, actual.inkDetectionP50Ms, 1e-9)
        assertEquals(100.0, actual.interResultGapP50Ms!!, 1e-9)
        assertEquals(100.0, actual.interResultGapP95Ms!!, 1e-9)
        assertEquals(100.0, actual.interResultGapMaxMs!!, 1e-9)
        assertEquals(11, actual.cameraTimestampCompatibleCount)
        assertEquals(0, actual.cameraTimestampIncompatibleCount)
        assertEquals(20.0, actual.cameraTimestampDeltaP50Ms!!, 1e-9)
        assertEquals(30.0, actual.cameraToDispatchP50Ms!!, 1e-9)
        assertEquals(1, actual.eventCounts.pageReady)
        assertEquals(1, actual.eventCounts.dotAccepted)
        assertEquals(1, actual.eventCounts.resetRequired)
        assertEquals(0, actual.eventCounts.baselineReset)

        // New window: counts reset and no summary emits before another second.
        val next = aggregator.record(sample(frameId = 12, entryMs = 1200L))
        assertNull(next)
        val later = aggregator.record(sample(frameId = 13, entryMs = 1300L))
        assertNull(later)
        val secondWindow = aggregator.record(sample(frameId = 14, entryMs = 1400L))
        assertNull(secondWindow)
        val emitted = aggregator.record(sample(frameId = 15, entryMs = 2200L))
        assertNotNull(emitted)
        assertEquals(0, emitted!!.eventCounts.dotAccepted)
        assertEquals(0, emitted.eventCounts.resetRequired)
    }

    @Test
    fun incompatibleCameraTimestampReportsEntryLatencyInsteadOfCameraLatency() {
        val aggregator = LiveFrameTimingAggregator(summaryIntervalNanos = 1_000_000_000L)
        var summary: LiveFrameTimingSummary? = null
        for (index in 0..10) {
            summary = aggregator.record(
                sample(
                    frameId = (index + 1).toLong(),
                    entryMs = index * 100L,
                    cameraTimestampMs = if (index % 2 == 0) 0L else 1_000_000L,
                    rectificationFailed = index == 4,
                    registrationFailed = index == 6,
                    markerMs = 1L + index,
                    rectificationMs = 3L,
                    registrationMs = 4L,
                    inkMs = 5L,
                ),
            ) ?: summary
        }
        assertNotNull(summary)
        val actual = summary!!
        assertEquals(0, actual.cameraTimestampCompatibleCount)
        assertEquals(11, actual.cameraTimestampIncompatibleCount)
        assertNull(actual.cameraTimestampDeltaP50Ms)
        assertNull(actual.cameraToDispatchP50Ms)
        assertEquals(10.0, actual.entryToDispatchP50Ms, 1e-9)
        assertEquals(10.0, actual.entryToDispatchP95Ms, 1e-9)
        assertEquals(1, actual.rectificationFailures)
        assertEquals(1, actual.registrationFailures)
        val line = actual.toLogLine()
        assertTrue(line.contains("cameraTs=compatible:0/incompatible:11"))
        assertTrue(line.contains("cameraToDispatchMs=n/a"))
        assertTrue(line.contains("entryToDispatchMs=10.00/10.00"))
    }

    @Test
    fun penObservationCountsTimingAndUsableGapsAreAggregated() {
        val aggregator = LiveFrameTimingAggregator(summaryIntervalNanos = 1_000_000_000L)
        var summary: LiveFrameTimingSummary? = null
        for (index in 0..10) {
            val entryMs = 100L + index * 100L
            val state = when (index) {
                3 -> PenObservationState.MISSING
                4 -> PenObservationState.AMBIGUOUS
                5 -> PenObservationState.UNCALIBRATED
                6 -> PenObservationState.STALE
                else -> PenObservationState.USABLE
            }
            aggregator.recordPenObservation(
                PenObservation(
                    frameId = (index + 1).toLong(),
                    generation = 1L,
                    timestampNanos = entryMs * ms,
                    state = state,
                    reason = "test",
                ),
            )
            summary = aggregator.record(
                sample(
                    frameId = (index + 1).toLong(),
                    entryMs = entryMs,
                    penMs = 7L,
                    penTrackingEnabled = true,
                ),
            ) ?: summary
        }
        assertNotNull(summary)
        val actual = summary!!
        assertTrue(actual.penTrackingEnabled)
        assertEquals(7.0, actual.penObservationP50Ms, 1e-9)
        assertEquals(7.0, actual.penObservationP95Ms, 1e-9)
        assertEquals(7, actual.penCounts.usable)
        assertEquals(1, actual.penCounts.missing)
        assertEquals(1, actual.penCounts.ambiguous)
        assertEquals(1, actual.penCounts.uncalibrated)
        assertEquals(1, actual.penCounts.stale)
        assertEquals(100.0, actual.penUsableGapP50Ms!!, 1e-9)
        assertTrue(actual.toLogLine().contains("penFlag=on"))
        assertTrue(actual.toLogLine().contains("penUsableGapMs=100.00/100.00/100.00"))
    }

    @Test
    fun nearestRankQuantilesMatchDocumentedMethod() {
        val values = (1..10).map { it * ms }
        assertEquals(5.0, LiveFrameTimingAggregator.percentileNearestRank(values, 0.50), 1e-9)
        assertEquals(10.0, LiveFrameTimingAggregator.percentileNearestRank(values, 0.95), 1e-9)
        assertEquals(1.0, LiveFrameTimingAggregator.percentileNearestRank(values, 0.05), 1e-9)
        assertEquals(0.0, LiveFrameTimingAggregator.percentileNearestRank(emptyList(), 0.5), 1e-9)
    }
}
