package com.cephaliclabs.graphtouch.exercise

import com.cephaliclabs.graphtouch.camera.ObservedDot
import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridIntersection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseLogicTest {
    private fun dotAt(gx: Double, gy: Double): ObservedDot {
        val page = Grid01.graphToPage(GraphPoint(gx, gy))
        return ObservedDot(page, Grid01.classify(page))
    }

    @Test
    fun guidedPracticeDefaultTargetAndOriginDirectionsSpokenOnce() {
        var state = ExerciseLogic.initial(ExerciseMode.START_PRACTICE)
        assertEquals(GridIntersection(-2, 4), state.target)
        assertEquals("Start practice", ExerciseMode.START_PRACTICE.title)
        assertEquals("Guided practice", ExerciseMode.START_PRACTICE.sessionLabel)

        val first = ExerciseLogic.onPageReady(state)
        state = first.state
        assertTrue(first.spokenText.contains("Target minus two, four"))
        assertTrue(first.spokenText.contains("From the origin, move four squares up and two squares left"))
        assertTrue(first.spokenText.contains("Place one new dot"))
        assertTrue(state.originDirectionsSpoken)

        val second = ExerciseLogic.onPageReady(state)
        state = second.state
        assertFalse(second.spokenText.contains("From the origin"))
        assertTrue(second.spokenText.contains("Target minus two, four"))
        assertTrue(second.spokenText.contains("Place one new dot"))
    }

    @Test
    fun wrongMarkThenCorrectionMatchesRequiredPhrasingAndKeepsExerciseActive() {
        var state = ExerciseLogic.initial(ExerciseMode.START_PRACTICE)
        state = ExerciseLogic.onPageReady(state).state

        val wrong = ExerciseLogic.onDotAccepted(state, dotAt(-1.0, 4.0))
        state = wrong.state
        assertEquals(
            "Your dot is at minus one, four. Move one square left, then place a new dot on " +
                "minus two, four. Do not erase your first mark.",
            wrong.spokenText,
        )
        assertEquals(GridIntersection(-1, 4), state.lastAcceptedMark)
        assertFalse(state.targetReached)
        assertEquals(ExerciseMode.START_PRACTICE, state.mode)
        assertEquals(GridIntersection(-2, 4), state.target)

        val correct = ExerciseLogic.onDotAccepted(state, dotAt(-2.0, 4.0))
        state = correct.state
        assertEquals("Minus two, four. Correct.", correct.spokenText)
        assertEquals(GridIntersection(-2, 4), state.lastAcceptedMark)
        assertTrue(state.targetReached)
        assertEquals(ExerciseMode.START_PRACTICE, state.mode)
    }

    @Test
    fun correctionDirectionsAreRelativeToLastActualMarkAndStayConsistent() {
        var state = ExerciseLogic.initial(ExerciseMode.START_PRACTICE)
        state = ExerciseLogic.onPageReady(state).state
        val wrong = ExerciseLogic.onDotAccepted(state, dotAt(-1.0, 5.0))
        state = wrong.state
        assertEquals(
            "Your dot is at minus one, five. Move one square left and one square down, then " +
                "place a new dot on minus two, four. Do not erase your first mark.",
            wrong.spokenText,
        )
        assertEquals(GridIntersection(-1, 5), state.lastAcceptedMark)
        val correct = ExerciseLogic.onDotAccepted(state, dotAt(-2.0, 4.0))
        assertEquals("Minus two, four. Correct.", correct.spokenText)
    }

    @Test
    fun checkAPointFreeModeReportsContinuousPositionWithoutTarget() {
        var state = ExerciseLogic.initial(ExerciseMode.CHECK_A_POINT)
        val ready = ExerciseLogic.onPageReady(state)
        state = ready.state
        assertEquals("Check a point", ExerciseMode.CHECK_A_POINT.sessionLabel)
        assertFalse(ready.spokenText.contains("Target"))
        assertFalse(ready.spokenText.contains("From the origin"))

        val intersection = ExerciseLogic.onDotAccepted(state, dotAt(-2.0, 4.0))
        state = intersection.state
        assertEquals("Your dot is at minus two, four.", intersection.spokenText)
        assertFalse(intersection.spokenText.contains("Correct"))

        val between = ExerciseLogic.onDotAccepted(state, dotAt(-1.5, 4.0))
        state = between.state
        assertTrue(between.spokenText.startsWith("Your dot is between grid intersections"))
        assertTrue(between.spokenText.contains("minus one point five, four"))
        assertFalse(between.spokenText.contains("Correct"))

        val outside = ExerciseLogic.onDotAccepted(state, dotAt(-4.15, 4.0))
        assertTrue(outside.spokenText.startsWith("Your dot is outside the grid"))
        assertFalse(outside.spokenText.contains("Correct"))
    }

    @Test
    fun guidedBetweenAndOutsideNeverConfirm() {
        var state = ExerciseLogic.initial(ExerciseMode.START_PRACTICE)
        state = ExerciseLogic.onPageReady(state).state

        val between = ExerciseLogic.onDotAccepted(state, dotAt(-1.5, 4.0))
        state = between.state
        assertTrue(between.spokenText.contains("between grid intersections"))
        assertTrue(between.spokenText.contains("It is not on a target"))
        assertTrue(between.spokenText.contains("Place a new dot on minus two, four"))
        assertFalse(between.spokenText.contains("Correct"))
        assertFalse(state.targetReached)

        val outside = ExerciseLogic.onDotAccepted(state, dotAt(-4.15, 4.0))
        assertTrue(outside.spokenText.contains("outside the grid"))
        assertTrue(outside.spokenText.contains("Place a new dot on minus two, four"))
        assertFalse(outside.spokenText.contains("Correct"))
        assertFalse(outside.state.targetReached)
    }

    @Test
    fun directionsCanBeSuppressedForIndependentSolving() {
        var state = ExerciseLogic.initial(
            ExerciseMode.START_PRACTICE,
            directionsEnabled = false,
        )
        val ready = ExerciseLogic.onPageReady(state)
        state = ready.state
        assertFalse(ready.spokenText.contains("From the origin"))
        assertFalse(ready.spokenText.contains("move four squares"))
        assertTrue(ready.spokenText.contains("Target minus two, four"))

        val wrong = ExerciseLogic.onDotAccepted(state, dotAt(-1.0, 4.0))
        state = wrong.state
        assertEquals(
            "Your dot is at minus one, four. Place a new dot on minus two, four. " +
                "Do not erase your first mark.",
            wrong.spokenText,
        )
        assertFalse(wrong.spokenText.contains("Move"))
        assertFalse(wrong.spokenText.contains("Correct"))

        val enabled = ExerciseLogic.setDirectionsEnabled(state, true)
        state = enabled.state
        assertEquals("Movement directions on.", enabled.spokenText)
        val wrongAgain = ExerciseLogic.onDotAccepted(state, dotAt(-1.0, 5.0))
        assertEquals(
            "Your dot is at minus one, five. Move one square left and one square down, then " +
                "place a new dot on minus two, four. Do not erase your first mark.",
            wrongAgain.spokenText,
        )
        val disabled = ExerciseLogic.setDirectionsEnabled(wrongAgain.state, false)
        assertEquals("Movement directions off.", disabled.spokenText)
        assertFalse(disabled.state.directionsEnabled)
    }

    @Test
    fun targetPlusMinusControlsClampToGridAndRestartResetsProgress() {
        var state = ExerciseLogic.initial(ExerciseMode.START_PRACTICE)
        val plusX = ExerciseLogic.adjustTarget(state, 1, 0)
        state = plusX.state
        assertEquals(GridIntersection(-1, 4), state.target)
        assertEquals("Target minus one, four.", plusX.spokenText)

        val plusY = ExerciseLogic.adjustTarget(state, 0, 1)
        assertEquals(GridIntersection(-1, 5), plusY.state.target)
        assertEquals("Target minus one, five.", plusY.spokenText)

        val clamped = ExerciseLogic.adjustTarget(plusY.state, 50, 50)
        assertEquals(GridIntersection(4, 5), clamped.state.target)
        val clampedLow = ExerciseLogic.adjustTarget(clamped.state, -100, -100)
        assertEquals(GridIntersection(-4, -5), clampedLow.state.target)

        var reached = ExerciseLogic.onDotAccepted(
            ExerciseLogic.onPageReady(clampedLow.state).state,
            dotAt(-4.0, -5.0),
        ).state
        assertTrue(reached.targetReached)
        val restarted = ExerciseLogic.restart(reached)
        assertFalse(restarted.targetReached)
        assertFalse(restarted.originDirectionsSpoken)
        assertEquals(reached.target, restarted.target)
        assertEquals(reached.directionsEnabled, restarted.directionsEnabled)
        assertEquals(reached.mode, restarted.mode)
    }

    @Test
    fun targetAtOriginDoesNotSpeakAnEmptyMovementPhrase() {
        val state = ExerciseLogic.initial(
            ExerciseMode.START_PRACTICE,
            target = GridIntersection(0, 0),
        )
        val ready = ExerciseLogic.onPageReady(state)
        assertTrue(ready.spokenText.contains("Target zero, zero."))
        assertTrue(ready.spokenText.contains("The target is the origin."))
        assertFalse(ready.spokenText.contains("From the origin, move ."))
        assertFalse(ready.spokenText.contains("move  "))
    }
}
