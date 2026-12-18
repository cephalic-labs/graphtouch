package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.vision.DetectedMarker
import com.cephaliclabs.graphtouch.vision.Homography3x3
import kotlin.math.hypot

data class PenGeometryConfig(
    val maxCachedGeometryAgeNanos: Long = 2_000_000_000L,
    val maxLandmarkSlipMm: Double = 2.0,
    val minVisibleLandmarksForCached: Int = 2,
    val cachedBaseUncertaintyMm: Double = 1.0,
    val cachedAgeGrowthMmPerSecond: Double = 0.5,
) {
    init {
        require(maxCachedGeometryAgeNanos > 0L) { "maxCachedGeometryAgeNanos must be positive" }
        require(maxLandmarkSlipMm > 0.0 && maxLandmarkSlipMm.isFinite()) {
            "maxLandmarkSlipMm must be finite and positive"
        }
        require(minVisibleLandmarksForCached >= 2) {
            "minVisibleLandmarksForCached must be at least 2"
        }
        require(cachedBaseUncertaintyMm >= 0.0 && cachedBaseUncertaintyMm.isFinite()) {
            "cachedBaseUncertaintyMm must be finite and non-negative"
        }
        require(cachedAgeGrowthMmPerSecond >= 0.0 && cachedAgeGrowthMmPerSecond.isFinite()) {
            "cachedAgeGrowthMmPerSecond must be finite and non-negative"
        }
    }
}

data class FreshPenGeometry(
    val homography: Homography3x3,
    val uprightWidth: Int,
    val uprightHeight: Int,
    val uncertaintyMm: Double,
)

sealed interface PenGeometryResolution {
    data class Available(
        val homography: Homography3x3,
        val source: PenGeometrySource,
        val ageNanos: Long,
        val uncertaintyMm: Double,
        val landmarksUsed: Int,
        val maxLandmarkResidualMm: Double,
    ) : PenGeometryResolution

    data class Unavailable(
        val state: PenObservationState,
        val reason: String,
    ) : PenGeometryResolution
}

/**
 * Trustworthy page geometry cache for debug pen observation only.
 *
 * Fresh four-tag geometry is preferred. During a short partial obstruction, cached geometry
 * is allowed only when at least two independently visible markers match the cached pose
 * within the configured slip threshold and the cache age/uncertainty bounds are satisfied.
 * Any orientation change, page slip, generation change, non-monotonic timestamp or age
 * overrun stops guidance and invalidates the cache. Scoring never consumes this cache.
 */
class PenGeometryCache(
    private val config: PenGeometryConfig = PenGeometryConfig(),
) {
    private data class CachedGeometry(
        val homography: Homography3x3,
        val uprightWidth: Int,
        val uprightHeight: Int,
        val generation: Long,
        val timestampNanos: Long,
        val uncertaintyMm: Double,
    )

    private var cached: CachedGeometry? = null

    fun invalidate() {
        cached = null
    }

    fun resolve(
        generation: Long,
        timestampNanos: Long,
        orientationUpright: Boolean?,
        freshGeometry: FreshPenGeometry?,
        visibleMarkers: List<DetectedMarker>,
    ): PenGeometryResolution {
        if (orientationUpright == false) {
            invalidate()
            return PenGeometryResolution.Unavailable(
                PenObservationState.UNCALIBRATED,
                "page orientation is not upright",
            )
        }
        if (freshGeometry != null) {
            cached = CachedGeometry(
                homography = freshGeometry.homography,
                uprightWidth = freshGeometry.uprightWidth,
                uprightHeight = freshGeometry.uprightHeight,
                generation = generation,
                timestampNanos = timestampNanos,
                uncertaintyMm = freshGeometry.uncertaintyMm,
            )
            return PenGeometryResolution.Available(
                homography = freshGeometry.homography,
                source = PenGeometrySource.FRESH_FOUR_TAG,
                ageNanos = 0L,
                uncertaintyMm = freshGeometry.uncertaintyMm,
                landmarksUsed = Grid01.MARKER_IDS.size,
                maxLandmarkResidualMm = 0.0,
            )
        }

        val current = cached ?: return PenGeometryResolution.Unavailable(
            PenObservationState.UNCALIBRATED,
            "no fresh four-tag geometry",
        )
        if (current.generation != generation) {
            invalidate()
            return PenGeometryResolution.Unavailable(
                PenObservationState.UNCALIBRATED,
                "session generation changed",
            )
        }
        if (timestampNanos < current.timestampNanos) {
            invalidate()
            return PenGeometryResolution.Unavailable(
                PenObservationState.STALE,
                "observation timestamp is older than cached geometry",
            )
        }
        val ageNanos = timestampNanos - current.timestampNanos
        if (ageNanos > config.maxCachedGeometryAgeNanos) {
            invalidate()
            return PenGeometryResolution.Unavailable(
                PenObservationState.STALE,
                "cached geometry age ${ageNanos}ns exceeds ${config.maxCachedGeometryAgeNanos}ns",
            )
        }
        val distinctIds = visibleMarkers.map { it.id }.toSet()
        if (distinctIds.size != visibleMarkers.size ||
            distinctIds.size < config.minVisibleLandmarksForCached
        ) {
            return PenGeometryResolution.Unavailable(
                PenObservationState.UNCALIBRATED,
                "need at least ${config.minVisibleLandmarksForCached} independent visible " +
                    "landmarks to verify cached geometry",
            )
        }

        var maxResidualMm = 0.0
        for (marker in visibleMarkers) {
            val expectedCorners = Grid01.markerCorners(marker.id)
            for (cornerIndex in 0..3) {
                val mapped = current.homography.mapImageToPageMm(marker.cornersImage[cornerIndex])
                    ?: run {
                        invalidate()
                        return PenGeometryResolution.Unavailable(
                            PenObservationState.UNCALIBRATED,
                            "cached homography could not project landmark ${marker.id}",
                        )
                    }
                val expected = expectedCorners[cornerIndex]
                val residual = hypot(mapped.x - expected.x, mapped.y - expected.y)
                if (residual > maxResidualMm) maxResidualMm = residual
            }
        }
        if (maxResidualMm > config.maxLandmarkSlipMm) {
            invalidate()
            return PenGeometryResolution.Unavailable(
                PenObservationState.UNCALIBRATED,
                "page slip detected: landmark residual %.2fmm exceeds %.2fmm"
                    .format(maxResidualMm, config.maxLandmarkSlipMm),
            )
        }
        val ageSeconds = ageNanos / 1_000_000_000.0
        val uncertaintyMm = config.cachedBaseUncertaintyMm +
            maxResidualMm +
            config.cachedAgeGrowthMmPerSecond * ageSeconds
        return PenGeometryResolution.Available(
            homography = current.homography,
            source = PenGeometrySource.CACHED_PARTIAL_OBSTRUCTION,
            ageNanos = ageNanos,
            uncertaintyMm = uncertaintyMm,
            landmarksUsed = visibleMarkers.size,
            maxLandmarkResidualMm = maxResidualMm,
        )
    }
}
