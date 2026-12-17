package com.cephaliclabs.graphtouch.vision

import org.opencv.android.OpenCVLoader

/**
 * Initialises the locally packaged OpenCV native library and retains an explicit result
 * so the UI never has to assume OpenCV is available.
 */
object OpenCvRuntime {
    @Volatile
    var state: OpenCvState = OpenCvState.Initializing
        private set

    @Synchronized
    fun initialize(): OpenCvState {
        val current = state
        if (current is OpenCvState.Ready) return current

        state = try {
            if (OpenCVLoader.initLocal()) {
                OpenCvState.Ready(OpenCVLoader.OPENCV_VERSION)
            } else {
                OpenCvState.Failed("OpenCVLoader.initLocal() returned false")
            }
        } catch (error: Throwable) {
            OpenCvState.Failed(
                "${error.javaClass.simpleName}: ${error.message ?: "no message"}",
            )
        }
        return state
    }
}
