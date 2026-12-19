package com.cephaliclabs.graphtouch.camera

import kotlin.math.ceil

/**
 * Debug-only per-frame timing sample. All timestamps and durations are monotonic nanoseconds.
 * Camera timestamps are compared with the analyzer-entry elapsed-realtime clock only after
 * checking compatibility; analyzer-entry latency is always reported independently.
 */
data class LiveFrameTimingSample(
    val frameId: Long,
    val cameraTimestampNanos: Long,
    val entryElapsedNanos: Long,
    val markerDetectionNanos: Long,
    val rectificationNanos: Long,
    val registrationNanos: Long,
    val inkDetectionNanos: Long,
    val dispatchStartElapsedNanos: Long,
    val dispatchEndElapsedNanos: Long,
    val penObservationNanos: Long = 0L,
    val penTrackingEnabled: Boolean = false,
    val rectificationFailed: Boolean = false,
    val registrationFailed: Boolean = false,
)

data class PenObservationCounts(
    var usable: Int = 0,
    var missing: Int = 0,
    var ambiguous: Int = 0,
    var uncalibrated: Int = 0,
    var stale: Int = 0,
)

data class LiveSessionEventCounts(
    var pageReady: Int = 0,
    var dotAccepted: Int = 0,
    var uncertain: Int = 0,
    var trackingLost: Int = 0,
    var resetRequired: Int = 0,
    var baselineReset: Int = 0,
    var cameraRestarted: Int = 0,
    var checkNowNoInk: Int = 0,
    var checkNowNotSafe: Int = 0,
) {
    fun add(events: Iterable<LiveSessionEvent>) {
        for (event in events) add(event)
    }

    fun add(event: LiveSessionEvent) {
        when (event) {
            is LiveSessionEvent.PageReady -> pageReady++
            is LiveSessionEvent.DotAccepted -> dotAccepted++
            is LiveSessionEvent.Uncertain -> uncertain++
            is LiveSessionEvent.TrackingLost -> trackingLost++
            is LiveSessionEvent.ResetRequired -> resetRequired++
            is LiveSessionEvent.BaselineReset -> baselineReset++
            is LiveSessionEvent.CameraRestarted -> cameraRestarted++
            is LiveSessionEvent.CheckNowNoInk -> checkNowNoInk++
            is LiveSessionEvent.CheckNowNotSafe -> checkNowNotSafe++
        }
    }
}

data class LiveFrameTimingSummary(
    val windowStartElapsedNanos: Long,
    val windowEndElapsedNanos: Long,
    val frameCount: Int,
    val analyzedFps: Double?,
    val processingP50Ms: Double,
    val processingP95Ms: Double,
    val entryToDispatchP50Ms: Double,
    val entryToDispatchP95Ms: Double,
    val dispatchP50Ms: Double,
    val dispatchP95Ms: Double,
    val markerDetectionP50Ms: Double,
    val markerDetectionP95Ms: Double,
    val rectificationP50Ms: Double,
    val rectificationP95Ms: Double,
    val registrationP50Ms: Double,
    val registrationP95Ms: Double,
    val inkDetectionP50Ms: Double,
    val inkDetectionP95Ms: Double,
    val interResultGapP50Ms: Double?,
    val interResultGapP95Ms: Double?,
    val interResultGapMaxMs: Double?,
    val cameraTimestampCompatibleCount: Int,
    val cameraTimestampIncompatibleCount: Int,
    val cameraTimestampDeltaP50Ms: Double?,
    val cameraTimestampDeltaP95Ms: Double?,
    val cameraToDispatchP50Ms: Double?,
    val cameraToDispatchP95Ms: Double?,
    val rectificationFailures: Int,
    val registrationFailures: Int,
    val penTrackingEnabled: Boolean,
    val penObservationP50Ms: Double,
    val penObservationP95Ms: Double,
    val penUsableGapP50Ms: Double?,
    val penUsableGapP95Ms: Double?,
    val penUsableGapMaxMs: Double?,
    val penCounts: PenObservationCounts,
    val eventCounts: LiveSessionEventCounts,
)

/**
 * Aggregates monotonic debug timings and emits one numeric summary at most once per second.
 * Quantiles use the nearest-rank method on the sorted window samples.
 */
