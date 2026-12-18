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

data class PageAlignmentResult(
    val alignedPage: CanonicalGrayPage?,
    val shiftXPx: Int,
    val shiftYPx: Int,
    val correlationX: Double,
    val correlationY: Double,
    val reliable: Boolean,
)

/**
 * Bounded whole-pixel translation reacquisition between independently rectified canonical
 * frames. It only compensates small residual rectification jitter (<= maxAlignmentShiftPx)
 * using high-frequency grid profiles; larger movement or low correlation is reported as
 * unreliable so the caller can suspend scoring and request an explicit reset.
 */
object LivePageRegistration {
    fun align(
        reference: CanonicalGrayPage,
        current: CanonicalGrayPage,
        config: LiveFrameInspectionConfig,
    ): PageAlignmentResult {
        val roi = computeRoi(config)
        val columnReference = DoubleArray(roi.width)
        val columnCurrent = DoubleArray(roi.width)
        for (rx in 0 until roi.width) {
            val x = roi.left + rx
            val leftX = max(0, x - 1)
            val rightX = min(CanonicalPage.WIDTH_PX - 1, x + 1)
            var sumReference = 0.0
            var sumCurrent = 0.0
            for (ry in 0 until roi.height) {
                val y = roi.top + ry
                sumReference += abs(
                    2 * reference.pixelAt(x, y) -
                        reference.pixelAt(leftX, y) -
                        reference.pixelAt(rightX, y),
                )
                sumCurrent += abs(
                    2 * current.pixelAt(x, y) -
                        current.pixelAt(leftX, y) -
                        current.pixelAt(rightX, y),
                )
            }
            columnReference[rx] = sumReference / roi.height
            columnCurrent[rx] = sumCurrent / roi.height
        }

        val rowReference = DoubleArray(roi.height)
        val rowCurrent = DoubleArray(roi.height)
        for (ry in 0 until roi.height) {
            val y = roi.top + ry
            val topY = max(0, y - 1)
            val bottomY = min(CanonicalPage.HEIGHT_PX - 1, y + 1)
            var sumReference = 0.0
            var sumCurrent = 0.0
            for (rx in 0 until roi.width) {
                val x = roi.left + rx
                sumReference += abs(
                    2 * reference.pixelAt(x, y) -
                        reference.pixelAt(x, topY) -
                        reference.pixelAt(x, bottomY),
                )
                sumCurrent += abs(
                    2 * current.pixelAt(x, y) -
                        current.pixelAt(x, topY) -
                        current.pixelAt(x, bottomY),
                )
            }
            rowReference[ry] = sumReference / roi.width
            rowCurrent[ry] = sumCurrent / roi.width
        }

        val bestX = findBestShift(columnReference, columnCurrent, config.maxAlignmentShiftPx)
        val bestY = findBestShift(rowReference, rowCurrent, config.maxAlignmentShiftPx)
        val reliable = bestX.correlation >= config.minAlignmentCorrelation &&
            bestY.correlation >= config.minAlignmentCorrelation
        if (!reliable) {
            return PageAlignmentResult(
                alignedPage = null,
                shiftXPx = bestX.shiftPx,
                shiftYPx = bestY.shiftPx,
                correlationX = bestX.correlation,
                correlationY = bestY.correlation,
                reliable = false,
            )
        }
        if (bestX.shiftPx == 0 && bestY.shiftPx == 0) {
            return PageAlignmentResult(
                alignedPage = current,
                shiftXPx = 0,
                shiftYPx = 0,
                correlationX = bestX.correlation,
                correlationY = bestY.correlation,
                reliable = true,
            )
        }

        val source = current.pixels
        val output = ByteArray(CanonicalPage.WIDTH_PX * CanonicalPage.HEIGHT_PX)
        for (y in 0 until CanonicalPage.HEIGHT_PX) {
            val sourceY = y + bestY.shiftPx
            for (x in 0 until CanonicalPage.WIDTH_PX) {
                val sourceX = x + bestX.shiftPx
                val value = if (sourceX in 0 until CanonicalPage.WIDTH_PX &&
                    sourceY in 0 until CanonicalPage.HEIGHT_PX
                ) {
                    source[sourceY * CanonicalPage.WIDTH_PX + sourceX]
                } else {
                    0xFF.toByte()
                }
                output[y * CanonicalPage.WIDTH_PX + x] = value
            }
        }
        return PageAlignmentResult(
            alignedPage = CanonicalGrayPage(output),
            shiftXPx = bestX.shiftPx,
            shiftYPx = bestY.shiftPx,
            correlationX = bestX.correlation,
            correlationY = bestY.correlation,
            reliable = true,
        )
    }

    private data class ShiftScore(val shiftPx: Int, val correlation: Double)

    private data class Roi(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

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

    private fun findBestShift(
        referenceProfile: DoubleArray,
        currentProfile: DoubleArray,
        maxShift: Int,
    ): ShiftScore {
        var bestShift = 0
        var bestCorrelation = -2.0
        val minOverlap = max(16, min(referenceProfile.size, currentProfile.size) / 2)
        for (shift in -maxShift..maxShift) {
            val start = max(0, -shift)
            val end = min(referenceProfile.size, currentProfile.size - shift)
            val overlap = end - start
            if (overlap < minOverlap) continue

            var meanA = 0.0
            var meanB = 0.0
            for (i in start until end) {
                meanA += referenceProfile[i]
                meanB += currentProfile[i + shift]
            }
            meanA /= overlap
            meanB /= overlap

            var varA = 0.0
            var varB = 0.0
            var covariance = 0.0
            for (i in start until end) {
                val da = referenceProfile[i] - meanA
                val db = currentProfile[i + shift] - meanB
                varA += da * da
                varB += db * db
                covariance += da * db
            }
            val denominator = sqrt(varA * varB)
            val correlation = if (denominator <= 1e-12) 0.0 else covariance / denominator
            if (correlation > bestCorrelation) {
                bestCorrelation = correlation
                bestShift = shift
            }
        }
        return ShiftScore(bestShift, if (bestCorrelation <= -2.0) 0.0 else bestCorrelation)
    }
}
