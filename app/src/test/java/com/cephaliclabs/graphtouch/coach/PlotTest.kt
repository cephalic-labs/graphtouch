package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import org.junit.Assert.*
import org.junit.Test

class PlotTest {
    @Test fun samplesAndAxes() {
        val tasks = plot(210.0, 297.0, 20.0, "y = x^2 - 1", true).tasks
        assertEquals(9, tasks.size)
        assertEquals(PageMm(65.0, 88.5), tasks[4].start)
        assertEquals(PageMm(105.0, 148.5), tasks[3].start)
    }

    @Test fun customSheetAndCues() {
        val tasks = plot(150.0, 200.0, 10.0, "0,0;1.5,1.5", false).tasks
        assertEquals(3, tasks.size)
        assertEquals("Right slowly.", Approach().step(tasks[1].start, tasks[2].start).text)
        for (bad in listOf("xx", "x^7", "99,1", "NaN,2", "1,1;1,1.1")) {
            assertTrue(runCatching { plot(150.0, 200.0, 10.0, bad, false) }.isFailure)
        }
    }
}
