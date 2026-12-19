package com.cephaliclabs.graphtouch.ui

import android.content.pm.ApplicationInfo
import android.graphics.Color as AndroidColor
import android.os.SystemClock
import android.view.View
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cephaliclabs.graphtouch.camera.FramingCue
import com.cephaliclabs.graphtouch.camera.LiveCameraSession
import com.cephaliclabs.graphtouch.camera.LiveFrameStatus
import com.cephaliclabs.graphtouch.camera.LiveSessionEvent
import com.cephaliclabs.graphtouch.camera.LiveSessionState
import com.cephaliclabs.graphtouch.camera.ObservedDot
import com.cephaliclabs.graphtouch.camera.PenObservation
import com.cephaliclabs.graphtouch.camera.PenObservationState
import com.cephaliclabs.graphtouch.exercise.ExerciseLogic
import com.cephaliclabs.graphtouch.exercise.ExerciseMode
import com.cephaliclabs.graphtouch.geometry.GridClassification
import com.cephaliclabs.graphtouch.speech.AlignmentCuePolicy
import com.cephaliclabs.graphtouch.speech.AndroidAccessibleSpeechOutput
import com.cephaliclabs.graphtouch.speech.ExerciseVoiceSession
import com.cephaliclabs.graphtouch.speech.LiveInteractionGrace
import com.cephaliclabs.graphtouch.speech.SpeechController
import com.cephaliclabs.graphtouch.speech.SpeechEngineStatus
import com.cephaliclabs.graphtouch.speech.SpeechSubmission
import com.cephaliclabs.graphtouch.vision.OpenCvState
import kotlinx.coroutines.delay
import kotlin.math.min

