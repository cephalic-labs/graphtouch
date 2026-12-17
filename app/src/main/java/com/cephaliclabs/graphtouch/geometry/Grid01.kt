package com.cephaliclabs.graphtouch.geometry

/**
 * Immutable Grid 01 worksheet constants from docs/geometry.md.
 *
 * Coordinate transforms and classification are intentionally deferred to Phase 02.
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

    val MARKER_CENTRES_MM: Map<Int, Pair<Double, Double>> = mapOf(
        0 to (24.0 to 24.0),
        1 to (186.0 to 24.0),
        2 to (186.0 to 273.0),
        3 to (24.0 to 273.0),
    )
}
