package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.vision.ImagePoint
import org.junit.Assert.*
import org.junit.Test

internal fun sheet(left: Int = 40): Frame = Frame(500, 680).apply {
    for (y in 40..634) gray.fill(220.toByte(), y * w + left, y * w + left + 421)
}

class PaperTest {
    @Test fun shadedTopCornerStillUsesTheMeasuredSheet() {
        val frame = Frame(720, 960)
        frame.gray.fill(100)
        for (y in 268..916) for (x in 112..570) {
            frame.gray[y * frame.w + x] = minOf(220, 145 + (x - 112 + y - 268) / 3).toByte()
        }
        val result = scan(frame, 210.0, 297.0)
        assertNotNull(result.page)
        assertEquals(ImagePoint(112.0, 268.0), result.outline.first())
    }
    @Test fun brightObjectsAtOppositeBordersDoNotForceHeightPrompt() {
        val frame = sheet()
        for (y in 0 until frame.h) {
            frame.gray.fill(245.toByte(), y * frame.w, y * frame.w + 20)
            frame.gray.fill(245.toByte(), y * frame.w + 480, (y + 1) * frame.w)
        }
        val result = scan(frame, 210.0, 297.0)
        assertNotNull(result.page)
        assertEquals(ImagePoint(40.0, 40.0), result.outline.first())
        val cropped = Frame(500, 680)
        for (y in 0 until cropped.h) cropped.gray.fill(220.toByte(), y * 500 + 40, y * 500 + 460)
        assertTrue(scan(cropped, 210.0, 297.0).cue.contains("Top and bottom"))
    }
    @Test fun framingAndObstruction() {
        val frame = sheet()
        val result = scan(frame, 210.0, 297.0)
        val page = checkNotNull(result.page) { result.cue }
        val center = page.map(ImagePoint(250.0, 337.0))!!
        assertEquals(105.0, center.x, .001)
        assertEquals(148.5, center.y, .001)
        assertTrue(scan(sheet(0), 210.0, 297.0).cue.contains("right"))
        assertFalse(page.supported(sheet(50), false))
        for (y in 180..540) frame.gray.fill(0, y * frame.w + 400, y * frame.w + 470)
        assertTrue(page.supported(frame, false))
        assertFalse(page.supported(frame, true))
        assertNull(scan(frame, 210.0, 297.0).page)
    }

    @Test fun independentInk() {
        val frame = sheet()
        val ink = Ink(frame, scan(frame, 210.0, 297.0).page!!)
        assertEquals(Evidence.Clear, ink.read(frame))
        for (y in 320..324) frame.gray.fill(0, y * frame.w + 120, y * frame.w + 125)
        assertEquals(41.0, (ink.read(frame) as Evidence.Mark).start.x, .01)
        for (y in 330..334) frame.gray.fill(0, y * frame.w + 150, y * frame.w + 155)
        assertEquals(Evidence.Uncertain, ink.read(frame))
        ink.accept(frame)
        frame.gray.fill(0, 337 * frame.w + 60, 337 * frame.w + 441)
        assertEquals(200.0, (ink.read(frame) as Evidence.Mark).end!!.x, .01)
    }

    @Test fun autoExposureChangesDoNotHideTheDotButLocalShadowsDo() {
        val frame = sheet()
        val ink = Ink(frame, scan(frame, 210.0, 297.0).page!!)
        for (y in 40..634) frame.gray.fill(180.toByte(), y * frame.w + 40, y * frame.w + 461)
        assertEquals(Evidence.Clear, ink.read(frame))
        for (y in 70..74) frame.gray.fill(40, y * frame.w + 68, y * frame.w + 73)
        assertTrue(ink.read(frame) is Evidence.Mark)
        for (y in 220..440) frame.gray.fill(90, y * frame.w + 100, y * frame.w + 150)
        assertEquals(Evidence.Uncertain, ink.read(frame))
    }
}
