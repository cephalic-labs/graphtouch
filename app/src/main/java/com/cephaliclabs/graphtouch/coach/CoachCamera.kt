package com.cephaliclabs.graphtouch.coach

import android.content.Context
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors

/** Points in PreviewView pixels, mapped via the sensor so preview crops and rotation match. */
internal class Overlay(val corners: FloatArray, val band: FloatArray?, val destination: FloatArray?,
    val locked: Boolean, val relative: Boolean, val canGuideAgain: Boolean)

internal class CoachCamera(
    context: Context, owner: LifecycleOwner, rotation: Int, plot: Plot,
    private val view: PreviewView, wide: Boolean, onWideAvailable: (Boolean) -> Unit,
    private val draw: (Overlay?) -> Unit, private val publish: (Cue) -> Unit,
) : AutoCloseable {
    private val main = ContextCompat.getMainExecutor(context)
    private val worker = Executors.newSingleThreadExecutor()
    private val preview = Preview.Builder().setTargetRotation(rotation).build()
    private val analysis = ImageAnalysis.Builder()
        .setTargetRotation(rotation)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
            ResolutionStrategy(Size(960, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
        ).build()).build()
    private var provider: ProcessCameraProvider? = null
    @Volatile private var stopped = false
    private var next = 0L
    private var frame: Frame? = null
    private lateinit var reader: BandReader
    private var orientation = -1
    private val coach = Coach(plot)

    fun retryMark() = coach.retryMark()
    fun guideAgain() = coach.guideAgain()

    init {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (!stopped) try {
                val camera = future.get()
                provider = camera
                val rear = CameraSelector.DEFAULT_BACK_CAMERA
                val normal = rear.filter(camera.availableCameraInfos).first()
                val wider = rear.filter(camera.availableCameraInfos).filter { it.intrinsicZoomRatio in .1f..0.95f }
                    .minByOrNull { it.intrinsicZoomRatio }
                val minimum = normal.zoomState.value?.minZoomRatio ?: 1f
                onWideAvailable(wider != null || minimum < 1f)
                val selector = if (wide && minimum >= 1f && wider != null) wider.cameraSelector else rear
                preview.surfaceProvider = view.surfaceProvider
                analysis.setAnalyzer(worker, ::analyze)
                val bound = camera.bindToLifecycle(owner, selector, preview, analysis)
                if (wide && minimum < 1f) bound.cameraControl.setZoomRatio(minimum)
            } catch (_: Exception) {
                publish(Cue("Rear camera unavailable. Check permission and restart.", true, true))
            }
        }, main)
    }

    private fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (stopped || now < next) return
            next = now + 100
            val rotation = image.imageInfo.rotationDegrees
            val w = image.width
            val h = image.height
            val sideways = rotation == 90 || rotation == 270
            val current = frame ?: Frame(if (sideways) h else w, if (sideways) w else h).also {
                reader = BandReader(w / 2, h / 2)
                orientation = rotation
                frame = it
            }
            check(orientation == rotation && current.w == (if (sideways) h else w) && current.gray.size == w * h)
            val (y, u, v) = image.planes
            val band = reader.read(u.buffer, u.rowStride, u.pixelStride, v.buffer, v.rowStride, v.pixelStride, rotation)
            val buffer = y.buffer.duplicate()
            val base = buffer.position()
            val stride = y.rowStride
            check(y.pixelStride == 1)
            if (band.ambiguous || !coach.needsPixels(band.position)) {
                // During movement only the sparse edge checks need luma. Avoid rotating a full image.
                current.sample = { x, yPos ->
                    val offset = when (rotation) {
                        90 -> (h - x - 1) * stride + yPos
                        180 -> (h - yPos - 1) * stride + w - x - 1
                        270 -> x * stride + w - yPos - 1
                        else -> yPos * stride + x
                    }
                    buffer.get(base + offset).toInt() and 255
                }
            } else for (row in 0 until h) {
                val start = base + row * stride
                when (rotation) {
                    0 -> {
                        buffer.position(start)
                        buffer.get(current.gray, row * w, w)
                    }
                    90 -> for (x in 0 until w) current.gray[x * h + h - row - 1] = buffer.get(start + x)
                    180 -> for (x in 0 until w) current.gray[(h - row) * w - 1 - x] = buffer.get(start + x)
                    270 -> for (x in 0 until w) current.gray[(w - x - 1) * h + row] = buffer.get(start + x)
                }
            }
            val cue = coach.update(current, band.position, band.ambiguous)
            val points = FloatArray(coach.outline.size * 2)
            fun raw(x: Double, y: Double, out: FloatArray, offset: Int) {
                out[offset] = when (rotation) { 90 -> y; 180 -> w - 1 - x; 270 -> w - 1 - y; else -> x }.toFloat()
                out[offset + 1] = when (rotation) { 90 -> h - 1 - x; 180 -> h - 1 - y; 270 -> x; else -> y }.toFloat()
            }
            coach.outline.forEachIndexed { i, p -> raw(p.x, p.y, points, 2 * i) }
            val pen = band.position?.let { p -> FloatArray(2).also { raw(p.x, p.y, it, 0) } }
            val target = coach.destination?.let { p -> FloatArray(2).also { raw(p.x, p.y, it, 0) } }
            val inverse = Matrix()
            val valid = image.imageInfo.sensorToBufferTransformMatrix.invert(inverse)
            val locked = coach.locked
            val relative = coach.relative
            val canGuideAgain = coach.canGuideAgain
            if (cue.done) next = Long.MAX_VALUE
            main.execute {
                if (stopped) return@execute
                val transform = view.sensorToViewTransform
                if (valid && transform != null) {
                    inverse.postConcat(transform)
                    if (points.isNotEmpty()) inverse.mapPoints(points)
                    if (pen != null) inverse.mapPoints(pen)
                    if (target != null) inverse.mapPoints(target)
                    draw(Overlay(points, pen, target, locked, relative, canGuideAgain))
                } else draw(null)
                publish(cue)
            }
        } catch (_: Exception) {
            next = Long.MAX_VALUE
            main.execute { if (!stopped) publish(Cue("Camera processing stopped. Restart the lesson.", true, true)) }
        } finally {
            frame?.sample = null
            image.close()
        }
    }

    override fun close() {
        stopped = true
        analysis.clearAnalyzer()
        provider?.unbind(analysis, preview)
        worker.shutdown()
    }
}
