package com.cephaliclabs.graphtouch.speech

import com.cephaliclabs.graphtouch.geometry.GraphPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpokenTextTest {
    @Test
    fun signedNumbersAndCoordinatesUseNaturalWords() {
        assertEquals("zero", SpokenText.signedNumber(0))
        assertEquals("one", SpokenText.signedNumber(1))
        assertEquals("minus one", SpokenText.signedNumber(-1))
        assertEquals("minus five", SpokenText.signedNumber(-5))
        assertEquals("minus one, four", SpokenText.coordinate(-1, 4))
        assertEquals("zero, minus five", SpokenText.coordinate(0, -5))
        assertEquals("minus two, four", SpokenText.coordinate(-2, 4))
    }

    @Test
    fun singularAndPluralSquareDirections() {
        assertEquals("one square", SpokenText.squares(1))
        assertEquals("one square", SpokenText.squares(-1))
        assertEquals("two squares", SpokenText.squares(2))
        assertEquals("Move one square left.", SpokenText.movementInstruction(-1, 0))
        assertEquals("Move two squares right and one square up.", SpokenText.movementInstruction(2, 1))
        assertNull(SpokenText.movementInstruction(0, 0))
    }

    @Test
    fun decimalCoordinatesAreSpokenNaturally() {
        assertEquals("minus one point five", SpokenText.decimalOrInteger(-1.5))
        assertEquals("zero point five", SpokenText.decimalOrInteger(0.5))
        assertEquals("four", SpokenText.decimalOrInteger(4.0))
        assertEquals("minus zero point zero five", SpokenText.decimalOrInteger(-0.05, 2))
        assertEquals("zero", SpokenText.decimalOrInteger(-0.01))
        assertEquals(
            "minus one point five, four",
            SpokenText.coordinate(GraphPoint(-1.5, 4.0)),
        )
    }
}
