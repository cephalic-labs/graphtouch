package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.PageMm
import java.util.Random
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Stateless Phase 04 ink detector operating only on a clear rectified baseline canonical
 * page and a later clear canonical page. It receives no target coordinate, pen position,
 * hand position, or test sequence; ground truth is strictly newly visible ink.
 *
 * Pipeline:
 * 1. canonical-page quality checks (contrast, exposure, sharpness);
 * 2. grid-profile registration check (reject shifted/misregistered frames);
 * 3. robust linear illumination normalization of later -> baseline;
 * 4. signed newly-darkened pixel mask using `max(0, baseline - normalizedLater)`;
 * 5. morphological closing to keep dots continuous across printed grid lines;
 * 6. connected-component filtering by physical size, darkness, and dot-like shape;
 * 7. continuous centroid -> page mm -> Grid01 classification (never clamped/snapped).
 */
object InkDetector {
    private const val PI = 3.14159265358979323846
    private const val REGISTRATION_SAMPLE_STEP = 2

    fun detectNewInk(
        baseline: CanonicalGrayPage,
        later: CanonicalGrayPage,
        config: InkDetectionConfig = InkDetectionConfig(),
    ): InkDetectionResult {
        val roi = computeRoi(config)
        val baselineQuality = measureQuality(baseline, roi)
        val laterQuality = measureQuality(later, roi)
        val baseDiagnostics = InkDiagnostics(
            roiLeftPx = roi.left,
            roiTopPx = roi.top,
            roiRightPx = roi.right,
            roiBottomPx = roi.bottom,
            baselineQuality = baselineQuality,
            laterQuality = laterQuality,
        )

        qualityFailure(baselineQuality, "baseline", config)?.let { failure ->
            return InkDetectionResult.Unreadable(failure.first, failure.second, baseDiagnostics)
        }
        qualityFailure(laterQuality, "later", config)?.let { failure ->
            return InkDetectionResult.Unreadable(failure.first, failure.second, baseDiagnostics)
        }

        val registration = measureRegistration(baseline, later, roi, config)
        val registeredDiagnostics = baseDiagnostics.copy(registration = registration)
        if (abs(registration.shiftXPx) > config.maxAllowedRegistrationShiftPx ||
            abs(registration.shiftYPx) > config.maxAllowedRegistrationShiftPx
        ) {
            return InkDetectionResult.Unreadable(
                reason = UnreadableReason.MISREGISTERED_FRAME,
                detail = "Estimated shift=(${registration.shiftXPx}, ${registration.shiftYPx}) px " +
                    "exceeds allowed ${config.maxAllowedRegistrationShiftPx} px",
                diagnostics = registeredDiagnostics,
            )
        }
        if (!registration.correlationX.isFinite() ||
            !registration.correlationY.isFinite() ||
            registration.correlationX < config.minRegistrationCorrelation ||
            registration.correlationY < config.minRegistrationCorrelation
        ) {
            return InkDetectionResult.Unreadable(
                reason = UnreadableReason.REGISTRATION_FAILED,
                detail = "Grid-profile correlation=(${registration.correlationX}, " +
                    "${registration.correlationY}) below ${config.minRegistrationCorrelation}",
                diagnostics = registeredDiagnostics,
            )
        }

        val illumination = fitIllumination(baseline, later, roi, config)
            ?: return InkDetectionResult.Unreadable(
                reason = UnreadableReason.ILLUMINATION_MISMATCH,
                detail = "Could not fit finite illumination normalization in allowed gain range",
                diagnostics = registeredDiagnostics,
            )
        val illumDiagnostics = registeredDiagnostics.copy(illumination = illumination)

        val roiWidth = roi.width
        val roiHeight = roi.height
        val totalPixels = roiWidth * roiHeight
        val rawMask = BooleanArray(totalPixels)
        val pageWidth = CanonicalPage.WIDTH_PX
        val basePixels = baseline.pixels
        val laterPixels = later.pixels
        val gain = illumination.gain
        val offset = illumination.offset
        val darkeningThreshold = config.darkeningThresholdGray
        val maxInkGray = config.maxInkPixelNormalizedGray
        var changedPixelCount = 0
        var maskIndex = 0
        for (ry in 0 until roiHeight) {
            val rowOffset = (roi.top + ry) * pageWidth + roi.left
            for (rx in 0 until roiWidth) {
                val baselineValue = (basePixels[rowOffset + rx].toInt() and 0xFF).toDouble()
                val laterValue = (laterPixels[rowOffset + rx].toInt() and 0xFF).toDouble()
                val normalizedLater = gain * laterValue + offset
                // Signed, saturating subtraction in the newly-darkened direction only.
                if (baselineValue - normalizedLater >= darkeningThreshold &&
                    normalizedLater <= maxInkGray
                ) {
                    rawMask[maskIndex] = true
                    changedPixelCount++
                }
                maskIndex++
            }
        }
        if (changedPixelCount == 0) {
            val diagnostics = illumDiagnostics.copy(
                changedPixelCount = 0,
                rawComponentCount = 0,
                candidates = emptyList(),
                rejectedRegions = emptyList(),
            )
            return InkDetectionResult.NoNewInk(diagnostics)
        }
        val closedMask = binaryClosing(rawMask, roiWidth, roiHeight, config.closingRadiusPx)
        val components = findComponents(
            mask = closedMask,
            roi = roi,
            baseline = baseline,
            later = later,
            illumination = illumination,
        )

        val candidates = ArrayList<InkCandidate>()
        val rejected = ArrayList<RejectedRegion>()
        var firstBroadDetail: String? = null
        for (component in components) {
            val areaMm2 = component.areaPx / (CanonicalPage.PX_PER_MM * CanonicalPage.PX_PER_MM)
            val widthPx = component.maxX - component.minX + 1
            val heightPx = component.maxY - component.minY + 1
            val widthMm = widthPx / CanonicalPage.PX_PER_MM
            val heightMm = heightPx / CanonicalPage.PX_PER_MM
            val centroidRaster = RasterPoint(
                x = roi.left + component.sumX / component.areaPx,
                y = roi.top + component.sumY / component.areaPx,
            )
            val pageMm = CanonicalPage.rasterToPageMm(centroidRaster)

            if (areaMm2 > config.maxComponentAreaMm2 ||
                widthMm > config.maxDotBoundingExtentMm ||
                heightMm > config.maxDotBoundingExtentMm
            ) {
                val detail = "Changed region area=${"%.2f".format(areaMm2)} mm^2 " +
                    "extent=${"%.2f".format(widthMm)}x${"%.2f".format(heightMm)} mm " +
                    "exceeds dot limits (maxArea=${config.maxComponentAreaMm2} mm^2, " +
                    "maxExtent=${config.maxDotBoundingExtentMm} mm)"
                rejected.add(
                    RejectedRegion(
                        reason = "broad_change",
                        areaMm2 = areaMm2,
                        centroidPageMm = pageMm,
                        detail = detail,
                    ),
                )
                if (firstBroadDetail == null) firstBroadDetail = detail
                continue
            }

            // Ignore small noise components below dot-size floor.
            if (areaMm2 < config.minComponentAreaMm2) continue

            val equivalentDiameterMm =
                2.0 * sqrt(component.areaPx.toDouble() / PI) / CanonicalPage.PX_PER_MM
            val aspectRatio = max(widthMm, heightMm) / min(widthMm, heightMm)
            val fillRatio = component.areaPx.toDouble() / (widthPx * heightPx).toDouble()
            val meanDarkening = component.sumDarkening / component.areaPx
            val meanNormalizedLater = component.sumNormalizedLater / component.areaPx

            val shapeProblems = ArrayList<String>()
            if (widthMm < config.minDotBoundingExtentMm ||
                heightMm < config.minDotBoundingExtentMm
            ) {
                shapeProblems.add(
                    "extent ${"%.2f".format(widthMm)}x${"%.2f".format(heightMm)} mm below " +
                        config.minDotBoundingExtentMm,
                )
            }
            if (aspectRatio > config.maxDotAspectRatio) {
                shapeProblems.add("aspect ${"%.2f".format(aspectRatio)} > ${config.maxDotAspectRatio}")
            }
            if (fillRatio < config.minDotFillRatio) {
                shapeProblems.add("fill ${"%.2f".format(fillRatio)} < ${config.minDotFillRatio}")
            }
            if (meanDarkening < config.minMeanDarkeningGray) {
                shapeProblems.add(
                    "mean darkening ${"%.1f".format(meanDarkening)} < " +
                        config.minMeanDarkeningGray,
                )
            }
            if (meanNormalizedLater > config.maxMeanNormalizedLaterGray) {
                shapeProblems.add(
                    "mean normalized later ${"%.1f".format(meanNormalizedLater)} > " +
                        config.maxMeanNormalizedLaterGray,
                )
            }

            if (shapeProblems.isNotEmpty()) {
                rejected.add(
                    RejectedRegion(
                        reason = "non_dot_shape",
                        areaMm2 = areaMm2,
                        centroidPageMm = pageMm,
                        detail = shapeProblems.joinToString("; "),
                    ),
                )
                continue
            }

            val graphPoint = pageMm.toGraphPoint()
            candidates.add(
                InkCandidate(
                    positionMm = pageMm,
                    graphPoint = graphPoint,
                    classification = Grid01.classify(pageMm),
                    centroidRaster = centroidRaster,
                    areaPx = component.areaPx,
                    areaMm2 = areaMm2,
                    equivalentDiameterMm = equivalentDiameterMm,
                    boundingWidthMm = widthMm,
                    boundingHeightMm = heightMm,
                    aspectRatio = aspectRatio,
                    fillRatio = fillRatio,
                    meanDarkeningGray = meanDarkening,
                    meanNormalizedLaterGray = meanNormalizedLater,
                ),
            )
        }

        val diagnostics = illumDiagnostics.copy(
            changedPixelCount = changedPixelCount,
            rawComponentCount = components.size,
            candidates = candidates.toList(),
            rejectedRegions = rejected.toList(),
        )

        return when {
            firstBroadDetail != null -> InkDetectionResult.Unreadable(
                reason = UnreadableReason.BROAD_CHANGE,
                detail = firstBroadDetail,
                diagnostics = diagnostics,
            )
            candidates.size > 1 -> InkDetectionResult.Ambiguous(
                candidates = candidates.toList(),
                diagnostics = diagnostics,
            )
            rejected.isNotEmpty() -> {
                val prefix = if (candidates.size == 1) {
                    "A dot candidate is present but another changed region was rejected; "
                } else {
                    ""
                }
                InkDetectionResult.Unreadable(
                    reason = UnreadableReason.REJECTED_CHANGE_SHAPE,
                    detail = prefix + rejected.joinToString("; ") { it.detail },
                    diagnostics = diagnostics,
                )
            }
            candidates.size == 1 -> InkDetectionResult.OneDot(
                positionMm = candidates[0].positionMm,
                diagnostics = diagnostics,
            )
            else -> InkDetectionResult.NoNewInk(diagnostics)
        }
    }

