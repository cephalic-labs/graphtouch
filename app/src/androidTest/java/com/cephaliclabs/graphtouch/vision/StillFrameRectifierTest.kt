package com.cephaliclabs.graphtouch.vision

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

@RunWith(AndroidJUnit4::class)
class StillFrameRectifierTest {
    private val context = InstrumentationRegistry.getInstrumentation().context
    private lateinit var baseMat: Mat

    @Before
    fun setUp() {
        val state = OpenCvRuntime.initialize()
        assertTrue("OpenCV init failed: ${state.accessibleMessage}", state is OpenCvState.Ready)
        baseMat = RectificationFixtures.loadBaseMat(context)
        assertEquals(1654, baseMat.cols())
        assertEquals(2339, baseMat.rows())
    }

    @After
    fun tearDown() {
        if (::baseMat.isInitialized) {
            baseMat.release()
        }
    }

    @Test
    fun uprightCleanFixtureRectifiesWithSubTwoMillimetreError() {
        val result = StillFrameRectifier.rectify(baseMat)
        assertTrue(
            "Expected success, got ${(result as? RectificationResult.Failure)?.reason?.detail}",
            result is RectificationResult.Success,
        )
        val success = result as RectificationResult.Success
        try {
            assertEquals(CanonicalPage.WIDTH_PX, success.canonicalPage.cols())
            assertEquals(CanonicalPage.HEIGHT_PX, success.canonicalPage.rows())
            assertEquals(CvType.CV_8UC1, success.canonicalPage.type())
            assertEquals(
                setOf(0, 1, 2, 3),
                success.detectedMarkers.map { it.id }.toSet(),
            )
            assertTrue(success.inlierCountByMarker.values.all { it == 4 })

            val maxRecoveryError = RectificationFixtures.maxRecoveryErrorMm(
                success.homographyImageToPage,
                RectificationFixtures::basePageToImage,
            )
            val canonicalCornerError =
                RectificationFixtures.canonicalMarkerCornerMaxErrorMm(success.canonicalPage)
            Log.i(
                RectificationFixtures.TAG,
                "upright: maxRecoveryErrorMm=$maxRecoveryError " +
                    "meanReprojMm=${success.meanReprojectionErrorMm} " +
                    "maxReprojMm=${success.maxReprojectionErrorMm} " +
                    "canonicalMarkerCornerErrorMm=$canonicalCornerError",
            )
            assertTrue(
                "Recovery error $maxRecoveryError mm exceeds 2 mm",
                maxRecoveryError <= 2.0,
            )
            assertTrue(
                "Canonical marker corner error $canonicalCornerError mm exceeds 2 mm",
                canonicalCornerError <= 2.0,
            )
        } finally {
            success.release()
        }
    }

    @Test
    fun rotations90_180_270ProduceUprightCanonicalPage() {
        for (rotation in listOf(
            RectificationFixtures.Rotation.R90,
            RectificationFixtures.Rotation.R180,
            RectificationFixtures.Rotation.R270,
        )) {
            val owned = ArrayList<Mat>()
            try {
                val rotated = RectificationFixtures.rotateMat(baseMat, rotation, owned)
                val result = StillFrameRectifier.rectify(rotated)
                assertTrue(
                    "Rotation ${rotation.degreesClockwise} failed: " +
                        "${(result as? RectificationResult.Failure)?.reason?.detail}",
                    result is RectificationResult.Success,
                )
                val success = result as RectificationResult.Success
                try {
                    assertEquals(CanonicalPage.WIDTH_PX, success.canonicalPage.cols())
                    assertEquals(CanonicalPage.HEIGHT_PX, success.canonicalPage.rows())
                    val maxError = RectificationFixtures.maxRecoveryErrorMm(
                        success.homographyImageToPage,
                    ) { page ->
                        RectificationFixtures.rotatedPageToImage(
                            page = page,
                            rotation = rotation,
                            baseWidthPx = baseMat.cols(),
                            baseHeightPx = baseMat.rows(),
                        )
                    }
                    val canonicalCornerError =
                        RectificationFixtures.canonicalMarkerCornerMaxErrorMm(
                            success.canonicalPage,
                        )
                    Log.i(
                        RectificationFixtures.TAG,
                        "rotation=${rotation.degreesClockwise}: maxRecoveryErrorMm=$maxError " +
                            "meanReprojMm=${success.meanReprojectionErrorMm} " +
                            "maxReprojMm=${success.maxReprojectionErrorMm} " +
                            "canonicalMarkerCornerErrorMm=$canonicalCornerError",
                    )
                    assertTrue(
                        "Rotation ${rotation.degreesClockwise} error $maxError mm exceeds 2 mm",
                        maxError <= 2.0,
                    )
                    assertTrue(
                        "Rotation ${rotation.degreesClockwise} canonical corner error " +
                            "$canonicalCornerError mm exceeds 2 mm",
                        canonicalCornerError <= 2.0,
                    )
                } finally {
                    success.release()
                }
            } finally {
                owned.forEach { it.release() }
            }
        }
    }

