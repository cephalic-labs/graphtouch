package com.cephaliclabs.graphtouch.vision

/**
 * Result of local OpenCV initialisation, exposed explicitly to the UI.
 */
sealed interface OpenCvState {
    val accessibleMessage: String

    data object Initializing : OpenCvState {
        override val accessibleMessage: String = "OpenCV is initialising."
    }

    data class Ready(val version: String) : OpenCvState {
        override val accessibleMessage: String = "OpenCV $version is ready."
    }

    data class Failed(val reason: String) : OpenCvState {
        override val accessibleMessage: String = "OpenCV unavailable: $reason"
    }
}
