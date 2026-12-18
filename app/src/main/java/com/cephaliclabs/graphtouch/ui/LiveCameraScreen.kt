package com.cephaliclabs.graphtouch.ui

import android.graphics.Color as AndroidColor
import android.view.View
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.Modifier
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
    var lastEventText by remember { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }
    var baselineActive by remember { mutableStateOf(false) }
    var waitingForHand by remember { mutableStateOf(false) }
    var checkNowPending by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableStateOf(1f) }
    var minZoomRatio by remember { mutableStateOf(1f) }
    var maxZoomRatio by remember { mutableStateOf(8f) }
    val interactionGrace = remember { LiveInteractionGrace() }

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
            val replay = voiceSession.repeatLast()
            recordSubmission(replay)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                sessionRef[0]?.onHostStopped("App backgrounded")
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(previewView, lifecycleOwner, openCvReady) {
        val view = previewView
        if (view == null || !openCvReady) {
            onDispose {}
        } else {
            val session = LiveCameraSession(
                context = context,
                lifecycleOwner = lifecycleOwner,
                previewView = view,
                onUpdate = { newState, events, status ->
                    sessionState = newState
                    frameStatus = status
                    cameraError = null
                    val nowNanos = System.nanoTime()
                    val handActive = status?.largeForeground == true
                    val visibilityActive = baselineActive &&
                        !handActive &&
                        status?.rectificationFailure != null
                    val unclearActive = baselineActive &&
                        newState == LiveSessionState.UNCERTAIN
                    var handledMeaningful = false
                    events.forEach { event ->
                        when (event) {
                            is LiveSessionEvent.PageReady -> {
                                handledMeaningful = true
                                baselineActive = true
                                interactionGrace.reset()
                                voiceSession.onAlignmentClear()
                                lastEventText = "Page ready. You can write one new dot."
                                recordSubmission(
                                    voiceSession.onPageReady(event.frameId, nowNanos),
                                )
                            }
                            is LiveSessionEvent.DotAccepted -> {
                                handledMeaningful = true
                                interactionGrace.reset()
                                voiceSession.onAlignmentClear()
                                lastDot = event.dot
                                lastEventText = "New dot accepted."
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
                                lastEventText = "Uncertain: ${event.reason}"
                                if (checkNowPending) {
                                    interactionGrace.resetUnclear()
                                    recordSubmission(
                                        voiceSession.onUncertain(event.frameId, nowNanos),
                                    )
                                }
                                // During writing/changing frames keep quiet: the interaction
                                // grace policy speaks a clear explanation only after the hand
                                // has had time to finish and the view is still unclear.
                            }
                            is LiveSessionEvent.TrackingLost -> {
                                handledMeaningful = true
                                lastEventText = "Tracking lost: ${event.reason}"
                                if (!handActive && !visibilityActive) {
                                    val cue = status?.framingCue
                                    val orientationCue = if (cue is FramingCue.RotateUpright) {
                                        cue
                                    } else {
                                        null
                                    }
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
                                lastEventText = event.reason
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
                                lastEventText = "Baseline reset. Existing marks are now background; show a clear sheet."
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
                                lastEventText = "Camera restarted (${event.reason}). Baseline cleared."
                                recordSubmission(
                                    voiceSession.onCameraRestarted(
                                        event.generation,
                                        nowNanos,
                                    ),
                                )
                            }
                            is LiveSessionEvent.CheckNowNoInk -> {
                                handledMeaningful = true
                                lastEventText = "Check now: no new ink found."
                                recordSubmission(
                                    voiceSession.onCheckNowNoInk(event.frameId, nowNanos),
                                )
                            }
                            is LiveSessionEvent.CheckNowNotSafe -> {
                                handledMeaningful = true
                                lastEventText = "Check now: ${event.reason}"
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
                            lastEventText =
                                "Hand is on the page. Take your time to draw the dot, then move your hand clear."
                            recordSubmission(voiceSession.onHandHiding(nowNanos))
                        }
                        LiveInteractionGrace.Decision.VISIBILITY_BLOCKED -> {
                            lastEventText =
                                "The whole page is not visible. If your hand is clear, centre it."
                            recordSubmission(voiceSession.onPageNotVisible(nowNanos))
                        }
                        LiveInteractionGrace.Decision.PAGE_NOT_CLEAR_AFTER_HAND -> {
                            lastEventText =
                                "If your hand is clear, the page is not clear or not centred."
                            recordSubmission(voiceSession.onPageNotClearAfterHand(nowNanos))
                        }
                        LiveInteractionGrace.Decision.UNCLEAR -> {
                            lastEventText = "Page is not clear enough to read a dot yet."
                            recordSubmission(voiceSession.onUnclearAfterGrace(nowNanos))
                        }
                    }
                    if (
                        events.isNotEmpty() ||
                        graceDecision != LiveInteractionGrace.Decision.NONE ||
                        visibilityActive
                    ) {
                        android.util.Log.d(
                            "GraphTouchVoice",
                            "state=$newState events=${events.map { it::class.simpleName }} " +
                                "hand=$handActive visible=$visibilityActive unclear=$unclearActive " +
                                "decision=$graceDecision",
                        )
                    }
                    waitingForHand = handActive
                },
                onError = { message ->
                    cameraError = message
                },
                onZoomChanged = { ratio, minRatio, maxRatio ->
                    zoomRatio = ratio
                    minZoomRatio = minRatio
                    maxZoomRatio = maxRatio
                },
            )
            sessionRef[0] = session
            view.post {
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
                    "Existing ink marks on the sheet will become part of the new background " +
                        "and will not be detected again. Use this when the page moved or a " +
                        "new sheet is placed.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirmation = false
                        lastEventText = "Resetting baseline..."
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
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "GraphTouch Live Camera",
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "${mode.sessionLabel} · ${mode.title}",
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
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Voice guidance",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = spokenText ?: "No spoken message yet. Keep the sheet visible under the camera.",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = if (mode == ExerciseMode.START_PRACTICE) {
                            "Target: ${ExerciseLogic.targetVisibleText(exerciseState)}" +
                                if (exerciseState.targetReached) " · Correct" else ""
                        } else {
                            "No target · checking any new dot"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (isPaused) {
                        Text(
                            text = "Voice is paused. Automatic feedback will stay silent until you resume.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        val submission = voiceSession.repeatLast()
                        recordSubmission(submission)
                        if (submission.suppressed) {
                            lastEventText = "Nothing to repeat yet."
                        }
                    },
                    enabled = canRepeat,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                ) {
                    Text(
                        text = "Repeat",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (isPaused) {
                            voiceSession.resume()
                            val submission = voiceSession.repeatLast()
                            recordSubmission(submission)
                            isPaused = voiceSession.isPaused
                            lastEventText = "Voice resumed."
                        } else {
                            voiceSession.pause()
                            syncVoiceUi()
                            lastEventText = "Voice paused."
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        sessionRef[0]?.zoomOut()
                        voiceSession.onAlignmentClear()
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
                    Text(
                        text = "Zoom out",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Button(
                    onClick = {
                        sessionRef[0]?.zoomIn()
                        voiceSession.onAlignmentClear()
                    },
                    enabled = openCvReady && cameraError == null &&
                        zoomRatio < maxZoomRatio - 0.01f,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp),
                ) {
                    Text(
                        text = "Zoom in",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            Text(
                text = "Camera zoom: ${"%.1f".format(zoomRatio)}x. " +
                    "Pinch the preview with two fingers or use Zoom out / Zoom in. " +
                    "Keep all four page corners inside the view.",
                style = MaterialTheme.typography.bodyLarge,
            )
            if (zoomRatio > minZoomRatio + 0.01f) {
                OutlinedButton(
                    onClick = {
                        sessionRef[0]?.resetZoom()
                        voiceSession.onAlignmentClear()
                    },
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
                        text = "Reset zoom",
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
                if (cameraError == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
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
                                        }
                                    }
                                },
                        )
                    }
                }

                val statusText = buildString {
                    if (cameraError != null) {
                        append("Camera error: $cameraError")
                    } else {
                        append(stateMessage(sessionState))
                    }
                    frameStatus?.rectificationFailure?.let { failure ->
                        append("\nPage not fully readable: $failure")
                    }
                    if (waitingForHand) {
                        append(
                            "\nHand or pen is on the page. Take your time; I will read the dot after you move your hand clear.",
                        )
                    }
                    frameStatus?.let { status ->
                        if (status.largeForeground) {
                            append("\nLarge foreground or hand/pen is covering the page.")
                        }
                        if (status.blurry) {
                            append("\nImage is blurry or low quality.")
                        }
                        if (status.motionDetected) {
                            append("\nPage movement detected.")
                        }
                        if (status.inkSummary.isNotBlank()) {
                            append("\nInk check: ${status.inkSummary}")
                        }
                    }
                    lastEventText?.let { eventText ->
                        append("\n$eventText")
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
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Camera and session status",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        lastDot?.let { dot ->
                            Text(
                                text = acceptedDotText(dot),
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
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Target controls",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    recordSubmission(
                                        voiceSession.adjustTarget(
                                            -1,
                                            0,
                                            System.nanoTime(),
                                        ),
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            ) {
                                Text("Target left", style = MaterialTheme.typography.titleMedium)
                            }
                            OutlinedButton(
                                onClick = {
                                    recordSubmission(
                                        voiceSession.adjustTarget(
                                            1,
                                            0,
                                            System.nanoTime(),
                                        ),
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            ) {
                                Text("Target right", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    recordSubmission(
                                        voiceSession.adjustTarget(
                                            0,
                                            1,
                                            System.nanoTime(),
                                        ),
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            ) {
                                Text("Target up", style = MaterialTheme.typography.titleMedium)
                            }
                            OutlinedButton(
                                onClick = {
                                    recordSubmission(
                                        voiceSession.adjustTarget(
                                            0,
                                            -1,
                                            System.nanoTime(),
                                        ),
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp),
                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onBackground,
                                ),
                            ) {
                                Text("Target down", style = MaterialTheme.typography.titleMedium)
                            }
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
                                    "Movement directions: on"
                                } else {
                                    "Movement directions: off"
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
                    lastEventText = "Checking current view..."
                    sessionRef[0]?.requestCheckNow()
                },
                enabled = cameraError == null && openCvReady,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(
                    text = "Check now",
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            OutlinedButton(
                onClick = { showResetConfirmation = true },
                enabled = cameraError == null && openCvReady,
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

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Voice status",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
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
                            Text(
                                text = "Retry voice",
                                style = MaterialTheme.typography.titleLarge,
                            )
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
                Text(
                    text = "Back",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun View.announceCue(message: String) {
    announceForAccessibility(message)
}

private fun stateMessage(state: LiveSessionState): String = when (state) {
    LiveSessionState.SEARCHING ->
        "Searching for the whole worksheet. Keep the sheet steady and fully in view."
    LiveSessionState.STABILIZING ->
        "Hold steady. Checking page stability and clarity."
    LiveSessionState.READY ->
        "Page ready. You can write one new dot."
    LiveSessionState.CHANGE_OR_OCCLUSION ->
        "Page change or occlusion detected. Keep the sheet still and clear your hand or pen."
    LiveSessionState.CLEAR_CANDIDATE ->
        "Checking a clear candidate mark. Hold steady."
    LiveSessionState.TRACKING_LOST ->
        "Part of the page is covered or outside the camera view. Move your hand clear and keep the whole sheet visible; no reset is needed unless the page itself changed."
    LiveSessionState.UNCERTAIN ->
        "Ink result is unclear or ambiguous. Clear the page, hold steady, or press Check now."
    LiveSessionState.NEEDS_RESET ->
        "Page moved or stayed out of registration. Press New sheet / Reset baseline; existing dots will become background."
}

private fun acceptedDotText(dot: ObservedDot): String {
    val graph = dot.positionMm.toGraphPoint()
    val classification = when (val classification = dot.classification) {
        is GridClassification.OnIntersection ->
            "intersection (${classification.intersection.gx}, ${classification.intersection.gy})"
        is GridClassification.BetweenIntersections -> "between intersections"
        is GridClassification.Outside -> "outside grid"
    }
    return "Last accepted dot: page (${"%.1f".format(dot.positionMm.x)}, " +
        "${"%.1f".format(dot.positionMm.y)}) mm; graph (${"%.2f".format(graph.gx)}, " +
        "${"%.2f".format(graph.gy)}); $classification"
}
