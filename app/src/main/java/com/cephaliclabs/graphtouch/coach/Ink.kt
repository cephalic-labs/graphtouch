package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import com.cephaliclabs.graphtouch.vision.ImagePoint
import kotlin.math.*

internal sealed interface Evidence {
    data object Clear : Evidence
    data object Uncertain : Evidence
    data class Mark(val start: PageMm, val end: PageMm? = null) : Evidence
}

/** Compare the whole fixed sheet, without any pen or exercise input. */
internal class Ink(frame: Frame, private val paper: Paper) {
    enum class Problem(val cue: String) {
        LIGHT("Steady the light."),
        COVERED("Clear hand and shadows."),
        CHANGED("View changed. Retry mark."),
        UNRESOLVED("Mark unclear. Retry mark."),
    }
    var problem = Problem.UNRESOLVED
        private set

    private fun uncertain(reason: Problem): Evidence {
        problem = reason
        return Evidence.Uncertain
    }
    private val before = frame.gray.copyOf()
    private val mask = BooleanArray(before.size)
    private val changed = IntArray(min(24000, before.size))
    private val shifts = IntArray(511)

    init {
        // Cache the inset polygon once. Exclude moving shadows along the sheet boundary.
        val margins = paper.corners.mapIndexed { i, a ->
            val b = paper.corners[(i + 1) % 4]
            4 * hypot(b.x - a.x, b.y - a.y)
        }
        for (y in 0 until frame.h) {
            val crossings = paper.corners.mapIndexedNotNull { i, a ->
                val b = paper.corners[(i + 1) % 4]
                if ((a.y > y) == (b.y > y)) null else a.x + (y - a.y) * (b.x - a.x) / (b.y - a.y)
            }
            if (crossings.size != 2) continue
            for (x in crossings.min().toInt()..crossings.max().toInt()) {
                val nearBorder = paper.corners.indices.any { i ->
                    val a = paper.corners[i]
                    val b = paper.corners[(i + 1) % 4]
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    (y - a.y) * dx - (x - a.x) * dy < margins[i]
                }
                mask[y * frame.w + x] = !nearBorder
            }
        }
    }

    fun accept(frame: Frame) = frame.gray.copyInto(before)

    // Estimate only the global exposure change. Local shadows still block confirmation.
    private fun exposureShift(frame: Frame): Int {
        shifts.fill(0)
        var count = 0
        for (i in before.indices step 127) {
            if (!mask[i]) continue
            val delta = (before[i].toInt() and 255) - (frame.gray[i].toInt() and 255)
            shifts[delta + 255]++
            count++
        }
        var rank = count / 2
        for (i in shifts.indices) {
            rank -= shifts[i]
            if (rank < 0) return i - 255
        }
        return 0
    }

    fun read(frame: Frame): Evidence {
        problem = Problem.UNRESOLVED
        var n = 0
        var faded = 0
        var shadow = 0
        val area = paper.scale * paper.scale
        val exposure = exposureShift(frame)
        if (exposure !in -45..45) return uncertain(Problem.LIGHT)
        for (i in before.indices) {
            if (!mask[i]) continue
            val now = frame.gray[i].toInt() and 255
            val delta = (before[i].toInt() and 255) - now - exposure
            if (delta < -55 && ++faded > 15 * area) return uncertain(Problem.CHANGED)
            if (delta > 42 && ++shadow > 1600 * area) return uncertain(Problem.COVERED)
            if (delta >= 60 && now < 150) {
                // Reject single-pixel camera noise without eroding a one-pixel stroke.
                if (!neighborChanged(frame, i - 1, exposure) && !neighborChanged(frame, i + 1, exposure) &&
                    !neighborChanged(frame, i - frame.w, exposure) && !neighborChanged(frame, i + frame.w, exposure)
                ) continue
                if (n == changed.size) return uncertain(Problem.COVERED)
                changed[n++] = i
            }
        }
        if (n < max(3.0, area * .65)) return Evidence.Clear
        var left = Double.POSITIVE_INFINITY
        var right = 0.0
        var top = Double.POSITIVE_INFINITY
        var bottom = 0.0
        var sx = 0.0
        var sy = 0.0
        val columns = BooleanArray(paper.width.toInt() + 1)
        val rows = BooleanArray(paper.height.toInt() + 1)
        for (i in 0 until n) {
            val p = paper.map(ImagePoint((changed[i] % frame.w).toDouble(), (changed[i] / frame.w).toDouble()))
                ?: return Evidence.Uncertain
            left = min(left, p.x)
            right = max(right, p.x)
            top = min(top, p.y)
            bottom = max(bottom, p.y)
            sx += p.x
            sy += p.y
            columns[p.x.toInt()] = true
            rows[p.y.toInt()] = true
        }
        val w = right - left
        val h = bottom - top
        val center = PageMm(sx / n, sy / n)
        return when {
            max(w, h) <= 5 && n <= 24 * area && shadow <= 90 * area &&
                columns.count { it } >= w * .7 && rows.count { it } >= h * .7 -> Evidence.Mark(center)
            w >= 40 && h <= 6 && columns.count { it } >= .85 * w && n < 3 * w * area ->
                Evidence.Mark(PageMm(left, center.y), PageMm(right, center.y))
            h >= 40 && w <= 6 && rows.count { it } >= .85 * h && n < 3 * h * area ->
                Evidence.Mark(PageMm(center.x, bottom), PageMm(center.x, top))
            else -> Evidence.Uncertain
        }
    }

    private fun neighborChanged(frame: Frame, i: Int, exposure: Int) = mask[i] &&
        (before[i].toInt() and 255) - (frame.gray[i].toInt() and 255) - exposure >= 45
}