    private data class Roi(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
    }

    private data class ComponentStats(
        val areaPx: Int,
        val sumX: Double,
        val sumY: Double,
        val minX: Int,
        val maxX: Int,
        val minY: Int,
        val maxY: Int,
        val sumDarkening: Double,
        val sumNormalizedLater: Double,
    )

    private data class ShiftScore(
        val shiftPx: Int,
        val correlation: Double,
    )

    private fun computeRoi(config: InkDetectionConfig): Roi {
        val minXmm = max(0.0, Grid01.GRID_LEFT_MM - config.roiBorderMm)
        val maxXmm = min(Grid01.SHEET_WIDTH_MM, Grid01.GRID_RIGHT_MM + config.roiBorderMm)
        val minYmm = max(0.0, Grid01.GRID_TOP_MM - config.roiBorderMm)
        val maxYmm = min(Grid01.SHEET_HEIGHT_MM, Grid01.GRID_BOTTOM_MM + config.roiBorderMm)
        val left = floor(minXmm * CanonicalPage.PX_PER_MM).toInt()
            .coerceIn(0, CanonicalPage.WIDTH_PX)
        val right = ceil(maxXmm * CanonicalPage.PX_PER_MM).toInt()
            .coerceIn(0, CanonicalPage.WIDTH_PX)
        val top = floor(minYmm * CanonicalPage.PX_PER_MM).toInt()
            .coerceIn(0, CanonicalPage.HEIGHT_PX)
        val bottom = ceil(maxYmm * CanonicalPage.PX_PER_MM).toInt()
            .coerceIn(0, CanonicalPage.HEIGHT_PX)
        check(right > left && bottom > top) { "Empty ink detection ROI" }
        return Roi(left, top, right, bottom)
    }

