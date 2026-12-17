package com.cephaliclabs.graphtouch.camera

enum class CameraAccessState {
    NOT_REQUESTED,
    GRANTED,
    DENIED_CAN_ASK_AGAIN,
    DENIED_PERMANENTLY,
}

/**
 * Pure Kotlin policy for camera permission UI state.
 *
 * Platform permission checks feed events into this policy so transitions remain testable
 * without Android framework dependencies.
 */
object CameraAccessPolicy {
    fun afterInitialCheck(granted: Boolean): CameraAccessState =
        if (granted) CameraAccessState.GRANTED else CameraAccessState.NOT_REQUESTED

    fun afterPermissionResult(granted: Boolean, canAskAgain: Boolean): CameraAccessState =
        when {
            granted -> CameraAccessState.GRANTED
            canAskAgain -> CameraAccessState.DENIED_CAN_ASK_AGAIN
            else -> CameraAccessState.DENIED_PERMANENTLY
        }

    fun afterResume(
        current: CameraAccessState,
        granted: Boolean,
        canAskAgain: Boolean,
    ): CameraAccessState =
        when {
            granted -> CameraAccessState.GRANTED
            current == CameraAccessState.NOT_REQUESTED -> CameraAccessState.NOT_REQUESTED
            current == CameraAccessState.GRANTED -> CameraAccessState.NOT_REQUESTED
            canAskAgain -> CameraAccessState.DENIED_CAN_ASK_AGAIN
            else -> CameraAccessState.DENIED_PERMANENTLY
        }

    fun requiresSettingsAction(state: CameraAccessState): Boolean =
        state == CameraAccessState.DENIED_PERMANENTLY

    fun statusMessage(state: CameraAccessState): String =
        when (state) {
            CameraAccessState.NOT_REQUESTED ->
                "Camera access has not been requested yet. Choose an action to continue."
            CameraAccessState.GRANTED ->
                "Camera permission granted. No camera preview or dot detection is active yet."
            CameraAccessState.DENIED_CAN_ASK_AGAIN ->
                "Camera access is needed to inspect the page. You can allow it when prompted."
            CameraAccessState.DENIED_PERMANENTLY ->
                "Camera access is blocked. Open GraphTouch settings and allow Camera, then return."
        }
}
