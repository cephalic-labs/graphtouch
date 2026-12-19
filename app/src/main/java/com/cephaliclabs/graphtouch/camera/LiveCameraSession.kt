package com.cephaliclabs.graphtouch.camera

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Lifecycle-bound rear CameraX Preview + ImageAnalysis session.
 *
 * Preview and analysis share one CameraX ViewPort; the dedicated analysis executor runs
 * synchronously and KEEP_ONLY_LATEST drops stale frames. Every ImageProxy is closed exactly
 * once in LiveFrameAnalyzer.analyze() finally. Generation tokens in LiveSessionController
 * discard stale results after reset, backgrounding, or camera restart.
 */
class LiveCameraSession(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView,
    private val onUpdate: (LiveSessionState, List<LiveSessionEvent>, LiveFrameStatus?) -> Unit,
    private val onError: (String) -> Unit,
    private val onZoomChanged: (ratio: Float, minRatio: Float, maxRatio: Float) -> Unit =
        { _, _, _ -> },
    private val onPenObservation: (PenObservation) -> Unit = {},
) : AutoCloseable {
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val analysisExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GraphTouchCameraAnalysis").apply { isDaemon = true }
    }
    private val debugLogging =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    private val closed = AtomicBoolean(false)
    private val analyzer = LiveFrameAnalyzer(
        debugLogging = debugLogging,
        onPenObservation = { observation ->
            mainExecutor.execute {
                if (!closed.get()) onPenObservation(observation)
            }
        },
    ) { state, events, status ->
        mainExecutor.execute {
            if (!closed.get()) onUpdate(state, events, status)
        }
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var zoomObserver: Observer<ZoomState>? = null
    private var previewUseCase: Preview? = null
    private var analysisUseCase: ImageAnalysis? = null
    private var currentZoomRatio = 1f
    private var minZoomRatio = 1f
    private var maxZoomRatio = 8f

    fun start() {
        if (closed.get()) return
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (closed.get()) return@addListener
            try {
                val provider = future.get()
                if (closed.get()) return@addListener
                previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                val preview = Preview.Builder()
                    .setTargetRotation(rotation)
                    .build()
                preview.setSurfaceProvider(previewView.surfaceProvider)

                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 960),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .setAllowedResolutionMode(
                        ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE,
                    )
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setResolutionSelector(resolutionSelector)
                    .setTargetRotation(rotation)
                    .build()
                analysis.setAnalyzer(analysisExecutor, analyzer)

                val viewPort = previewView.viewPort
                    ?: ViewPort.Builder(Rational(4, 3), rotation)
                        .setScaleType(ViewPort.FIT)
                        .build()
                val group = UseCaseGroup.Builder()
                    .setViewPort(viewPort)
                    .addUseCase(preview)
                    .addUseCase(analysis)
                    .build()

                provider.unbindAll()
                val boundCamera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    group,
                )
                cameraProvider = provider
                camera = boundCamera
                previewUseCase = preview
                analysisUseCase = analysis
                val observer = Observer<ZoomState> { state ->
                    if (!closed.get()) {
                        val zoomChanged = abs(state.zoomRatio - currentZoomRatio) > 0.001f
                        currentZoomRatio = state.zoomRatio
                        minZoomRatio = state.minZoomRatio
                        maxZoomRatio = state.maxZoomRatio
                        if (zoomChanged) invalidatePenGeometry()
                        onZoomChanged(state.zoomRatio, state.minZoomRatio, state.maxZoomRatio)
                    }
                }
                zoomObserver?.let { old ->
                    boundCamera.cameraInfo.zoomState.removeObserver(old)
                }
                zoomObserver = observer
                boundCamera.cameraInfo.zoomState.observe(lifecycleOwner, observer)
                if (debugLogging) {
                    Log.d(
                        TAG,
                        "Camera bound: preview=${preview.resolutionInfo?.resolution} " +
                            "analysis=${analysis.resolutionInfo?.resolution} " +
                            "viewPort=${viewPort.aspectRatio}@${viewPort.rotation} " +
                            "previewView=${previewView.width}x${previewView.height}",
                    )
                }
            } catch (error: Throwable) {
                if (!closed.get()) {
                    onError("Camera unavailable: ${error.message ?: error.javaClass.simpleName}")
                }
            }
        }, mainExecutor)
    }

    fun requestCheckNow() {
        if (closed.get()) return
        analysisExecutor.execute {
            analyzer.requestCheckNowInternal()
        }
    }

    fun resetBaseline(reason: String) {
        if (closed.get()) return
        analysisExecutor.execute {
            val update = analyzer.resetBaselineInternal(reason)
            mainExecutor.execute {
                if (!closed.get()) onUpdate(update.state, update.events, update.frameStatus)
            }
        }
    }

    fun setPenTrackingEnabled(enabled: Boolean) {
        if (closed.get()) return
        analysisExecutor.execute {
            analyzer.setPenTrackingEnabledInternal(enabled)
        }
    }

    private fun invalidatePenGeometry() {
        if (closed.get()) return
        analysisExecutor.execute {
            analyzer.invalidatePenGeometryInternal()
        }
    }

    fun zoomIn() {
        zoomBy(ZOOM_STEP)
    }

    fun zoomOut() {
        zoomBy(1f / ZOOM_STEP)
    }

    fun zoomBy(scaleFactor: Float) {
        if (!scaleFactor.isFinite() || scaleFactor <= 0f) return
        setZoomRatio(currentZoomRatio * scaleFactor)
    }

    fun resetZoom() {
        setZoomRatio(1f)
    }

    private fun setZoomRatio(requestedRatio: Float) {
        if (closed.get()) return
        val activeCamera = camera ?: return
        val state = activeCamera.cameraInfo.zoomState.value ?: return
        minZoomRatio = state.minZoomRatio
        maxZoomRatio = state.maxZoomRatio
        val target = requestedRatio.coerceIn(minZoomRatio, maxZoomRatio)
        if (abs(target - currentZoomRatio) < 0.005f && target != 1f) return
        currentZoomRatio = target
        try {
            activeCamera.cameraControl.setZoomRatio(target)
            invalidatePenGeometry()
            onZoomChanged(target, minZoomRatio, maxZoomRatio)
        } catch (_: Throwable) {
        }
    }

    fun onHostStopped(reason: String = "App backgrounded") {
        if (closed.get()) return
        analysisExecutor.execute {
            val update = analyzer.onCameraRestartInternal(reason)
            mainExecutor.execute {
                if (!closed.get()) onUpdate(update.state, update.events, update.frameStatus)
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        analyzer.close()
        val provider = cameraProvider
        val activeCamera = camera
        zoomObserver?.let { observer ->
            try {
                activeCamera?.cameraInfo?.zoomState?.removeObserver(observer)
            } catch (_: Throwable) {
            }
        }
        zoomObserver = null
        camera = null
        val useCases = listOfNotNull(previewUseCase, analysisUseCase).toTypedArray()
        if (provider != null && useCases.isNotEmpty()) {
            provider.unbind(*useCases)
        }
        analysisUseCase?.clearAnalyzer()
        analysisUseCase = null
        previewUseCase = null
        cameraProvider = null
        analysisExecutor.shutdownNow()
    }

    companion object {
        private const val TAG = "GraphTouchCamera"
        private const val ZOOM_STEP = 1.3f
    }
}