    private fun measureQuality(page: CanonicalGrayPage, roi: Roi): ImageQualityMetrics {
        val width = CanonicalPage.WIDTH_PX
        val pixels = page.pixels
        var count = 0
        var sum = 0L
        var sumSquares = 0L
        for (y in roi.top until roi.bottom) {
            val rowOffset = y * width
            for (x in roi.left until roi.right) {
                val value = pixels[rowOffset + x].toInt() and 0xFF
                sum += value
                sumSquares += value * value
                count++
            }
        }
        val mean = sum.toDouble() / count
        val variance = max(0.0, sumSquares.toDouble() / count - mean * mean)
        val stdDev = sqrt(variance)

        var laplacianSum = 0L
        var laplacianCount = 0
        for (y in roi.top + 1 until roi.bottom - 1) {
            val rowOffset = y * width
            val previousRow = rowOffset - width
            val nextRow = rowOffset + width
            for (x in roi.left + 1 until roi.right - 1) {
                val centre = pixels[rowOffset + x].toInt() and 0xFF
                val laplacian = 4 * centre -
                    (pixels[rowOffset + x - 1].toInt() and 0xFF) -
                    (pixels[rowOffset + x + 1].toInt() and 0xFF) -
                    (pixels[previousRow + x].toInt() and 0xFF) -
                    (pixels[nextRow + x].toInt() and 0xFF)
                laplacianSum += abs(laplacian)
                laplacianCount++
            }
        }
        val sharpness = if (laplacianCount > 0) {
            laplacianSum.toDouble() / laplacianCount
        } else {
            0.0
        }
        return ImageQualityMetrics(
            meanGray = mean,
            stdDevGray = stdDev,
            sharpnessLaplacianGray = sharpness,
            sampledPixels = count,
        )
    }

