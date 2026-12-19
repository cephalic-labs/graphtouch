package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.vision.DetectedMarker
import com.cephaliclabs.graphtouch.vision.Homography3x3
import com.cephaliclabs.graphtouch.vision.ImagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PenObservationEngineTest {
    private val ms = 1_000_000L
    private val imageWidth = 420
    private val imageHeight = 594
    private val stride = 20
    private val columns = 21
    private val rows = 30
    private val scaleHomography = Homography3x3(
        m00 = 0.5, m01 = 0.0, m02 = 0.0,
        m10 = 0.0, m11 = 0.5, m12 = 0.0,
        m20 = 0.0, m21 = 0.0, m22 = 1.0,
    )
    private val freshGeometry = FreshPenGeometry(
        homography = scaleHomography,
        uprightWidth = imageWidth,
        uprightHeight = imageHeight,
        uncertaintyMm = 0.4,
    )

    private fun allMarkers(): List<DetectedMarker> =
        Grid01.MARKER_IDS.sorted().map { id ->
            DetectedMarker(
                id = id,
                cornersImage = Grid01.markerCorners(id).map { page ->
                    scaleHomography.mapPageMmToImage(page)!!
                },
            )
        }

    private fun colorFrame(
        frameId: Long = 1,
        arrivalMs: Long = 1_000L,
        blocks: List<Pair<IntRange, IntRange>> = listOf(5..6 to 7..8),
        rotationDegrees: Int = 0,
    ): OwnedColorSampleFrame {
        val rgb = ByteArray(columns * rows * 3) { 255.toByte() }
        for ((colRange, rowRange) in blocks) {
            for (row in rowRange) {
                for (col in colRange) {
                    val index = (row * columns + col) * 3
                    rgb[index] = 0
                    rgb[index + 1] = 255.toByte()
                    rgb[index + 2] = 0
                }
            }
        }
        return OwnedColorSampleFrame(
            frameId = frameId,
            cameraTimestampNanos = arrivalMs * ms - 5 * ms,
            arrivalElapsedNanos = arrivalMs * ms,
            sourceWidth = imageWidth,
            sourceHeight = imageHeight,
            rotationDegrees = rotationDegrees,
            sampleStride = stride,
            sampleColumns = columns,
            sampleRows = rows,
            rgbBytes = rgb,
        )
    }

    private fun input(
        engineFrame: OwnedColorSampleFrame = colorFrame(),
        frameId: Long = engineFrame.frameId,
        generation: Long = 7L,
        arrivalMs: Long = engineFrame.arrivalElapsedNanos / ms,
        orientationUpright: Boolean? = true,
        freshGeometry: FreshPenGeometry? = this.freshGeometry,
        visibleMarkers: List<DetectedMarker> = allMarkers(),
        rotationDegrees: Int = engineFrame.rotationDegrees,
    ) = PenFrameObservationInput(
        frameId = frameId,
        generation = generation,
        arrivalTimestampNanos = arrivalMs * ms,
        cameraTimestampNanos = arrivalMs * ms - 5 * ms,
        uprightWidth = engineFrame.uprightWidth.takeIf { it > 0 } ?: imageWidth,
        uprightHeight = engineFrame.uprightHeight.takeIf { it > 0 } ?: imageHeight,
        rotationDegrees = rotationDegrees,
        colorFrame = engineFrame,
        orientationUpright = orientationUpright,
        freshGeometry = freshGeometry,
        visibleMarkers = visibleMarkers,
    )

    @Test
    fun freshFourTagGeometryProducesUsableBandObservationWithoutTarget() {
        val observation = PenObservationEngine().observeFrame(input())
        assertEquals(PenObservationState.USABLE, observation.state)
        assertEquals(PenGeometrySource.FRESH_FOUR_TAG, observation.geometrySource)
        assertEquals(0L, observation.geometryAgeNanos)
        assertEquals(0.4, observation.geometryUncertaintyMm!!, 1e-9)
        assertEquals(ImagePoint(110.0, 150.0), observation.imageLocation)
        assertNotNull(observation.pageMm)
        assertEquals(55.0, observation.pageMm!!.x, 1e-9)
        assertEquals(75.0, observation.pageMm!!.y, 1e-9)
        assertEquals(PenClockSource.ELAPSED_REALTIME_NANOS, observation.clockSource)
        assertEquals(4, observation.quality.componentAreaSamples)
        assertEquals(20, observation.quality.sampleStride)
        assertEquals(10.0, observation.quality.imageUncertaintyPx!!, 1e-9)
        assertEquals(4, observation.quality.geometryLandmarksUsed)
    }

    @Test
    fun missingAmbiguousAndUncalibratedStatesNeverReuseStalePosition() {
        val engine = PenObservationEngine()
        val usable = engine.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L)))
        assertNotNull(usable.pageMm)

        val missing = engine.observeFrame(
            input(colorFrame(frameId = 2, arrivalMs = 1_033L, blocks = emptyList())),
        )
        assertEquals(PenObservationState.MISSING, missing.state)
        assertNull(missing.imageLocation)
        assertNull(missing.pageMm)
        assertNull(missing.geometrySource)

        val ambiguous = engine.observeFrame(
            input(
                colorFrame(
                    frameId = 3,
                    arrivalMs = 1_066L,
                    blocks = listOf(2..3 to 2..3, 10..11 to 20..21),
                ),
            ),
        )
        assertEquals(PenObservationState.AMBIGUOUS, ambiguous.state)
        assertNull(ambiguous.imageLocation)
        assertNull(ambiguous.pageMm)

        val noGeometryEngine = PenObservationEngine()
        val uncalibrated = noGeometryEngine.observeFrame(
            input(freshGeometry = null, visibleMarkers = emptyList()),
        )
        assertEquals(PenObservationState.UNCALIBRATED, uncalibrated.state)
        assertNotNull("current band may be shown without page mapping", uncalibrated.imageLocation)
        assertNull(uncalibrated.pageMm)
        assertTrue(uncalibrated.reason.contains("no fresh four-tag geometry"))
    }

    @Test
    fun partialObstructionUsesCachedGeometryOnlyWithVisibleLandmarksAndBounds() {
        val engine = PenObservationEngine()
        val fresh = engine.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L)))
        assertEquals(PenObservationState.USABLE, fresh.state)

        val partial = engine.observeFrame(
            input(
                colorFrame(frameId = 2, arrivalMs = 1_500L),
                freshGeometry = null,
                visibleMarkers = allMarkers().filter { it.id in setOf(1, 2) },
            ),
        )
        assertEquals(PenObservationState.USABLE, partial.state)
        assertEquals(PenGeometrySource.CACHED_PARTIAL_OBSTRUCTION, partial.geometrySource)
        assertEquals(500 * ms, partial.geometryAgeNanos)
        assertEquals(2, partial.quality.geometryLandmarksUsed)
        assertEquals(1.25, partial.geometryUncertaintyMm!!, 1e-9)
        assertEquals(55.0, partial.pageMm!!.x, 1e-9)

        val tooFewLandmarks = engine.observeFrame(
            input(
                colorFrame(frameId = 3, arrivalMs = 1_600L),
                freshGeometry = null,
                visibleMarkers = allMarkers().filter { it.id == 1 },
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, tooFewLandmarks.state)
        assertNull(tooFewLandmarks.pageMm)
        assertTrue(tooFewLandmarks.reason.contains("independent visible landmarks"))
    }

    @Test
    fun pageSlideWhileCoveredInvalidatesCachedGeometry() {
        val engine = PenObservationEngine()
        engine.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L)))
        val shiftedMarkers = allMarkers()
            .filter { it.id in setOf(1, 2) }
            .map { marker ->
                DetectedMarker(
                    id = marker.id,
                    cornersImage = marker.cornersImage.map { point ->
                        ImagePoint(point.x + 20.0, point.y)
                    },
                )
            }
        val slid = engine.observeFrame(
            input(
                colorFrame(frameId = 2, arrivalMs = 1_450L),
                freshGeometry = null,
                visibleMarkers = shiftedMarkers,
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, slid.state)
        assertNull(slid.pageMm)
        assertTrue(slid.reason.contains("page slip detected"))

        val afterInvalidation = engine.observeFrame(
            input(
                colorFrame(frameId = 3, arrivalMs = 1_500L),
                freshGeometry = null,
                visibleMarkers = allMarkers().filter { it.id in setOf(1, 2) },
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, afterInvalidation.state)
        assertTrue(afterInvalidation.reason.contains("no fresh four-tag geometry"))
    }

    @Test
    fun orientationChangeAndOldCachedGeometryStopGuidance() {
        val engine = PenObservationEngine()
        engine.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L)))
        val rotated = engine.observeFrame(
            input(
                colorFrame(frameId = 2, arrivalMs = 1_100L),
                orientationUpright = false,
                freshGeometry = null,
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, rotated.state)
        assertTrue(rotated.reason.contains("orientation is not upright"))
        val afterRotation = engine.observeFrame(
            input(
                colorFrame(frameId = 3, arrivalMs = 1_200L),
                freshGeometry = null,
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, afterRotation.state)
        assertTrue(afterRotation.reason.contains("no fresh four-tag geometry"))

        val engine2 = PenObservationEngine()
        engine2.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L)))
        val stale = engine2.observeFrame(
            input(
                colorFrame(frameId = 2, arrivalMs = 3_501L),
                freshGeometry = null,
            ),
        )
        assertEquals(PenObservationState.STALE, stale.state)
        assertNull(stale.imageLocation)
        assertNull(stale.pageMm)
        assertTrue(stale.reason.contains("cached geometry age"))
    }

    @Test
    fun motionConsistencyRejectsSuddenJumpThenReacquires() {
        val engine = PenObservationEngine()
        val first = engine.observeFrame(
            input(colorFrame(frameId = 1, arrivalMs = 1_000L)),
        )
        assertEquals(PenObservationState.USABLE, first.state)
        val jumped = engine.observeFrame(
            input(
                colorFrame(
                    frameId = 2,
                    arrivalMs = 1_100L,
                    blocks = listOf(17..18 to 25..26),
                ),
            ),
        )
        assertEquals(PenObservationState.AMBIGUOUS, jumped.state)
        assertTrue(jumped.reason.contains("jump inconsistent"))
        assertNull(jumped.imageLocation)
        assertNull(jumped.pageMm)
        val reacquired = engine.observeFrame(
            input(
                colorFrame(
                    frameId = 3,
                    arrivalMs = 1_200L,
                    blocks = listOf(17..18 to 25..26),
                ),
            ),
        )
        assertEquals(PenObservationState.USABLE, reacquired.state)
    }

    @Test
    fun generationChangeBackwardsTimestampAndExplicitInvalidationResetGeometry() {
        val engine = PenObservationEngine()
        engine.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L), generation = 7L))
        val newGeneration = engine.observeFrame(
            input(
                colorFrame(frameId = 2, arrivalMs = 1_100L),
                generation = 8L,
                freshGeometry = null,
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, newGeneration.state)
        assertTrue(newGeneration.reason.contains("no fresh four-tag geometry"))

        val engine2 = PenObservationEngine()
        engine2.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L), generation = 7L))
        val backwards = engine2.observeFrame(
            input(colorFrame(frameId = 2, arrivalMs = 900L), generation = 7L),
        )
        assertEquals(PenObservationState.STALE, backwards.state)
        assertTrue(backwards.reason.contains("non-monotonic"))
        assertNull(backwards.pageMm)

        val engine3 = PenObservationEngine()
        engine3.observeFrame(input(colorFrame(frameId = 1, arrivalMs = 1_000L)))
        engine3.invalidateGeometry()
        val invalidated = engine3.observeFrame(
            input(
                colorFrame(frameId = 2, arrivalMs = 1_100L),
                freshGeometry = null,
            ),
        )
        assertEquals(PenObservationState.UNCALIBRATED, invalidated.state)
    }
}
