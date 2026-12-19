package com.cephaliclabs.graphtouch.camera

data class LiveFrameStatus(
    val frameId: Long? = null,
    val rectificationFailure: String? = null,
    val geometryStable: Boolean = false,
    val blurry: Boolean = false,
    val largeForeground: Boolean = false,
    val motionDetected: Boolean = false,
    val motionFraction: Double = 0.0,
    val foregroundFraction: Double = 0.0,
    val sharpnessLaplacianGray: Double = 0.0,
    val inkSummary: String = "",
    val framingCue: FramingCue? = null,
    val pageOrientation: PageOrientation = PageOrientation.UNKNOWN,
)

data class SessionUpdate(
    val state: LiveSessionState,
    val events: List<LiveSessionEvent>,
    val frameStatus: LiveFrameStatus? = null,
)
