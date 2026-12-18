package com.cephaliclabs.graphtouch.vision

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DebugRectifiedPreviewTest {
    @Test
    fun previewDrawsOnSeparateDisplayCopyWithoutModifyingCanonicalPage() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val state = OpenCvRuntime.initialize()
        assertTrue("OpenCV init failed: ${state.accessibleMessage}", state is OpenCvState.Ready)

        val base = RectificationFixtures.loadBaseMat(context)
        val result = try {
            StillFrameRectifier.rectify(base)
        } finally {
            base.release()
        }
        assertTrue(
            "Rectification failed: ${(result as? RectificationResult.Failure)?.reason?.detail}",
            result is RectificationResult.Success,
        )
        val success = result as RectificationResult.Success
        try {
            val before = RectificationFixtures.grayscaleMatToBitmap(success.canonicalPage)
            val preview = DebugRectifiedPreview.render(success)
            val after = RectificationFixtures.grayscaleMatToBitmap(success.canonicalPage)
            try {
                assertEquals(CanonicalPage.WIDTH_PX, preview.width)
                assertEquals(CanonicalPage.HEIGHT_PX, preview.height)
                assertTrue(
                    "Canonical grayscale Mat must not be modified by preview rendering",
                    before.sameAs(after),
                )
                assertFalse(
                    "Debug preview must contain overlay pixels different from raw canonical page",
                    before.sameAs(preview),
                )
            } finally {
                before.recycle()
                after.recycle()
                preview.recycle()
            }
        } finally {
            success.release()
        }
    }
}
