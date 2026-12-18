package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Thresholds for live canonical-page visibility and stability checks. All spatial values
 * are millimetres / canonical pixels, and intensity values are normalized 8-bit gray.
 */
data class LiveFrameInspectionConfig(
    val roiBorderMm: Double = 5.0,
    val foregroundGrayThreshold: Double = 140.0,
    val maxForegroundFraction: Double = 0.10,
    val motionPixelDeltaGray: Double = 25.0,
    val maxMotionFraction: Double = 0.03,
    val maxAlignmentShiftPx: Int = 3,
    val minAlignmentCorrelation: Double = 0.65,
    val minSharpnessLaplacianGray: Double = 0.75,
    val minContrastStdDevGray: Double = 5.0,
    val minMeanGray: Double = 25.0,
    val maxMeanGray: Double = 255.0,
) {
    init {
        require(roiBorderMm.isFinite() && roiBorderMm >= 0.0) {
            "roiBorderMm must be finite and non-negative"
        }
        require(foregroundGrayThreshold.isFinite() && foregroundGrayThreshold in 0.0..255.0) {
            "foregroundGrayThreshold must be in 0..255"
        }
        require(maxForegroundFraction.isFinite() && maxForegroundFraction in 0.0..1.0) {
            "maxForegroundFraction must be in 0..1"
        }
        require(motionPixelDeltaGray.isFinite() && motionPixelDeltaGray > 0.0) {
            "motionPixelDeltaGray must be finite and positive"
        }
        require(maxMotionFraction.isFinite() && maxMotionFraction in 0.0..1.0) {
            "maxMotionFraction must be in 0..1"
        }
        require(maxAlignmentShiftPx in 1..16) {
            "maxAlignmentShiftPx must be in 1..16"
        }
        require(minAlignmentCorrelation.isFinite() && minAlignmentCorrelation in -1.0..1.0) {
            "minAlignmentCorrelation must be in -1..1"
        }
        require(minSharpnessLaplacianGray.isFinite() && minSharpnessLaplacianGray >= 0.0) {
            "minSharpnessLaplacianGray must be finite and non-negative"
        }
        require(minContrastStdDevGray.isFinite() && minContrastStdDevGray >= 0.0) {
            "minContrastStdDevGray must be finite and non-negative"
        }
        require(minMeanGray.isFinite() && maxMeanGray.isFinite() && maxMeanGray > minMeanGray) {
            "Mean gray range must be finite with max > min"
        }
    }
}

data class CanonicalFrameInspection(
    val meanGray: Double,
    val stdDevGray: Double,
    val sharpnessLaplacianGray: Double,
    val foregroundFraction: Double,
    val sampledPixels: Int,
)

object LiveFrameInspector {
    fun inspect(
        page: CanonicalGrayPage,
        config: LiveFrameInspectionConfig,
    ): CanonicalFrameInspection {
        val roi = computeRoi(config)
        var count = 0
        var sum = 0.0
        var sumSquares = 0.0
        var foregroundPixels = 0
        for (y in roi.top until roi.bottom) {
            for (x in roi.left until roi.right) {
                val value = page.pixelAt(x, y).toDouble()
                sum += value
                sumSquares += value * value
                if (value <= config.foregroundGrayThreshold) foregroundPixels++
                count++
            }
        }
        val mean = sum / count
        val variance = max(0.0, sumSquares / count - mean * mean)
        val stdDev = sqrt(variance)

        var laplacianSum = 0.0
        var laplacianCount = 0
        for (y in roi.top + 1 until roi.bottom - 1) {
            for (x in roi.left + 1 until roi.right - 1) {
                val laplacian = 4 * page.pixelAt(x, y) -
                    page.pixelAt(x - 1, y) -
                    page.pixelAt(x + 1, y) -
                    page.pixelAt(x, y - 1) -
                    page.pixelAt(x, y + 1)
                laplacianSum += abs(laplacian)
                laplacianCount++
            }
        }
        return CanonicalFrameInspection(
            meanGray = mean,
            stdDevGray = stdDev,
            sharpnessLaplacianGray = if (laplacianCount > 0) laplacianSum / laplacianCount else 0.0,
            foregroundFraction = foregroundPixels.toDouble() / count,
            sampledPixels = count,
        )
    }

    fun frameChangedFraction(
        previous: CanonicalGrayPage,
        current: CanonicalGrayPage,
        config: LiveFrameInspectionConfig,
    ): Double {
        val roi = computeRoi(config)
        var changed = 0
        var total = 0
        var y = roi.top
        while (y < roi.bottom) {
            var x = roi.left
            while (x < roi.right) {
                if (abs(current.pixelAt(x, y) - previous.pixelAt(x, y)) >= config.motionPixelDeltaGray) {
                    changed++
                }
                total++
                x += 2
            }
            y += 2
        }
        return if (total == 0) 0.0 else changed.toDouble() / total
    }

    private data class Roi(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    )

    private fun computeRoi(config: LiveFrameInspectionConfig): Roi {
        val minXmm = max(0.0, Grid01.GRID_LEFT_MM - config.roiBorderMm)
        val maxXmm = min(Grid01.SHEET_WIDTH_MM, Grid01.GRID_RIGHT_MM + config.roiBorderMm)
        val minYmm = max(0.0, Grid01.GRID_TOP_MM - config.roiBorderMm)
        val maxYmm = min(Grid01.SHEET_HEIGHT_MM, Grid01.GRID_BOTTOM_MM + config.roiBorderMm)
        return Roi(
            left = floor(minXmm * CanonicalPage.PX_PER_MM).toInt()
                .coerceIn(0, CanonicalPage.WIDTH_PX),
            top = floor(minYmm * CanonicalPage.PX_PER_MM).toInt()
                .coerceIn(0, CanonicalPage.HEIGHT_PX),
            right = ceil(maxXmm * CanonicalPage.PX_PER_MM).toInt()
                .coerceIn(0, CanonicalPage.WIDTH_PX),
            bottom = ceil(maxYmm * CanonicalPage.PX_PER_MM).toInt()
                .coerceIn(0, CanonicalPage.HEIGHT_PX),
        )
    }
}
