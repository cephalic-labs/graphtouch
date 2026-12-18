package com.cephaliclabs.graphtouch.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import org.opencv.android.Utils
import org.opencv.core.Mat
import java.io.File

internal data class LoadedLocalPhoto(
    val mat: Mat,
    val rotationDegrees: Int,
    val mirrorHorizontal: Boolean,
)

internal object LocalPhotoFixtures {
    fun isSupportedImage(file: File): Boolean {
        if (!file.isFile) return false
        val name = file.name.lowercase()
        return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
    }

    fun load(file: File): LoadedLocalPhoto {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
            ?: error("Could not decode ${file.name}")
        val mat = Mat()
        try {
            Utils.bitmapToMat(bitmap, mat)
        } finally {
            bitmap.recycle()
        }
        val transform = exifOrientationTransform(file.absolutePath)
        return LoadedLocalPhoto(
            mat = mat,
            rotationDegrees = transform.first,
            mirrorHorizontal = transform.second,
        )
    }

    /**
     * Maps Android ExifInterface orientation constants (1..8) to the rectifier's
     * preprocessing order: horizontal unmirror first, then clockwise rotation.
     */
    private fun exifOrientationTransform(path: String): Pair<Int, Boolean> {
        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return when (orientation) {
            ExifInterface.ORIENTATION_NORMAL -> 0 to false
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0 to true
            ExifInterface.ORIENTATION_ROTATE_180 -> 180 to false
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180 to true
            ExifInterface.ORIENTATION_TRANSPOSE -> 270 to true
            ExifInterface.ORIENTATION_ROTATE_90 -> 90 to false
            ExifInterface.ORIENTATION_TRANSVERSE -> 90 to true
            ExifInterface.ORIENTATION_ROTATE_270 -> 270 to false
            else -> 0 to false
        }
    }
}
