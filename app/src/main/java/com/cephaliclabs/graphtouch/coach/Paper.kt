package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import com.cephaliclabs.graphtouch.vision.Homography3x3
import com.cephaliclabs.graphtouch.vision.ImagePoint
import kotlin.math.*

internal class Frame(val w: Int, val h: Int) {
    val gray = ByteArray(w * h)
    val regions by lazy { Regions(w / 2, h / 2) }
    // Synchronous borrowed pixel access during guidance only, cleared before closing ImageProxy.
    var sample: ((Int, Int) -> Int)? = null
    fun light(x: Int, y: Int) = sample?.invoke(x, y) ?: (gray[y * w + x].toInt() and 255)
}

internal data class Scan(val page: Paper?, val cue: String, val outline: List<ImagePoint> = page?.corners.orEmpty())

/** Separate disconnected objects before estimating corners. Sample every other pixel. */
internal class Regions(private val cols: Int, private val rows: Int) {
    private val mask = BooleanArray(cols * rows)
    private val queue = IntArray(mask.size)
    fun find(frame: Frame, threshold: Int): List<List<ImagePoint>> {
        for (y in 0 until rows) for (x in 0 until cols) mask[y * cols + x] = frame.light(x * 2, y * 2) >= threshold
        val regions = mutableListOf<List<ImagePoint>>()
        for (start in mask.indices) {
            if (!mask[start]) continue
            queue[0] = start
            mask[start] = false
            var n = 1
            var head = 0
            while (head < n) {
                val i = queue[head++]
                val x = i % cols
                if (x > 0 && mask[i - 1]) { mask[i - 1] = false; queue[n++] = i - 1 }
                if (x + 1 < cols && mask[i + 1]) { mask[i + 1] = false; queue[n++] = i + 1 }
                if (i >= cols && mask[i - cols]) { mask[i - cols] = false; queue[n++] = i - cols }
                if (i + cols < mask.size && mask[i + cols]) { mask[i + cols] = false; queue[n++] = i + cols }
            }
            if (n < mask.size / 10) continue
            val scores = IntArray(4) { Int.MIN_VALUE }
            val indices = IntArray(4)
            fun corner(k: Int, i: Int, score: Int) {
                if (score > scores[k]) { scores[k] = score; indices[k] = i }
            }
            for (j in 0 until n) {
                val i = queue[j]
                val x = i % cols
                val y = i / cols
                corner(0, i, -x - y)
                corner(1, i, x - y)
                corner(2, i, x + y)
                corner(3, i, y - x)
            }
            regions += indices.map { ImagePoint(2.0 * (it % cols), 2.0 * (it / cols)) }
        }
        return regions
    }
}

/** A light document against a darker, uncluttered surface. Corners in screen order. */
internal fun scan(frame: Frame, width: Double, height: Double): Scan = with(frame) {
    val histogram = IntArray(256)
    var count = 0
    for (y in 0 until h step 4) for (x in 0 until w step 4) {
        histogram[light(x, y)]++
        count++
    }
    fun percentile(percent: Int): Int {
        var left = count * percent / 100
        for (i in histogram.indices) {
            left -= histogram[i]
            if (left <= 0) return i
        }
        return 255
    }
    val dark = percentile(5)
    val bright = percentile(90)
    if (bright - dark < 30) return Scan(null, "No clear paper border. Use a contrasting surface and even light.")
    var best: Scan? = null
    // A shaded sheet corner can be much darker than the centre. Try a lower cut too.
    for (threshold in listOf((dark + bright) / 2, (2 * dark + bright) / 3, (dark + 3 * bright) / 4)) {
        val candidates = regions.find(frame, threshold).map { corners ->
            evaluate(frame, width, height, threshold, corners)
        }
        val valid = candidates.filter { it.page != null }
        if (valid.size > 1) return Scan(null, "More than one sheet visible. Leave just one.")
        if (valid.size == 1) return valid.single()
        best = candidates.maxByOrNull { it.outline.size } ?: best
    }
    best ?: Scan(null, "Centre one light sheet on a darker surface.")
}

private fun evaluate(frame: Frame, width: Double, height: Double, threshold: Int, corners: List<ImagePoint>): Scan = with(frame) {
    val left = corners.minOf { it.x } < 6
    val right = corners.maxOf { it.x } >= w - 6
    val top = corners.minOf { it.y } < 6
    val bottom = corners.maxOf { it.y } >= h - 6
    if (left && right && top && bottom) return Scan(null, "No separate sheet border. Clear bright objects around the paper.")
    if (left && right || top && bottom) {
        val edges = if (left && right) "Left and right" else "Top and bottom"
        return Scan(null, "$edges edges cut off. Use a wider view or a smaller sheet.", corners)
    }
    if (left || right || top || bottom) return Scan(null, "Slide the sheet " + when {
        left -> "right."
        right -> "left."
        top -> "down."
        else -> "up."
    }, corners)
    val lengths = corners.mapIndexed { i, p ->
        val q = corners[(i + 1) % 4]
        hypot(q.x - p.x, q.y - p.y)
    }
    val sx = (lengths[0] + lengths[2]) / (2 * width)
    val sy = (lengths[1] + lengths[3]) / (2 * height)
    if (sx / sy !in 0.86..1.16 || lengths[0] / lengths[2] !in 0.85..1.18 ||
        lengths[1] / lengths[3] !in 0.85..1.18 || abs(corners[1].y - corners[0].y) > lengths[0] * .25
    ) return Scan(null, "Square the sheet with the phone. Check sheet size and clear the edges.", corners)
    if (min(sx, sy) < 1.5) return Scan(null, "Sheet too small in view. Move closer.", corners)
    val page = Paper(corners, width, height, threshold, min(sx, sy))
    if (!page.supported(frame, full = true)) return Scan(null, "Clear all edges and corners. Hold still.", corners)
    Scan(page, "Hold the sheet still.")
}

