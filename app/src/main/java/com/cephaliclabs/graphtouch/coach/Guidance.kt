package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import kotlin.math.abs

internal data class Cue(
    val text: String,
    val urgent: Boolean = false,
    val done: Boolean = false,
    val quiet: Boolean = false,
    val movement: Boolean = false,
)

/** Finish one component of the move before switching to the other. All directions
 * are page-relative; no claim about centimetres is needed for a partial view. */
internal class Approach {
    private var horizontal: Boolean? = null
    private var lastStep = ""
    private var near = false
    private var slow = false

    fun reset() {
        horizontal = null
        lastStep = ""
        near = false
        slow = false
    }

    fun step(from: PageMm, to: PageMm): Cue {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val useX = when (horizontal) {
            true -> abs(dx) > 2.5
            false -> abs(dy) <= 2.5
            null -> abs(dx) >= abs(dy)
        }
        val along = if (useX) dx else dy
        val heading = if (useX) (if (dx > 0) "Right" else "Left") else (if (dy > 0) "Down" else "Up")
        val changed = lastStep != heading
        if (changed) {
            near = false
            slow = false
        }
        horizontal = useX
        lastStep = heading
        val distance = abs(along)
        near = distance < (if (near) 14 else 10)
        slow = distance < (if (slow) 40 else 30)
        val text = when {
            near -> "Nudge ${heading.lowercase()}."
            slow -> "$heading slowly."
            else -> "$heading."
        }
        return Cue(text, movement = true)
    }
}

/** One-shot speech. Brief dropouts and visual status changes never restart a sentence. */
internal class CuePolicy {
    private var last: Cue? = null
    private var spokenAt = 0L
    private var candidate = ""
    private var since = 0L

    fun allow(cue: Cue, now: Long, speaking: Boolean, force: Boolean = false): Boolean {
        if (candidate != cue.text) {
            candidate = cue.text
            since = now
        }
        val previous = last
        if (!force) {
            if (cue.quiet || previous?.text == cue.text) return false
            if (!cue.urgent) {
                if (cue.movement && now - since < 90) return false
                if (previous != null && now - spokenAt < 400) return false
                if (speaking && !(cue.movement && previous?.movement == true)) return false
            }
        }
        last = cue
        spokenAt = now
        return true
    }
}