@Composable
fun LiveCameraScreen(
    mode: ExerciseMode,
    openCvState: OpenCvState,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sessionRef = remember { arrayOfNulls<LiveCameraSession>(1) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var sessionState by remember { mutableStateOf(LiveSessionState.SEARCHING) }
    var frameStatus by remember { mutableStateOf<LiveFrameStatus?>(null) }
    var lastDot by remember { mutableStateOf<ObservedDot?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }
    var baselineActive by remember { mutableStateOf(false) }
    var waitingForHand by remember { mutableStateOf(false) }
    var checkNowPending by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableStateOf(1f) }
    var minZoomRatio by remember { mutableStateOf(1f) }
    var maxZoomRatio by remember { mutableStateOf(8f) }
    var previousSessionState by remember { mutableStateOf(LiveSessionState.SEARCHING) }
    var previousVisibilityBlocked by remember { mutableStateOf(false) }
    val interactionGrace = remember { LiveInteractionGrace() }
    val debugBuild = remember {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    var penTrackingEnabled by remember { mutableStateOf(false) }
    var penObservation by remember { mutableStateOf<PenObservation?>(null) }
    var penUpdateRateHz by remember { mutableStateOf(0.0) }
    var lastPenObservationAtNanos by remember { mutableStateOf(0L) }

    var speechStatus by remember {
        mutableStateOf<SpeechEngineStatus>(SpeechEngineStatus.Initializing)
    }
    val speechOutput = remember(context) {
        AndroidAccessibleSpeechOutput(
            context = context,
            announceForTalkBack = { text -> view.announceCue(text) },
            onStatusChanged = { status -> speechStatus = status },
        )
    }
    val speechController = remember(speechOutput) { SpeechController(speechOutput) }
    val voiceSession = remember(mode, speechController) {
        ExerciseVoiceSession(mode = mode, speech = speechController)
    }

    var spokenText by remember { mutableStateOf<String?>(null) }
    var exerciseState by remember { mutableStateOf(ExerciseLogic.initial(mode)) }
    var isPaused by remember { mutableStateOf(false) }
    var canRepeat by remember { mutableStateOf(false) }
    var lastCueSpoken by remember { mutableStateOf(false) }

    val syncVoiceUi: () -> Unit = {
        spokenText = voiceSession.lastDisplayedText
        exerciseState = voiceSession.exerciseState
        isPaused = voiceSession.isPaused
        canRepeat = voiceSession.canRepeat
        speechStatus = voiceSession.speechStatus
    }
    val recordSubmission: (SpeechSubmission) -> Unit = { submission ->
        syncVoiceUi()
        if (!submission.suppressed) {
            lastCueSpoken = submission.spoken
        }
    }

    val openCvReady = openCvState is OpenCvState.Ready

    DisposableEffect(speechController) {
        onDispose {
            speechController.shutdown()
        }
    }

    LaunchedEffect(speechStatus) {
        if (speechStatus is SpeechEngineStatus.Ready && !lastCueSpoken) {
            recordSubmission(voiceSession.repeatLast())
        }
    }

    LaunchedEffect(penTrackingEnabled, penObservation) {
        if (penTrackingEnabled) {
            val current = penObservation
            if (current != null && current.imageLocation != null) {
                delay(1_000)
                if (penObservation == current) {
                    penObservation = current.copy(
                        state = PenObservationState.STALE,
                        reason = "no fresh pen observation",
                        imageLocation = null,
                        pageMm = null,
                        geometrySource = null,
                        geometryAgeNanos = null,
                        geometryUncertaintyMm = null,
                    )
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                sessionRef[0]?.onHostStopped("App backgrounded")
                penObservation = null
                penUpdateRateHz = 0.0
                lastPenObservationAtNanos = 0L
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(previewView, lifecycleOwner, openCvReady) {
        val preview = previewView
        if (preview == null || !openCvReady) {
            onDispose {}
        } else {
            val session = LiveCameraSession(
                context = context,
                lifecycleOwner = lifecycleOwner,
                previewView = preview,
                onUpdate = { newState, events, status ->
                    sessionState = newState
                    frameStatus = status
                    cameraError = null
                    val nowNanos = System.nanoTime()
                    val handActive = status?.largeForeground == true
                    val visibilityActive = baselineActive &&
                        !handActive &&
                        status?.rectificationFailure != null
                    val clarityActive = baselineActive &&
                        !handActive &&
                        (status?.motionDetected == true || status?.blurry == true)
                    val unclearActive = baselineActive &&
                        (newState == LiveSessionState.UNCERTAIN || clarityActive)

                    // Stop stale guidance immediately as soon as the condition resolves.
                    if (handActive && !waitingForHand) {
                        voiceSession.silenceTransient()
                    }
                    if (previousVisibilityBlocked && !visibilityActive) {
                        voiceSession.silenceTransient()
                    }
                    if (
                        newState == LiveSessionState.READY &&
                        previousSessionState != LiveSessionState.READY
                    ) {
                        voiceSession.silenceTransient()
                    }

                    var handledMeaningful = false
                    events.forEach { event ->
                        when (event) {
                            is LiveSessionEvent.PageReady -> {
                                handledMeaningful = true
                                baselineActive = true
                                interactionGrace.reset()
                                voiceSession.onAlignmentClear()
                                recordSubmission(
                                    voiceSession.onPageReady(event.frameId, nowNanos),
                                )
                            }
                            is LiveSessionEvent.DotAccepted -> {
                                handledMeaningful = true
                                interactionGrace.reset()
                                voiceSession.onAlignmentClear()
                                lastDot = event.dot
                                recordSubmission(
                                    voiceSession.onDotAccepted(
                                        event.frameId,
                                        event.dot,
                                        nowNanos,
                                    ),
                                )
                            }
                            is LiveSessionEvent.Uncertain -> {
                                handledMeaningful = true
                                if (checkNowPending) {
                                    interactionGrace.resetUnclear()
                                    recordSubmission(
                                        voiceSession.onUncertain(event.frameId, nowNanos),
                                    )
                                }
                            }
                            is LiveSessionEvent.TrackingLost -> {
                                handledMeaningful = true
                                if (!handActive && !visibilityActive) {
                                    val cue = status?.framingCue
                                    val orientationCue =
                                        if (cue is FramingCue.RotateUpright) cue else null
                                    recordSubmission(
                                        voiceSession.onTrackingLost(
                                            event.frameId,
                                            orientationCue,
                                            nowNanos,
                                        ),
                                    )
                                }
                            }
                            is LiveSessionEvent.ResetRequired -> {
                                handledMeaningful = true
                                recordSubmission(
                                    voiceSession.onResetRequired(event.frameId, nowNanos),
                                )
                            }
                            is LiveSessionEvent.BaselineReset -> {
                                handledMeaningful = true
                                baselineActive = false
                                interactionGrace.reset()
                                voiceSession.onAlignmentClear()
                                lastDot = null
                                frameStatus = null
                                recordSubmission(
                                    voiceSession.onBaselineReset(event.generation, nowNanos),
                                )
                            }
                            is LiveSessionEvent.CameraRestarted -> {
                                handledMeaningful = true
                                baselineActive = false
                                interactionGrace.reset()
                                voiceSession.onAlignmentClear()
                                lastDot = null
                                frameStatus = null
                                recordSubmission(
                                    voiceSession.onCameraRestarted(
                                        event.generation,
                                        nowNanos,
                                    ),
                                )
                            }
                            is LiveSessionEvent.CheckNowNoInk -> {
                                handledMeaningful = true
                                recordSubmission(
                                    voiceSession.onCheckNowNoInk(event.frameId, nowNanos),
                                )
                            }
                            is LiveSessionEvent.CheckNowNotSafe -> {
                                handledMeaningful = true
                                recordSubmission(
                                    voiceSession.onCheckNowNotSafe(event.frameId, nowNanos),
                                )
                            }
                        }
                    }
                    if (events.isNotEmpty()) {
                        checkNowPending = false
                    }

                    if (handActive || visibilityActive) {
                        voiceSession.onAlignmentClear()
                    } else if (!handledMeaningful) {
                        val cue = AlignmentCuePolicy.cueText(
                            status = status,
                            state = newState,
                            baselineActive = baselineActive,
                        )
                        if (cue != null) {
                            recordSubmission(voiceSession.onAlignmentCue(cue, nowNanos))
                        } else if (
                            newState == LiveSessionState.READY ||
                            newState == LiveSessionState.CLEAR_CANDIDATE
                        ) {
                            voiceSession.onAlignmentClear()
                            voiceSession.silenceTransient()
                        } else {
                            voiceSession.onAlignmentClear()
                        }
                    }

                    val graceDecision = interactionGrace.update(
                        nowNanos = nowNanos,
                        handActive = handActive,
                        unclearActive = unclearActive,
                        visibilityActive = visibilityActive,
                    )
                    when (graceDecision) {
                        LiveInteractionGrace.Decision.NONE -> Unit
                        LiveInteractionGrace.Decision.HAND_HIDING -> {
                            recordSubmission(voiceSession.onHandHiding(nowNanos))
                        }
                        LiveInteractionGrace.Decision.VISIBILITY_BLOCKED -> {
                            recordSubmission(voiceSession.onPageNotVisible(nowNanos))
                        }
                        LiveInteractionGrace.Decision.PAGE_NOT_CLEAR_AFTER_HAND -> {
                            recordSubmission(voiceSession.onPageNotClearAfterHand(nowNanos))
                        }
                        LiveInteractionGrace.Decision.UNCLEAR -> {
                            recordSubmission(voiceSession.onUnclearAfterGrace(nowNanos))
                        }
                    }
                    previousSessionState = newState
                    previousVisibilityBlocked = visibilityActive
                    waitingForHand = handActive
                    if (
                        events.isNotEmpty() ||
                        graceDecision != LiveInteractionGrace.Decision.NONE
                    ) {
                        android.util.Log.d(
                            "GraphTouchVoice",
                            "state=$newState events=${events.map { it::class.simpleName }} " +
                                "hand=$handActive visible=$visibilityActive unclear=$unclearActive " +
                                "decision=$graceDecision",
                        )
                    }
                },
                onError = { message ->
                    cameraError = message
                },
                onZoomChanged = { ratio, minRatio, maxRatio ->
                    zoomRatio = ratio
                    minZoomRatio = minRatio
                    maxZoomRatio = maxRatio
                },
                onPenObservation = { observation ->
                    val now = SystemClock.elapsedRealtimeNanos()
                    val previous = lastPenObservationAtNanos
                    if (previous > 0L && now > previous) {
                        val instant = 1_000_000_000.0 / (now - previous)
                        penUpdateRateHz = if (penUpdateRateHz <= 0.0) {
                            instant
                        } else {
                            0.8 * penUpdateRateHz + 0.2 * instant
                        }
                    }
                    lastPenObservationAtNanos = now
                    penObservation = observation
                },
            )
            sessionRef[0] = session
            preview.post {
                if (sessionRef[0] === session) {
                    session.start()
                }
            }
            onDispose {
                if (sessionRef[0] === session) {
                    sessionRef[0] = null
                }
                session.close()
            }
        }
    }

    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = { showResetConfirmation = false },
            title = { Text("Start a new sheet?") },
            text = {
                Text(
                    "Existing ink marks will become background and will not be detected again. " +
                        "Use this when the page moved or a new sheet is placed.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirmation = false
                        sessionRef[0]?.resetBaseline("User confirmed reset")
                    },
                ) {
                    Text("Reset baseline")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmation = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "GraphTouch Live Camera",
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = mode.sessionLabel,
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = spokenText ?: "Starting camera.",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = if (mode == ExerciseMode.START_PRACTICE) {
                            "Target: ${ExerciseLogic.targetVisibleText(exerciseState)}" +
                                if (exerciseState.targetReached) " · Correct" else ""
                        } else {
                            "Check a point"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (isPaused) {
                        Text(
                            text = "Voice paused",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = {
                        val submission = voiceSession.repeatLast()
                        recordSubmission(submission)
                    },
                    enabled = canRepeat,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                ) {
                    Text("Repeat", style = MaterialTheme.typography.titleLarge)
                }
                OutlinedButton(
                    onClick = {
                        if (isPaused) {
                            voiceSession.resume()
                            val submission = voiceSession.repeatLast()
                            recordSubmission(submission)
                            isPaused = voiceSession.isPaused
                        } else {
                            voiceSession.pause()
                            syncVoiceUi()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                ) {
                    Text(
                        text = if (isPaused) "Resume voice" else "Pause voice",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }

            if (!openCvReady) {
                Text(
                    text = if (openCvState is OpenCvState.Failed) {
                        openCvState.accessibleMessage
                    } else {
                        "OpenCV is initialising."
                    },
                    style = MaterialTheme.typography.bodyLarge,
                )
            } else {
                if (cameraError != null) {
                    Text(
                        text = "Camera error: $cameraError",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                    ) {
                        AndroidView(
                            factory = { context ->
                                PreviewView(context).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FIT_CENTER
                                    setBackgroundColor(AndroidColor.BLACK)
                                    keepScreenOn = true
                                }
                            },
                            update = { view ->
                                previewView = view
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .semantics {
                                    contentDescription =
                                        "Camera preview. Pinch with two fingers to zoom camera."
                                }
                                .pointerInput(sessionRef) {
                                    detectTransformGestures { _, _, zoomChange, _ ->
                                        if (zoomChange != 1f) {
                                            sessionRef[0]?.zoomBy(zoomChange)
                                            voiceSession.onAlignmentClear()
                                            voiceSession.silenceTransient()
                                        }
                                    }
                                },
                        )
                        if (debugBuild && penTrackingEnabled) {
                            val observation = penObservation
                            val location = observation?.imageLocation
                            if (observation != null &&
                                location != null &&
                                observation.uprightImageWidth > 0 &&
                                observation.uprightImageHeight > 0
                            ) {
                                Canvas(modifier = Modifier.matchParentSize()) {
                                    val imageWidth = observation.uprightImageWidth.toFloat()
                                    val imageHeight = observation.uprightImageHeight.toFloat()
                                    val scale = min(
                                        size.width / imageWidth,
                                        size.height / imageHeight,
                                    )
                                    val offsetX = (size.width - imageWidth * scale) / 2f
                                    val offsetY = (size.height - imageHeight * scale) / 2f
                                    val center = Offset(
                                        offsetX + location.x.toFloat() * scale,
                                        offsetY + location.y.toFloat() * scale,
                                    )
                                    drawCircle(
                                        color = Color(0xFF00E676),
                                        radius = 12.dp.toPx(),
                                        center = center,
                                        style = Stroke(width = 3.dp.toPx()),
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            sessionRef[0]?.zoomOut()
                            voiceSession.onAlignmentClear()
                            voiceSession.silenceTransient()
                        },
                        enabled = openCvReady && cameraError == null &&
                            zoomRatio > minZoomRatio + 0.01f,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp),
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    ) {
                        Text("Zoom out", style = MaterialTheme.typography.titleLarge)
                    }
                    Button(
                        onClick = {
                            sessionRef[0]?.zoomIn()
                            voiceSession.onAlignmentClear()
                            voiceSession.silenceTransient()
                        },
                        enabled = openCvReady && cameraError == null &&
                            zoomRatio < maxZoomRatio - 0.01f,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp),
                    ) {
                        Text("Zoom in", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Zoom ${"%.1f".format(zoomRatio)}x · pinch preview",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (zoomRatio > minZoomRatio + 0.01f) {
                        TextButton(
                            onClick = {
                                sessionRef[0]?.resetZoom()
                                voiceSession.onAlignmentClear()
                                voiceSession.silenceTransient()
                            },
                            enabled = openCvReady && cameraError == null,
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) {
                            Text("Reset zoom", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = when {
                                cameraError != null -> "Camera error"
                                waitingForHand -> "Hand on page — take your time"
                                else -> stateMessage(sessionState)
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        lastDot?.let { dot ->
                            Text(
                                text = compactDotText(dot),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }

                if (debugBuild) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "Debug pen-band tracking (no guidance)",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() },
                            )
                            OutlinedButton(
                                onClick = {
                                    val next = !penTrackingEnabled
                                    penTrackingEnabled = next
                                    penObservation = null
                                    penUpdateRateHz = 0.0
                                    lastPenObservationAtNanos = 0L
                                    sessionRef[0]?.setPenTrackingEnabled(next)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            ) {
                                Text(
                                    text = if (penTrackingEnabled) {
                                        "Disable pen tracking"
                                    } else {
                                        "Enable pen tracking"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            if (penTrackingEnabled) {
                                val observation = penObservation
                                Text(
                                    text = "State: ${observation?.state?.name ?: "WAITING"} · " +
                                        "update rate ${"%.1f".format(penUpdateRateHz)} Hz",
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                observation?.reason?.let { reason ->
                                    Text(
                                        text = "Reason: $reason",
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                                val location = observation?.imageLocation
                                Text(
                                    text = if (location != null) {
                                        "Band image px: (${"%.1f".format(location.x)}, " +
                                            "${"%.1f".format(location.y)}) · stride " +
                                            "${observation.quality.sampleStride}"
                                    } else {
                                        "Band image px: none"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                val page = observation?.pageMm
                                Text(
                                    text = if (page != null) {
                                        "Band page mm: (${"%.1f".format(page.x)}, " +
                                            "${"%.1f".format(page.y)})"
                                    } else {
                                        "Band page mm: unavailable"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                val source = observation?.geometrySource
                                Text(
                                    text = if (source != null) {
                                        "Transform: ${source.name} · age " +
                                            "${observation?.geometryAgeNanos?.div(1_000_000L) ?: 0} ms · " +
                                            "±${"%.2f".format(observation?.geometryUncertaintyMm ?: 0.0)} mm"
                                    } else {
                                        "Transform: none"
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }

                if (mode == ExerciseMode.START_PRACTICE) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Target controls", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TargetButton(
                                    label = "Target left",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        recordSubmission(
                                            voiceSession.adjustTarget(-1, 0, System.nanoTime()),
                                        )
                                    },
                                )
                                TargetButton(
                                    label = "Target right",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        recordSubmission(
                                            voiceSession.adjustTarget(1, 0, System.nanoTime()),
                                        )
                                    },
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TargetButton(
                                    label = "Target up",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        recordSubmission(
                                            voiceSession.adjustTarget(0, 1, System.nanoTime()),
                                        )
                                    },
                                )
                                TargetButton(
                                    label = "Target down",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        recordSubmission(
                                            voiceSession.adjustTarget(0, -1, System.nanoTime()),
                                        )
                                    },
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    recordSubmission(
                                        voiceSession.setDirectionsEnabled(
                                            !exerciseState.directionsEnabled,
                                            System.nanoTime(),
                                        ),
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            ) {
                                Text(
                                    text = if (exerciseState.directionsEnabled) {
                                        "Directions: on"
                                    } else {
                                        "Directions: off"
                                    },
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        checkNowPending = true
                        sessionRef[0]?.requestCheckNow()
                    },
                    enabled = openCvReady && cameraError == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                ) {
                    Text("Check now", style = MaterialTheme.typography.titleLarge)
                }

                OutlinedButton(
                    onClick = { showResetConfirmation = true },
                    enabled = openCvReady && cameraError == null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                ) {
                    Text(
                        text = "New sheet / Reset baseline",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                if (speechStatus !is SpeechEngineStatus.Ready) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = speechStatus.visibleMessage,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (
                                speechStatus is SpeechEngineStatus.Unavailable ||
                                speechStatus is SpeechEngineStatus.OfflineVoiceMissing
                            ) {
                                Button(
                                    onClick = {
                                        lastCueSpoken = false
                                        speechStatus = SpeechEngineStatus.Initializing
                                        speechOutput.retry()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp),
                                ) {
                                    Text("Retry voice", style = MaterialTheme.typography.titleLarge)
                                }
                            }
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ),
            ) {
                Text("Back", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun TargetButton(
    label: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.onBackground,
        ),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Suppress("DEPRECATION")
private fun View.announceCue(message: String) {
    announceForAccessibility(message)
}

private fun stateMessage(state: LiveSessionState): String = when (state) {
    LiveSessionState.SEARCHING -> "Looking for page"
    LiveSessionState.STABILIZING -> "Hold steady"
    LiveSessionState.READY -> "Page ready"
    LiveSessionState.CHANGE_OR_OCCLUSION -> "Hold steady"
    LiveSessionState.CLEAR_CANDIDATE -> "Checking dot"
    LiveSessionState.TRACKING_LOST -> "Page not fully visible"
    LiveSessionState.UNCERTAIN -> "Dot unclear"
    LiveSessionState.NEEDS_RESET -> "Press New sheet"
}

private fun compactDotText(dot: ObservedDot): String {
    val graph = dot.positionMm.toGraphPoint()
    val kind = when (val classification = dot.classification) {
        is GridClassification.OnIntersection ->
            "intersection (${classification.intersection.gx}, ${classification.intersection.gy})"
        is GridClassification.BetweenIntersections -> "between intersections"
        is GridClassification.Outside -> "outside grid"
    }
    return "Last dot: (${"%.2f".format(graph.gx)}, ${"%.2f".format(graph.gy)}) · $kind"
}
