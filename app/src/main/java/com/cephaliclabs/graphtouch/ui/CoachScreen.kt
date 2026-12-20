package com.cephaliclabs.graphtouch.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cephaliclabs.graphtouch.coach.*
import com.cephaliclabs.graphtouch.speech.AndroidTextToSpeechOutput
import com.cephaliclabs.graphtouch.speech.SpeechEngineStatus

private const val QUESTION = "Draw both axes?"

@Composable
internal fun CoachScreen(exit: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    var width by rememberSaveable { mutableStateOf("210") }
    var height by rememberSaveable { mutableStateOf("297") }
    var pitch by rememberSaveable { mutableStateOf("20") }
    var expression by rememberSaveable { mutableStateOf("y=x") }
    var lesson by remember { mutableStateOf<Plot?>(null) }
    var pending by remember { mutableStateOf<Plot?>(null) }
    var cue by remember { mutableStateOf(Cue(QUESTION)) }
    var status by remember { mutableStateOf<SpeechEngineStatus>(SpeechEngineStatus.Initializing) }
    val voice = remember(context) { AndroidTextToSpeechOutput(context) { status = it } }
    val speech = remember { CuePolicy() }
    var listening by remember { mutableStateOf(false) }
    var denied by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf<CoachCamera?>(null) }
    val preview = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
            contentDescription = "Live rear camera"
        }
    }
    var wide by remember { mutableStateOf(false) }
    var hasWide by remember { mutableStateOf(false) }
    val overlay = remember { mutableStateOf<Overlay?>(null) }
    val bandVisible by remember { derivedStateOf { overlay.value?.band != null } }
    val steering by remember { derivedStateOf { overlay.value?.destination != null } }
    val canGuideAgain by remember { derivedStateOf { overlay.value?.canGuideAgain == true } }
    var locked by remember { mutableStateOf(false) }
    var relative by remember { mutableStateOf(false) }
    val recognizer = remember(context) {
        if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }.getOrNull()
        } else null
    }
    fun announce(next: Cue, force: Boolean = false) {
        cue = next
        val now = SystemClock.elapsedRealtime()
        if (speech.allow(next, now, voice.isSpeaking, force)) voice.speak(next.text, "coach-$now")
    }
    fun stop() {
        voice.stop()
        wide = false
        locked = false
        lesson = null
        pending = null
        cue = Cue(QUESTION)
    }
    DisposableEffect(voice, recognizer) {
        onDispose {
            recognizer?.destroy()
            voice.shutdown()
        }
    }
    LifecycleStartEffect(Unit, lifecycleOwner = owner) {
        onStopOrDispose {
            listening = false
            recognizer?.cancel()
            voice.stop()
            if (lesson != null) stop()
        }
    }
    LaunchedEffect(status) { if (status.isReady) announce(cue, true) }
    BackHandler { if (lesson == null) exit() else stop() }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted && pending != null) {
            lesson = pending
            announce(Cue("Lift pen."), true)
        } else if (!granted) announce(Cue("Allow camera access in app settings to plot."), true)
        pending = null
    }
    fun start(axes: Boolean) {
        pending = runCatching {
            plot(width.toDoubleOrNull() ?: 0.0, height.toDoubleOrNull() ?: 0.0,
                pitch.toDoubleOrNull() ?: 0.0, expression, axes)
        }.getOrElse {
            announce(Cue(it.message ?: "Check your inputs."), true)
            return
        }
        camera.launch(Manifest.permission.CAMERA)
    }
    val mic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted || recognizer == null) {
            announce(Cue("Use the yes or no buttons instead."), true)
        } else {
            voice.stop()
            listening = true
            recognizer.setRecognitionListener(AxisListener { answer ->
                if (listening) {
                    listening = false
                    if (answer == null) announce(Cue("No clear answer. Try again or use the buttons."), true)
                    else start(answer)
                }
            })
            recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-US")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            })
        }
    }
    val active = lesson
    if (active != null && !cue.done) {
        DisposableEffect(active, owner, wide) {
            val previous = view.keepScreenOn
            view.keepScreenOn = true
            val session = CoachCamera(context, owner, view.display.rotation, active, preview, wide,
                onWideAvailable = { hasWide = it }, draw = {
                    overlay.value = it
                    locked = it?.locked == true
                    relative = it?.relative == true
                }) { announce(it) }
            running = session
            onDispose {
                running = null
                overlay.value = null
                session.close()
                view.keepScreenOn = previous
            }
        }
    }
    Scaffold { padding ->
        val scroll = key(active) { rememberScrollState() }
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(scroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (active == null) "GraphTouch · Plot on paper" else if (relative) "Visible area · graph units" else if (locked) "Paper locked" else "Frame your paper", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
            if (active != null && !cue.done) {
                Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color.Black)) {
                    AndroidView(factory = { preview }, modifier = Modifier.matchParentSize())
                    Canvas(Modifier.matchParentSize()) {
                        val geometry = overlay.value ?: return@Canvas
                        val points = geometry.corners
                        val color = if (geometry.locked) Color(0xff00ffb0) else Color.Yellow
                        for (i in points.indices step 2) {
                            val j = (i + 2) % points.size
                            val a = Offset(points[i], points[i + 1])
                            val b = Offset(points[j], points[j + 1])
                            drawLine(Color.Black, a, b, 5.dp.toPx())
                            drawLine(color, a, b, 3.dp.toPx())
                            drawCircle(color, 5.dp.toPx(), a)
                        }
                        geometry.destination?.let {
                            val center = Offset(it[0], it[1])
                            drawCircle(Color.Black, 8.dp.toPx(), center)
                            drawCircle(Color.Yellow, 6.dp.toPx(), center)
                            drawCircle(Color.Black, 2.dp.toPx(), center)
                        }
                        geometry.band?.let {
                            val center = Offset(it[0], it[1])
                            drawCircle(Color.Black, 12.dp.toPx(), center, style = Stroke(5.dp.toPx()))
                            drawCircle(Color.Cyan, 12.dp.toPx(), center, style = Stroke(3.dp.toPx()))
                        }
                    }
                }
                if (locked && steering) Text(if (bandVisible) "Band tracked · cyan ring" else
                    "Band not tracked · yellow marks the goal", style = MaterialTheme.typography.bodyMedium)
                if (hasWide && !locked) Action(if (wide) "Use standard camera" else "Use wider view") { wide = !wide }
            }
            if (active == null) {
                Text("Point the phone straight down at a light sheet on a darker surface. Keep the phone top away from you. Wrap bright green tape close to the pen tip.")
                OutlinedTextField(expression, { expression = it }, label = { Text("Equation or points") }, modifier = Modifier.fillMaxWidth())
                Text("Use y=2x^2-1 or 1,2; 2,3. Equations use visible whole-number X values. A4 dimensions below are editable.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(width, { width = it }, Modifier.weight(1f), label = { Text("Width mm") }, singleLine = true)
                    OutlinedTextField(height, { height = it }, Modifier.weight(1f), label = { Text("Height mm") }, singleLine = true)
                }
                OutlinedTextField(pitch, { pitch = it }, Modifier.fillMaxWidth(), label = { Text("Millimetres per unit") }, singleLine = true)
                Text(QUESTION, style = MaterialTheme.typography.titleLarge)
                if (recognizer != null) Action(if (listening) "Listening…" else "Answer by voice: yes or no", !listening) {
                    mic.launch(Manifest.permission.RECORD_AUDIO)
                }
                Action("Yes, draw axes", !listening) { start(true) }
                Action("No, mark origin and points", !listening) { start(false) }
                Text("Follow one direction at a time. Nudge means a tiny move. On “Dot now”, make a solid 2–3 mm dot, then lift your hand and pen away. The first dot calibrates your pen.")
                if (denied) Action("Open app settings") {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
                }
            }
            if (active != null || cue.text != QUESTION) {
                Text(cue.text, style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { if (!status.isReady && !cue.quiet) liveRegion = LiveRegionMode.Polite })
            }
            if (!status.isReady) {
                Text(status.visibleMessage, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Action("Retry voice") { voice.retry() }
            }
            Action("Repeat guidance", !listening) { announce(cue, true) }
            if (running != null) {
                if (canGuideAgain) {
                    Action("Guide me to this dot again") { running?.guideAgain() }
                }
                Action("Retry mark · keep ink and reframe") { running?.retryMark() }
            }
            Action(if (active == null) "Back" else "End lesson") { if (active == null) exit() else stop() }
        }
    }
}

@Composable
private fun Action(label: String, enabled: Boolean = true, click: () -> Unit) {
    Button(onClick = click, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

private class AxisListener(val answer: (Boolean?) -> Unit) : RecognitionListener {
    override fun onResults(results: Bundle?) {
        val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
        answer(when (text?.lowercase()?.trim(' ', '.', '!', '?')) {
            "yes", "with line", "with lines" -> true
            "no", "without line", "without lines" -> false
            else -> null
        })
    }
    override fun onError(error: Int) = answer(null)
    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit
}
