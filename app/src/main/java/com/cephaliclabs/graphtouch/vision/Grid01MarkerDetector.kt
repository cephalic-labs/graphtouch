package com.cephaliclabs.graphtouch.vision

import org.opencv.core.Mat
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect
import org.opencv.objdetect.RefineParameters

internal data class RawMarkerDetection(
    val id: Int,
    val cornersImage: List<ImagePoint>,
)

internal object Grid01MarkerDetector {
    fun detect(
        uprightGrayscale: Mat,
        ownedMats: MutableList<Mat>,
    ): List<RawMarkerDetection> {
        val dictionary = Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_50)
        val parameters = DetectorParameters().apply {
            set_adaptiveThreshWinSizeMin(3)
            set_adaptiveThreshWinSizeMax(53)
            set_adaptiveThreshWinSizeStep(10)
            set_adaptiveThreshConstant(7.0)
            set_minMarkerPerimeterRate(0.02)
            set_maxMarkerPerimeterRate(4.0)
            set_polygonalApproxAccuracyRate(0.05)
            set_cornerRefinementMethod(Objdetect.CORNER_REFINE_SUBPIX)
            set_cornerRefinementWinSize(5)
            set_cornerRefinementMaxIterations(30)
            set_cornerRefinementMinAccuracy(0.01)
        }
        val detector = ArucoDetector(
            dictionary,
            parameters,
            RefineParameters(),
        )

        val cornerMats = ArrayList<Mat>()
        val rejectedMats = ArrayList<Mat>()
        val idsMat = Mat()
        ownedMats.add(idsMat)

        try {
            detector.detectMarkers(uprightGrayscale, cornerMats, idsMat, rejectedMats)
            val ids = readIds(idsMat)
            require(ids.size == cornerMats.size) {
                "Detector returned ${ids.size} ids but ${cornerMats.size} corner sets"
            }
            return ids.mapIndexed { index, id ->
                RawMarkerDetection(
                    id = id,
                    cornersImage = readCorners(cornerMats[index]),
                )
            }
        } finally {
            ownedMats.addAll(cornerMats)
            ownedMats.addAll(rejectedMats)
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

    private fun readCorners(cornerMat: Mat): List<ImagePoint> {
        val count = cornerMat.total().toInt()
        require(count == 4) {
            "Expected 4 corners per marker, got $count"
        }
        return (0 until 4).map { index ->
            val raw = if (cornerMat.rows() == 1) {
                cornerMat.get(0, index)
            } else {
                cornerMat.get(index, 0)
            }
            require(raw.size >= 2) { "Expected 2D corner coordinates, got ${raw.size}" }
            ImagePoint(raw[0], raw[1])
        }
    }
}
