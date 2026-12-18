package com.cephaliclabs.graphtouch.speech

import com.cephaliclabs.graphtouch.geometry.GraphPoint
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Natural English number, coordinate and direction wording for local speech and visible text.
 */
object SpokenText {
    private val smallNumbers = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
        "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
        "seventeen", "eighteen", "nineteen",
    )
    private val tens = listOf(
        "", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety",
    )
    private val digitWords = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
    )

    fun numberWord(value: Int): String {
        require(value >= 0) { "numberWord expects a non-negative value, got $value" }
        if (value < 20) return smallNumbers[value]
        if (value < 100) {
            val remainder = value % 10
            return if (remainder == 0) {
                tens[value / 10]
            } else {
                "${tens[value / 10]} ${smallNumbers[remainder]}"
            }
        }
        return value.toString()
    }

    fun signedNumber(value: Int): String =
        if (value < 0) "minus ${numberWord(-value)}" else numberWord(value)

    fun coordinate(gx: Int, gy: Int): String =
        "${signedNumber(gx)}, ${signedNumber(gy)}"

    fun coordinate(point: GraphPoint): String =
        "${decimalOrInteger(point.gx)}, ${decimalOrInteger(point.gy)}"

    fun decimalOrInteger(value: Double, decimals: Int = 1): String {
        require(value.isFinite()) { "decimalOrInteger expects a finite value, got $value" }
        require(decimals in 0..6) { "decimals must be in 0..6, got $decimals" }
        var factor = 1L
        repeat(decimals) { factor *= 10L }
        val scaled = (abs(value) * factor).roundToLong()
        val integerPart = scaled / factor
        val fractional = scaled % factor
        val negative = value < 0.0 && scaled != 0L
        if (fractional == 0L) {
            val whole = integerPart.toInt()
            return if (negative) "minus ${numberWord(whole)}" else numberWord(whole)
        }
        val prefix = if (negative) "minus " else ""
        val fractionalText = fractional.toString().padStart(decimals, '0')
            .map { digitWords[it - '0'] }
            .joinToString(" ")
        return "$prefix${numberWord(integerPart.toInt())} point $fractionalText"
    }

    fun squares(count: Int): String {
        val amount = abs(count)
        return "${numberWord(amount)} ${if (amount == 1) "square" else "squares"}"
    }

    /**
     * Returns movement fragment without the leading "Move ", e.g.
     * "one square left" or "two squares right and one square down".
     */
    fun movementFragment(dx: Int, dy: Int): String {
        val parts = ArrayList<String>(2)
        if (dx != 0) {
            parts.add("${squares(dx)} ${if (dx > 0) "right" else "left"}")
        }
        if (dy != 0) {
            parts.add("${squares(dy)} ${if (dy > 0) "up" else "down"}")
        }
        return parts.joinToString(" and ")
    }

    fun movementInstruction(dx: Int, dy: Int): String? {
        val fragment = movementFragment(dx, dy)
        return if (fragment.isBlank()) null else "Move $fragment."
    }
}
