package com.cephaliclabs.graphtouch.geometry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Grid01Test {
    private companion object {
        private const val EPS = 1e-9
        private const val DISTANCE_EPS = 1e-6
    }

    @Test
    fun grid01SpecificationMatchesContract() {
        assertEquals(210.0, Grid01.SHEET_WIDTH_MM, 0.0)
        assertEquals(297.0, Grid01.SHEET_HEIGHT_MM, 0.0)
        assertEquals(105.0, Grid01.ORIGIN_X_MM, 0.0)
        assertEquals(148.5, Grid01.ORIGIN_Y_MM, 0.0)
        assertEquals(20.0, Grid01.PITCH_MM, 0.0)
        assertEquals(-4, Grid01.MIN_GX)
        assertEquals(4, Grid01.MAX_GX)
        assertEquals(-5, Grid01.MIN_GY)
        assertEquals(5, Grid01.MAX_GY)
        assertEquals(25.0, Grid01.GRID_LEFT_MM, 0.0)
        assertEquals(48.5, Grid01.GRID_TOP_MM, 0.0)
        assertEquals(185.0, Grid01.GRID_RIGHT_MM, 0.0)
        assertEquals(248.5, Grid01.GRID_BOTTOM_MM, 0.0)
        assertEquals(24.0, Grid01.MARKER_SIZE_MM, 0.0)
        assertEquals(12.0, Grid01.MARKER_HALF_SIZE_MM, 0.0)
        assertEquals(4.0, Grid01.PROVISIONAL_RADIAL_TOLERANCE_MM, 0.0)
        assertEquals(10.0, Grid01.RADIAL_TOLERANCE_LIMIT_MM, 0.0)
        assertEquals(setOf(0, 1, 2, 3), Grid01.MARKER_IDS)
    }

    @Test
    fun documentedExamplesMapBetweenPageMmAndGraphUnits() {
        assertGraphPoint(PageMm(65.0, 68.5), -2.0, 4.0)
        assertGraphPoint(PageMm(85.0, 68.5), -1.0, 4.0)
        assertGraphPoint(PageMm(105.0, 148.5), 0.0, 0.0)

        assertPageMm(GraphPoint(-2.0, 4.0), 65.0, 68.5)
        assertPageMm(GraphPoint(-1.0, 4.0), 85.0, 68.5)
        assertPageMm(GraphPoint(0.0, 0.0), 105.0, 148.5)
    }

    @Test
    fun bothAxesRespectPositiveDirections() {
        val origin = Grid01.pageToGraph(PageMm(105.0, 148.5))
        assertEquals(0.0, origin.gx, EPS)
        assertEquals(0.0, origin.gy, EPS)

        val right = Grid01.pageToGraph(PageMm(125.0, 148.5))
        assertEquals(1.0, right.gx, EPS)
        assertEquals(0.0, right.gy, EPS)

        val left = Grid01.pageToGraph(PageMm(85.0, 148.5))
        assertEquals(-1.0, left.gx, EPS)
        assertEquals(0.0, left.gy, EPS)

        val up = Grid01.pageToGraph(PageMm(105.0, 128.5))
        assertEquals(0.0, up.gx, EPS)
        assertEquals(1.0, up.gy, EPS)

        val down = Grid01.pageToGraph(PageMm(105.0, 168.5))
        assertEquals(0.0, down.gx, EPS)
        assertEquals(-1.0, down.gy, EPS)

        val offAxis = Grid01.graphToPage(GraphPoint(-3.5, 2.25))
        assertEquals(35.0, offAxis.x, EPS)
        assertEquals(103.5, offAxis.y, EPS)
    }

    @Test
    fun everyGridIntersectionRoundTripsThroughPageCoordinates() {
        var count = 0
        for (gx in Grid01.MIN_GX..Grid01.MAX_GX) {
            for (gy in Grid01.MIN_GY..Grid01.MAX_GY) {
                val intersection = GridIntersection(gx, gy)
                val page = intersection.pageMm

                val graphFromPage = Grid01.pageToGraph(page)
                assertEquals("gx for $intersection", gx.toDouble(), graphFromPage.gx, EPS)
                assertEquals("gy for $intersection", gy.toDouble(), graphFromPage.gy, EPS)

                val roundTrippedPage = Grid01.graphToPage(graphFromPage)
                assertEquals(page.x, roundTrippedPage.x, EPS)
                assertEquals(page.y, roundTrippedPage.y, EPS)

                val classification = Grid01.classify(page)
                assertTrue(
                    "Expected OnIntersection for $intersection, got $classification",
                    classification is GridClassification.OnIntersection,
                )
                val onIntersection = classification as GridClassification.OnIntersection
                assertEquals(intersection, onIntersection.intersection)
                assertEquals(0.0, onIntersection.radialDistanceToNearestIntersectionMm, EPS)
                assertEquals(page, onIntersection.continuousPageMm)
                assertEquals(graphFromPage, onIntersection.continuousGraphPoint)

                val graphClassification = Grid01.classify(intersection.graphPoint)
                assertTrue(graphClassification is GridClassification.OnIntersection)
                assertEquals(
                    intersection,
                    (graphClassification as GridClassification.OnIntersection).intersection,
                )
                count++
            }
        }
        assertEquals(99, count)
    }

    @Test
    fun gridBoundariesAndCornersArePrintedIntersections() {
        assertIntersection(PageMm(25.0, 48.5), -4, 5)
        assertIntersection(PageMm(185.0, 48.5), 4, 5)
        assertIntersection(PageMm(185.0, 248.5), 4, -5)
        assertIntersection(PageMm(25.0, 248.5), -4, -5)

        assertIntersection(PageMm(25.0, 148.5), -4, 0)
        assertIntersection(PageMm(185.0, 148.5), 4, 0)
        assertIntersection(PageMm(105.0, 48.5), 0, 5)
        assertIntersection(PageMm(105.0, 248.5), 0, -5)
    }

    @Test
    fun halfCellPointsAreBetweenIntersectionsWithContinuousDiagnostics() {
        val horizontalHalf = PageMm(75.0, 68.5)
        val horizontalGraph = Grid01.pageToGraph(horizontalHalf)
        assertEquals(-1.5, horizontalGraph.gx, EPS)
        assertEquals(4.0, horizontalGraph.gy, EPS)
        assertBetween(horizontalHalf, 10.0)

        val verticalHalf = PageMm(105.0, 138.5)
        val verticalGraph = Grid01.pageToGraph(verticalHalf)
        assertEquals(0.0, verticalGraph.gx, EPS)
        assertEquals(0.5, verticalGraph.gy, EPS)
        assertBetween(verticalHalf, 10.0)

        val diagonalHalf = GraphPoint(-0.5, 0.5)
        val diagonalClassification = Grid01.classify(diagonalHalf)
        assertTrue(diagonalClassification is GridClassification.BetweenIntersections)
        val diagonalBetween = diagonalClassification as GridClassification.BetweenIntersections
        assertEquals(diagonalHalf, diagonalBetween.continuousGraphPoint)
        assertEquals(diagonalHalf.toPageMm(), diagonalBetween.continuousPageMm)
        assertEquals(
            14.1421356237,
            diagonalBetween.radialDistanceToNearestIntersectionMm,
            DISTANCE_EPS,
        )
    }

    @Test
    fun gridEdgeBetweenIntersectionsIsBetweenNotOutside() {
        val leftEdge = Grid01.classify(GraphPoint(-4.0, 2.4))
        assertTrue(leftEdge is GridClassification.BetweenIntersections)
        val leftBetween = leftEdge as GridClassification.BetweenIntersections
        assertEquals(GridIntersection(-4, 2), leftBetween.nearestIntersection)
        assertEquals(8.0, leftBetween.radialDistanceToNearestIntersectionMm, DISTANCE_EPS)

        val topEdge = Grid01.classify(PageMm(75.0, 48.5))
        assertTrue(topEdge is GridClassification.BetweenIntersections)
        val topBetween = topEdge as GridClassification.BetweenIntersections
        assertEquals(10.0, topBetween.radialDistanceToNearestIntersectionMm, DISTANCE_EPS)
    }

    @Test
    fun provisionalRadialToleranceIsFourMillimetres() {
        val justInsideHorizontal = Grid01.classify(PageMm(108.99, 148.5))
        val horizontalOn = assertOn(justInsideHorizontal, 0, 0)
        assertEquals(3.99, horizontalOn.radialDistanceToNearestIntersectionMm, DISTANCE_EPS)
        assertEquals(PageMm(108.99, 148.5), justInsideHorizontal.continuousPageMm)

        val justOutsideHorizontal = Grid01.classify(PageMm(109.01, 148.5))
        assertTrue(justOutsideHorizontal is GridClassification.BetweenIntersections)
        val justOutsideBetween = justOutsideHorizontal as GridClassification.BetweenIntersections
        assertEquals(
            4.01,
            justOutsideBetween.radialDistanceToNearestIntersectionMm,
            DISTANCE_EPS,
        )

        // Diagonal distance: hypot(2.8, 2.8) = 3.9598 mm < 4 mm; hypot(2.9, 2.9) = 4.1012 mm > 4 mm.
        val justInsideDiagonal = Grid01.classify(PageMm(105.0 + 2.8, 148.5 - 2.8))
        assertOn(justInsideDiagonal, 0, 0)

        val justOutsideDiagonal = Grid01.classify(PageMm(105.0 + 2.9, 148.5 - 2.9))
        assertTrue(justOutsideDiagonal is GridClassification.BetweenIntersections)
    }

    @Test
    fun classificationToleranceIsConfigurable() {
        val threeMillimetresFromOrigin = PageMm(108.0, 148.5)

        val strict = Grid01.classify(threeMillimetresFromOrigin, radialToleranceMm = 2.5)
        assertTrue(strict is GridClassification.BetweenIntersections)

        val loose = Grid01.classify(threeMillimetresFromOrigin, radialToleranceMm = 3.5)
        assertOn(loose, 0, 0)

        val defaultTolerance = Grid01.classify(threeMillimetresFromOrigin)
        assertOn(defaultTolerance, 0, 0)

        val exactWithZeroTolerance = Grid01.classify(
            GraphPoint(0.0, 0.0),
            radialToleranceMm = 0.0,
        )
        assertOn(exactWithZeroTolerance, 0, 0)

        val tinyOffsetWithZeroTolerance = Grid01.classify(
            GraphPoint(0.001, 0.0),
            radialToleranceMm = 0.0,
        )
        assertTrue(tinyOffsetWithZeroTolerance is GridClassification.BetweenIntersections)
    }

    @Test
    fun pointsSlightlyOutsideGridAreOutsideAndNeverEdgeHits() {
        val slightlyOutsidePoints = listOf(
            PageMm(24.9, 68.5),   // 0.1 mm left of gx=-4, close to (-4, 4)
            PageMm(185.1, 68.5),  // 0.1 mm right of gx=4, close to (4, 4)
            PageMm(105.0, 48.4),  // 0.1 mm above gy=5, close to (0, 5)
            PageMm(105.0, 248.6), // 0.1 mm below gy=-5, close to (0, -5)
            PageMm(24.9, 48.4),   // 0.1 mm outside top-left corner (-4, 5)
        )

        for (point in slightlyOutsidePoints) {
            val classification = Grid01.classify(point, radialToleranceMm = 4.0)
            assertTrue(
                "Expected Outside for slightly outside point $point, got $classification",
                classification is GridClassification.Outside,
            )
            assertEquals(point, classification.continuousPageMm)
            val graphPoint = classification.continuousGraphPoint
            assertEquals(Grid01.pageToGraph(point).gx, graphPoint.gx, EPS)
            assertEquals(Grid01.pageToGraph(point).gy, graphPoint.gy, EPS)
            val outsideGraphRange = graphPoint.gx < Grid01.MIN_GX ||
                graphPoint.gx > Grid01.MAX_GX ||
                graphPoint.gy < Grid01.MIN_GY ||
                graphPoint.gy > Grid01.MAX_GY
            assertTrue("Expected graph point outside grid range: $graphPoint", outsideGraphRange)
        }

        val graphOutside = Grid01.classify(GraphPoint(-4.0001, 4.0))
        assertTrue(graphOutside is GridClassification.Outside)

        val farOutside = Grid01.classify(PageMm(10.0, 290.0))
        assertTrue(farOutside is GridClassification.Outside)
        val farOutsideCast = farOutside as GridClassification.Outside
        assertEquals(PageMm(10.0, 290.0), farOutsideCast.continuousPageMm)
        assertEquals(-4.75, farOutsideCast.continuousGraphPoint.gx, EPS)
        assertEquals(-7.075, farOutsideCast.continuousGraphPoint.gy, EPS)
    }

    @Test
    fun extremeFiniteGraphPointsClassifyAsOutsideWithoutOverflow() {
        val hugePositive = GraphPoint(Double.MAX_VALUE, 0.0)
        val positiveClassification = Grid01.classify(hugePositive)
        assertTrue(positiveClassification is GridClassification.Outside)
        val positiveOutside = positiveClassification as GridClassification.Outside
        assertEquals(hugePositive, positiveOutside.continuousGraphPoint)
        assertNull(positiveOutside.continuousPageMm)

        val hugeNegativeY = GraphPoint(0.0, -Double.MAX_VALUE)
        val negativeClassification = Grid01.classify(hugeNegativeY)
        assertTrue(negativeClassification is GridClassification.Outside)
        val negativeOutside = negativeClassification as GridClassification.Outside
        assertEquals(hugeNegativeY, negativeOutside.continuousGraphPoint)
        assertNull(negativeOutside.continuousPageMm)

        val hugePage = PageMm(Double.MAX_VALUE, 0.0)
        val pageClassification = Grid01.classify(hugePage)
        assertTrue(pageClassification is GridClassification.Outside)
        val pageOutside = pageClassification as GridClassification.Outside
        assertEquals(hugePage, pageOutside.continuousPageMm)
        assertTrue(pageOutside.continuousGraphPoint.gx.isFinite())
        assertTrue(pageOutside.continuousGraphPoint.gy.isFinite())
    }

    @Test
    fun modelConversionAndClassifyHelpersForwardToGrid01() {
        val page = PageMm(85.0, 68.5)
        assertEquals(GraphPoint(-1.0, 4.0), page.toGraphPoint())
        assertEquals(page, GraphPoint(-1.0, 4.0).toPageMm())

        val fromPage = page.classify()
        assertTrue(fromPage is GridClassification.OnIntersection)
        assertEquals(
            GridIntersection(-1, 4),
            (fromPage as GridClassification.OnIntersection).intersection,
        )

        val fromGraph = GraphPoint(-1.0, 4.0).classify(radialToleranceMm = 2.0)
        assertTrue(fromGraph is GridClassification.OnIntersection)
        assertEquals(
            GridIntersection(-1, 4),
            (fromGraph as GridClassification.OnIntersection).intersection,
        )

        val nearOriginPage = PageMm(108.0, 148.5)
        assertTrue(nearOriginPage.classify() is GridClassification.OnIntersection)
        assertTrue(
            nearOriginPage.classify(radialToleranceMm = 2.5) is
                GridClassification.BetweenIntersections,
        )

        val nearOriginGraph = GraphPoint(0.15, 0.0)
        assertTrue(nearOriginGraph.classify() is GridClassification.OnIntersection)
        assertTrue(
            nearOriginGraph.classify(radialToleranceMm = 2.5) is
                GridClassification.BetweenIntersections,
        )
    }

    @Test
    fun radialToleranceAtOrAboveHalfPitchIsRejected() {
        val origin = PageMm(105.0, 148.5)
        assertOn(Grid01.classify(origin, radialToleranceMm = 9.99), 0, 0)

        assertThrows(IllegalArgumentException::class.java) {
            Grid01.classify(origin, radialToleranceMm = Grid01.RADIAL_TOLERANCE_LIMIT_MM)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Grid01.classify(origin, radialToleranceMm = 50.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Grid01.classify(GraphPoint(0.0, 0.0), radialToleranceMm = 10.0)
        }
    }

    @Test
    fun nonFiniteCoordinatesAndTolerancesAreRejected() {
        val invalidValues = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
        )

        for (bad in invalidValues) {
            assertThrows(IllegalArgumentException::class.java) { PageMm(bad, 0.0) }
            assertThrows(IllegalArgumentException::class.java) { PageMm(0.0, bad) }
            assertThrows(IllegalArgumentException::class.java) { GraphPoint(bad, 0.0) }
            assertThrows(IllegalArgumentException::class.java) { GraphPoint(0.0, bad) }
            assertThrows(IllegalArgumentException::class.java) {
                Grid01.classify(PageMm(105.0, 148.5), radialToleranceMm = bad)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Grid01.classify(GraphPoint(0.0, 0.0), radialToleranceMm = bad)
            }
        }

        assertThrows(IllegalArgumentException::class.java) {
            Grid01.classify(PageMm(105.0, 148.5), radialToleranceMm = -0.001)
        }
    }

    @Test
    fun markerCentresAndAllOuterCornersMatchDocumentedTable() {
        val expectedCentres = mapOf(
            0 to PageMm(24.0, 24.0),
            1 to PageMm(186.0, 24.0),
            2 to PageMm(186.0, 273.0),
            3 to PageMm(24.0, 273.0),
        )
        val expectedCorners = mapOf(
            0 to listOf(
                PageMm(12.0, 12.0),
                PageMm(36.0, 12.0),
                PageMm(36.0, 36.0),
                PageMm(12.0, 36.0),
            ),
            1 to listOf(
                PageMm(174.0, 12.0),
                PageMm(198.0, 12.0),
                PageMm(198.0, 36.0),
                PageMm(174.0, 36.0),
            ),
            2 to listOf(
                PageMm(174.0, 261.0),
                PageMm(198.0, 261.0),
                PageMm(198.0, 285.0),
                PageMm(174.0, 285.0),
            ),
            3 to listOf(
                PageMm(12.0, 261.0),
                PageMm(36.0, 261.0),
                PageMm(36.0, 285.0),
                PageMm(12.0, 285.0),
            ),
        )

        for (id in 0..3) {
            val expectedCentre = expectedCentres.getValue(id)
            assertEquals("centre for marker $id", expectedCentre, Grid01.markerCentre(id))
            assertEquals(expectedCentre, Grid01.MARKER_CENTRES_MM.getValue(id))

            val expectedForId = expectedCorners.getValue(id)
            assertEquals("corner count for marker $id", 4, Grid01.markerCorners(id).size)
            assertEquals(expectedForId, Grid01.markerCorners(id))

            for (cornerIndex in 0..3) {
                assertEquals(
                    "corner ($id, $cornerIndex)",
                    expectedForId[cornerIndex],
                    Grid01.markerCorner(id, cornerIndex),
                )
            }
        }

        val allCorners = (0..3).flatMap(Grid01::markerCorners)
        assertEquals(16, allCorners.size)
        assertEquals(16, allCorners.toSet().size)
    }

    @Test
    fun invalidMarkerIdsCornerIndicesAndIntersectionsAreRejected() {
        for (invalidMarkerId in listOf(-1, 4, 99)) {
            assertThrows(IllegalArgumentException::class.java) {
                Grid01.markerCentre(invalidMarkerId)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Grid01.markerCorner(invalidMarkerId, 0)
            }
            assertThrows(IllegalArgumentException::class.java) {
                Grid01.markerCorners(invalidMarkerId)
            }
        }

        for (invalidCornerIndex in listOf(-1, 4, 99)) {
            for (markerId in 0..3) {
                assertThrows(IllegalArgumentException::class.java) {
                    Grid01.markerCorner(markerId, invalidCornerIndex)
                }
            }
        }

        assertThrows(IllegalArgumentException::class.java) { GridIntersection(-5, 0) }
        assertThrows(IllegalArgumentException::class.java) { GridIntersection(5, 0) }
        assertThrows(IllegalArgumentException::class.java) { GridIntersection(0, -6) }
        assertThrows(IllegalArgumentException::class.java) { GridIntersection(0, 6) }
    }

    private fun assertGraphPoint(page: PageMm, expectedGx: Double, expectedGy: Double) {
        val graph = Grid01.pageToGraph(page)
        assertEquals(expectedGx, graph.gx, EPS)
        assertEquals(expectedGy, graph.gy, EPS)
    }

    private fun assertPageMm(graph: GraphPoint, expectedX: Double, expectedY: Double) {
        val page = Grid01.graphToPage(graph)
        assertEquals(expectedX, page.x, EPS)
        assertEquals(expectedY, page.y, EPS)
    }

    private fun assertIntersection(page: PageMm, expectedGx: Int, expectedGy: Int) {
        val classification = Grid01.classify(page)
        val onIntersection = assertOn(classification, expectedGx, expectedGy)
        assertEquals(page, onIntersection.continuousPageMm)
    }

    private fun assertOn(
        classification: GridClassification,
        expectedGx: Int,
        expectedGy: Int,
    ): GridClassification.OnIntersection {
        assertTrue(
            "Expected OnIntersection, got $classification",
            classification is GridClassification.OnIntersection,
        )
        val onIntersection = classification as GridClassification.OnIntersection
        assertEquals(expectedGx, onIntersection.intersection.gx)
        assertEquals(expectedGy, onIntersection.intersection.gy)
        return onIntersection
    }

    private fun assertBetween(point: PageMm, expectedDistanceMm: Double) {
        val classification = Grid01.classify(point)
        assertTrue(
            "Expected BetweenIntersections for $point, got $classification",
            classification is GridClassification.BetweenIntersections,
        )
        val between = classification as GridClassification.BetweenIntersections
        assertEquals(point, between.continuousPageMm)
        assertEquals(Grid01.pageToGraph(point), between.continuousGraphPoint)
        assertEquals(
            expectedDistanceMm,
            between.radialDistanceToNearestIntersectionMm,
            DISTANCE_EPS,
        )
    }
}
