package com.cephaliclabs.graphtouch.geometry

/**
 * Continuous position in page millimetres from the top-left corner of the A4 sheet.
 * +x is right and +y is down. Nonfinite coordinates are rejected.
 */
data class PageMm(val x: Double, val y: Double) {
    init {
        require(x.isFinite() && y.isFinite()) {
            "PageMm coordinates must be finite: ($x, $y)"
        }
    }

    fun toGraphPoint(): GraphPoint = Grid01.pageToGraph(this)

    fun classify(radialToleranceMm: Double = Grid01.PROVISIONAL_RADIAL_TOLERANCE_MM): GridClassification =
        Grid01.classify(this, radialToleranceMm)
}

/**
 * Continuous position in graph units. Origin is the sheet centre, +gx is right and +gy is up.
 * Sub-grid values are retained; nonfinite coordinates are rejected.
 */
data class GraphPoint(val gx: Double, val gy: Double) {
    init {
        require(gx.isFinite() && gy.isFinite()) {
            "GraphPoint coordinates must be finite: ($gx, $gy)"
        }
    }

    fun toPageMm(): PageMm = Grid01.graphToPage(this)

    fun classify(radialToleranceMm: Double = Grid01.PROVISIONAL_RADIAL_TOLERANCE_MM): GridClassification =
        Grid01.classify(this, radialToleranceMm)
}

/**
 * A printed Grid 01 intersection. Only the 9 x 11 = 99 inclusive printed intersections exist.
 */
data class GridIntersection(val gx: Int, val gy: Int) {
    init {
        require(gx in Grid01.MIN_GX..Grid01.MAX_GX) {
            "gx=$gx is outside Grid 01 range ${Grid01.MIN_GX}..${Grid01.MAX_GX}"
        }
        require(gy in Grid01.MIN_GY..Grid01.MAX_GY) {
            "gy=$gy is outside Grid 01 range ${Grid01.MIN_GY}..${Grid01.MAX_GY}"
        }
    }

    val graphPoint: GraphPoint
        get() = GraphPoint(gx.toDouble(), gy.toDouble())

    val pageMm: PageMm
        get() = Grid01.graphToPage(graphPoint)
}

/**
 * Result of comparing a measured continuous point against Grid 01. Every variant retains the
 * original continuous page and graph coordinates for diagnostics. Outside points never carry
 * or imply an edge intersection.
 */
sealed interface GridClassification {
    /**
     * Converted page coordinates when representable as finite Double values. `Outside` can
     * be null only when a finite GraphPoint is so large that graphToPage overflows.
     */
    val continuousPageMm: PageMm?
    val continuousGraphPoint: GraphPoint

    data class OnIntersection(
        override val continuousPageMm: PageMm,
        override val continuousGraphPoint: GraphPoint,
        val intersection: GridIntersection,
        val radialDistanceToNearestIntersectionMm: Double,
    ) : GridClassification

    data class BetweenIntersections(
        override val continuousPageMm: PageMm,
        override val continuousGraphPoint: GraphPoint,
        val nearestIntersection: GridIntersection,
        val radialDistanceToNearestIntersectionMm: Double,
    ) : GridClassification

    data class Outside(
        override val continuousPageMm: PageMm?,
        override val continuousGraphPoint: GraphPoint,
    ) : GridClassification
}
