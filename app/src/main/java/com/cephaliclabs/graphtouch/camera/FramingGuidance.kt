package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.vision.DetectedMarker
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

enum class PageOrientation {
    UPRIGHT,
    ROTATED_90_CW,
    ROTATED_180,
    ROTATED_270_CW,
    UNKNOWN,
}

enum class PageMoveDirection {
    LEFT,
    RIGHT,
    UP,
    DOWN,
}

sealed interface FramingCue {
    val text: String

    data class RotateUpright(val orientation: PageOrientation) : FramingCue {
        override val text: String = "Rotate the page upright before moving it."
    }

    data object CornersNotClear : FramingCue {
        override val text: String =
            "I cannot clearly see all four page corners. Keep the whole page inside the camera " +
                "view, hold steady, and adjust zoom if needed."
    }

    data class MovePage(val direction: PageMoveDirection) : FramingCue {
        override val text: String =
            "Move the page slightly ${direction.name.lowercase(Locale.US)}."
    }
}

/**
 * Pure voice-framing guidance from detected ArUco markers in upright camera coordinates.
 * A physical direction is only emitted when page orientation is reliably upright and a
 * clean missing row/column identifies a single movement direction. Unknown/partial marker
 * sets ask the student to keep all four corners inside the view (without falsely claiming a
 * centred page is not centred); rotated sheets ask for upright orientation.
 */
object FramingGuidance {
    fun orientationOf(markers: List<DetectedMarker>): PageOrientation {
        if (markers.isEmpty()) return PageOrientation.UNKNOWN
        val ids = markers.map { it.id }
        if (ids.size != ids.toSet().size) return PageOrientation.UNKNOWN

        var rightX = 0.0
        var rightY = 0.0
        var downX = 0.0
        var downY = 0.0
        for (marker in markers) {
            val corners = marker.cornersImage
            if (corners.size != 4) return PageOrientation.UNKNOWN
            val localRightX = ((corners[1].x - corners[0].x) + (corners[2].x - corners[3].x)) / 2.0
            val localRightY = ((corners[1].y - corners[0].y) + (corners[2].y - corners[3].y)) / 2.0
            val localDownX = ((corners[3].x - corners[0].x) + (corners[2].x - corners[1].x)) / 2.0
            val localDownY = ((corners[3].y - corners[0].y) + (corners[2].y - corners[1].y)) / 2.0
            val rightLength = hypot(localRightX, localRightY)
            val downLength = hypot(localDownX, localDownY)
            if (rightLength < 1e-6 || downLength < 1e-6) return PageOrientation.UNKNOWN
            rightX += localRightX / rightLength
            rightY += localRightY / rightLength
            downX += localDownX / downLength
            downY += localDownY / downLength
        }
        if (hypot(rightX, rightY) < 0.2 || hypot(downX, downY) < 0.2) {
            return PageOrientation.UNKNOWN
        }
        val rightAngle = Math.toDegrees(atan2(rightY, rightX))
        val downAngle = Math.toDegrees(atan2(downY, downX))
        val downPerpendicularError = angleDifference(downAngle - rightAngle, 90.0)
        if (abs(downPerpendicularError) > 35.0) return PageOrientation.UNKNOWN

        val normalizedRight = normalizeDegrees(rightAngle)
        val candidates = listOf(
            0.0 to PageOrientation.UPRIGHT,
            90.0 to PageOrientation.ROTATED_90_CW,
            180.0 to PageOrientation.ROTATED_180,
            270.0 to PageOrientation.ROTATED_270_CW,
        )
        val best = candidates.minByOrNull { (degrees, _) ->
            abs(angleDifference(normalizedRight, degrees))
        } ?: return PageOrientation.UNKNOWN
        return if (abs(angleDifference(normalizedRight, best.first)) <= 35.0) {
            best.second
        } else {
            PageOrientation.UNKNOWN
        }
    }

    fun cueFor(markers: List<DetectedMarker>): FramingCue? {
        if (markers.isEmpty()) return FramingCue.CornersNotClear
        val orientation = orientationOf(markers)
        if (orientation == PageOrientation.UNKNOWN) return FramingCue.CornersNotClear
        if (orientation != PageOrientation.UPRIGHT) return FramingCue.RotateUpright(orientation)

        val visibleIds = markers.map { it.id }.toSet()
        val missing = Grid01.MARKER_IDS - visibleIds
        if (missing.isEmpty()) return null

        val missingLeftColumn = 0 in missing && 3 in missing && 1 !in missing && 2 !in missing
        val missingRightColumn = 1 in missing && 2 in missing && 0 !in missing && 3 !in missing
        val missingTopRow = 0 in missing && 1 in missing && 2 !in missing && 3 !in missing
        val missingBottomRow = 2 in missing && 3 in missing && 0 !in missing && 1 !in missing

        val directions = ArrayList<PageMoveDirection>(2)
        if (missingLeftColumn) directions.add(PageMoveDirection.RIGHT)
        if (missingRightColumn) directions.add(PageMoveDirection.LEFT)
        if (missingTopRow) directions.add(PageMoveDirection.DOWN)
        if (missingBottomRow) directions.add(PageMoveDirection.UP)
        return if (directions.size == 1) {
            FramingCue.MovePage(directions.single())
        } else {
            FramingCue.CornersNotClear
        }
    }

    private fun normalizeDegrees(degrees: Double): Double {
        val value = degrees % 360.0
        return if (value < 0.0) value + 360.0 else value
    }

    private fun angleDifference(first: Double, second: Double): Double {
        var difference = (first - second) % 360.0
        if (difference > 180.0) difference -= 360.0
        if (difference < -180.0) difference += 360.0
        return difference
    }
}
