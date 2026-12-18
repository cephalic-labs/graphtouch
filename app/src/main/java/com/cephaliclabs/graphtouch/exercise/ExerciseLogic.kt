package com.cephaliclabs.graphtouch.exercise

import com.cephaliclabs.graphtouch.camera.ObservedDot
import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridClassification
import com.cephaliclabs.graphtouch.geometry.GridIntersection
import com.cephaliclabs.graphtouch.speech.SpokenText

data class ExerciseState(
    val mode: ExerciseMode,
    val target: GridIntersection = GridIntersection(-2, 4),
    val directionsEnabled: Boolean = true,
    val originDirectionsSpoken: Boolean = false,
    val lastAcceptedMark: GridIntersection? = null,
    val lastAcceptedPoint: GraphPoint? = null,
    val lastClassification: GridClassification? = null,
    val targetReached: Boolean = false,
)

data class ExerciseResponse(
    val state: ExerciseState,
    val spokenText: String,
)

/**
 * Pure Kotlin exercise logic consuming only accepted observations from the session controller.
 * It never receives raw frames, targets from vision, or ambiguous results.
 */
object ExerciseLogic {
    val DEFAULT_GUIDED_TARGET = GridIntersection(-2, 4)

    fun initial(
        mode: ExerciseMode,
        target: GridIntersection = DEFAULT_GUIDED_TARGET,
        directionsEnabled: Boolean = true,
    ): ExerciseState = ExerciseState(
        mode = mode,
        target = target,
        directionsEnabled = directionsEnabled,
    )

    fun onPageReady(state: ExerciseState): ExerciseResponse {
        val text = when {
            state.mode == ExerciseMode.CHECK_A_POINT ->
                "Page ready. Check a point. Place one new dot and remove your hand."
            !state.originDirectionsSpoken -> buildString {
                append("Page ready. Guided practice. Target ")
                append(SpokenText.coordinate(state.target.gx, state.target.gy))
                append(". ")
                if (state.directionsEnabled) {
                    val movement = originMovementFragment(state.target.gx, state.target.gy)
                    if (movement.isBlank()) {
                        append("The target is the origin. ")
                    } else {
                        append("From the origin, move ")
                        append(movement)
                        append(". ")
                    }
                }
                append("Place one new dot and remove your hand.")
            }
            else -> {
                val targetReminder =
                    if (state.mode == ExerciseMode.START_PRACTICE) {
                        " Target ${SpokenText.coordinate(state.target.gx, state.target.gy)}."
                    } else {
                        ""
                    }
                "Page ready.$targetReminder Place one new dot and remove your hand."
            }
        }
        return ExerciseResponse(
            state = state.copy(
                originDirectionsSpoken = true,
                targetReached = false,
            ),
            spokenText = text,
        )
    }

    fun onDotAccepted(state: ExerciseState, dot: ObservedDot): ExerciseResponse {
        val graphPoint = dot.positionMm.toGraphPoint()
        val baseState = state.copy(
            lastAcceptedPoint = graphPoint,
            lastClassification = dot.classification,
        )
        return when (state.mode) {
            ExerciseMode.CHECK_A_POINT -> checkPointResponse(baseState, dot.classification)
            ExerciseMode.START_PRACTICE -> guidedResponse(baseState, dot.classification)
        }
    }

    fun adjustTarget(
        state: ExerciseState,
        deltaGx: Int,
        deltaGy: Int,
    ): ExerciseResponse {
        val newGx = (state.target.gx + deltaGx)
            .coerceIn(Grid01.MIN_GX, Grid01.MAX_GX)
        val newGy = (state.target.gy + deltaGy)
            .coerceIn(Grid01.MIN_GY, Grid01.MAX_GY)
        val newTarget = GridIntersection(newGx, newGy)
        return ExerciseResponse(
            state = state.copy(
                target = newTarget,
                targetReached = false,
            ),
            spokenText = "Target ${SpokenText.coordinate(newGx, newGy)}.",
        )
    }

