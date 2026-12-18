package com.cephaliclabs.graphtouch.exercise

enum class ExerciseMode(val title: String) {
    START_PRACTICE("Start practice"),
    CHECK_A_POINT("Check a point");

    val sessionLabel: String
        get() = if (this == START_PRACTICE) "Guided practice" else "Check a point"
}
