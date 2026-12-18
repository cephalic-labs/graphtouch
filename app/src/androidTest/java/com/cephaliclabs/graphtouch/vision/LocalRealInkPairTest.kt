package com.cephaliclabs.graphtouch.vision

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Optional debug-only real-image pair path for Phase 04. Push a baseline and a later photo
 * outside Git into the debug app's external `files/ink-pairs` directory using names
 * `baseline.<ext>` and `later.<ext>` (.png/.jpg/.jpeg). The test rectifies each photo with
 * the Phase 03 pipeline, converts to canonical grayscale pages, and runs InkDetector with no
 * target input. It skips when the pair is absent and never packages camera images.
 */
@RunWith(AndroidJUnit4::class)
class LocalRealInkPairTest {
    @Test
    fun optionalLocalRealInkPair() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = instrumentation.targetContext.getExternalFilesDir("ink-pairs")
        if (directory != null && !directory.exists()) {
            directory.mkdirs()
        }
        val files = directory
            ?.listFiles(LocalPhotoFixtures::isSupportedImage)
            ?.sortedBy { it.name }
            .orEmpty()
        val baselineFile = files.firstOrNull {
            it.nameWithoutExtension.equals("baseline", ignoreCase = true)
        }
        val laterFile = files.firstOrNull {
            it.nameWithoutExtension.equals("later", ignoreCase = true)
        }

        Assume.assumeTrue(
            "Push baseline.<png|jpg|jpeg> and later.<png|jpg|jpeg> into " +
                "${directory?.absolutePath}/",
            baselineFile != null && laterFile != null,
        )
        baselineFile!!
        laterFile!!

        val state = OpenCvRuntime.initialize()
        assertTrue("OpenCV init failed: ${state.accessibleMessage}", state is OpenCvState.Ready)

        val baselinePage = rectifyToCanonicalPage(baselineFile)
        val laterPage = rectifyToCanonicalPage(laterFile)
        val result = InkDetector.detectNewInk(baselinePage, laterPage)
        val summary = when (result) {
            is InkDetectionResult.NoNewInk ->
                "NoNewInk candidates=0 changed=${result.diagnostics.changedPixelCount} " +
                    "registration=${result.diagnostics.registration} " +
                    "illumination=${result.diagnostics.illumination}"
            is InkDetectionResult.OneDot ->
                "OneDot positionMm=(${result.positionMm.x}, ${result.positionMm.y}) " +
                    "candidates=${result.diagnostics.candidates}"
            is InkDetectionResult.Ambiguous ->
                "Ambiguous candidates=${result.diagnostics.candidates.size} " +
                    result.diagnostics.candidates
            is InkDetectionResult.Unreadable ->
                "Unreadable reason=${result.reason} detail=${result.detail}"
        }
        Log.i(RectificationFixtures.TAG, "localRealInkPair result=$summary")

        val expectFile = directory?.listFiles { file ->
            file.isFile && file.name.equals("expect.txt", ignoreCase = true)
        }?.firstOrNull()
        if (expectFile != null) {
            val expected = expectFile.readText().trim().lowercase()
            val matches = when (expected) {
                "nonewink" -> result is InkDetectionResult.NoNewInk
                "onedot" -> result is InkDetectionResult.OneDot
                "ambiguous" -> result is InkDetectionResult.Ambiguous
                "unreadable" -> result is InkDetectionResult.Unreadable
                else -> false
            }
            assertTrue(
                "Expected $expected from expect.txt but got $summary",
                matches,
            )
        }
    }

    private fun rectifyToCanonicalPage(file: java.io.File): CanonicalGrayPage {
        val photo = LocalPhotoFixtures.load(file)
        try {
            val result = StillFrameRectifier.rectify(
                input = photo.mat,
                rotationDegrees = photo.rotationDegrees,
                mirrorHorizontal = photo.mirrorHorizontal,
            )
            assertTrue(
                "${file.name} failed rectification: " +
                    "${(result as? RectificationResult.Failure)?.reason?.detail}",
                result is RectificationResult.Success,
            )
            val success = result as RectificationResult.Success
            try {
                return OpenCvCanonicalPage.fromMat(success.canonicalPage)
            } finally {
                success.release()
            }
        } finally {
            photo.mat.release()
        }
    }
}