    fun setDirectionsEnabled(
        state: ExerciseState,
        enabled: Boolean,
    ): ExerciseResponse = ExerciseResponse(
        state = state.copy(directionsEnabled = enabled),
        spokenText = if (enabled) "Movement directions on." else "Movement directions off.",
    )

    fun restart(state: ExerciseState): ExerciseState = state.copy(
        originDirectionsSpoken = false,
        lastAcceptedMark = null,
        lastAcceptedPoint = null,
        lastClassification = null,
        targetReached = false,
    )

    fun targetVisibleText(state: ExerciseState): String =
        if (state.mode == ExerciseMode.START_PRACTICE) {
            "(${state.target.gx}, ${state.target.gy})"
        } else {
            "No target"
        }

    private fun originMovementFragment(dx: Int, dy: Int): String {
        val parts = ArrayList<String>(2)
        if (dy != 0) {
            parts.add("${SpokenText.squares(dy)} ${if (dy > 0) "up" else "down"}")
        }
        if (dx != 0) {
            parts.add("${SpokenText.squares(dx)} ${if (dx > 0) "right" else "left"}")
        }
        return parts.joinToString(" and ")
    }

    private fun checkPointResponse(
        state: ExerciseState,
        classification: GridClassification,
    ): ExerciseResponse {
        val text = when (classification) {
            is GridClassification.OnIntersection ->
                "Your dot is at " +
                    "${SpokenText.coordinate(classification.intersection.gx, classification.intersection.gy)}."
            is GridClassification.BetweenIntersections ->
                "Your dot is between grid intersections, at " +
                    "${SpokenText.coordinate(classification.continuousGraphPoint)}."
            is GridClassification.Outside ->
                "Your dot is outside the grid, at " +
                    "${SpokenText.coordinate(classification.continuousGraphPoint)}."
        }
        return ExerciseResponse(
            state = state.copy(targetReached = false, lastAcceptedMark = null),
            spokenText = text,
        )
    }

    private fun guidedResponse(
        state: ExerciseState,
        classification: GridClassification,
    ): ExerciseResponse = when (classification) {
        is GridClassification.OnIntersection -> {
            val actual = classification.intersection
            val reached = actual == state.target
            val updated = state.copy(
                lastAcceptedMark = actual,
                targetReached = reached,
            )
            val text = if (reached) {
                val coordinate = SpokenText.coordinate(state.target.gx, state.target.gy)
                    .replaceFirstChar { it.uppercase() }
                "$coordinate. Correct."
            } else {
                val base = "Your dot is at " +
                    "${SpokenText.coordinate(actual.gx, actual.gy)}."
                val targetText = SpokenText.coordinate(state.target.gx, state.target.gy)
                if (state.directionsEnabled) {
                    val dx = state.target.gx - actual.gx
                    val dy = state.target.gy - actual.gy
                    val movement = SpokenText.movementFragment(dx, dy)
                    if (movement.isNotBlank()) {
                        "$base Move $movement, then place a new dot on $targetText. " +
                            "Do not erase your first mark."
                    } else {
                        "$base Place a new dot on $targetText. Do not erase your first mark."
                    }
                } else {
                    "$base Place a new dot on $targetText. Do not erase your first mark."
                }
            }
            ExerciseResponse(updated, text)
        }

        is GridClassification.BetweenIntersections -> {
            val targetCue = if (state.directionsEnabled) {
                " Place a new dot on ${SpokenText.coordinate(state.target.gx, state.target.gy)}."
            } else {
                " Place a new dot on an intersection."
            }
            ExerciseResponse(
                state.copy(targetReached = false, lastAcceptedMark = null),
                "Your dot is between grid intersections. It is not on a target.$targetCue " +
                    "Do not erase the first mark.",
            )
        }

        is GridClassification.Outside -> {
            val targetCue = if (state.directionsEnabled) {
                " Place a new dot on ${SpokenText.coordinate(state.target.gx, state.target.gy)}."
            } else {
                " Place a new dot inside the grid."
            }
            ExerciseResponse(
                state.copy(targetReached = false, lastAcceptedMark = null),
                "Your dot is outside the grid.$targetCue Do not erase the first mark.",
            )
        }
    }
}
