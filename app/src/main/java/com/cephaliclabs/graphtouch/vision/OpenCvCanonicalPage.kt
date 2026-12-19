package com.cephaliclabs.graphtouch.vision

import org.opencv.core.CvType
import org.opencv.core.Mat

/**
 * Conversion helpers between OpenCV CV_8UC1 canonical page Mats and pure Kotlin
 * CanonicalGrayPage buffers.
 */
object OpenCvCanonicalPage {
    fun fromMat(mat: Mat): CanonicalGrayPage {
        require(!mat.empty()) { "Canonical Mat is empty" }
        require(mat.cols() == CanonicalPage.WIDTH_PX && mat.rows() == CanonicalPage.HEIGHT_PX) {
            "Expected canonical ${CanonicalPage.WIDTH_PX}x${CanonicalPage.HEIGHT_PX}, " +
                "got ${mat.cols()}x${mat.rows()}"
        }
        require(mat.channels() == 1 && CvType.depth(mat.type()) == CvType.CV_8U) {
            "Expected CV_8UC1 canonical Mat, got type ${mat.type()}"
        }

        val bytes = ByteArray(CanonicalPage.WIDTH_PX * CanonicalPage.HEIGHT_PX)
        if (mat.isContinuous()) {
            val read = mat.get(0, 0, bytes)
            require(read == bytes.size) {
                "Expected to read ${bytes.size} entries, got $read"
            }
            return CanonicalGrayPage(bytes)
        }
        val row = ByteArray(CanonicalPage.WIDTH_PX)
        for (y in 0 until CanonicalPage.HEIGHT_PX) {
            val read = mat.get(y, 0, row)
            require(read == row.size) {
                "Expected to read ${row.size} entries for row $y, got $read"
            }
            System.arraycopy(row, 0, bytes, y * CanonicalPage.WIDTH_PX, row.size)
        }
        return CanonicalGrayPage(bytes)
    }

    fun toMat(page: CanonicalGrayPage): Mat {
        val mat = Mat(CanonicalPage.HEIGHT_PX, CanonicalPage.WIDTH_PX, CvType.CV_8UC1)
        try {
            if (mat.isContinuous()) {
                val written = mat.put(0, 0, page.pixels)
                require(written == page.pixels.size) {
                    "Expected to write ${page.pixels.size} entries, got $written"
                }
                return mat
            }
            val row = ByteArray(CanonicalPage.WIDTH_PX)
            for (y in 0 until CanonicalPage.HEIGHT_PX) {
                System.arraycopy(
                    page.pixels,
                    y * CanonicalPage.WIDTH_PX,
                    row,
                    0,
                    CanonicalPage.WIDTH_PX,
                )
                val written = mat.put(y, 0, row)
                require(written == row.size) {
                    "Expected to write ${row.size} entries for row $y, got $written"
                }
            }
            return mat
        } catch (error: Throwable) {
            mat.release()
            throw error
        }
    }
}
