package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.ImagePoint
import kotlin.math.max
import kotlin.math.min

data class PenDetectionConfig(
    val greenHueMinDegrees: Float = 70f,
    val greenHueMaxDegrees: Float = 170f,
    val minSaturation: Float = 0.45f,
    val minValue: Float = 0.20f,
    val minComponentSamples: Int = 4,
    val maxComponentFraction: Float = 0.25f,
) {
    init {
        require(greenHueMinDegrees >= 0f && greenHueMaxDegrees <= 360f &&
            greenHueMinDegrees < greenHueMaxDegrees) {
            "HSV hue bounds must satisfy 0 <= min < max <= 360"
        }
        require(minSaturation in 0f..1f) { "minSaturation must be in 0..1" }
        require(minValue in 0f..1f) { "minValue must be in 0..1" }
        require(minComponentSamples >= 1) { "minComponentSamples must be >= 1" }
        require(maxComponentFraction > 0f && maxComponentFraction <= 1f) {
            "maxComponentFraction must be in (0, 1]"
        }
    }
}

enum class GreenBandDetectionState {
    MISSING,
    AMBIGUOUS,
    USABLE,
}

data class GreenBandComponent(
    val areaSamples: Int,
    val imageLocation: ImagePoint,
    val boundingWidthSamples: Int,
    val boundingHeightSamples: Int,
    val meanSaturation: Float,
    val meanValue: Float,
)

data class GreenBandDetection(
    val state: GreenBandDetectionState,
    val reason: String,
    val component: GreenBandComponent? = null,
    val plausibleComponentCount: Int = 0,
    val greenSampleCount: Int = 0,
    val rejectedSmallComponents: Int = 0,
)

/**
 * Target-free saturated-green band detector operating on a bounded downsampled colour frame.
 * The reported location is the centre of the detected band in upright camera pixels; it is
 * not a nib/tip estimate and no target coordinate enters this detector.
 */
class GreenBandDetector(
    private val config: PenDetectionConfig = PenDetectionConfig(),
) {
    fun detect(frame: OwnedColorSampleFrame): GreenBandDetection {
        val columns = frame.sampleColumns
        val rows = frame.sampleRows
        val greenMask = BooleanArray(columns * rows)
        val saturation = FloatArray(columns * rows)
        val value = FloatArray(columns * rows)
        var greenCount = 0
        for (row in 0 until rows) {
            for (column in 0 until columns) {
                val hsv = rgbToHsv(
                    frame.red(column, row),
                    frame.green(column, row),
                    frame.blue(column, row),
                )
                saturation[row * columns + column] = hsv[1]
                value[row * columns + column] = hsv[2]
                val saturatedGreen = hsv[2] >= config.minValue &&
                    hsv[1] >= config.minSaturation &&
                    hsv[0] >= config.greenHueMinDegrees &&
                    hsv[0] <= config.greenHueMaxDegrees
                if (saturatedGreen) {
                    greenMask[row * columns + column] = true
                    greenCount++
                }
            }
        }
        if (greenCount == 0) {
            return GreenBandDetection(
                state = GreenBandDetectionState.MISSING,
                reason = "no saturated green pixels",
            )
        }

        val visited = BooleanArray(columns * rows)
        val maxComponentSamples = max(
            config.minComponentSamples.toFloat(),
            columns.toFloat() * rows.toFloat() * config.maxComponentFraction,
        ).toInt()
        val components = ArrayList<GreenBandComponent>()
        var rejectedSmall = 0
        val stack = IntArray(columns * rows)
        for (startRow in 0 until rows) {
            for (startColumn in 0 until columns) {
                val startIndex = startRow * columns + startColumn
                if (!greenMask[startIndex] || visited[startIndex]) continue
                var stackSize = 0
                stack[stackSize++] = startIndex
                visited[startIndex] = true
                var area = 0
                var sumColumn = 0.0
                var sumRow = 0.0
                var sumSaturation = 0.0
                var sumValue = 0.0
                var minColumn = startColumn
                var maxColumn = startColumn
                var minRow = startRow
                var maxRow = startRow
                while (stackSize > 0) {
                    val index = stack[--stackSize]
                    val row = index / columns
                    val column = index % columns
                    area++
                    sumColumn += column
                    sumRow += row
                    sumSaturation += saturation[index]
                    sumValue += value[index]
                    minColumn = min(minColumn, column)
                    maxColumn = max(maxColumn, column)
                    minRow = min(minRow, row)
                    maxRow = max(maxRow, row)
                    for (dRow in -1..1) {
                        val nextRow = row + dRow
                        if (nextRow !in 0 until rows) continue
                        for (dColumn in -1..1) {
                            if (dRow == 0 && dColumn == 0) continue
                            val nextColumn = column + dColumn
                            if (nextColumn !in 0 until columns) continue
                            val nextIndex = nextRow * columns + nextColumn
                            if (greenMask[nextIndex] && !visited[nextIndex]) {
                                visited[nextIndex] = true
                                stack[stackSize++] = nextIndex
                            }
                        }
                    }
                }
                if (area < config.minComponentSamples) {
                    rejectedSmall++
                    continue
                }
                if (area > maxComponentSamples) {
                    continue
                }
                val centroidColumn = sumColumn / area
                val centroidRow = sumRow / area
                components.add(
                    GreenBandComponent(
                        areaSamples = area,
                        imageLocation = frame.sampleToUpright(centroidColumn, centroidRow),
                        boundingWidthSamples = maxColumn - minColumn + 1,
                        boundingHeightSamples = maxRow - minRow + 1,
                        meanSaturation = (sumSaturation / area).toFloat(),
                        meanValue = (sumValue / area).toFloat(),
                    ),
                )
            }
        }
        return when (components.size) {
            0 -> GreenBandDetection(
                state = GreenBandDetectionState.MISSING,
                reason = if (rejectedSmall > 0) {
                    "green pixels below minimum band size"
                } else {
                    "no plausible green band component"
                },
                greenSampleCount = greenCount,
                rejectedSmallComponents = rejectedSmall,
            )
            1 -> GreenBandDetection(
                state = GreenBandDetectionState.USABLE,
                reason = "single saturated green band",
                component = components.single(),
                plausibleComponentCount = 1,
                greenSampleCount = greenCount,
                rejectedSmallComponents = rejectedSmall,
            )
            else -> GreenBandDetection(
                state = GreenBandDetectionState.AMBIGUOUS,
                reason = "multiple plausible green bands: ${components.size}",
                plausibleComponentCount = components.size,
                greenSampleCount = greenCount,
                rejectedSmallComponents = rejectedSmall,
            )
        }
    }

    private fun rgbToHsv(red: Int, green: Int, blue: Int): FloatArray {
        val r = red / 255f
        val g = green / 255f
        val b = blue / 255f
        val maxChannel = max(r, max(g, b))
        val minChannel = min(r, min(g, b))
        val delta = maxChannel - minChannel
        val hue = if (delta <= 1e-6f) {
            0f
        } else {
            val raw = when (maxChannel) {
                r -> 60f * (((g - b) / delta) % 6f)
                g -> 60f * (((b - r) / delta) + 2f)
                else -> 60f * (((r - g) / delta) + 4f)
            }
            if (raw < 0f) raw + 360f else raw
        }
        val saturation = if (maxChannel <= 1e-6f) 0f else delta / maxChannel
        return floatArrayOf(hue, saturation, maxChannel)
    }
}
