package com.cephaliclabs.graphtouch.vision

import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.Utils
import org.opencv.core.Mat

/**
 * Optional local-only real phone image test path. Images (.png, .jpg, or .jpeg) are pushed
 * outside Git into the debug app's external files directory `files/real-frames`; the test is
 * skipped when empty. JPEG EXIF orientation is mapped to rectifier rotation/mirror metadata.
 */
@RunWith(AndroidJUnit4::class)
class LocalRealFrameTest {
    private data class OrientationTransform(
        val rotationDegrees: Int,
        val mirrorHorizontal: Boolean,
    )

    @Test
    fun optionalLocalRealPhoneFramesRectify() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val directory = instrumentation.targetContext.getExternalFilesDir("real-frames")
        if (directory != null && !directory.exists()) {
            directory.mkdirs()
        }
        val files = directory
            ?.listFiles { file ->
                file.isFile && file.name.lowercase().let { name ->
                    name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                }
            }
            ?.sortedBy { it.name }
            .orEmpty()

        Assume.assumeTrue(
            "No local real phone images found in ${directory?.absolutePath}/",
            files.isNotEmpty(),
        )

        val state = OpenCvRuntime.initialize()
        assertTrue("OpenCV init failed: ${state.accessibleMessage}", state is OpenCvState.Ready)

        for (file in files) {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
                ?: error("Could not decode ${file.name}")
            val mat = Mat()
            try {
                Utils.bitmapToMat(bitmap, mat)
                bitmap.recycle()
                val transform = exifOrientationTransform(file.absolutePath)
                val result = StillFrameRectifier.rectify(
                    input = mat,
                    rotationDegrees = transform.rotationDegrees,
                    mirrorHorizontal = transform.mirrorHorizontal,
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
                        "localRealFrame ${file.name}: orientation=$transform " +
                            "meanReprojMm=${success.meanReprojectionErrorMm} " +
                            "maxReprojMm=${success.maxReprojectionErrorMm} scale=" +
                            "${success.projectedScalePxPerMmX}/${success.projectedScalePxPerMmY}",
                    )
                } finally {
                    success.release()
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                mat.release()
            }
        }
    }

    private fun exifOrientationTransform(path: String): OrientationTransform {
        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
        // Rectifier preprocessing order is horizontal unmirror, then clockwise rotation.
        return when (orientation) {
            ExifInterface.ORIENTATION_NORMAL -> OrientationTransform(0, false)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> OrientationTransform(0, true)
            ExifInterface.ORIENTATION_ROTATE_180 -> OrientationTransform(180, false)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> OrientationTransform(180, true)
            ExifInterface.ORIENTATION_TRANSPOSE -> OrientationTransform(270, true)
            ExifInterface.ORIENTATION_ROTATE_90 -> OrientationTransform(90, false)
            ExifInterface.ORIENTATION_TRANSVERSE -> OrientationTransform(90, true)
            ExifInterface.ORIENTATION_ROTATE_270 -> OrientationTransform(270, false)
            else -> OrientationTransform(0, false)
        }
    }
}