class LiveFrameTimingAggregator(
    private val summaryIntervalNanos: Long = 1_000_000_000L,
    private val maxCameraTimestampLagNanos: Long = 5_000_000_000L,
) {
    init {
        require(summaryIntervalNanos > 0L) { "summaryIntervalNanos must be positive" }
        require(maxCameraTimestampLagNanos > 0L) { "maxCameraTimestampLagNanos must be positive" }
    }

    private val samples = ArrayList<LiveFrameTimingSample>()
    private val gapsNanos = ArrayList<Long>()
    private var previousDispatchStartNanos: Long? = null
    private var lastSummaryAtNanos: Long? = null
    private val eventCounts = LiveSessionEventCounts()
    private val penCounts = PenObservationCounts()
    private val penUsableGapsNanos = ArrayList<Long>()
    private var previousPenUsableTimestampNanos: Long? = null
    private var previousPenGeneration: Long? = null

    fun recordEvents(events: Iterable<LiveSessionEvent>) {
        eventCounts.add(events)
    }

    fun recordEvent(event: LiveSessionEvent) {
        eventCounts.add(event)
    }

    fun recordPenObservation(observation: PenObservation) {
        when (observation.state) {
            PenObservationState.USABLE -> {
                penCounts.usable++
                val previousGeneration = previousPenGeneration
                val previousTimestamp = previousPenUsableTimestampNanos
                if (previousGeneration == observation.generation &&
                    previousTimestamp != null &&
                    observation.timestampNanos > previousTimestamp
                ) {
                    penUsableGapsNanos.add(observation.timestampNanos - previousTimestamp)
                }
                previousPenGeneration = observation.generation
                previousPenUsableTimestampNanos = observation.timestampNanos
            }
            PenObservationState.MISSING -> {
                penCounts.missing++
                previousPenUsableTimestampNanos = null
            }
            PenObservationState.AMBIGUOUS -> {
                penCounts.ambiguous++
                previousPenUsableTimestampNanos = null
            }
            PenObservationState.UNCALIBRATED -> {
                penCounts.uncalibrated++
                previousPenUsableTimestampNanos = null
            }
            PenObservationState.STALE -> {
                penCounts.stale++
                previousPenUsableTimestampNanos = null
            }
        }
    }

    fun record(sample: LiveFrameTimingSample): LiveFrameTimingSummary? {
        samples.add(sample)
        val previousDispatch = previousDispatchStartNanos
        if (previousDispatch != null) {
            val gap = sample.dispatchStartElapsedNanos - previousDispatch
            if (gap >= 0L) gapsNanos.add(gap)
        }
        previousDispatchStartNanos = sample.dispatchStartElapsedNanos

        val now = sample.dispatchEndElapsedNanos
        val lastSummary = lastSummaryAtNanos
        if (lastSummary == null) {
            lastSummaryAtNanos = now
            return null
        }
        if (now - lastSummary < summaryIntervalNanos) return null
        val summary = buildSummary(now)
        samples.clear()
        gapsNanos.clear()
        resetEvents()
        lastSummaryAtNanos = now
        return summary
    }

    private fun buildSummary(windowEndNanos: Long): LiveFrameTimingSummary {
        val processing = samples.map { (it.dispatchEndElapsedNanos - it.entryElapsedNanos) }
        val entryToDispatch = samples.map { (it.dispatchStartElapsedNanos - it.entryElapsedNanos) }
        val dispatch = samples.map { (it.dispatchEndElapsedNanos - it.dispatchStartElapsedNanos) }
        val marker = samples.map { it.markerDetectionNanos }
        val rectification = samples.map { it.rectificationNanos }
        val registration = samples.map { it.registrationNanos }
        val ink = samples.map { it.inkDetectionNanos }
        val pen = samples.map { it.penObservationNanos }

        val cameraDeltas = ArrayList<Long>()
        val cameraToDispatch = ArrayList<Long>()
        var compatibleCount = 0
        var incompatibleCount = 0
        for (sample in samples) {
            val delta = sample.entryElapsedNanos - sample.cameraTimestampNanos
            val compatible = sample.cameraTimestampNanos > 0L &&
                delta >= 0L &&
                delta <= maxCameraTimestampLagNanos
            if (compatible) {
                compatibleCount++
                cameraDeltas.add(delta)
                cameraToDispatch.add(sample.dispatchStartElapsedNanos - sample.cameraTimestampNanos)
            } else {
                incompatibleCount++
            }
        }

        val firstEntry = samples.minOfOrNull { it.entryElapsedNanos } ?: windowEndNanos
        val lastEntry = samples.maxOfOrNull { it.entryElapsedNanos } ?: windowEndNanos
        val entrySpanNanos = lastEntry - firstEntry
        val analyzedFps = if (samples.size >= 2 && entrySpanNanos > 0L) {
            (samples.size - 1) * 1_000_000_000.0 / entrySpanNanos
        } else {
            null
        }
        val eventSnapshot = LiveSessionEventCounts(
            pageReady = eventCounts.pageReady,
            dotAccepted = eventCounts.dotAccepted,
            uncertain = eventCounts.uncertain,
            trackingLost = eventCounts.trackingLost,
            resetRequired = eventCounts.resetRequired,
            baselineReset = eventCounts.baselineReset,
            cameraRestarted = eventCounts.cameraRestarted,
            checkNowNoInk = eventCounts.checkNowNoInk,
            checkNowNotSafe = eventCounts.checkNowNotSafe,
        )
        return LiveFrameTimingSummary(
            windowStartElapsedNanos = firstEntry,
            windowEndElapsedNanos = lastEntry,
            frameCount = samples.size,
            analyzedFps = analyzedFps,
            processingP50Ms = p50(processing),
            processingP95Ms = p95(processing),
            entryToDispatchP50Ms = p50(entryToDispatch),
            entryToDispatchP95Ms = p95(entryToDispatch),
            dispatchP50Ms = p50(dispatch),
            dispatchP95Ms = p95(dispatch),
            markerDetectionP50Ms = p50(marker),
            markerDetectionP95Ms = p95(marker),
            rectificationP50Ms = p50(rectification),
            rectificationP95Ms = p95(rectification),
            registrationP50Ms = p50(registration),
            registrationP95Ms = p95(registration),
            inkDetectionP50Ms = p50(ink),
            inkDetectionP95Ms = p95(ink),
            interResultGapP50Ms = gapsNanos.takeIf { it.isNotEmpty() }?.let { p50(it) },
            interResultGapP95Ms = gapsNanos.takeIf { it.isNotEmpty() }?.let { p95(it) },
            interResultGapMaxMs = gapsNanos.maxOrNull()?.let { it / 1_000_000.0 },
            cameraTimestampCompatibleCount = compatibleCount,
            cameraTimestampIncompatibleCount = incompatibleCount,
            cameraTimestampDeltaP50Ms = cameraDeltas.takeIf { it.isNotEmpty() }?.let { p50(it) },
            cameraTimestampDeltaP95Ms = cameraDeltas.takeIf { it.isNotEmpty() }?.let { p95(it) },
            cameraToDispatchP50Ms = cameraToDispatch.takeIf { it.isNotEmpty() }?.let { p50(it) },
            cameraToDispatchP95Ms = cameraToDispatch.takeIf { it.isNotEmpty() }?.let { p95(it) },
            rectificationFailures = samples.count { it.rectificationFailed },
            registrationFailures = samples.count { it.registrationFailed },
            penTrackingEnabled = samples.any { it.penTrackingEnabled },
            penObservationP50Ms = p50(pen),
            penObservationP95Ms = p95(pen),
            penUsableGapP50Ms = penUsableGapsNanos.takeIf { it.isNotEmpty() }?.let { p50(it) },
            penUsableGapP95Ms = penUsableGapsNanos.takeIf { it.isNotEmpty() }?.let { p95(it) },
            penUsableGapMaxMs = penUsableGapsNanos.maxOrNull()?.let { it / 1_000_000.0 },
            penCounts = PenObservationCounts(
                usable = penCounts.usable,
                missing = penCounts.missing,
                ambiguous = penCounts.ambiguous,
                uncalibrated = penCounts.uncalibrated,
                stale = penCounts.stale,
            ),
            eventCounts = eventSnapshot,
        )
    }

    private fun resetEvents() {
        eventCounts.pageReady = 0
        eventCounts.dotAccepted = 0
        eventCounts.uncertain = 0
        eventCounts.trackingLost = 0
        eventCounts.resetRequired = 0
        eventCounts.baselineReset = 0
        eventCounts.cameraRestarted = 0
        eventCounts.checkNowNoInk = 0
        eventCounts.checkNowNotSafe = 0
        penCounts.usable = 0
        penCounts.missing = 0
        penCounts.ambiguous = 0
        penCounts.uncalibrated = 0
        penCounts.stale = 0
        penUsableGapsNanos.clear()
    }

    companion object {
        fun percentileNearestRank(valuesNanos: List<Long>, percentile: Double): Double {
            if (valuesNanos.isEmpty()) return 0.0
            require(percentile > 0.0 && percentile <= 1.0) {
                "percentile must be in (0, 1], got $percentile"
            }
            val sorted = valuesNanos.sorted()
            val rank = ceil(percentile * sorted.size).toInt().coerceIn(1, sorted.size)
            return sorted[rank - 1] / 1_000_000.0
        }

        private fun p50(valuesNanos: List<Long>): Double =
            percentileNearestRank(valuesNanos, 0.50)

        private fun p95(valuesNanos: List<Long>): Double =
            percentileNearestRank(valuesNanos, 0.95)
    }
}

