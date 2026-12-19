package com.cephaliclabs.graphtouch.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cephaliclabs.graphtouch.camera.CameraAccessPolicy
import com.cephaliclabs.graphtouch.camera.CameraAccessState
import com.cephaliclabs.graphtouch.exercise.ExerciseMode
import com.cephaliclabs.graphtouch.vision.OpenCvRuntime
import com.cephaliclabs.graphtouch.vision.OpenCvState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GraphTouchApp() {
    val context = LocalContext.current
    val view = LocalView.current

    var accessState by rememberSaveable {
        mutableStateOf(
            CameraAccessPolicy.afterInitialCheck(
                granted = context.hasCameraPermission(),
            ),
        )
    }
    var selectedMode by rememberSaveable { mutableStateOf<ExerciseMode?>(null) }
    var activeCameraMode by rememberSaveable { mutableStateOf<ExerciseMode?>(null) }
    var pendingPermissionMode by rememberSaveable { mutableStateOf<ExerciseMode?>(null) }
    var feedbackMessage by rememberSaveable { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val wasDenied = accessState == CameraAccessState.DENIED
        accessState = CameraAccessPolicy.afterPermissionResult(granted)
        if (granted) {
            feedbackMessage = null
            pendingPermissionMode?.let { mode ->
                activeCameraMode = mode
                pendingPermissionMode = null
            }
        } else if (wasDenied) {
            val message = "Camera permission was denied again."
            val alreadyShown = feedbackMessage == message
            feedbackMessage = message
            if (alreadyShown) {
                view.announceStatusMessage(message)
            }
        } else {
            feedbackMessage = null
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val granted = context.hasCameraPermission()
                accessState = CameraAccessPolicy.afterResume(
                    current = accessState,
                    granted = granted,
                )
                if (granted) {
                    feedbackMessage = null
                    pendingPermissionMode?.let { mode ->
                        activeCameraMode = mode
                        pendingPermissionMode = null
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val openCvState by produceState<OpenCvState>(
        initialValue = OpenCvRuntime.state,
    ) {
        value = withContext(Dispatchers.IO) {
            OpenCvRuntime.initialize()
        }
    }

    val selectMode: (ExerciseMode) -> Unit = { mode ->
        selectedMode = mode
        if (context.hasCameraPermission()) {
            accessState = CameraAccessState.GRANTED
            feedbackMessage = null
            pendingPermissionMode = null
            activeCameraMode = mode
        } else {
            feedbackMessage = null
            pendingPermissionMode = mode
            // Always allow the system request to run again: a dismissed dialog,
            // "Ask every time", and a blocked prompt must not become a dead end.
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val openAppSettings: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    val accessStatusText = buildString {
        append(CameraAccessPolicy.statusMessage(accessState))
        selectedMode?.let { mode ->
            append("\nSelected action: ${mode.title}.")
        }
        feedbackMessage?.let { feedback ->
            append("\n$feedback")
        }
    }

    if (activeCameraMode != null) {
        LiveCameraScreen(
            mode = activeCameraMode!!,
            openCvState = openCvState,
            onBack = { activeCameraMode = null },
        )
    } else {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "GraphTouch",
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = "Cephalic Labs",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                Text(
                    text = "Offline worksheet dot checker. Camera permission is requested only when you choose an action.",
                    style = MaterialTheme.typography.bodyLarge,
                )

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { selectMode(ExerciseMode.START_PRACTICE) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                    ) {
                        Text(
                            text = ExerciseMode.START_PRACTICE.title,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }

                    OutlinedButton(
                        onClick = { selectMode(ExerciseMode.CHECK_A_POINT) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onBackground,
                        ),
                    ) {
                        Text(
                            text = ExerciseMode.CHECK_A_POINT.title,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }

                    if (CameraAccessPolicy.shouldOfferSettingsRecovery(accessState)) {
                        Button(
                            onClick = openAppSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary,
                            ),
                        ) {
                            Text(
                                text = "Open app settings",
                                style = MaterialTheme.typography.titleLarge,
                            )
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
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Status",
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = accessStatusText,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                        Text(
                            text = openCvState.accessibleMessage,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.CAMERA,
    ) == PackageManager.PERMISSION_GRANTED

@Suppress("DEPRECATION")
private fun View.announceStatusMessage(message: String) {
    announceForAccessibility(message)
}
