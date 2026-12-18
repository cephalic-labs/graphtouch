package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.DetectedMarker
import com.cephaliclabs.graphtouch.vision.ImagePoint
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingGuidanceTest {
    private val uprightCentres = mapOf(
        0 to Pair(100.0, 100.0),
        1 to Pair(400.0, 100.0),
        2 to Pair(400.0, 500.0),
        3 to Pair(100.0, 500.0),
    )

    @Test
    fun detectsUprightAndRotatedOrientations() {
        val upright = allMarkers()
        assertEquals(PageOrientation.UPRIGHT, FramingGuidance.orientationOf(upright))
        assertNull(FramingGuidance.cueFor(upright))

        for ((degrees, expected) in listOf(
            90.0 to PageOrientation.ROTATED_90_CW,
            180.0 to PageOrientation.ROTATED_180,
            270.0 to PageOrientation.ROTATED_270_CW,
        )) {
            val rotated = markersRotated(degrees)
            assertEquals(expected, FramingGuidance.orientationOf(rotated))
            val cue = FramingGuidance.cueFor(rotated)
            assertTrue(cue is FramingCue.RotateUpright)
            assertEquals("Rotate the page upright before moving it.", cue?.text)
        }
    }

    @Test
    fun unknownOrPartialCornersAskToKeepPageInViewWithoutBlamingCentering() {
        assertEquals(FramingCue.CornersNotClear, FramingGuidance.cueFor(emptyList()))
        val oneMarker = allMarkers().filter { it.id == 0 }
        assertEquals(PageOrientation.UPRIGHT, FramingGuidance.orientationOf(oneMarker))
        assertEquals(FramingCue.CornersNotClear, FramingGuidance.cueFor(oneMarker))
        assertTrue(
            FramingCue.CornersNotClear.text.contains("all four page corners"),
        )
        assertTrue(!FramingCue.CornersNotClear.text.contains("Centre"))
    }

    @Test
    fun missingCleanRowOrColumnGivesSingleDirectionalCue() {
        val markers = allMarkers()
        // Missing left column (0,3): move page right.
        assertEquals(
            FramingCue.MovePage(PageMoveDirection.RIGHT),
            FramingGuidance.cueFor(markers.filter { it.id in setOf(1, 2) }),
        )
        // Missing right column (1,2): move page left.
        assertEquals(
            FramingCue.MovePage(PageMoveDirection.LEFT),
            FramingGuidance.cueFor(markers.filter { it.id in setOf(0, 3) }),
        )
        // Missing bottom row (2,3): move page up.
        assertEquals(
            FramingCue.MovePage(PageMoveDirection.UP),
            FramingGuidance.cueFor(markers.filter { it.id in setOf(0, 1) }),
        )
        // Missing top row (0,1): move page down.
        assertEquals(
            FramingCue.MovePage(PageMoveDirection.DOWN),
            FramingGuidance.cueFor(markers.filter { it.id in setOf(2, 3) }),
        )
    }

    private fun allMarkers(): List<DetectedMarker> = uprightCentres.map { (id, centre) ->
        marker(id, centre.first, centre.second, 0.0)
    }

    private fun markersRotated(degrees: Double): List<DetectedMarker> =
        uprightCentres.map { (id, centre) ->
            val rotatedCentre = rotate(centre.first, centre.second, 250.0, 300.0, degrees)
            marker(id, rotatedCentre.first, rotatedCentre.second, degrees)
        }

    private fun marker(
        id: Int,
        cx: Double,
        cy: Double,
        rotationDegrees: Double,
    ): DetectedMarker {
        val half = 30.0
        val localCorners = listOf(
            -half to -half,
            half to -half,
            half to half,
            -half to half,
        )
        val corners = localCorners.map { (dx, dy) ->
            val rotated = rotate(cx + dx, cy + dy, cx, cy, rotationDegrees)
            ImagePoint(rotated.first, rotated.second)
        }
        return DetectedMarker(id, corners)
    }

    private fun rotate(
        x: Double,
        y: Double,
        cx: Double,
        cy: Double,
        degrees: Double,
    ): Pair<Double, Double> {
        val radians = Math.toRadians(degrees)
        val dx = x - cx
        val dy = y - cy
        return Pair(
            cx + dx * cos(radians) - dy * sin(radians),
            cy + dx * sin(radians) + dy * cos(radians),
        )
    }
}