    @Test
    fun perspectiveSkewFixtureRecoversUprightPage() {
        val owned = ArrayList<Mat>()
        try {
            val fixture = RectificationFixtures.perspectiveSkewFixture(baseMat, owned)
            val result = StillFrameRectifier.rectify(fixture.mat)
            assertTrue(
                "Skew fixture failed: ${(result as? RectificationResult.Failure)?.reason?.detail}",
                result is RectificationResult.Success,
            )
            val success = result as RectificationResult.Success
            try {
                val maxError = RectificationFixtures.maxRecoveryErrorMm(
                    success.homographyImageToPage,
                    fixture.pageMmToImage,
                )
                val canonicalCornerError =
                    RectificationFixtures.canonicalMarkerCornerMaxErrorMm(success.canonicalPage)
                Log.i(
                    RectificationFixtures.TAG,
                    "perspectiveSkew: maxRecoveryErrorMm=$maxError " +
                        "meanReprojMm=${success.meanReprojectionErrorMm} " +
                        "maxReprojMm=${success.maxReprojectionErrorMm} " +
                        "canonicalMarkerCornerErrorMm=$canonicalCornerError",
                )
                assertTrue("Skew recovery error $maxError mm exceeds 2 mm", maxError <= 2.0)
                assertTrue(
                    "Skew canonical corner error $canonicalCornerError mm exceeds 2 mm",
                    canonicalCornerError <= 2.0,
                )
            } finally {
                success.release()
            }
        } finally {
            owned.forEach { it.release() }
        }
    }

    @Test
    fun rotationMetadataAndMirrorPreprocessingProduceUprightPose() {
        val owned = ArrayList<Mat>()
        try {
            val rotatedCounterClockwise =
                RectificationFixtures.rotateCounterClockwise90(baseMat, owned)
            val rotatedResult = StillFrameRectifier.rectify(
                input = rotatedCounterClockwise,
                rotationDegrees = 90,
            )
            assertTrue(
                "rotationDegrees=90 failed: " +
                    "${(rotatedResult as? RectificationResult.Failure)?.reason?.detail}",
                rotatedResult is RectificationResult.Success,
            )
            val rotatedSuccess = rotatedResult as RectificationResult.Success
            try {
                val maxError = RectificationFixtures.maxRecoveryErrorMm(
                    rotatedSuccess.homographyImageToPage,
                    RectificationFixtures::basePageToImage,
                )
                Log.i(
                    RectificationFixtures.TAG,
                    "rotationMetadata=90: maxRecoveryErrorMm=$maxError",
                )
                assertTrue("rotation metadata error $maxError mm exceeds 2 mm", maxError <= 2.0)
            } finally {
                rotatedSuccess.release()
            }

            val mirrored = RectificationFixtures.flipHorizontal(baseMat, owned)
            val mirroredResult = StillFrameRectifier.rectify(
                input = mirrored,
                mirrorHorizontal = true,
            )
            assertTrue(
                "mirrorHorizontal=true failed: " +
                    "${(mirroredResult as? RectificationResult.Failure)?.reason?.detail}",
                mirroredResult is RectificationResult.Success,
            )
            val mirroredSuccess = mirroredResult as RectificationResult.Success
            try {
                val maxError = RectificationFixtures.maxRecoveryErrorMm(
                    mirroredSuccess.homographyImageToPage,
                    RectificationFixtures::basePageToImage,
                )
                Log.i(
                    RectificationFixtures.TAG,
                    "mirrorHorizontal=true: maxRecoveryErrorMm=$maxError",
                )
                assertTrue("mirror error $maxError mm exceeds 2 mm", maxError <= 2.0)
            } finally {
                mirroredSuccess.release()
            }
        } finally {
            owned.forEach { it.release() }
        }
    }

