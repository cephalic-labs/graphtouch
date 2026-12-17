package com.cephaliclabs.graphtouch.vision

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OpenCvArucoSmokeTest {
    @Test
    fun initialisesOpenCvAndDetectsGeneratedTagZero() {
        val initialState = OpenCvRuntime.initialize()
        assertTrue(
            "OpenCV initialisation failed: ${initialState.accessibleMessage}",
            initialState is OpenCvState.Ready,
        )

        val result = ArucoSmokeProbe.generateAndDetectTagZero()

        assertEquals(240, result.generatedSizePx)
        assertEquals(listOf(0), result.detectedIds)
        assertEquals(4, result.cornerCountForTagZero)
    }
}
