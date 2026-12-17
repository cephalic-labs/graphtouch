package com.cephaliclabs.graphtouch.vision

import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect
import org.opencv.objdetect.RefineParameters

data class ArucoSmokeResult(
    val generatedSizePx: Int,
    val detectedIds: List<Int>,
    val cornerCountForTagZero: Int,
)

/**
 * Generates the Grid 01 dictionary's tag 0 locally and detects it with OpenCV's
 * objdetect.ArucoDetector. Used by the device smoke test.
 */
object ArucoSmokeProbe {
    private const val TAG_ZERO_ID = 0
    private const val MARKER_PX = 240
    private const val QUIET_ZONE_PX = 40
    private const val CANVAS_PX = MARKER_PX + QUIET_ZONE_PX * 2

    fun generateAndDetectTagZero(): ArucoSmokeResult {
        var marker: Mat? = null
        var canvas: Mat? = null
        var roi: Mat? = null
        var ids: Mat? = null
        val corners = ArrayList<Mat>()
        val rejected = ArrayList<Mat>()

        try {
            val dictionary = Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_50)
            val detector = ArucoDetector(
                dictionary,
                DetectorParameters(),
                RefineParameters(),
            )

            val generatedMarker = Mat()
            marker = generatedMarker
            dictionary.generateImageMarker(TAG_ZERO_ID, MARKER_PX, generatedMarker, 1)

            val whiteCanvas = Mat(CANVAS_PX, CANVAS_PX, CvType.CV_8UC1)
            canvas = whiteCanvas
            whiteCanvas.setTo(Scalar(255.0))

            val markerRoi = whiteCanvas.submat(Rect(QUIET_ZONE_PX, QUIET_ZONE_PX, MARKER_PX, MARKER_PX))
            roi = markerRoi
            generatedMarker.copyTo(markerRoi)

            val detectedIdsMat = Mat()
            ids = detectedIdsMat
            detector.detectMarkers(whiteCanvas, corners, detectedIdsMat, rejected)

            val detectedIds = readIds(detectedIdsMat)
            val zeroIndex = detectedIds.indexOf(TAG_ZERO_ID)
            val tagZeroCorners = if (zeroIndex >= 0) {
                corners.getOrNull(zeroIndex)?.total()?.toInt() ?: 0
            } else {
                0
            }

            return ArucoSmokeResult(
                generatedSizePx = generatedMarker.cols(),
                detectedIds = detectedIds,
                cornerCountForTagZero = tagZeroCorners,
            )
        } finally {
            corners.forEach { it.release() }
            rejected.forEach { it.release() }
            roi?.release()
            ids?.release()
            marker?.release()
            canvas?.release()
        }
    }

    private fun readIds(ids: Mat): List<Int> {
        val count = ids.total().toInt()
        if (count == 0) return emptyList()
        val byRow = ids.rows() == count
        return (0 until count).map { index ->
            val row = if (byRow) index else 0
            val col = if (byRow) 0 else index
            ids.get(row, col)[0].toInt()
        }
    }
}
