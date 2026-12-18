package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridClassification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot
import kotlin.math.roundToInt

class InkDetectorJvmTest {
    private val width = CanonicalPage.WIDTH_PX
    private val height = CanonicalPage.HEIGHT_PX

    @Test
    fun detectsBlackDotsFromTwoToFourMillimetres() {
        val base = gridPage()
        val targetGraph = GraphPoint(-1.0, 4.0)
        val targetPage = Grid01.graphToPage(targetGraph)
        for (diameterMm in listOf(2.0, 3.0, 4.0)) {
            val later = drawDot(base, targetGraph, diameterMm)
            val result = InkDetector.detectNewInk(base, later)
            val one = assertOneDotNear(result, targetPage)
            assertOnIntersection(one.classification, -1, 4)
        }
    }

    @Test
    fun blankPairsThreeFrameSequenceAndExistingMarks() {
        val base = gridPage()
        assertTrue(InkDetector.detectNewInk(base, base) is InkDetectionResult.NoNewInk)

        val frame1 = drawDot(base, GraphPoint(-1.0, 4.0), 3.0)
        assertOneDotNear(
            InkDetector.detectNewInk(base, frame1),
            Grid01.graphToPage(GraphPoint(-1.0, 4.0)),
        )

        val frame2 = drawDot(frame1, GraphPoint(-2.0, 4.0), 3.0)
        val secondCandidate = assertOneDotNear(
            InkDetector.detectNewInk(frame1, frame2),
            Grid01.graphToPage(GraphPoint(-2.0, 4.0)),
        )
        assertOnIntersection(secondCandidate.classification, -2, 4)
        assertTrue(InkDetector.detectNewInk(frame2, frame2) is InkDetectionResult.NoNewInk)
        assertTrue(
            InkDetector.detectNewInk(frame1, drawDot(base, GraphPoint(-1.0, 4.0), 3.0))
                is InkDetectionResult.NoNewInk,
        )
    }

    @Test
    fun axesEdgesAndBetweenCellKeepContinuousCentroid() {
        val base = gridPage()
        val intersections = listOf(
            GraphPoint(0.0, 2.0) to (0 to 2),
            GraphPoint(2.0, 0.0) to (2 to 0),
            GraphPoint(-4.0, 5.0) to (-4 to 5),
            GraphPoint(4.0, -5.0) to (4 to -5),
            GraphPoint(-4.0, 0.0) to (-4 to 0),
        )
        for ((graph, expected) in intersections) {
            val candidate = assertOneDotNear(
                InkDetector.detectNewInk(base, drawDot(base, graph, 3.0)),
                Grid01.graphToPage(graph),
            )
            assertOnIntersection(candidate.classification, expected.first, expected.second)
        }

        val betweenGraph = GraphPoint(-1.5, 4.0)
        val betweenPage = Grid01.graphToPage(betweenGraph)
        val betweenCandidate = assertOneDotNear(
            InkDetector.detectNewInk(base, drawDot(base, betweenGraph, 3.0)),
            betweenPage,
        )
        assertTrue(betweenCandidate.classification is GridClassification.BetweenIntersections)
    }

    @Test
    fun twoSimultaneousMarksReturnAmbiguous() {
        val base = gridPage()
        val later = drawDot(
            drawDot(base, GraphPoint(-1.0, 4.0), 3.0),
            GraphPoint(-2.0, 4.0),
            3.0,
        )
        val result = InkDetector.detectNewInk(base, later)
        assertTrue(result is InkDetectionResult.Ambiguous)
        assertEquals(2, (result as InkDetectionResult.Ambiguous).candidates.size)
    }