fun LiveFrameTimingSummary.toLogLine(): String {
    fun ms(value: Double?): String = value?.let { "%.2f".format(it) } ?: "n/a"
    fun pair(first: Double, second: Double): String =
        "%.2f/%.2f".format(first, second)
    val cameraLatency = if (cameraTimestampCompatibleCount > 0) {
        "${ms(cameraToDispatchP50Ms)}/${ms(cameraToDispatchP95Ms)}"
    } else {
        "n/a"
    }
    val delta = if (cameraTimestampCompatibleCount > 0) {
        "${ms(cameraTimestampDeltaP50Ms)}/${ms(cameraTimestampDeltaP95Ms)}"
    } else {
        "n/a"
    }
    return "timing frames=$frameCount fps=${ms(analyzedFps)} windowMs=" +
        "%.0f".format((windowEndElapsedNanos - windowStartElapsedNanos) / 1_000_000.0) +
        " processingMs(p50/p95)=${pair(processingP50Ms, processingP95Ms)}" +
        " entryToDispatchMs=${pair(entryToDispatchP50Ms, entryToDispatchP95Ms)}" +
        " dispatchMs=${pair(dispatchP50Ms, dispatchP95Ms)}" +
        " markerMs=${pair(markerDetectionP50Ms, markerDetectionP95Ms)}" +
        " rectMs=${pair(rectificationP50Ms, rectificationP95Ms)}" +
        " regMs=${pair(registrationP50Ms, registrationP95Ms)}" +
        " inkMs=${pair(inkDetectionP50Ms, inkDetectionP95Ms)}" +
        " interResultGapMs=${ms(interResultGapP50Ms)}/${ms(interResultGapP95Ms)}/${ms(interResultGapMaxMs)}" +
        " cameraTs=compatible:$cameraTimestampCompatibleCount/incompatible:$cameraTimestampIncompatibleCount" +
        " cameraDeltaMs=$delta cameraToDispatchMs=$cameraLatency" +
        " rectFail=$rectificationFailures regFail=$registrationFailures" +
        " penFlag=${if (penTrackingEnabled) "on" else "off"}" +
        " penMs=${pair(penObservationP50Ms, penObservationP95Ms)}" +
        " penUsableGapMs=${ms(penUsableGapP50Ms)}/${ms(penUsableGapP95Ms)}/${ms(penUsableGapMaxMs)}" +
        " pen(usable=${penCounts.usable},missing=${penCounts.missing}," +
        "ambiguous=${penCounts.ambiguous},uncalibrated=${penCounts.uncalibrated}," +
        "stale=${penCounts.stale})" +
        " events(pageReady=${eventCounts.pageReady},dotAccepted=${eventCounts.dotAccepted}," +
        "uncertain=${eventCounts.uncertain},trackingLost=${eventCounts.trackingLost}," +
        "resetRequired=${eventCounts.resetRequired},baselineReset=${eventCounts.baselineReset}," +
        "cameraRestarted=${eventCounts.cameraRestarted}," +
        "checkNowNoInk=${eventCounts.checkNowNoInk},checkNowNotSafe=${eventCounts.checkNowNotSafe})"
}