    @Test
    fun missingMarkerFailsWithSpecificReasonAndNoStalePose() {
        val firstValid = StillFrameRectifier.rectify(baseMat)
        assertTrue(firstValid is RectificationResult.Success)
        (firstValid as RectificationResult.Success).release()

        val owned = ArrayList<Mat>()
        try {
            val missingMarker = RectificationFixtures.removeMarker(baseMat, 1, owned)
            val missingResult = StillFrameRectifier.rectify(missingMarker)
            assertTrue(missingResult is RectificationResult.Failure)
            val failure = (missingResult as RectificationResult.Failure).reason
            assertTrue("Expected MissingMarkerIds, got $failure", failure is RectificationFailure.MissingMarkerIds)
            assertEquals(setOf(1), (failure as RectificationFailure.MissingMarkerIds).missingIds)
            assertEquals("MISSING_MARKER_IDS", failure.code)
            Log.i(RectificationFixtures.TAG, "missingMarker failure=${failure.detail}")
        } finally {
            owned.forEach { it.release() }
        }

        val afterFailure = StillFrameRectifier.rectify(baseMat)
        assertTrue(afterFailure is RectificationResult.Success)
        (afterFailure as RectificationResult.Success).release()
    }

    @Test
    fun duplicateMarkerIdFailsCalibration() {
        val owned = ArrayList<Mat>()
        try {
            val duplicate = RectificationFixtures.duplicateMarker(baseMat, 0, owned)
            val result = StillFrameRectifier.rectify(duplicate)
            assertTrue(
                "Expected duplicate-ID failure, got $result",
                result is RectificationResult.Failure,
            )
            val failure = (result as RectificationResult.Failure).reason
            assertTrue(
                "Expected DuplicateMarkerIds, got $failure",
                failure is RectificationFailure.DuplicateMarkerIds,
            )
            assertTrue((failure as RectificationFailure.DuplicateMarkerIds).duplicateIds.contains(0))
            assertEquals("DUPLICATE_MARKER_IDS", failure.code)
            Log.i(RectificationFixtures.TAG, "duplicateMarker failure=${failure.detail}")
        } finally {
            owned.forEach { it.release() }
        }
    }

    @Test
    fun validationFailuresAndInvalidInputsAreExplicit() {
        val scaleResult = StillFrameRectifier.rectify(
            input = baseMat,
            config = RectificationConfig(
                minPixelsPerMm = 100.0,
                maxPixelsPerMm = 200.0,
            ),
        )
        assertTrue(scaleResult is RectificationResult.Failure)
        assertTrue(
            (scaleResult as RectificationResult.Failure).reason is
                RectificationFailure.InvalidProjectedScale,
        )

        val reprojectionResult = StillFrameRectifier.rectify(
            input = baseMat,
            config = RectificationConfig(maxReprojectionErrorMm = 1e-9),
        )
        assertTrue(reprojectionResult is RectificationResult.Failure)
        assertTrue(
            (reprojectionResult as RectificationResult.Failure).reason is
                RectificationFailure.ReprojectionErrorTooHigh,
        )

        val empty = Mat()
        try {
            val emptyResult = StillFrameRectifier.rectify(empty)
            assertTrue(emptyResult is RectificationResult.Failure)
            assertTrue(
                (emptyResult as RectificationResult.Failure).reason is
                    RectificationFailure.InvalidInput,
            )
        } finally {
            empty.release()
        }

        val badRotation = StillFrameRectifier.rectify(baseMat, rotationDegrees = 45)
        assertTrue(badRotation is RectificationResult.Failure)
        assertTrue(
            (badRotation as RectificationResult.Failure).reason is
                RectificationFailure.InvalidInput,
        )
    }