    private fun qualityFailure(
        quality: ImageQualityMetrics,
        label: String,
        config: InkDetectionConfig,
    ): Pair<UnreadableReason, String>? {
        if (quality.meanGray !in config.minMeanGray..config.maxMeanGray) {
            return UnreadableReason.EXPOSURE_OUT_OF_RANGE to
                "$label mean gray ${"%.2f".format(quality.meanGray)} outside " +
                "${config.minMeanGray}..${config.maxMeanGray}"
        }
        if (quality.stdDevGray < config.minContrastStdDevGray) {
            return UnreadableReason.LOW_CONTRAST to
                "$label contrast std ${"%.2f".format(quality.stdDevGray)} below " +
                config.minContrastStdDevGray
        }
        if (quality.sharpnessLaplacianGray < config.minSharpnessLaplacianGray) {
            return UnreadableReason.BLURRY to
                "$label sharpness ${"%.3f".format(quality.sharpnessLaplacianGray)} below " +
                config.minSharpnessLaplacianGray
        }
        return null
    }

    private fun measureRegistration(
        baseline: CanonicalGrayPage,
        later: CanonicalGrayPage,
        roi: Roi,
        config: InkDetectionConfig,
    ): RegistrationCheck {
        // Registration uses high-frequency curvature profiles of thin printed grid lines,
        // not raw mean intensity, so a localized broad shadow does not masquerade as a shift.
        val width = CanonicalPage.WIDTH_PX
        val height = CanonicalPage.HEIGHT_PX
        val basePixels = baseline.pixels
        val laterPixels = later.pixels
        val columnBaseline = DoubleArray(roi.width)
        val columnLater = DoubleArray(roi.width)
        for (rx in 0 until roi.width) {
            val x = roi.left + rx
            val leftX = max(0, x - 1)
            val rightX = min(width - 1, x + 1)
            var sumBase = 0L
            var sumLater = 0L
            var y = roi.top
            while (y < roi.bottom) {
                val rowOffset = y * width
                val baseCenter = basePixels[rowOffset + x].toInt() and 0xFF
                sumBase += abs(
                    2 * baseCenter -
                        (basePixels[rowOffset + leftX].toInt() and 0xFF) -
                        (basePixels[rowOffset + rightX].toInt() and 0xFF),
                )
                val laterCenter = laterPixels[rowOffset + x].toInt() and 0xFF
                sumLater += abs(
                    2 * laterCenter -
                        (laterPixels[rowOffset + leftX].toInt() and 0xFF) -
                        (laterPixels[rowOffset + rightX].toInt() and 0xFF),
                )
                y += REGISTRATION_SAMPLE_STEP
            }
            val samples = (roi.height + REGISTRATION_SAMPLE_STEP - 1) / REGISTRATION_SAMPLE_STEP
            columnBaseline[rx] = sumBase.toDouble() / samples
            columnLater[rx] = sumLater.toDouble() / samples
        }

        val rowBaseline = DoubleArray(roi.height)
        val rowLater = DoubleArray(roi.height)
        for (ry in 0 until roi.height) {
            val y = roi.top + ry
            val topY = max(0, y - 1)
            val bottomY = min(height - 1, y + 1)
            val rowOffset = y * width
            val topOffset = topY * width
            val bottomOffset = bottomY * width
            var sumBase = 0L
            var sumLater = 0L
            var x = roi.left
            while (x < roi.right) {
                val baseCenter = basePixels[rowOffset + x].toInt() and 0xFF
                sumBase += abs(
                    2 * baseCenter -
                        (basePixels[topOffset + x].toInt() and 0xFF) -
                        (basePixels[bottomOffset + x].toInt() and 0xFF),
                )
                val laterCenter = laterPixels[rowOffset + x].toInt() and 0xFF
                sumLater += abs(
                    2 * laterCenter -
                        (laterPixels[topOffset + x].toInt() and 0xFF) -
                        (laterPixels[bottomOffset + x].toInt() and 0xFF),
                )
                x += REGISTRATION_SAMPLE_STEP
            }
            val samples = (roi.width + REGISTRATION_SAMPLE_STEP - 1) / REGISTRATION_SAMPLE_STEP
            rowBaseline[ry] = sumBase.toDouble() / samples
            rowLater[ry] = sumLater.toDouble() / samples
        }

        val bestX = findBestShift(columnBaseline, columnLater, config.maxRegistrationSearchPx)
        val bestY = findBestShift(rowBaseline, rowLater, config.maxRegistrationSearchPx)
        return RegistrationCheck(
            shiftXPx = bestX.shiftPx.toDouble(),
            shiftYPx = bestY.shiftPx.toDouble(),
            correlationX = bestX.correlation,
            correlationY = bestY.correlation,
        )
    }

