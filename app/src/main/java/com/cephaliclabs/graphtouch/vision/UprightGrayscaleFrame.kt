package com.cephaliclabs.graphtouch.vision

import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc

/**
 * Converts an input frame to one owned upright, unmirrored CV_8UC1 grayscale Mat.
 *
 * Order of operations: grayscale conversion (1ch unchanged, 3ch BGR, 4ch RGBA), optional
 * horizontal unmirror, then clockwise rotation by the supplied multiple of 90 degrees.
 * Caller owns the returned Mat and must release it.
 */
object UprightGrayscaleFrame {
    fun convert(
        input: Mat,
        rotationDegrees: Int = 0,
        mirrorHorizontal: Boolean = false,
    ): Mat {
        require(!input.empty()) { "Input Mat is empty" }
        require(CvType.depth(input.type()) == CvType.CV_8U) {
            "Input Mat must have 8-bit depth, got type ${input.type()}"
        }
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        require(normalizedRotation % 90 == 0) {
            "rotationDegrees must be a multiple of 90, got $rotationDegrees"
        }

        val channels = input.channels()
        var current: Mat = when (channels) {
            1 -> input.clone()
            3 -> Mat().also { Imgproc.cvtColor(input, it, Imgproc.COLOR_BGR2GRAY) }
            4 -> Mat().also { Imgproc.cvtColor(input, it, Imgproc.COLOR_RGBA2GRAY) }
            else -> throw IllegalArgumentException("Unsupported channel count $channels")
        }

        try {
            if (mirrorHorizontal) {
                val flipped = Mat()
                Core.flip(current, flipped, 1)
                current.release()
                current = flipped
            }

            if (normalizedRotation != 0) {
                val rotateCode = when (normalizedRotation) {
                    90 -> Core.ROTATE_90_CLOCKWISE
                    180 -> Core.ROTATE_180
                    270 -> Core.ROTATE_90_COUNTERCLOCKWISE
                    else -> error("Unreachable rotation $normalizedRotation")
                }
                val rotated = Mat()
                Core.rotate(current, rotated, rotateCode)
                current.release()
                current = rotated
            }
            return current
        } catch (error: Throwable) {
            current.release()
            throw error
        }
    }
}
