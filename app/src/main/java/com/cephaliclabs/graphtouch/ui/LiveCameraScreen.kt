package com.cephaliclabs.graphtouch.ui

import android.graphics.Color as AndroidColor
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cephaliclabs.graphtouch.camera.LiveCameraSession
import com.cephaliclabs.graphtouch.camera.LiveFrameStatus
import com.cephaliclabs.graphtouch.camera.LiveSessionEvent
import com.cephaliclabs.graphtouch.camera.LiveSessionState
import com.cephaliclabs.graphtouch.camera.ObservedDot
import com.cephaliclabs.graphtouch.exercise.ExerciseMode
import com.cephaliclabs.graphtouch.geometry.GridClassification
import com.cephaliclabs.graphtouch.vision.OpenCvState

@Composable
fun LiveCameraScreen(
    mode: ExerciseMode,
    openCvState: OpenCvState,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sessionRef = remember { arrayOfNulls<LiveCameraSession>(1) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var sessionState by remember { mutableStateOf(LiveSessionState.SEARCHING) }
    var frameStatus by remember { mutableStateOf<LiveFrameStatus?>(null) }
    var lastDot by remember { mutableStateOf<ObservedDot?>(null) }
    var lastEventText by remember { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }

    val openCvReady = openCvState is OpenCvState.Ready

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
                    events.forEach { event ->
                        when (event) {
                            is LiveSessionEvent.PageReady -> {
                                lastEventText = "Page ready. You can write one new dot."
                            }
                            is LiveSessionEvent.DotAccepted -> {
                                lastDot = event.dot
                                lastEventText = "New dot accepted."
                            }
                            is LiveSessionEvent.Uncertain -> {
                                lastEventText = "Uncertain: ${event.reason}"
                            }
                            is LiveSessionEvent.TrackingLost -> {
                                lastEventText = "Tracking lost: ${event.reason}"
                            }
                            is LiveSessionEvent.ResetRequired -> {
                                lastEventText = event.reason
                            }
                            is LiveSessionEvent.BaselineReset -> {
                                lastDot = null
                                frameStatus = null
                                lastEventText = "Baseline reset. Existing marks are now background; show a clear sheet."
                            }
                            is LiveSessionEvent.CameraRestarted -> {
                                lastDot = null
                                frameStatus = null
                                lastEventText = "Camera restarted (${event.reason}). Baseline cleared."
                            }
                            is LiveSessionEvent.CheckNowNoInk -> {
                                lastEventText = "Check now: no new ink found."
                            }
                            is LiveSessionEvent.CheckNowNotSafe -> {
                                lastEventText = "Check now: ${event.reason}"
                            }
                        }
                    }
                },
                onError = { message ->
                    cameraError = message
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
            title = { Text("Reset baseline?") },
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
                    text = "Mode: ${mode.title}",
                    style = MaterialTheme.typography.titleMedium,
                )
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp),
                    )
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
                            text = "Status",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        lastDot?.let { dot ->
                            Text(
                                text = acceptedDotText(dot),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }

                Button(
                    onClick = {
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
