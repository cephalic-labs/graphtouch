package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.ImagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GreenBandDetectorTest {
    private fun frame(
        columns: Int = 10,
        rows: Int = 8,
        rotationDegrees: Int = 0,
        greenPixel: (col: Int, row: Int) -> Boolean,
    ): OwnedColorSampleFrame {
        val rgb = ByteArray(columns * rows * 3)
        for (row in 0 until rows) {
            for (col in 0 until columns) {
                val index = (row * columns + col) * 3
                if (greenPixel(col, row)) {
                    rgb[index] = 0
                    rgb[index + 1] = 255.toByte()
                    rgb[index + 2] = 0
                } else {
                    rgb[index] = 255.toByte()
                    rgb[index + 1] = 255.toByte()
                    rgb[index + 2] = 255.toByte()
                }
            }
        }
        return OwnedColorSampleFrame(
            frameId = 1,
            cameraTimestampNanos = 10,
            arrivalElapsedNanos = 20,
            sourceWidth = columns,
            sourceHeight = rows,
            rotationDegrees = rotationDegrees,
            sampleStride = 1,
            sampleColumns = columns,
            sampleRows = rows,
            rgbBytes = rgb,
        )
    }

    @Test
    fun detectsSingleSaturatedGreenBandWithEvidence() {
        val detection = GreenBandDetector().detect(
            frame { col, row -> col in 2..3 && row in 1..2 },
        )
        assertEquals(GreenBandDetectionState.USABLE, detection.state)
        val component = detection.component
        assertNotNull(component)
        assertEquals(4, component!!.areaSamples)
        assertEquals(ImagePoint(2.5, 1.5), component.imageLocation)
        assertTrue(component.meanSaturation > 0.9f)
        assertTrue(component.meanValue > 0.9f)
        assertEquals(1, detection.plausibleComponentCount)
        assertEquals(4, detection.greenSampleCount)
    }

    @Test
    fun disappearanceAndShadowAreMissingNotStale() {
        val detector = GreenBandDetector()
        val missing = detector.detect(frame { _, _ -> false })
        assertEquals(GreenBandDetectionState.MISSING, missing.state)
        assertNull(missing.component)
        assertNull(missing.component?.imageLocation)

        // Dark green shadow falls below minValue and must not be reported as a band.
        val shadowRgb = ByteArray(4 * 4 * 3)
        for (i in 0 until 4 * 4) {
            shadowRgb[i * 3] = 0
            shadowRgb[i * 3 + 1] = 40
            shadowRgb[i * 3 + 2] = 0
        }
        val shadowFrame = OwnedColorSampleFrame(
            frameId = 2,
            cameraTimestampNanos = 11,
            arrivalElapsedNanos = 21,
            sourceWidth = 4,
            sourceHeight = 4,
            rotationDegrees = 0,
            sampleStride = 1,
            sampleColumns = 4,
            sampleRows = 4,
            rgbBytes = shadowRgb,
        )
        val shadow = detector.detect(shadowFrame)
        assertEquals(GreenBandDetectionState.MISSING, shadow.state)
        assertNull(shadow.component)
    }

    @Test
    fun multiplePlausibleGreenObjectsAreAmbiguous() {
        val detection = GreenBandDetector().detect(
            frame { col, row ->
                (col in 1..2 && row in 1..2) || (col in 6..7 && row in 5..6)
            },
        )
        assertEquals(GreenBandDetectionState.AMBIGUOUS, detection.state)
        assertEquals(2, detection.plausibleComponentCount)
        assertNull(detection.component)
        assertTrue(detection.reason.contains("multiple plausible green bands"))
    }

    @Test
    fun tinyGreenNoiseIsRejected() {
        val detection = GreenBandDetector().detect(
            frame { col, row -> col == 4 && row == 4 },
        )
        assertEquals(GreenBandDetectionState.MISSING, detection.state)
        assertEquals(1, detection.rejectedSmallComponents)
        assertTrue(detection.reason.contains("below minimum band size"))
    }

    @Test
    fun rotatedFrameBandLocationMapsToUprightCoordinates() {
        val rotated = frame(
            columns = 10,
            rows = 6,
            rotationDegrees = 90,
        ) { col, row -> col in 1..2 && row in 2..3 }
        val detection = GreenBandDetector().detect(rotated)
        assertEquals(GreenBandDetectionState.USABLE, detection.state)
        assertEquals(
            rotated.sampleToUpright(1.5, 2.5),
            detection.component!!.imageLocation,
        )
        assertEquals(ImagePoint(2.5, 1.5), detection.component!!.imageLocation)
    }
}