    @Test
    fun grayscaleSingleChannelInputRectifies() {
        val gray = Mat()
        try {
            Imgproc.cvtColor(baseMat, gray, Imgproc.COLOR_RGBA2GRAY)
            val result = StillFrameRectifier.rectify(gray)
            assertTrue(
                "Grayscale input failed: ${(result as? RectificationResult.Failure)?.reason?.detail}",
                result is RectificationResult.Success,
            )
            val success = result as RectificationResult.Success
            try {
                assertEquals(CanonicalPage.WIDTH_PX, success.canonicalPage.cols())
                assertFalse(success.canonicalPage.empty())
            } finally {
                success.release()
            }
        } finally {
            gray.release()
        }
    }

    @Test
    fun threeChannelBgrInputRectifies() {
        val bgr = Mat()
        try {
            Imgproc.cvtColor(baseMat, bgr, Imgproc.COLOR_RGBA2BGR)
            val result = StillFrameRectifier.rectify(bgr)
            assertTrue(
                "BGR input failed: ${(result as? RectificationResult.Failure)?.reason?.detail}",
                result is RectificationResult.Success,
            )
            val success = result as RectificationResult.Success
            try {
                assertEquals(CanonicalPage.WIDTH_PX, success.canonicalPage.cols())
                assertEquals(CanonicalPage.HEIGHT_PX, success.canonicalPage.rows())
                val maxError = RectificationFixtures.maxRecoveryErrorMm(
                    success.homographyImageToPage,
                    RectificationFixtures::basePageToImage,
                )
                Log.i(
                    RectificationFixtures.TAG,
                    "bgrInput: maxRecoveryErrorMm=$maxError",
                )
                assertTrue("BGR recovery error $maxError mm exceeds 2 mm", maxError <= 2.0)
            } finally {
                success.release()
            }
        } finally {
            bgr.release()
        }
    }

    @Test
    fun combinedMirrorAndRotationMetadataProducesUprightPose() {
        val owned = ArrayList<Mat>()
        try {
            val counterClockwise = RectificationFixtures.rotateCounterClockwise90(baseMat, owned)
            val mirroredInput = RectificationFixtures.flipHorizontal(counterClockwise, owned)
            val result = StillFrameRectifier.rectify(
                input = mirroredInput,
                rotationDegrees = 90,
                mirrorHorizontal = true,
            )
            assertTrue(
                "Combined mirror+rotation failed: " +
                    "${(result as? RectificationResult.Failure)?.reason?.detail}",
                result is RectificationResult.Success,
            )
            val success = result as RectificationResult.Success
            try {
                val maxError = RectificationFixtures.maxRecoveryErrorMm(
                    success.homographyImageToPage,
                    RectificationFixtures::basePageToImage,
                )
                Log.i(
                    RectificationFixtures.TAG,
                    "combinedMirrorAndRotation: maxRecoveryErrorMm=$maxError",
                )
                assertTrue(
                    "Combined mirror+rotation error $maxError mm exceeds 2 mm",
                    maxError <= 2.0,
                )
            } finally {
                success.release()
            }
        } finally {
            owned.forEach { it.release() }
        }
    }

    @Test
    fun invalidDepthAndChannelCountAreRejected() {
        val sixteenBit = Mat(16, 16, CvType.CV_16UC1)
        val twoChannel = Mat(16, 16, CvType.CV_8UC2)
        try {
            for (invalid in listOf(sixteenBit, twoChannel)) {
                val result = StillFrameRectifier.rectify(invalid)
                assertTrue(
                    "Expected InvalidInput failure for type ${invalid.type()}",
                    result is RectificationResult.Failure,
                )
                val failure = (result as RectificationResult.Failure).reason
                assertTrue(failure is RectificationFailure.InvalidInput)
                assertEquals("INVALID_INPUT", failure.code)
            }
        } finally {
            sixteenBit.release()
            twoChannel.release()
        }
    }
}
