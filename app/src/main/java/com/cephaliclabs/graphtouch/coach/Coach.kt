package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import com.cephaliclabs.graphtouch.vision.ImagePoint

internal class Coach(private val plot: Plot, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var candidate: Paper? = null
    private var page: Paper? = null
    var outline: List<ImagePoint> = emptyList()
        private set
    val locked get() = page != null
    val needsFullFrame get() = !locked || requested || stroke || retry
    val canGuideAgain get() = requested && !stroke
    val relative get() = page?.relative == true
    // For display only. Registration, band detection and ink measurement never receive this point.
    val destination: ImagePoint? get() = if (index == plot.tasks.size || requested) null
        else page?.project(if (stroke) requireNotNull(task.end) else task.start)
    private var framingFrames = 0
    private var useInterior = false
    private val approach = Approach()
    private lateinit var ink: Ink
    private var index = 0
    private var stroke = false
    private var drawStarted: Long? = null
    private val requested get() = drawStarted != null
    private var offset = PageMm(0.0, 0.0)
    private var calibration: PageMm? = null
    private var anchor: PageMm? = null
    private var stable = 0
    private var previous: Evidence.Mark? = null
    private var readings = 0
    private var missingSince: Long? = null
    private var pendingHelp = ""
    private var helpSince = 0L
    private val announcedHelp = mutableSetOf<String>()
    private var lastHelpAt = 0L
    @Volatile private var guideAgain = false
    private var waiting = Cue("Show pen.")
    @Volatile private var retry = false
    private val task get() = plot.tasks[index]

    fun retryMark() { retry = true }
    fun guideAgain() { guideAgain = true }

    fun needsPixels(band: ImagePoint?): Boolean {
        if (!needsFullFrame) return false
        return band == null || (requested && outsidePaper(band))
    }

    private fun outsidePaper(band: ImagePoint): Boolean {
        val area = page ?: return false
        val p = area.map(band) ?: return false
        return p.x < -12 || p.x > area.width + 12 || p.y < -12 || p.y > area.height + 12
    }

    private fun resetTracking() {
        stable = 0
        readings = 0
        previous = null
        anchor = null
        missingSince = null
        approach.reset()
    }

    fun update(frame: Frame, band: ImagePoint?, ambiguous: Boolean = false): Cue {
        outline = emptyList()
        if (index == plot.tasks.size) return Cue("Plot complete.", true, true)
        if (retry) {
            retry = false
            guideAgain = false
            drawStarted = null
            stroke = false
            resetTracking()
            page = null
            candidate = null
            framingFrames = 0
            return Cue("Retry. Lift hand.", true)
        }
        val locked = page
        if (locked == null) {
            if (band != null || ambiguous) {
                candidate = null
                stable = 0
                return Cue("Lift pen.")
            }
            if (++framingFrames > 10) useInterior = true
            val result = if (useInterior) null else scan(frame, plot.width, plot.height)
            val found = if (useInterior) visibleArea(frame, plot.width, plot.height) else result?.page
            outline = found?.corners ?: result?.outline.orEmpty()
            if (found == null) {
                candidate = null
                stable = 0
                return if (useInterior) Cue("Centre the paper.") else Cue("Hold still.", quiet = true)
            }
            if (candidate?.matches(found) != true) {
                stable = 0
                candidate = found
            }
            if (++stable < 5) return Cue("Hold still.", quiet = true)
            stable = 0
            page = found
            ink = Ink(frame, found)
            waiting = Cue(if (index == 0) "Show pen. Top left." else "Retry ${task.name}.", true)
            return waiting
        }
        outline = locked.corners
        val now = clock()
        if (guideAgain) {
            guideAgain = false
            if (requested && !stroke) {
                drawStarted = null
                resetTracking()
                waiting = Cue("Show pen.", true)
                return waiting
            }
        }
        // A draw command is latched. Lowering the nib changes the projection of the tape;
        // neither that movement nor a covered page can send us back to steering.
        drawStarted?.let { start ->
            val elapsed = now - start
            val blocker = when {
                ambiguous -> "Remove green objects."
                band != null && !outsidePaper(band) -> "Move pen off paper."
                !locked.supported(frame, full = true) -> if (relative) "Uncover the drawing area." else "Uncover the paper edges."
                else -> null
            }
            if (blocker != null || elapsed < 1200) {
                readings = 0
                return drawingStatus(elapsed, blocker ?: "Checking.")
            }
            return checkInk(frame, elapsed)
        }

        val supported = locked.supported(frame, full = false)
        val p = if (supported && !ambiguous && band != null) locked.map(band) else null
        if (p == null) {
            val lostAt = missingSince ?: now.also { missingSince = it }
            if (now - lostAt < 650) return if (waiting.quiet || !supported || ambiguous) Cue("Hold.", quiet = true) else waiting
            anchor = null
            stable = 0
            if (!supported) return Cue(if (relative) "Uncover the drawing area." else "Uncover the paper edges.", true)
            if (ambiguous) return Cue("One green band.")
            if (stroke) {
                // Do not resume steering a line blindly. If already drawn, examine real ink.
                if (locked.supported(frame, full = true)) {
                    val evidence = ink.read(frame)
                    if (evidence is Evidence.Mark) return checkInk(frame, now - lostAt, evidence)
                }
                readings = 0
                return Cue("Pause. Show pen.", true)
            }
            return if (waiting.quiet) Cue("Show pen.", true) else waiting
        }
        waiting = Cue("Show pen.", quiet = true)
        missingSince = null
        readings = 0
        val tip = PageMm(p.x + offset.x, p.y + offset.y)
        val target = if (stroke) requireNotNull(task.end) else task.start
        if (tip.distance(target) > 4) {
            anchor = null
            stable = 0
            return approach.step(tip, target)
        }
        if (anchor?.distance(tip)?.let { it <= 3 } != true) {
            anchor = tip
            stable = 0
        }
        if (!stroke && ++stable < 2) return Cue("Hold.", quiet = true)
        resetTracking()
        val end = task.end
        if (end != null && !stroke) {
            stroke = true
            return Cue(if (end.x > task.start.x) "Draw right." else "Draw up.", true)
        }
        if (index == 0) calibration = p
        drawStarted = now
        announcedHelp.clear()
        pendingHelp = ""
        lastHelpAt = 0
        return Cue(if (stroke) "Stop. Lift." else "Dot now. Then lift.", true)
    }

    private fun drawingStatus(elapsed: Long, help: String): Cue {
        if (pendingHelp != help) {
            pendingHelp = help
            helpSince = elapsed
        }
        if (elapsed < 5000) return Cue(if (stroke) "Stop. Lift." else "Dot now. Then lift.", quiet = true)
        val speak = elapsed - helpSince >= 600 && elapsed - lastHelpAt >= 3500 && announcedHelp.add(help)
        if (speak) lastHelpAt = elapsed
        return Cue(help, quiet = !speak)
    }

    private fun checkInk(frame: Frame, elapsed: Long, mark: Evidence = ink.read(frame)): Cue {
        when (mark) {
            Evidence.Uncertain, Evidence.Clear -> {
                readings = 0
                return drawingStatus(elapsed, if (mark == Evidence.Clear) {
                    if (stroke) "No line. Retry mark." else "No dot. Try darker."
                } else ink.problem.cue)
            }
            is Evidence.Mark -> Unit
        }
        val last = previous
        if (last == null || mark.start.distance(last.start) > 1 ||
            (mark.end == null) != (last.end == null) ||
            (mark.end != null && last.end != null && mark.end.distance(last.end) > 1)
        ) readings = 0
        previous = mark
        if (++readings < 3) return Cue("Checking.", quiet = true)
        resetTracking()
        ink.accept(frame)
        drawStarted = null
        stroke = false
        if (index == 0) {
            val band = calibration
            if (band == null || mark.end != null || band.distance(mark.start) > 12) {
                waiting = Cue("Tape closer to tip. Retry.", true)
                return waiting
            }
            offset = PageMm(mark.start.x - band.x, mark.start.y - band.y)
        } else {
            val end = task.end
            val correct = mark.start.distance(task.start) <= 4 && when {
                end == null -> mark.end == null
                mark.end == null -> false
                else -> mark.end.distance(end) <= 4
            }
            if (!correct) {
                waiting = Cue("Miss. Try again.", true)
                return waiting
            }
        }
        index++
        waiting = if (index == plot.tasks.size) Cue("Plot complete.", true, true)
        else Cue("Next. ${task.name}.", true)
        return waiting
    }
}