    @Test
    fun exposureNormalizationDetectsNewDotWithoutBlankFalsePositive() {
        val base = gridPage()
        val target = Grid01.graphToPage(GraphPoint(-1.0, 4.0))
        val dot = drawDot(base, GraphPoint(-1.0, 4.0), 3.0)

        val darkerDot = transformExposure(dot, alpha = 0.90, beta = 14.0)
        assertOneDotNear(InkDetector.detectNewInk(base, darkerDot), target)
        val darkerBlank = transformExposure(base, alpha = 0.90, beta = 14.0)
        assertTrue(InkDetector.detectNewInk(base, darkerBlank) is InkDetectionResult.NoNewInk)

        val brighterDot = transformExposure(dot, alpha = 1.0, beta = 8.0)
        assertOneDotNear(InkDetector.detectNewInk(base, brighterDot), target)
        val brighterBlank = transformExposure(base, alpha = 1.0, beta = 8.0)
        assertTrue(InkDetector.detectNewInk(base, brighterBlank) is InkDetectionResult.NoNewInk)
    }

    @Test
    fun shiftedAndBroadChangedFramesAreUnreadable() {
        val base = gridPage()
        val dot = drawDot(base, GraphPoint(-1.0, 4.0), 3.0)
        val shifted = shiftPage(dot, 8, 0)
        val shiftResult = InkDetector.detectNewInk(base, shifted)
        assertTrue(shiftResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.MISREGISTERED_FRAME,
            (shiftResult as InkDetectionResult.Unreadable).reason,
        )

        val broad = drawRectangle(base, 200, 300, 360, 460, 110)
        val broadResult = InkDetector.detectNewInk(base, broad)
        assertTrue(broadResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.BROAD_CHANGE,
            (broadResult as InkDetectionResult.Unreadable).reason,
        )

        val flatWhite = CanonicalGrayPage(ByteArray(width * height) { 0xFF.toByte() })
        val flatResult = InkDetector.detectNewInk(flatWhite, flatWhite)
        assertTrue(flatResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.LOW_CONTRAST,
            (flatResult as InkDetectionResult.Unreadable).reason,
        )
    }

    @Test
    fun saturatedPaperAndMediumShadowUseRobustIlluminationFit() {
        val saturated = gridPage(lineGray = 80, axisGray = 60)
        val identical = InkDetector.detectNewInk(saturated, saturated)
        assertTrue(
            "Identical saturated paper/dark-grid frames must be NoNewInk, got $identical",
            identical is InkDetectionResult.NoNewInk,
        )

        val base = gridPage()
        val mediumShadow = drawRectangle(base, 120, 220, 260, 360, 150)
        val shadowResult = InkDetector.detectNewInk(base, mediumShadow)
        assertTrue("Expected Unreadable for medium shadow, got $shadowResult", shadowResult is InkDetectionResult.Unreadable)
        val unreadable = shadowResult as InkDetectionResult.Unreadable
        assertEquals(UnreadableReason.BROAD_CHANGE, unreadable.reason)
        assertTrue(unreadable.diagnostics?.illumination != null)
    }

    @Test
    fun rejectedShapeWithholdsConfirmationAndBroadChangeKeepsFullDiagnostics() {
        val base = gridPage()
        val withDot = drawDot(base, GraphPoint(-1.0, 4.0), 3.0)
        val withElongatedStroke = drawRectangle(withDot, 500, 500, 519, 505, 40)
        val mixedResult = InkDetector.detectNewInk(base, withElongatedStroke)
        assertTrue(
            "Candidate + rejected shape must withhold confirmation, got $mixedResult",
            mixedResult is InkDetectionResult.Unreadable,
        )
        val mixedUnreadable = mixedResult as InkDetectionResult.Unreadable
        assertEquals(UnreadableReason.REJECTED_CHANGE_SHAPE, mixedUnreadable.reason)
        assertEquals(1, mixedUnreadable.diagnostics?.candidates?.size)
        assertTrue(mixedUnreadable.diagnostics?.rejectedRegions?.isNotEmpty() == true)

        val onlyShape = drawRectangle(base, 500, 500, 519, 505, 40)
        val shapeResult = InkDetector.detectNewInk(base, onlyShape)
        assertTrue(shapeResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.REJECTED_CHANGE_SHAPE,
            (shapeResult as InkDetectionResult.Unreadable).reason,
        )

        val broadPlusDot = drawRectangle(withDot, 500, 500, 659, 659, 110)
        val broadResult = InkDetector.detectNewInk(base, broadPlusDot)
        assertTrue(broadResult is InkDetectionResult.Unreadable)
        val broadUnreadable = broadResult as InkDetectionResult.Unreadable
        assertEquals(UnreadableReason.BROAD_CHANGE, broadUnreadable.reason)
        assertEquals(1, broadUnreadable.diagnostics?.candidates?.size)
        assertTrue(broadUnreadable.diagnostics?.rejectedRegions?.any { it.reason == "broad_change" } == true)
    }

