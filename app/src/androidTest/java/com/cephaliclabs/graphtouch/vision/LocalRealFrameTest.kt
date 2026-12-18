package com.cephaliclabs.graphtouch.vision

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Optional local-only real phone image test path. Images (.png, .jpg, or .jpeg) are pushed
 * outside Git into the debug app's external files directory `files/real-frames`; the test is
 * skipped when empty. JPEG EXIF orientation is mapped to rectifier rotation/mirror metadata.
 */
@RunWith(AndroidJUnit4::class)
class LocalRealFrameTest {
    @Test
    fun optionalLocalRealPhoneFramesRectify() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = instrumentation.targetContext.getExternalFilesDir("real-frames")
        if (directory != null && !directory.exists()) {
            directory.mkdirs()
        }
        val files = directory
            ?.listFiles(LocalPhotoFixtures::isSupportedImage)
            ?.sortedBy { it.name }
            .orEmpty()

        Assume.assumeTrue(
            "No local real phone images found in ${directory?.absolutePath}/",
            files.isNotEmpty(),
        )

        val state = OpenCvRuntime.initialize()
        assertTrue("OpenCV init failed: ${state.accessibleMessage}", state is OpenCvState.Ready)

        for (file in files) {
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
                    assertEquals(CanonicalPage.WIDTH_PX, success.canonicalPage.cols())
                    assertEquals(CanonicalPage.HEIGHT_PX, success.canonicalPage.rows())
                    Log.i(
                        RectificationFixtures.TAG,
                        "localRealFrame ${file.name}: " +
                            "rotation=${photo.rotationDegrees} mirror=${photo.mirrorHorizontal} " +
                            "meanReprojMm=${success.meanReprojectionErrorMm} " +
                            "maxReprojMm=${success.maxReprojectionErrorMm} scale=" +
                            "${success.projectedScalePxPerMmX}/${success.projectedScalePxPerMmY}",
                    )
                } finally {
                    success.release()
                }
            } finally {
                photo.mat.release()
            }
        }
    }
}