/** Select an interior work area in a stationary view. No claim about physical scale. */
internal fun visibleArea(frame: Frame, width: Double, height: Double): Paper? {
    val maxScale = min(frame.w / width, frame.h / height)
    // Prefer a large patch near the middle. A few printed grid lines are fine, a dark
    // table edge or a hand covering a substantial part of a row or column is not.
    for (fraction in listOf(.86, .78, .70, .62, .54, .46)) {
        val scale = fraction * maxScale
        val w = width * scale
        val h = height * scale
        if (min(w, h) < 180) continue
        for (dy in listOf(.5, .25, .75)) for (dx in listOf(.5, .25, .75)) {
            val x = (frame.w - w) * dx
            val y = (frame.h - h) * dy
            val samples = IntArray(21 * 21) { i ->
                frame.light((x + w * (i % 21) / 20).toInt(), (y + h * (i / 21) / 20).toInt())
            }
            val average = samples.average()
            if (average < 85) continue
            val threshold = max(60.0, average * .75)
            if (samples.count { it < threshold } > 35) continue
            if ((0..20).any { i ->
                    (0..20).count { j -> samples[i * 21 + j] < threshold } > 7 ||
                        (0..20).count { j -> samples[j * 21 + i] < threshold } > 7
                }) continue
            return Paper(listOf(ImagePoint(x, y), ImagePoint(x + w, y), ImagePoint(x + w, y + h),
                ImagePoint(x, y + h)), width, height, threshold.toInt(), scale, relative = true)
        }
    }
    return null
}

internal class Paper(
    val corners: List<ImagePoint>, val width: Double, val height: Double,
    private val threshold: Int, val scale: Double, val relative: Boolean = false,
) {
    // Projective map of the unit square to the measured quadrilateral, scaled to mm.
    private val transform: Homography3x3
    init {
        val (a, b, c, d) = corners
        val dx = a.x - b.x + c.x - d.x
        val dy = a.y - b.y + c.y - d.y
        val det = (b.x - c.x) * (d.y - c.y) - (d.x - c.x) * (b.y - c.y)
        val g = (dx * (d.y - c.y) - dy * (d.x - c.x)) / det
        val h = (dy * (b.x - c.x) - dx * (b.y - c.y)) / det
        transform = requireNotNull(Homography3x3(
            (b.x - a.x + g * b.x) / width, (d.x - a.x + h * d.x) / height, a.x,
            (b.y - a.y + g * b.y) / width, (d.y - a.y + h * d.y) / height, a.y,
            g / width, h / height, 1.0,
        ).inverse())
    }

    fun map(p: ImagePoint) = transform.mapImageToPageMm(p)
    fun project(point: PageMm) = transform.mapPageMmToImage(point)
    fun matches(other: Paper) = corners.indices.all { i ->
        val p = corners[i]
        val q = other.corners[i]
        hypot(p.x - q.x, p.y - q.y) <= 3.0
    }

    /** Require distributed inside/outside contrast even when a hand hides one edge. */
    fun supported(frame: Frame, full: Boolean): Boolean {
        if (relative) {
            val a = corners.first()
            val c = corners[2]
            var light = 0
            // The selected patch is fixed to the camera. A writing hand and its shadow
            // may cover most of it; require a much clearer view for ink verification.
            val minimum = if (full) threshold * .8 else threshold * .7
            for (iy in 0..10) for (ix in 0..10) {
                val x = (a.x + (c.x - a.x) * ix / 10).toInt()
                val y = (a.y + (c.y - a.y) * iy / 10).toInt()
                if (frame.light(x, y) >= minimum) light++
            }
            return light >= if (full) 99 else 36
        }
        var horizontal = 0
        var vertical = 0
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % 4]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val step = 3.0 / hypot(dx, dy)
            var hits = 0
            for (j in 1..24) {
                val x = a.x + j * dx / 25
                val y = a.y + j * dy / 25
                if (frame.light((x - dy * step).roundToInt(), (y + dx * step).roundToInt()) >= threshold &&
                    frame.light((x + dy * step).roundToInt(), (y - dx * step).roundToInt()) < threshold
                ) hits++
            }
            if (hits >= if (full) 20 else 14) {
                if (i % 2 == 0) horizontal++ else vertical++
            }
        }
        return if (full) horizontal + vertical == 4 else horizontal > 0 && vertical > 0
    }
}