    @Test
    fun reportsExposureRegistrationIlluminationAndLowContrastReasons() {
        val base = gridPage()

        val darkLater = transformExposure(base, alpha = 0.05, beta = 0.0)
        val exposureResult = InkDetector.detectNewInk(base, darkLater)
        assertTrue(exposureResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.EXPOSURE_OUT_OF_RANGE,
            (exposureResult as InkDetectionResult.Unreadable).reason,
        )

        val mispatterned = gridPage(lineOffsetPx = 40)
        val registrationResult = InkDetector.detectNewInk(
            base,
            mispatterned,
            InkDetectionConfig(maxRegistrationSearchPx = 1),
        )
        assertTrue(registrationResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.REGISTRATION_FAILED,
            (registrationResult as InkDetectionResult.Unreadable).reason,
        )

        val illuminationResult = InkDetector.detectNewInk(
            base,
            base,
            InkDetectionConfig(minIlluminationGain = 1.1, maxIlluminationGain = 1.2),
        )
        assertTrue(illuminationResult is InkDetectionResult.Unreadable)
        assertEquals(
            UnreadableReason.ILLUMINATION_MISMATCH,
            (illuminationResult as InkDetectionResult.Unreadable).reason,
        )
    }

    @Test
    fun dotInOuterBorderReportsOutsideWithoutClamping() {
        val base = gridPage()
        val outsideGraph = GraphPoint(-4.15, 4.0)
        val expectedPage = Grid01.graphToPage(outsideGraph)
        val later = drawDot(base, outsideGraph, 3.0)
        val result = InkDetector.detectNewInk(base, later)
        val candidate = assertOneDotNear(result, expectedPage)
        assertTrue(
            "Expected Outside classification, got ${candidate.classification}",
            candidate.classification is GridClassification.Outside,
        )
        assertTrue(
            "Dot position must remain unclamped near x=22mm, got ${candidate.positionMm.x}",
            kotlin.math.abs(candidate.positionMm.x - 22.0) <= 0.75,
        )
    }

    private fun gridPage(
        lineGray: Int = 140,
        axisGray: Int = 80,
        lineOffsetPx: Int = 0,
    ): CanonicalGrayPage {
        val pixels = ByteArray(width * height) { 0xFF.toByte() }
        fun set(x: Int, y: Int, value: Int) {
            if (x in 0 until width && y in 0 until height) {
                pixels[y * width + x] = value.toByte()
            }
        }

        val top = (Grid01.GRID_TOP_MM * CanonicalPage.PX_PER_MM).roundToInt()
        val bottom = (Grid01.GRID_BOTTOM_MM * CanonicalPage.PX_PER_MM).roundToInt()
        val left = (Grid01.GRID_LEFT_MM * CanonicalPage.PX_PER_MM).roundToInt()
        val right = (Grid01.GRID_RIGHT_MM * CanonicalPage.PX_PER_MM).roundToInt()
        for (gx in Grid01.MIN_GX..Grid01.MAX_GX) {
            val x = ((Grid01.ORIGIN_X_MM + Grid01.PITCH_MM * gx) *
                CanonicalPage.PX_PER_MM).roundToInt() + lineOffsetPx
            val colour = if (gx == 0) axisGray else lineGray
            val thickness = if (gx == 0) 2 else 1
            for (y in top..bottom) {
                for (t in -thickness / 2..thickness / 2) set(x + t, y, colour)
            }
        }
        for (gy in Grid01.MIN_GY..Grid01.MAX_GY) {
            val y = ((Grid01.ORIGIN_Y_MM - Grid01.PITCH_MM * gy) *
                CanonicalPage.PX_PER_MM).roundToInt() + lineOffsetPx
            val colour = if (gy == 0) axisGray else lineGray
            val thickness = if (gy == 0) 2 else 1
            for (x in left..right) {
                for (t in -thickness / 2..thickness / 2) set(x, y + t, colour)
            }
        }
        return CanonicalGrayPage(pixels)
    }

