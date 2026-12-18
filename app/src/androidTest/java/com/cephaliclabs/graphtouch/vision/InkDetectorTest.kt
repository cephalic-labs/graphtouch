package com.cephaliclabs.graphtouch.vision

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridClassification
import com.cephaliclabs.graphtouch.geometry.GridIntersection
import com.cephaliclabs.graphtouch.geometry.PageMm
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class InkDetectorTest {
    private val context = InstrumentationRegistry.getInstrumentation().context
    private lateinit var baseCanonicalMat: Mat
    private lateinit var basePage: CanonicalGrayPage

    private data class DotSpec(
        val pageMm: PageMm,
        val diameterMm: Double,
    )

    @Before
    fun setUp() {
        val state = OpenCvRuntime.initialize()
        assertTrue("OpenCV init failed: ${state.accessibleMessage}", state is OpenCvState.Ready)
        val worksheetMat = RectificationFixtures.loadBaseMat(context)
        val result = try {
            StillFrameRectifier.rectify(worksheetMat)
        } finally {
            worksheetMat.release()
        }
        assertTrue(
            "Base rectification failed: ${(result as? RectificationResult.Failure)?.reason?.detail}",
            result is RectificationResult.Success,
        )
        val success = result as RectificationResult.Success
        try {
            baseCanonicalMat = success.canonicalPage.clone()
        } finally {
            success.release()
        }
        basePage = OpenCvCanonicalPage.fromMat(baseCanonicalMat)
    }

    @After
    fun tearDown() {
        if (::baseCanonicalMat.isInitialized) {
            baseCanonicalMat.release()
        }
    }

    @Test
    fun detectsBlackDotsFromTwoToFourMillimetresOnGrid() {
        val targetGraph = GraphPoint(-1.0, 4.0)
        val targetPage = Grid01.graphToPage(targetGraph)
        for (diameterMm in listOf(2.0, 3.0, 4.0)) {
            val laterPage = renderPage(listOf(DotSpec(targetPage, diameterMm)))
            val result = InkDetector.detectNewInk(basePage, laterPage)
            val candidate = assertOneDotNear(result, targetPage)
            assertOnIntersection(candidate.classification, -1, 4)
            val oneDot = result as InkDetectionResult.OneDot
            Log.i(
                RectificationFixtures.TAG,
                "ink diameter=$diameterMm position=(${oneDot.positionMm.x}," +
                    "${oneDot.positionMm.y}) qualityBase=${oneDot.diagnostics.baselineQuality} " +
                    "qualityLater=${oneDot.diagnostics.laterQuality} " +
                    "registration=${oneDot.diagnostics.registration} " +
                    "illumination=${oneDot.diagnostics.illumination} " +
                    "candidate=$candidate",
            )
            assertTrue(
                "Mean darkening ${candidate.meanDarkeningGray} too low",
                candidate.meanDarkeningGray >= 60.0,
            )
            assertTrue(
                "Normalized later ${candidate.meanNormalizedLaterGray} too bright",
                candidate.meanNormalizedLaterGray <= 120.0,
            )
        }
    }

    @Test
    fun detectsDotsOnBothAxesEdgePointsAndBetweenCell() {
        val intersectionCases = listOf(
            GraphPoint(0.0, 2.0) to GridIntersection(0, 2),
            GraphPoint(2.0, 0.0) to GridIntersection(2, 0),
            GraphPoint(-4.0, 5.0) to GridIntersection(-4, 5),
            GraphPoint(4.0, -5.0) to GridIntersection(4, -5),
            GraphPoint(-4.0, 0.0) to GridIntersection(-4, 0),
        )
        for ((graphPoint, expectedIntersection) in intersectionCases) {
            val expectedPage = Grid01.graphToPage(graphPoint)
            val result = InkDetector.detectNewInk(
                basePage,
                renderPage(listOf(DotSpec(expectedPage, 3.0))),
            )
            val candidate = assertOneDotNear(result, expectedPage)
            assertOnIntersection(
                candidate.classification,
                expectedIntersection.gx,
                expectedIntersection.gy,
            )
        }

        val betweenGraph = GraphPoint(-1.5, 4.0)
        val betweenPage = Grid01.graphToPage(betweenGraph)
        val betweenResult = InkDetector.detectNewInk(
            basePage,
            renderPage(listOf(DotSpec(betweenPage, 3.0))),
        )
        val betweenCandidate = assertOneDotNear(betweenResult, betweenPage)
        assertTrue(
            "Expected BetweenIntersections, got ${betweenCandidate.classification}",
            betweenCandidate.classification is GridClassification.BetweenIntersections,
        )
        assertTrue(
            "Between-cell mark must not be snapped to an intersection",
            hypot(
                betweenCandidate.positionMm.x - betweenPage.x,
                betweenCandidate.positionMm.y - betweenPage.y,
            ) <= 0.75,
        )
    }

    @Test
    fun dotInOuterBorderReportsOutsideWithoutClamping() {
        val outsideGraph = GraphPoint(-4.15, 4.0)
        val expectedPage = Grid01.graphToPage(outsideGraph)
        val result = InkDetector.detectNewInk(
            basePage,
            renderPage(listOf(DotSpec(expectedPage, 3.0))),
        )
        val candidate = assertOneDotNear(result, expectedPage)
        assertTrue(
            "Expected Outside classification, got ${candidate.classification}",
            candidate.classification is GridClassification.Outside,
        )
        assertTrue(
            "Dot position must remain unclamped near x=22mm, got ${candidate.positionMm.x}",
            kotlin.math.abs(candidate.positionMm.x - 22.0) <= 0.75,
        )
        Log.i(RectificationFixtures.TAG, "outerBorderDot candidate=$candidate")
    }

    @Test
    fun blankPairsIdenticalFramesAndExistingMarksProduceNoNewInk() {
        assertTrue(
            "Blank identical frames must yield NoNewInk",
            InkDetector.detectNewInk(basePage, basePage) is InkDetectionResult.NoNewInk,
        )

        val existingDot = DotSpec(Grid01.graphToPage(GraphPoint(-1.0, 4.0)), 3.0)
        val withExisting = renderPage(listOf(existingDot))
        assertTrue(
            "Identical frames with existing dot must yield NoNewInk",
            InkDetector.detectNewInk(withExisting, withExisting) is InkDetectionResult.NoNewInk,
        )
        assertTrue(
            "Re-marking the same dot without visible change is unobservable",
            InkDetector.detectNewInk(withExisting, renderPage(listOf(existingDot)))
                is InkDetectionResult.NoNewInk,
        )

        val withSecondDot = renderPage(
            listOf(
                existingDot,
                DotSpec(Grid01.graphToPage(GraphPoint(-2.0, 4.0)), 3.0),
            ),
        )
        val result = InkDetector.detectNewInk(withExisting, withSecondDot)
        val candidate = assertOneDotNear(
            result,
            Grid01.graphToPage(GraphPoint(-2.0, 4.0)),
        )
        assertOnIntersection(candidate.classification, -2, 4)
    }

    @Test
    fun threeFrameSequenceReturnsOnlyNewMark() {
        val firstDot = DotSpec(Grid01.graphToPage(GraphPoint(-1.0, 4.0)), 3.0)
        val secondDot = DotSpec(Grid01.graphToPage(GraphPoint(-2.0, 4.0)), 3.0)
        val frame0 = basePage
        val frame1 = renderPage(listOf(firstDot))
        val frame2 = renderPage(listOf(firstDot, secondDot))

        val first = InkDetector.detectNewInk(frame0, frame1)
        val firstCandidate = assertOneDotNear(
            first,
            Grid01.graphToPage(GraphPoint(-1.0, 4.0)),
        )
        assertOnIntersection(firstCandidate.classification, -1, 4)

        val second = InkDetector.detectNewInk(frame1, frame2)
        val secondCandidate = assertOneDotNear(
            second,
            Grid01.graphToPage(GraphPoint(-2.0, 4.0)),
        )
        assertOnIntersection(secondCandidate.classification, -2, 4)

        assertTrue(
            "Repeated identical cleared frame must not repeat event",
            InkDetector.detectNewInk(frame2, frame2) is InkDetectionResult.NoNewInk,
        )
    }

    @Test
    fun twoSimultaneousMarksReturnAmbiguous() {
        val frame = renderPage(
            listOf(
                DotSpec(Grid01.graphToPage(GraphPoint(-1.0, 4.0)), 3.0),
                DotSpec(Grid01.graphToPage(GraphPoint(-2.0, 4.0)), 3.0),
            ),
        )
        val result = InkDetector.detectNewInk(basePage, frame)
        assertTrue("Expected Ambiguous, got $result", result is InkDetectionResult.Ambiguous)
        val ambiguous = result as InkDetectionResult.Ambiguous
        assertEquals(2, ambiguous.candidates.size)
        val intersections = ambiguous.candidates.map { candidate ->
            val classification = candidate.classification
            assertTrue(classification is GridClassification.OnIntersection)
            val intersection = (classification as GridClassification.OnIntersection).intersection
            intersection.gx to intersection.gy
        }.toSet()
        assertEquals(setOf(-1 to 4, -2 to 4), intersections)
        Log.i(
            RectificationFixtures.TAG,
            "ambiguous candidates=${ambiguous.candidates}",
        )
    }

    @Test
    fun slightExposureDifferencesAreNormalized() {
        val targetPage = Grid01.graphToPage(GraphPoint(-1.0, 4.0))
        val dot = DotSpec(targetPage, 3.0)

        val darkerLater = transformExposure(renderPage(listOf(dot)), alpha = 0.90, beta = 14.0)
        val darkerResult = InkDetector.detectNewInk(basePage, darkerLater)
        assertOneDotNear(darkerResult, targetPage)

        val darkerBlank = transformExposure(basePage, alpha = 0.90, beta = 14.0)
        assertTrue(
            "Exposure difference on blank page must not create ink",
            InkDetector.detectNewInk(basePage, darkerBlank) is InkDetectionResult.NoNewInk,
        )

        val brighterLater = transformExposure(renderPage(listOf(dot)), alpha = 1.0, beta = 8.0)
        val brighterResult = InkDetector.detectNewInk(basePage, brighterLater)
        assertOneDotNear(brighterResult, targetPage)

        val brighterBlank = transformExposure(basePage, alpha = 1.0, beta = 8.0)
        assertTrue(
            "Brighter blank page must not create ink",
            InkDetector.detectNewInk(basePage, brighterBlank) is InkDetectionResult.NoNewInk,
        )
    }

    @Test
    fun shiftedMisregisteredFrameIsUnreadable() {
        val frame = renderPage(
            listOf(DotSpec(Grid01.graphToPage(GraphPoint(-1.0, 4.0)), 3.0)),
        )
        for ((dx, dy) in listOf(8 to 0, 0 to -7)) {
            val shifted = shiftPage(frame, dx, dy)
            val result = InkDetector.detectNewInk(basePage, shifted)
            assertTrue(
                "Shifted frame ($dx,$dy) should be Unreadable, got $result",
                result is InkDetectionResult.Unreadable,
            )
            val unreadable = result as InkDetectionResult.Unreadable
            assertEquals(UnreadableReason.MISREGISTERED_FRAME, unreadable.reason)
            Log.i(
                RectificationFixtures.TAG,
                "shifted($dx,$dy) detail=${unreadable.detail} diag=${unreadable.diagnostics}",
            )
        }
    }

    @Test
    fun blurredAndBroadlyChangedFramesAreUnreadable() {
        val frame = renderPage(
            listOf(DotSpec(Grid01.graphToPage(GraphPoint(-1.0, 4.0)), 3.0)),
        )
        val blurred = blurPage(frame, kernelSize = 11)
        val blurredResult = InkDetector.detectNewInk(basePage, blurred)
        assertTrue(
            "Blurred frame should be Unreadable, got $blurredResult",
            blurredResult is InkDetectionResult.Unreadable,
        )
        Log.i(RectificationFixtures.TAG, "blur result=$blurredResult")

        val shadow = renderBroadChange()
        val shadowResult = InkDetector.detectNewInk(basePage, shadow)
        assertTrue(
            "Broad shadow/change should be Unreadable, got $shadowResult",
            shadowResult is InkDetectionResult.Unreadable,
        )
        val unreadable = shadowResult as InkDetectionResult.Unreadable
        assertEquals(UnreadableReason.BROAD_CHANGE, unreadable.reason)
        Log.i(RectificationFixtures.TAG, "shadow result=$unreadable")
    }

    private fun renderPage(dots: List<DotSpec>): CanonicalGrayPage {
        val mat = baseCanonicalMat.clone()
        try {
            for (dot in dots) {
                val raster = CanonicalPage.pageMmToRaster(dot.pageMm)
                val radiusPx = (dot.diameterMm * CanonicalPage.PX_PER_MM / 2.0).roundToInt()
                Imgproc.circle(
                    mat,
                    Point(raster.x, raster.y),
                    radiusPx,
                    Scalar(0.0),
                    Imgproc.FILLED,
                    Imgproc.LINE_AA,
                    0,
                )
            }
            return OpenCvCanonicalPage.fromMat(mat)
        } finally {
            mat.release()
        }
    }

    private fun transformExposure(
        page: CanonicalGrayPage,
        alpha: Double,
        beta: Double,
    ): CanonicalGrayPage {
        val source = OpenCvCanonicalPage.toMat(page)
        val output = Mat()
        try {
            source.convertTo(output, CvType.CV_8UC1, alpha, beta)
            return OpenCvCanonicalPage.fromMat(output)
        } finally {
            source.release()
            output.release()
        }
    }

    private fun blurPage(page: CanonicalGrayPage, kernelSize: Int): CanonicalGrayPage {
        val source = OpenCvCanonicalPage.toMat(page)
        val output = Mat()
        try {
            Imgproc.GaussianBlur(
                source,
                output,
                Size(kernelSize.toDouble(), kernelSize.toDouble()),
                0.0,
            )
            return OpenCvCanonicalPage.fromMat(output)
        } finally {
            source.release()
            output.release()
        }
    }

    private fun renderBroadChange(): CanonicalGrayPage {
        val mat = baseCanonicalMat.clone()
        try {
            Imgproc.rectangle(
                mat,
                Point(200.0, 300.0),
                Point(360.0, 460.0),
                Scalar(110.0),
                Imgproc.FILLED,
            )
            return OpenCvCanonicalPage.fromMat(mat)
        } finally {
            mat.release()
        }
    }

    private fun shiftPage(page: CanonicalGrayPage, dx: Int, dy: Int): CanonicalGrayPage {
        val output = ByteArray(CanonicalPage.WIDTH_PX * CanonicalPage.HEIGHT_PX) {
            0xFF.toByte()
        }
        for (y in 0 until CanonicalPage.HEIGHT_PX) {
            val sourceY = y - dy
            if (sourceY !in 0 until CanonicalPage.HEIGHT_PX) continue
            for (x in 0 until CanonicalPage.WIDTH_PX) {
                val sourceX = x - dx
                if (sourceX !in 0 until CanonicalPage.WIDTH_PX) continue
                output[y * CanonicalPage.WIDTH_PX + x] =
                    page.pixels[sourceY * CanonicalPage.WIDTH_PX + sourceX]
            }
        }
        return CanonicalGrayPage(output)
    }

    private fun assertOneDotNear(
        result: InkDetectionResult,
        expectedPage: PageMm,
        maxErrorMm: Double = 0.75,
    ): InkCandidate {
        assertTrue(
            "Expected OneDot near $expectedPage, got $result",
            result is InkDetectionResult.OneDot,
        )
        val oneDot = result as InkDetectionResult.OneDot
        val errorMm = hypot(
            oneDot.positionMm.x - expectedPage.x,
            oneDot.positionMm.y - expectedPage.y,
        )
        assertTrue(
            "Position error $errorMm mm exceeds $maxErrorMm mm; " +
                "position=${oneDot.positionMm} expected=$expectedPage " +
                "diagnostics=${oneDot.diagnostics}",
            errorMm <= maxErrorMm,
        )
        assertEquals(1, oneDot.diagnostics.candidates.size)
        assertEquals(oneDot.positionMm, oneDot.diagnostics.candidates.single().positionMm)
        return oneDot.diagnostics.candidates.single()
    }

    private fun assertOnIntersection(
        classification: GridClassification,
        expectedGx: Int,
        expectedGy: Int,
    ) {
        assertTrue(
            "Expected OnIntersection($expectedGx,$expectedGy), got $classification",
            classification is GridClassification.OnIntersection,
        )
        val intersection = (classification as GridClassification.OnIntersection).intersection
        assertEquals(expectedGx, intersection.gx)
        assertEquals(expectedGy, intersection.gy)
    }
}
