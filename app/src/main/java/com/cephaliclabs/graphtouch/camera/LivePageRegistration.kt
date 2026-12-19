package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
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
    private const val PROFILE_SAMPLE_STEP = 2

    fun align(
        reference: CanonicalGrayPage,
        current: CanonicalGrayPage,
        config: LiveFrameInspectionConfig,
    ): PageAlignmentResult {
        val roi = computeRoi(config)
        val width = CanonicalPage.WIDTH_PX
        val height = CanonicalPage.HEIGHT_PX
        val referencePixels = reference.pixels
        val currentPixels = current.pixels
        val columnReference = DoubleArray(roi.width)
        val columnCurrent = DoubleArray(roi.width)
        for (rx in 0 until roi.width) {
            val x = roi.left + rx
            val leftX = max(0, x - 1)
            val rightX = min(width - 1, x + 1)
            var sumReference = 0
            var sumCurrent = 0
            var y = roi.top
            while (y < roi.bottom) {
                val rowOffset = y * width
                val refCenter = referencePixels[rowOffset + x].toInt() and 0xFF
                val refLeft = referencePixels[rowOffset + leftX].toInt() and 0xFF
                val refRight = referencePixels[rowOffset + rightX].toInt() and 0xFF
                val refResponse = refLeft + refRight - 2 * refCenter
                if (refResponse > 0) sumReference += refResponse
                val curCenter = currentPixels[rowOffset + x].toInt() and 0xFF
                val curLeft = currentPixels[rowOffset + leftX].toInt() and 0xFF
                val curRight = currentPixels[rowOffset + rightX].toInt() and 0xFF
                val curResponse = curLeft + curRight - 2 * curCenter
                if (curResponse > 0) sumCurrent += curResponse
                y += PROFILE_SAMPLE_STEP
            }
            val samples = ((roi.height + PROFILE_SAMPLE_STEP - 1) / PROFILE_SAMPLE_STEP)
            columnReference[rx] = sumReference.toDouble() / (2.0 * samples)
            columnCurrent[rx] = sumCurrent.toDouble() / (2.0 * samples)
        }

        val rowReference = DoubleArray(roi.height)
        val rowCurrent = DoubleArray(roi.height)
        for (ry in 0 until roi.height) {
            val y = roi.top + ry
            val topY = max(0, y - 1)
            val bottomY = min(height - 1, y + 1)
            val rowOffset = y * width
            val topOffset = topY * width
            val bottomOffset = bottomY * width
            var sumReference = 0
            var sumCurrent = 0
            var x = roi.left
            while (x < roi.right) {
                val refCenter = referencePixels[rowOffset + x].toInt() and 0xFF
                val refTop = referencePixels[topOffset + x].toInt() and 0xFF
                val refBottom = referencePixels[bottomOffset + x].toInt() and 0xFF
                val refResponse = refTop + refBottom - 2 * refCenter
                if (refResponse > 0) sumReference += refResponse
                val curCenter = currentPixels[rowOffset + x].toInt() and 0xFF
                val curTop = currentPixels[topOffset + x].toInt() and 0xFF
                val curBottom = currentPixels[bottomOffset + x].toInt() and 0xFF
                val curResponse = curTop + curBottom - 2 * curCenter
                if (curResponse > 0) sumCurrent += curResponse
                x += PROFILE_SAMPLE_STEP
            }
            val samples = ((roi.width + PROFILE_SAMPLE_STEP - 1) / PROFILE_SAMPLE_STEP)
            rowReference[ry] = sumReference.toDouble() / (2.0 * samples)
            rowCurrent[ry] = sumCurrent.toDouble() / (2.0 * samples)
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
        val width = CanonicalPage.WIDTH_PX
        val height = CanonicalPage.HEIGHT_PX
        val source = current.pixels
        val output = ByteArray(width * height) { 0xFF.toByte() }
        val destinationXStart = max(0, -shiftX)
        val destinationXEnd = min(width, width - shiftX)
        if (destinationXStart >= destinationXEnd) return output
        val copyCount = destinationXEnd - destinationXStart
        val sourceXStart = destinationXStart + shiftX
        for (y in 0 until height) {
            val sourceY = y + shiftY
            if (sourceY !in 0 until height) continue
            System.arraycopy(
                source,
                sourceY * width + sourceXStart,
                output,
                y * width + destinationXStart,
                copyCount,
            )
        }
        return output
    }

    private fun shiftBilinear(
        current: CanonicalGrayPage,
        shiftX: Double,
        shiftY: Double,
    ): ByteArray {
        val width = CanonicalPage.WIDTH_PX
        val height = CanonicalPage.HEIGHT_PX
        val source = current.pixels
        val output = ByteArray(width * height) { 0xFF.toByte() }
        val baseX = floor(shiftX).toInt()
        val baseY = floor(shiftY).toInt()
        val fractionX = shiftX - baseX
        val fractionY = shiftY - baseY
        val inverseX = 1.0 - fractionX
        val inverseY = 1.0 - fractionY

        val xStart = max(0, -baseX)
        val xEnd = min(width, width - 1 - baseX)
        val yStart = max(0, -baseY)
        val yEnd = min(height, height - 1 - baseY)
        for (y in yStart until yEnd) {
            val topRow = (y + baseY) * width
            val bottomRow = topRow + width
            val outputRow = y * width
            for (x in xStart until xEnd) {
                val sourceX = x + baseX
                val top = (source[topRow + sourceX].toInt() and 0xFF) * inverseX +
                    (source[topRow + sourceX + 1].toInt() and 0xFF) * fractionX
                val bottom = (source[bottomRow + sourceX].toInt() and 0xFF) * inverseX +
                    (source[bottomRow + sourceX + 1].toInt() and 0xFF) * fractionX
                val value = top * inverseY + bottom * fractionY
                output[outputRow + x] = value.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        // Handle the thin outside border with white background.
        for (y in 0 until height) {
            val outputRow = y * width
            for (x in 0 until xStart) {
                if (x < width) output[outputRow + x] = 0xFF.toByte()
            }
            for (x in xEnd until width) {
                output[outputRow + x] = 0xFF.toByte()
            }
            if (y < yStart || y >= yEnd) {
                for (x in xStart until xEnd) {
                    output[outputRow + x] = 0xFF.toByte()
                }
            }
        }
        return output
    }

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
        val workspace = DoubleArray(max(referenceProfile.size, currentProfile.size))
        var bestShift = 0
        var bestCorrelation = -2.0
        for (shift in -maxShift..maxShift) {
            val correlation = profileCorrelation(
                referenceProfile,
                currentProfile,
                shift.toDouble(),
                minOverlap,
                workspace,
            )
            if (correlation != null && correlation > bestCorrelation) {
                bestCorrelation = correlation
                bestShift = shift
            }
        }
        if (bestCorrelation <= -2.0) return ShiftScore(0, 0.0, 0.0)

        var subpixelShift = bestShift.toDouble()
        var subpixelCorrelation = bestCorrelation
        val step = 0.1
        var steps = -20
        while (steps <= 20) {
            val candidate = bestShift + steps * step
            if (abs(candidate) <= maxShift + 0.5 && candidate != bestShift.toDouble()) {
                val correlation = profileCorrelation(
                    referenceProfile,
                    currentProfile,
                    candidate,
                    minOverlap,
                    workspace,
                )
                if (correlation != null && correlation > subpixelCorrelation) {
                    subpixelCorrelation = correlation
                    subpixelShift = candidate
                }
            }
            steps++
        }
        val refineCenter = subpixelShift
        steps = -4
        while (steps <= 4) {
            val candidate = refineCenter + steps * 0.02
            if (abs(candidate) <= maxShift + 0.5) {
                val correlation = profileCorrelation(
                    referenceProfile,
                    currentProfile,
                    candidate,
                    minOverlap,
                    workspace,
                )
                if (correlation != null && correlation > subpixelCorrelation) {
                    subpixelCorrelation = correlation
                    subpixelShift = candidate
                }
            }
            steps++
        }
        val nearestInteger = round(subpixelShift)
        if (abs(subpixelShift - nearestInteger) < 0.06) {
            subpixelShift = nearestInteger
        }
        return ShiftScore(bestShift, bestCorrelation, subpixelShift)
    }

    private fun profileCorrelation(
        referenceProfile: DoubleArray,
        currentProfile: DoubleArray,
        shift: Double,
        minOverlap: Int,
        interpolated: DoubleArray,
    ): Double? {
        val start = max(0, ceil(-shift).toInt())
        val end = min(referenceProfile.size, floor(currentProfile.size - shift).toInt())
        val overlap = end - start
        if (overlap < minOverlap) return null

        var meanA = 0.0
        var meanB = 0.0
        val baseIndex = floor(shift).toInt()
        val fraction = shift - baseIndex
        val inverseFraction = 1.0 - fraction
        for (i in start until end) {
            val currentIndex = i + baseIndex
            val left = currentProfile[currentIndex.coerceIn(0, currentProfile.size - 1)]
            val right = currentProfile[(currentIndex + 1).coerceIn(0, currentProfile.size - 1)]
            val value = left * inverseFraction + right * fraction
            interpolated[i - start] = value
            meanA += referenceProfile[i]
            meanB += value
        }
        meanA /= overlap
        meanB /= overlap

        var varA = 0.0
        var varB = 0.0
        var covariance = 0.0
        var offset = 0
        for (i in start until end) {
            val da = referenceProfile[i] - meanA
            val db = interpolated[offset++] - meanB
            varA += da * da
            varB += db * db
            covariance += da * db
        }
        val denominator = sqrt(varA * varB)
        return if (denominator <= 1e-12) 0.0 else covariance / denominator
    }
}
