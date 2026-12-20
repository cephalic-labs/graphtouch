package com.cephaliclabs.graphtouch.coach

import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.camera.view.PreviewView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cephaliclabs.graphtouch.ui.MainActivity
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** No saved camera frames or exercise-specific vision inputs. */
@RunWith(AndroidJUnit4::class)
class CoachDeviceTest {
    @Test fun rearCameraStreamsPreviewAndAnalysis() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
        val streaming = CountDownLatch(1)
        val analyzed = CountDownLatch(5)
        val projected = CountDownLatch(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var session: CoachCamera? = null
            try {
                scenario.onActivity { activity ->
                    val view = PreviewView(activity).apply {
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        scaleType = PreviewView.ScaleType.FIT_CENTER
                    }
                    activity.setContentView(view)
                    view.previewStreamState.observe(activity) {
                        if (it == PreviewView.StreamState.STREAMING) streaming.countDown()
                    }
                    session = CoachCamera(activity, activity, Surface.ROTATION_0,
                        plot(210.0, 297.0, 20.0, "y=x", false), view, false, {},
                        { if (it != null) projected.countDown() }, { if (!it.done) analyzed.countDown() })
                }
                assertTrue("No preview stream", streaming.await(20, TimeUnit.SECONDS))
                assertTrue("No camera analysis", analyzed.await(10, TimeUnit.SECONDS))
                assertTrue("No overlay projection", projected.await(10, TimeUnit.SECONDS))
            } finally {
                scenario.onActivity { session?.close() }
            }
        }
    }

    @Test fun mutedTapeBesideSheetThenCalibrationAndOrigin() {
        val frame = Frame(720, 960)
        var now = 0L
        val coach = Coach(plot(210.0, 297.0, 20.0, "0,0", false)) { now }
        val detector = BandReader(360, 480)
        val u = ByteBuffer.allocateDirect(360 * 480)
        val v = ByteBuffer.allocateDirect(360 * 480)
        for (y in 0 until 480) for (x in 0 until 360) {
            val paper = x in 55..285 && y in 135..463
            val i = y * 360 + x
            u.put(i, (if (paper) 126 else 136).toByte())
            v.put(i, (if (paper) 128 else 143).toByte())
        }
        frame.gray.fill(105)
        for (y in 270..926) frame.gray.fill(215.toByte(), y * 720 + 110, y * 720 + 571)
        fun step(): Cue {
            val band = detector.read(u, 360, 1, v, 360, 1, 0)
            return coach.update(frame, band.position, band.ambiguous)
        }
        fun tape(px: Int, py: Int, visible: Boolean) {
            for (y in py / 2 - 3..py / 2 + 3) for (x in px / 2 - 7..px / 2 + 7) {
                u.put(y * 360 + x, (if (visible) 114 else 126).toByte())
                v.put(y * 360 + x, (if (visible) 125 else 128).toByte())
            }
        }
        repeat(6) { step() }
        assertTrue(coach.locked)
        for (y in 340..550) frame.gray.fill(96, y * 720 + 150, y * 720 + 230)
        repeat(8) { assertTrue(step().text.contains("Show pen")) }
        for (y in 340..550) frame.gray.fill(215.toByte(), y * 720 + 150, y * 720 + 230)
        tape(92, 600, true)
        assertTrue(step().movement)
        tape(92, 600, false)
        fun draw(): Cue {
            val point = requireNotNull(coach.destination)
            val x = point.x.roundToInt()
            val y = point.y.roundToInt()
            tape(x, y, true)
            step()
            assertTrue(step().text.contains("Dot now"))
            tape(x, y, false)
            now += 400
            assertTrue(step().quiet)
            tape(x + 37, y + 25, true)
            now += 1800
            assertTrue(step().quiet)
            tape(x + 37, y + 25, false)
            for (row in y - 2..y + 2) frame.gray.fill(25, row * 720 + x - 2, row * 720 + x + 3)
            repeat(2) { assertFalse(step().done) }
            return step()
        }
        assertTrue(draw().text.contains("Origin"))
        assertTrue(draw().done)
    }
}
