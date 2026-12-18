package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PageAlignmentResult(
    val alignedPage: CanonicalGrayPage?,
    val shiftXPx: Int,
    val shiftYPx: Int,
    val correlationX: Double,
    val correlationY: Double,
    val reliable: Boolean,
    val subpixelShiftXPx: Double = shiftXPx.toDouble(),
    val subpixelShiftYPx: Double = shiftYPx.toDouble(),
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
                sumReference += darkLineResponse(
                    reference.pixelAt(x, y),
                    reference.pixelAt(leftX, y),
                    reference.pixelAt(rightX, y),
                )
                sumCurrent += darkLineResponse(
                    current.pixelAt(x, y),
                    current.pixelAt(leftX, y),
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
                sumReference += darkLineResponse(
                    reference.pixelAt(x, y),
                    reference.pixelAt(x, topY),
                    reference.pixelAt(x, bottomY),
                )
                sumCurrent += darkLineResponse(
                    current.pixelAt(x, y),
                    current.pixelAt(x, topY),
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
                subpixelShiftXPx = bestX.subpixelShift,
                subpixelShiftYPx = bestY.subpixelShift,
            )
        }
        if (abs(bestX.subpixelShift) < 0.001 && abs(bestY.subpixelShift) < 0.001) {
            return PageAlignmentResult(
                alignedPage = current,
                shiftXPx = 0,
                shiftYPx = 0,
                correlationX = bestX.correlation,
                correlationY = bestY.correlation,
                reliable = true,
                subpixelShiftXPx = 0.0,
                subpixelShiftYPx = 0.0,
            )
        }

        val alignedPixels = if (
            abs(bestX.subpixelShift - bestX.shiftPx) < 0.001 &&
            abs(bestY.subpixelShift - bestY.shiftPx) < 0.001
        ) {
            shiftWholePixels(current, bestX.shiftPx, bestY.shiftPx)
        } else {
            shiftBilinear(current, bestX.subpixelShift, bestY.subpixelShift)
        }
        return PageAlignmentResult(
            alignedPage = CanonicalGrayPage(alignedPixels),
            shiftXPx = bestX.shiftPx,
            shiftYPx = bestY.shiftPx,
            correlationX = bestX.correlation,
            correlationY = bestY.correlation,
            reliable = true,
            subpixelShiftXPx = bestX.subpixelShift,
            subpixelShiftYPx = bestY.subpixelShift,
        )
    }

    private fun shiftWholePixels(
        current: CanonicalGrayPage,
        shiftX: Int,
        shiftY: Int,
    ): ByteArray {
        val source = current.pixels
        val output = ByteArray(CanonicalPage.WIDTH_PX * CanonicalPage.HEIGHT_PX)
        for (y in 0 until CanonicalPage.HEIGHT_PX) {
            val sourceY = y + shiftY
            for (x in 0 until CanonicalPage.WIDTH_PX) {
                val sourceX = x + shiftX
                output[y * CanonicalPage.WIDTH_PX + x] = if (
                    sourceX in 0 until CanonicalPage.WIDTH_PX &&
                    sourceY in 0 until CanonicalPage.HEIGHT_PX
                ) {
                    source[sourceY * CanonicalPage.WIDTH_PX + sourceX]
                } else {
                    0xFF.toByte()
                }
            }
        }
        return output
    }

    private fun shiftBilinear(
        current: CanonicalGrayPage,
        shiftX: Double,
        shiftY: Double,
    ): ByteArray {
        val source = current.pixels
        val output = ByteArray(CanonicalPage.WIDTH_PX * CanonicalPage.HEIGHT_PX)
        fun sample(x: Int, y: Int): Int =
            if (x in 0 until CanonicalPage.WIDTH_PX && y in 0 until CanonicalPage.HEIGHT_PX) {
                source[y * CanonicalPage.WIDTH_PX + x].toInt() and 0xFF
            } else {
                255
            }
        for (y in 0 until CanonicalPage.HEIGHT_PX) {
            val sy = y + shiftY
            val y0 = floor(sy).toInt()
            val fy = sy - y0
            for (x in 0 until CanonicalPage.WIDTH_PX) {
                val sx = x + shiftX
                val x0 = floor(sx).toInt()
                val fx = sx - x0
                val top = sample(x0, y0) * (1.0 - fx) + sample(x0 + 1, y0) * fx
                val bottom = sample(x0, y0 + 1) * (1.0 - fx) + sample(x0 + 1, y0 + 1) * fx
                val value = top * (1.0 - fy) + bottom * fy
                output[y * CanonicalPage.WIDTH_PX + x] =
                    value.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return output
    }

    /** Positive-only dark-line curvature response, ignoring broad illumination gradients. */
    private fun darkLineResponse(center: Int, firstNeighbour: Int, secondNeighbour: Int): Double =
        max(0.0, (firstNeighbour + secondNeighbour) / 2.0 - center)

    private data class ShiftScore(
        val shiftPx: Int,
        val correlation: Double,
        val subpixelShift: Double,
    )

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
        val minOverlap = max(16, min(referenceProfile.size, currentProfile.size) / 2)
        var bestShift = 0
        var bestCorrelation = -2.0
        for (shift in -maxShift..maxShift) {
            val correlation = profileCorrelation(
                referenceProfile,
                currentProfile,
                shift.toDouble(),
                minOverlap,
            )
            if (correlation != null && correlation > bestCorrelation) {
                bestCorrelation = correlation
                bestShift = shift
            }
        }
        if (bestCorrelation <= -2.0) return ShiftScore(0, 0.0, 0.0)

        var subpixelShift = bestShift.toDouble()
        var subpixelCorrelation = bestCorrelation
        val step = 0.05
        var steps = -20
        while (steps <= 20) {
            val candidate = bestShift + steps * step
            if (abs(candidate) <= maxShift + 0.5) {
                val correlation = profileCorrelation(
                    referenceProfile,
                    currentProfile,
                    candidate,
                    minOverlap,
                )
                if (correlation != null && correlation > subpixelCorrelation) {
                    subpixelCorrelation = correlation
                    subpixelShift = candidate
                }
            }
            steps++
        }
        return ShiftScore(bestShift, bestCorrelation, subpixelShift)
    }

    private fun profileCorrelation(
        referenceProfile: DoubleArray,
        currentProfile: DoubleArray,
        shift: Double,
        minOverlap: Int,
    ): Double? {
        val start = max(0, ceil(-shift).toInt())
        val end = min(referenceProfile.size, floor(currentProfile.size - shift).toInt())
        val overlap = end - start
        if (overlap < minOverlap) return null

        var meanA = 0.0
        var meanB = 0.0
        val interpolated = DoubleArray(overlap)
        val baseIndex = floor(shift).toInt()
        val fraction = shift - baseIndex
        for (i in start until end) {
            val currentIndex = i + baseIndex
            val left = currentProfile[currentIndex.coerceIn(0, currentProfile.size - 1)]
            val right = currentProfile[(currentIndex + 1).coerceIn(0, currentProfile.size - 1)]
            val value = left * (1.0 - fraction) + right * fraction
            interpolated[i - start] = value
            meanA += referenceProfile[i]
            meanB += value
        }
        meanA /= overlap
        meanB /= overlap

        var varA = 0.0
        var varB = 0.0
        var covariance = 0.0
        for (i in start until end) {
            val da = referenceProfile[i] - meanA
            val db = interpolated[i - start] - meanB
            varA += da * da
            varB += db * db
            covariance += da * db
        }
        val denominator = sqrt(varA * varB)
        return if (denominator <= 1e-12) 0.0 else covariance / denominator
    }
}