    private fun findBestShift(
        baselineProfile: DoubleArray,
        laterProfile: DoubleArray,
        maxShift: Int,
    ): ShiftScore {
        var bestShift = 0
        var bestCorrelation = -2.0
        val minOverlap = max(16, min(baselineProfile.size, laterProfile.size) / 2)
        for (shift in -maxShift..maxShift) {
            val start = max(0, -shift)
            val end = min(baselineProfile.size, laterProfile.size - shift)
            val overlap = end - start
            if (overlap < minOverlap) continue

            var meanA = 0.0
            var meanB = 0.0
            for (i in start until end) {
                meanA += baselineProfile[i]
                meanB += laterProfile[i + shift]
            }
            meanA /= overlap
            meanB /= overlap

            var varA = 0.0
            var varB = 0.0
            var covariance = 0.0
            for (i in start until end) {
                val da = baselineProfile[i] - meanA
                val db = laterProfile[i + shift] - meanB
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
        return ShiftScore(
            shiftPx = bestShift,
            correlation = if (bestCorrelation <= -2.0) 0.0 else bestCorrelation,
        )
    }

    private fun fitIllumination(
        baseline: CanonicalGrayPage,
        later: CanonicalGrayPage,
        roi: Roi,
        config: InkDetectionConfig,
    ): IlluminationFit? {
        val totalPixels = roi.width * roi.height
        val stride = max(
            1,
            sqrt(totalPixels.toDouble() / config.illuminationMaxSamples).toInt(),
        )
        val columns = (roi.width + stride - 1) / stride
        val rows = (roi.height + stride - 1) / stride
        val maxSamples = columns * rows
        val baseSamples = DoubleArray(maxSamples)
        val laterSamples = DoubleArray(maxSamples)
        val pageWidth = CanonicalPage.WIDTH_PX
        val basePixels = baseline.pixels
        val laterPixels = later.pixels
        var sampleCount = 0
        var y = roi.top
        while (y < roi.bottom) {
            val rowOffset = y * pageWidth
            var x = roi.left
            while (x < roi.right) {
                val base = (basePixels[rowOffset + x].toInt() and 0xFF).toDouble()
                val laterValue = (laterPixels[rowOffset + x].toInt() and 0xFF).toDouble()
                if (base >= config.illuminationFitMinGray &&
                    laterValue >= config.illuminationFitMinGray
                ) {
                    baseSamples[sampleCount] = base
                    laterSamples[sampleCount] = laterValue
                    sampleCount++
                }
                x += stride
            }
            y += stride
        }
        if (sampleCount == 0) return null

        var sumBase = 0.0
        var sumLater = 0.0
        var sumLaterSquares = 0.0
        for (index in 0 until sampleCount) {
            sumBase += baseSamples[index]
            sumLater += laterSamples[index]
            sumLaterSquares += laterSamples[index] * laterSamples[index]
        }
        val meanBase = sumBase / sampleCount
        val meanLater = sumLater / sampleCount
        val varianceLater = sumLaterSquares / sampleCount - meanLater * meanLater
        // Uniform/saturated paper has no variance in later; identity gain with mean offset
        // handles identical or uniformly bright frames without a false mismatch.
        if (sampleCount == 1 || varianceLater <= 1e-9) {
            if (1.0 !in config.minIlluminationGain..config.maxIlluminationGain) return null
            val offset = meanBase - meanLater
            return if (offset.isFinite()) IlluminationFit(gain = 1.0, offset = offset) else null
        }

        val tolerance = config.illuminationInlierToleranceGray
        var bestGain = Double.NaN
        var bestOffset = Double.NaN
        var bestInlierCount = -1
        var bestSse = Double.POSITIVE_INFINITY

        fun consider(gain: Double, offset: Double) {
            if (!gain.isFinite() || !offset.isFinite()) return
            if (gain !in config.minIlluminationGain..config.maxIlluminationGain) return
            var inliers = 0
            var sse = 0.0
            for (index in 0 until sampleCount) {
                val residual = baseSamples[index] - (gain * laterSamples[index] + offset)
                if (abs(residual) <= tolerance) {
                    inliers++
                    sse += residual * residual
                }
            }
            if (inliers > bestInlierCount || (inliers == bestInlierCount && sse < bestSse)) {
                bestGain = gain
                bestOffset = offset
                bestInlierCount = inliers
                bestSse = sse
            }
        }

        // Candidate 1: identity gain with mean offset.
        consider(1.0, meanBase - meanLater)

        // Candidate 2: ordinary least squares (used only as a RANSAC candidate).
        val denominator = sampleCount * sumLaterSquares - sumLater * sumLater
        if (denominator > 1e-9 && denominator.isFinite()) {
            var sumBaselineLater = 0.0
            for (index in 0 until sampleCount) {
                sumBaselineLater += baseSamples[index] * laterSamples[index]
            }
            val olsGain =
                (sampleCount * sumBaselineLater - sumLater * sumBase) / denominator
            val olsOffset = (sumBase - olsGain * sumLater) / sampleCount
            consider(olsGain, olsOffset)
        }

        // Candidate 3+: deterministic two-point RANSAC lines across distinct brightnesses.
        val random = Random(0x5EED1234L)
        var trials = 0
        var attempts = 0
        val maxAttempts = config.illuminationRansacTrials * 12
        while (trials < config.illuminationRansacTrials && attempts < maxAttempts) {
            attempts++
            val first = random.nextInt(sampleCount)
            val second = random.nextInt(sampleCount)
            val laterDelta = laterSamples[second] - laterSamples[first]
            if (abs(laterDelta) < 4.0) continue
            val gain = (baseSamples[second] - baseSamples[first]) / laterDelta
            if (!gain.isFinite() || gain !in config.minIlluminationGain..config.maxIlluminationGain) {
                continue
            }
            val offset = baseSamples[first] - gain * laterSamples[first]
            consider(gain, offset)
            trials++
        }

        if (bestInlierCount <= 0 || !bestGain.isFinite() || !bestOffset.isFinite()) return null

        // Refit OLS on inliers of the robust model.
        var inlierCount = 0.0
        var inlierSumLater = 0.0
        var inlierSumLaterSquares = 0.0
        var inlierSumBase = 0.0
        var inlierSumBaseLater = 0.0
        for (index in 0 until sampleCount) {
            val residual = baseSamples[index] - (bestGain * laterSamples[index] + bestOffset)
            if (abs(residual) <= tolerance) {
                inlierCount += 1.0
                inlierSumLater += laterSamples[index]
                inlierSumLaterSquares += laterSamples[index] * laterSamples[index]
                inlierSumBase += baseSamples[index]
                inlierSumBaseLater += baseSamples[index] * laterSamples[index]
            }
        }
        val inlierDenominator =
            inlierCount * inlierSumLaterSquares - inlierSumLater * inlierSumLater
        if (inlierCount >= 2.0 && inlierDenominator > 1e-9 && inlierDenominator.isFinite()) {
            val refinedGain =
                (inlierCount * inlierSumBaseLater - inlierSumLater * inlierSumBase) /
                    inlierDenominator
            val refinedOffset =
                (inlierSumBase - refinedGain * inlierSumLater) / inlierCount
            if (refinedGain.isFinite() &&
                refinedOffset.isFinite() &&
                refinedGain in config.minIlluminationGain..config.maxIlluminationGain
            ) {
                return IlluminationFit(gain = refinedGain, offset = refinedOffset)
            }
        }
        return IlluminationFit(gain = bestGain, offset = bestOffset)
    }

    private fun binaryClosing(
        mask: BooleanArray,
        width: Int,
        height: Int,
        radius: Int,
    ): BooleanArray {
        if (radius <= 0) return mask
        val dilated = dilate(mask, width, height, radius)
        return erode(dilated, width, height, radius)
    }

    private fun dilate(
        mask: BooleanArray,
        width: Int,
        height: Int,
        radius: Int,
    ): BooleanArray {
        val horizontal = BooleanArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            var count = 0
            val initialEnd = min(width - 1, radius)
            for (x in 0..initialEnd) {
                if (mask[rowOffset + x]) count++
            }
            for (x in 0 until width) {
                horizontal[rowOffset + x] = count > 0
                val remove = x - radius
                if (remove >= 0 && mask[rowOffset + remove]) count--
                val add = x + radius + 1
                if (add < width && mask[rowOffset + add]) count++
            }
        }
        val output = BooleanArray(width * height)
        val columnCounts = IntArray(width)
        for (yy in 0..min(height - 1, radius)) {
            val rowOffset = yy * width
            for (x in 0 until width) {
                if (horizontal[rowOffset + x]) columnCounts[x]++
            }
        }
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                output[rowOffset + x] = columnCounts[x] > 0
            }
            val remove = y - radius
            if (remove >= 0) {
                val removeOffset = remove * width
                for (x in 0 until width) {
                    if (horizontal[removeOffset + x]) columnCounts[x]--
                }
            }
            val add = y + radius + 1
            if (add < height) {
                val addOffset = add * width
                for (x in 0 until width) {
                    if (horizontal[addOffset + x]) columnCounts[x]++
                }
            }
        }
        return output
    }

    private fun erode(
        mask: BooleanArray,
        width: Int,
        height: Int,
        radius: Int,
    ): BooleanArray {
        val horizontal = BooleanArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            var count = 0
            val initialEnd = min(width - 1, radius)
            for (x in 0..initialEnd) {
                if (mask[rowOffset + x]) count++
            }
            for (x in 0 until width) {
                val windowEnd = min(width - 1, x + radius)
                val windowStart = max(0, x - radius)
                val windowSize = windowEnd - windowStart + 1
                horizontal[rowOffset + x] = count == windowSize
                val remove = x - radius
                if (remove >= 0 && mask[rowOffset + remove]) count--
                val add = x + radius + 1
                if (add < width && mask[rowOffset + add]) count++
            }
        }
        val output = BooleanArray(width * height)
        val columnCounts = IntArray(width)
        for (yy in 0..min(height - 1, radius)) {
            val rowOffset = yy * width
            for (x in 0 until width) {
                if (horizontal[rowOffset + x]) columnCounts[x]++
            }
        }
        for (y in 0 until height) {
            val rowOffset = y * width
            val windowEnd = min(height - 1, y + radius)
            val windowStart = max(0, y - radius)
            val windowSize = windowEnd - windowStart + 1
            for (x in 0 until width) {
                output[rowOffset + x] = columnCounts[x] == windowSize
            }
            val remove = y - radius
            if (remove >= 0) {
                val removeOffset = remove * width
                for (x in 0 until width) {
                    if (horizontal[removeOffset + x]) columnCounts[x]--
                }
            }
            val add = y + radius + 1
            if (add < height) {
                val addOffset = add * width
                for (x in 0 until width) {
                    if (horizontal[addOffset + x]) columnCounts[x]++
                }
            }
        }
        return output
    }

    private fun findComponents(
        mask: BooleanArray,
        roi: Roi,
        baseline: CanonicalGrayPage,
        later: CanonicalGrayPage,
        illumination: IlluminationFit,
    ): List<ComponentStats> {
        val width = roi.width
        val height = roi.height
        val visited = BooleanArray(width * height)
        val queue = IntArray(width * height)
        val components = ArrayList<ComponentStats>()
        val neighbourDx = intArrayOf(-1, 0, 1, -1, 1, -1, 0, 1)
        val neighbourDy = intArrayOf(-1, -1, -1, 0, 0, 1, 1, 1)
        val pageWidth = CanonicalPage.WIDTH_PX
        val basePixels = baseline.pixels
        val laterPixels = later.pixels
        val gain = illumination.gain
        val offset = illumination.offset

        for (start in 0 until width * height) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true

            var area = 0
            var sumX = 0.0
            var sumY = 0.0
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            var minY = Int.MAX_VALUE
            var maxY = Int.MIN_VALUE
            var sumDarkening = 0.0
            var sumNormalizedLater = 0.0

            while (head < tail) {
                val index = queue[head++]
                val rx = index % width
                val ry = index / width
                val pageX = roi.left + rx
                val pageY = roi.top + ry
                val pageIndex = pageY * pageWidth + pageX
                val baseValue = (basePixels[pageIndex].toInt() and 0xFF).toDouble()
                val laterValue = (laterPixels[pageIndex].toInt() and 0xFF).toDouble()
                val normalizedLater = gain * laterValue + offset

                area++
                sumX += rx
                sumY += ry
                minX = min(minX, rx)
                maxX = max(maxX, rx)
                minY = min(minY, ry)
                maxY = max(maxY, ry)
                sumDarkening += baseValue - normalizedLater
                sumNormalizedLater += normalizedLater

                for (neighbour in 0 until 8) {
                    val nx = rx + neighbourDx[neighbour]
                    val ny = ry + neighbourDy[neighbour]
                    if (nx !in 0 until width || ny !in 0 until height) continue
                    val next = ny * width + nx
                    if (mask[next] && !visited[next]) {
                        visited[next] = true
                        queue[tail++] = next
                    }
                }
            }

            components.add(
                ComponentStats(
                    areaPx = area,
                    sumX = sumX,
                    sumY = sumY,
                    minX = minX,
                    maxX = maxX,
                    minY = minY,
                    maxY = maxY,
                    sumDarkening = sumDarkening,
                    sumNormalizedLater = sumNormalizedLater,
                ),
            )
        }
        return components
    }
}
