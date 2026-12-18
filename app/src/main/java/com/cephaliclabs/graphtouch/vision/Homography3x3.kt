package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.PageMm
import kotlin.math.abs

/**
 * Pure Kotlin 3x3 homography.
 *
 * Unit convention for rectification: the homography maps upright grayscale image pixel
 * coordinates (origin top-left, +x right, +y down, in pixels) to page millimetres
 * (origin top-left, +x right, +y down, in mm).
 */
data class Homography3x3(
    val m00: Double,
    val m01: Double,
    val m02: Double,
    val m10: Double,
    val m11: Double,
    val m12: Double,
    val m20: Double,
    val m21: Double,
    val m22: Double,
) {
    init {
        val values = doubleArrayOf(m00, m01, m02, m10, m11, m12, m20, m21, m22)
        require(values.all { it.isFinite() }) { "Homography values must be finite" }
    }

    fun determinant(): Double =
        m00 * (m11 * m22 - m12 * m21) -
            m01 * (m10 * m22 - m12 * m20) +
            m02 * (m10 * m21 - m11 * m20)

    fun inverse(): Homography3x3? {
        val det = determinant()
        if (!det.isFinite() || abs(det) < DETERMINANT_EPSILON) return null

        val a00 = m11 * m22 - m12 * m21
        val a01 = -(m10 * m22 - m12 * m20)
        val a02 = m10 * m21 - m11 * m20
        val a10 = -(m01 * m22 - m02 * m21)
        val a11 = m00 * m22 - m02 * m20
        val a12 = -(m00 * m21 - m01 * m20)
        val a20 = m01 * m12 - m02 * m11
        val a21 = -(m00 * m12 - m02 * m10)
        val a22 = m00 * m11 - m01 * m10

        val inverseValues = doubleArrayOf(
            a00 / det,
            a10 / det,
            a20 / det,
            a01 / det,
            a11 / det,
            a21 / det,
            a02 / det,
            a12 / det,
            a22 / det,
        )
        if (inverseValues.any { !it.isFinite() }) return null
        return Homography3x3.fromRowMajor(inverseValues)
    }

    fun mapImageToPageMm(point: ImagePoint): PageMm? {
        val w = m20 * point.x + m21 * point.y + m22
        if (!w.isFinite() || abs(w) < DENOMINATOR_EPSILON) return null
        val x = (m00 * point.x + m01 * point.y + m02) / w
        val y = (m10 * point.x + m11 * point.y + m12) / w
        if (!x.isFinite() || !y.isFinite()) return null
        return PageMm(x, y)
    }

    fun mapPageMmToImage(point: PageMm): ImagePoint? {
        val inv = inverse() ?: return null
        return inv.mapRawPoint(point.x, point.y)
    }

    internal fun mapRawPoint(x: Double, y: Double): ImagePoint? {
        val w = m20 * x + m21 * y + m22
        if (!w.isFinite() || abs(w) < DENOMINATOR_EPSILON) return null
        val mappedX = (m00 * x + m01 * y + m02) / w
        val mappedY = (m10 * x + m11 * y + m12) / w
        if (!mappedX.isFinite() || !mappedY.isFinite()) return null
        return ImagePoint(mappedX, mappedY)
    }

    companion object {
        const val DETERMINANT_EPSILON = 1e-12
        const val DENOMINATOR_EPSILON = 1e-12

        fun fromRowMajor(values: DoubleArray): Homography3x3? {
            if (values.size != 9 || values.any { !it.isFinite() }) return null
            return Homography3x3(
                m00 = values[0],
                m01 = values[1],
                m02 = values[2],
                m10 = values[3],
                m11 = values[4],
                m12 = values[5],
                m20 = values[6],
                m21 = values[7],
                m22 = values[8],
            )
        }
    }
}
