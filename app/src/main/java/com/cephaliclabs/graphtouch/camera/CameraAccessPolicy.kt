package com.cephaliclabs.graphtouch.camera

enum class CameraAccessState {
    NOT_REQUESTED,
    GRANTED,
    DENIED,
}

/**
 * Pure Kotlin policy for camera permission UI state.
 *
 * Platform permission checks feed events into this policy so transitions remain testable
 * without Android framework dependencies. A denial never becomes a dead end: the user can
 * always retry the system request and is also offered app-settings recovery, because
 * shouldShowRequestPermissionRationale cannot reliably distinguish a dismissed dialog,
 * "Ask every time", and a permanent denial.
 */
object CameraAccessPolicy {
    fun afterInitialCheck(granted: Boolean): CameraAccessState =
        if (granted) CameraAccessState.GRANTED else CameraAccessState.NOT_REQUESTED

    fun afterPermissionResult(granted: Boolean): CameraAccessState =
        if (granted) CameraAccessState.GRANTED else CameraAccessState.DENIED

    fun afterResume(
        current: CameraAccessState,
        granted: Boolean,
    ): CameraAccessState =
        when {
            granted -> CameraAccessState.GRANTED
            current == CameraAccessState.NOT_REQUESTED -> CameraAccessState.NOT_REQUESTED
            else -> CameraAccessState.DENIED
        }

    fun shouldOfferSettingsRecovery(state: CameraAccessState): Boolean =
        state == CameraAccessState.DENIED

    fun statusMessage(state: CameraAccessState): String =
        when (state) {
            CameraAccessState.NOT_REQUESTED ->
                "Camera access has not been requested yet. Choose an action to continue."
            CameraAccessState.GRANTED ->
                "Camera permission granted. No camera preview or dot detection is active yet."
            CameraAccessState.DENIED ->
                "Camera access is denied. Choose an action to try again, or open app settings to allow Camera."
        }
}
