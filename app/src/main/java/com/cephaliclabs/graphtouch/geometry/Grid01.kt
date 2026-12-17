package com.cephaliclabs.graphtouch.geometry

import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Single immutable Grid 01 specification from docs/geometry.md.
 */
object Grid01 {
    const val SHEET_WIDTH_MM = 210.0
    const val SHEET_HEIGHT_MM = 297.0
    const val ORIGIN_X_MM = 105.0
    const val ORIGIN_Y_MM = 148.5
    const val PITCH_MM = 20.0

    const val MIN_GX = -4
    const val MAX_GX = 4
    const val MIN_GY = -5
    const val MAX_GY = 5

    const val GRID_LEFT_MM = 25.0
    const val GRID_TOP_MM = 48.5
    const val GRID_RIGHT_MM = 185.0
    const val GRID_BOTTOM_MM = 248.5

    const val MARKER_SIZE_MM = 24.0
    const val MARKER_HALF_SIZE_MM = MARKER_SIZE_MM / 2.0
    val MARKER_IDS: Set<Int> = setOf(0, 1, 2, 3)

    /**
     * Provisional radial snap tolerance for Phase 02 classification only.
     * It is deliberately configurable per call and must be tuned against physical evidence later.
     */
    const val PROVISIONAL_RADIAL_TOLERANCE_MM = 4.0

    /**
     * Exclusive upper bound for radial tolerance. At half a grid pitch, neighboring
     * intersection tolerance circles overlap and half-cell assignments become ambiguous.
     */
    const val RADIAL_TOLERANCE_LIMIT_MM = PITCH_MM / 2.0

    val MARKER_CENTRES_MM: Map<Int, PageMm> = mapOf(
        0 to PageMm(24.0, 24.0),
        1 to PageMm(186.0, 24.0),
        2 to PageMm(186.0, 273.0),
        3 to PageMm(24.0, 273.0),
    )

    // OpenCV canonical corner order: c0 = tag TL, c1 = TR, c2 = BR, c3 = BL.
    private val MARKER_CORNER_OFFSETS_MM: List<Pair<Double, Double>> = listOf(
        -MARKER_HALF_SIZE_MM to -MARKER_HALF_SIZE_MM,
        MARKER_HALF_SIZE_MM to -MARKER_HALF_SIZE_MM,
        MARKER_HALF_SIZE_MM to MARKER_HALF_SIZE_MM,
        -MARKER_HALF_SIZE_MM to MARKER_HALF_SIZE_MM,
    )

    fun pageToGraph(page: PageMm): GraphPoint =
        GraphPoint(
            gx = (page.x - ORIGIN_X_MM) / PITCH_MM,
            gy = (ORIGIN_Y_MM - page.y) / PITCH_MM,
        )

    fun graphToPage(point: GraphPoint): PageMm =
        PageMm(
            x = ORIGIN_X_MM + PITCH_MM * point.gx,
            y = ORIGIN_Y_MM - PITCH_MM * point.gy,
        )

    fun markerCentre(markerId: Int): PageMm =
        MARKER_CENTRES_MM[markerId]
            ?: throw IllegalArgumentException(
                "Unknown Grid 01 marker id $markerId; expected one of $MARKER_IDS",
            )

    fun markerCorner(markerId: Int, cornerIndex: Int): PageMm {
        val centre = markerCentre(markerId)
        require(cornerIndex in MARKER_CORNER_OFFSETS_MM.indices) {
            "Unknown Grid 01 marker corner index $cornerIndex; expected 0..3"
        }
        val (offsetX, offsetY) = MARKER_CORNER_OFFSETS_MM[cornerIndex]
        return PageMm(centre.x + offsetX, centre.y + offsetY)
    }

    fun markerCorners(markerId: Int): List<PageMm> {
        markerCentre(markerId)
        return MARKER_CORNER_OFFSETS_MM.indices.map { cornerIndex ->
            markerCorner(markerId, cornerIndex)
        }
    }

    fun classify(
        point: PageMm,
        radialToleranceMm: Double = PROVISIONAL_RADIAL_TOLERANCE_MM,
    ): GridClassification {
        validateTolerance(radialToleranceMm)
        val graphPoint = pageToGraph(point)
        if (!isInsideGrid(graphPoint)) {
            return GridClassification.Outside(
                continuousPageMm = point,
                continuousGraphPoint = graphPoint,
            )
        }
        return classifyInsideGrid(
            graphPoint = graphPoint,
            pageMm = point,
            radialToleranceMm = radialToleranceMm,
        )
    }

    fun classify(
        point: GraphPoint,
        radialToleranceMm: Double = PROVISIONAL_RADIAL_TOLERANCE_MM,
    ): GridClassification {
        validateTolerance(radialToleranceMm)
        if (!isInsideGrid(point)) {
            return GridClassification.Outside(
                continuousPageMm = graphToPageOrNull(point),
                continuousGraphPoint = point,
            )
        }
        val pageMm = graphToPage(point)
        return classifyInsideGrid(
            graphPoint = point,
            pageMm = pageMm,
            radialToleranceMm = radialToleranceMm,
        )
    }

    private fun validateTolerance(radialToleranceMm: Double) {
        require(
            radialToleranceMm.isFinite() &&
                radialToleranceMm >= 0.0 &&
                radialToleranceMm < RADIAL_TOLERANCE_LIMIT_MM,
        ) {
            "radialToleranceMm must be finite, non-negative, and less than " +
                "$RADIAL_TOLERANCE_LIMIT_MM mm: $radialToleranceMm"
        }
    }

    private fun isInsideGrid(point: GraphPoint): Boolean =
        point.gx >= MIN_GX &&
            point.gx <= MAX_GX &&
            point.gy >= MIN_GY &&
            point.gy <= MAX_GY

    private fun graphToPageOrNull(point: GraphPoint): PageMm? {
        val x = ORIGIN_X_MM + PITCH_MM * point.gx
        val y = ORIGIN_Y_MM - PITCH_MM * point.gy
        return if (x.isFinite() && y.isFinite()) PageMm(x, y) else null
    }

    private fun classifyInsideGrid(
        graphPoint: GraphPoint,
        pageMm: PageMm,
        radialToleranceMm: Double,
    ): GridClassification {
        val nearest = GridIntersection(
            gx = graphPoint.gx.roundToInt().coerceIn(MIN_GX, MAX_GX),
            gy = graphPoint.gy.roundToInt().coerceIn(MIN_GY, MAX_GY),
        )
        val deltaXmm = (graphPoint.gx - nearest.gx) * PITCH_MM
        val deltaYmm = (graphPoint.gy - nearest.gy) * PITCH_MM
        val distanceMm = hypot(deltaXmm, deltaYmm)

        return if (distanceMm <= radialToleranceMm) {
            GridClassification.OnIntersection(
                continuousPageMm = pageMm,
                continuousGraphPoint = graphPoint,
                intersection = nearest,
                radialDistanceToNearestIntersectionMm = distanceMm,
            )
        } else {
            GridClassification.BetweenIntersections(
                continuousPageMm = pageMm,
                continuousGraphPoint = graphPoint,
                nearestIntersection = nearest,
                radialDistanceToNearestIntersectionMm = distanceMm,
            )
        }
    }
}