    private fun drawDot(
        page: CanonicalGrayPage,
        graphPoint: GraphPoint,
        diameterMm: Double,
    ): CanonicalGrayPage {
        val pixels = page.pixels.copyOf()
        val raster = CanonicalPage.pageMmToRaster(Grid01.graphToPage(graphPoint))
        val radius = (diameterMm * CanonicalPage.PX_PER_MM / 2.0).roundToInt()
        val cx = raster.x.roundToInt()
        val cy = raster.y.roundToInt()
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy <= radius * radius) {
                    val x = cx + dx
                    val y = cy + dy
                    if (x in 0 until width && y in 0 until height) {
                        pixels[y * width + x] = 0
                    }
                }
            }
        }
        return CanonicalGrayPage(pixels)
    }

    private fun transformExposure(
        page: CanonicalGrayPage,
        alpha: Double,
        beta: Double,
    ): CanonicalGrayPage {
        val pixels = ByteArray(page.pixels.size) { index ->
            val value = (page.pixels[index].toInt() and 0xFF)
            (alpha * value + beta).roundToInt().coerceIn(0, 255).toByte()
        }
        return CanonicalGrayPage(pixels)
    }

    private fun shiftPage(page: CanonicalGrayPage, dx: Int, dy: Int): CanonicalGrayPage {
        val output = ByteArray(width * height) { 0xFF.toByte() }
        for (y in 0 until height) {
            val sourceY = y - dy
            if (sourceY !in 0 until height) continue
            for (x in 0 until width) {
                val sourceX = x - dx
                if (sourceX !in 0 until width) continue
                output[y * width + x] = page.pixels[sourceY * width + sourceX]
            }
        }
        return CanonicalGrayPage(output)
    }

    private fun drawRectangle(
        page: CanonicalGrayPage,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        value: Int,
    ): CanonicalGrayPage {
        val pixels = page.pixels.copyOf()
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (x in 0 until width && y in 0 until height) {
                    pixels[y * width + x] = value.toByte()
                }
            }
        }
        return CanonicalGrayPage(pixels)
    }

    private fun assertOneDotNear(
        result: InkDetectionResult,
        expectedPage: com.cephaliclabs.graphtouch.geometry.PageMm,
    ): InkCandidate {
        assertTrue("Expected OneDot near $expectedPage, got $result", result is InkDetectionResult.OneDot)
        val one = result as InkDetectionResult.OneDot
        val error = hypot(one.positionMm.x - expectedPage.x, one.positionMm.y - expectedPage.y)
        assertTrue(
            "Error $error mm; position=${one.positionMm} expected=$expectedPage diag=${one.diagnostics}",
            error <= 0.75,
        )
        return one.diagnostics.candidates.single()
    }

    private fun assertOnIntersection(
        classification: GridClassification,
        expectedGx: Int,
        expectedGy: Int,
    ) {
        assertTrue(classification is GridClassification.OnIntersection)
        val intersection = (classification as GridClassification.OnIntersection).intersection
        assertEquals(expectedGx, intersection.gx)
        assertEquals(expectedGy, intersection.gy)
    }
}
