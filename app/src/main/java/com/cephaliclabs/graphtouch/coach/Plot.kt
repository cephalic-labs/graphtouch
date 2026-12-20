package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import kotlin.math.*

internal fun PageMm.distance(other: PageMm) = hypot(x - other.x, y - other.y)

internal data class Task(val name: String, val start: PageMm, val end: PageMm? = null)

internal data class Plot(val width: Double, val height: Double, val tasks: List<Task>, val pitch: Double)

/** Sample a polynomial at integer x values, or accept explicit semicolon-separated pairs. */
internal fun plot(width: Double, height: Double, pitch: Double, input: String, axes: Boolean): Plot {
    require(width in 90.0..430.0 && height in 90.0..430.0) { "Enter sheet dimensions from 90 to 430 millimetres." }
    require(pitch in 10.0..50.0) { "Enter 10 to 50 millimetres per unit." }
    val cx = width / 2
    val cy = height / 2
    val origin = PageMm(cx, cy)
    val text = input.lowercase().replace(" ", "").replace('−', '-').removePrefix("y=")
    val example = "Use a polynomial like y=2x^2-x+1 or pairs like 1,2; 2,3."
    require(text.length in 1..512) { example }
    val points = if (',' in text) {
        text.split(';').map {
            val parts = it.trim().split(',')
            require(parts.size == 2) { example }
            val x = parts.first().toDoubleOrNull() ?: error(example)
            val y = parts.last().toDoubleOrNull() ?: error(example)
            x to y
        }
    } else {
        val term = Regex("([+-]?)(?:(\\d+(?:\\.\\d+)?)?x(?:\\^([1-5]))?|(\\d+(?:\\.\\d+)?))")
        var index = 0
        val coefficients = DoubleArray(6)
        while (index < text.length) {
            val match = term.matchAt(text, index) ?: error(example)
            val (sign, factor, power, constant) = match.destructured
            require(index == 0 || sign.isNotEmpty()) { example }
            val degree = if (constant.isNotEmpty()) 0 else power.toIntOrNull() ?: 1
            coefficients[degree] += (constant.ifEmpty { factor }.toDoubleOrNull() ?: 1.0) *
                (if (sign == "-") -1 else 1)
            index += match.value.length
        }
        val limit = floor((cx - 12) / pitch).toInt()
        (-limit..limit).map { x ->
            x.toDouble() to coefficients.foldRight(0.0) { a, sum -> sum * x + a }
        }.filter { abs(it.second * pitch) <= cy - 12 }
    }
    require(points.isNotEmpty()) { "No visible samples. Reduce the scale or enter points." }
    val tasks = mutableListOf(Task("Pen calibration", PageMm(15.0, 15.0)))
    if (axes) {
        tasks += Task("X axis", PageMm(10.0, cy), PageMm(width - 10, cy))
        tasks += Task("Y axis", PageMm(cx, height - 10), PageMm(cx, 10.0))
    }
    tasks += Task("Origin", origin)
    for ((x, y) in points.distinct()) {
        require(abs(x * pitch) <= cx - 12 && abs(y * pitch) <= cy - 12) { "Point $x, $y is outside the drawing area." }
        val p = PageMm(cx + x * pitch, cy - y * pitch)
        if (p == origin) continue
        require(tasks.none { it.start.distance(p) < 9 }) { "Points overlap another mark or the calibration area. Change scale." }
        fun number(value: Double) = value.toString().removeSuffix(".0")
        tasks += Task("X ${number(x)}, Y ${number(y)}", p)
    }
    return Plot(width, height, tasks, pitch)
}

