package com.cephaliclabs.graphtouch.speech

/**
 * Pure timing policy for live drawing interactions.
 *
 * While a hand/pen is on the page (or the page is temporarily changing while a dot is being
 * drawn), automatic framing/scoring speech is held back. The student gets up to
 * [handHintDelayNanos] (10 seconds) to draw without interruption. If the hand stays on the
 * page longer, one gentle hint is spoken. If the page remains unclear after that, one
 * follow-up page-centring clue is allowed. Uncertain ink changes get their own delayed hint
 * so a brief writing change never triggers an immediate "not clear" interruption.
 */
class LiveInteractionGrace(
    private val handHintDelayNanos: Long = 10_000_000_000L,
    private val pageAfterHandDelayNanos: Long = 8_000_000_000L,
    private val visibilityHintDelayNanos: Long = 4_000_000_000L,
    private val unclearHintDelayNanos: Long = 10_000_000_000L,
) {
    enum class Decision {
        NONE,
        HAND_HIDING,
        VISIBILITY_BLOCKED,
        PAGE_NOT_CLEAR_AFTER_HAND,
        UNCLEAR,
    }

    private var handSinceNanos: Long? = null
    private var handHintSpoken: Boolean = false
    private var pageAfterHandHintSpoken: Boolean = false
    private var visibilitySinceNanos: Long? = null
    private var visibilityHintSpoken: Boolean = false
    private var unclearSinceNanos: Long? = null
    private var unclearHintSpoken: Boolean = false

    fun update(
        nowNanos: Long,
        handActive: Boolean,
        unclearActive: Boolean,
        visibilityActive: Boolean = false,
    ): Decision {
        var decision = Decision.NONE
        if (!handActive) {
            handSinceNanos = null
            handHintSpoken = false
            pageAfterHandHintSpoken = false
        } else {
            val since = handSinceNanos ?: nowNanos.also { handSinceNanos = it }
            val elapsed = nowNanos - since
            if (!handHintSpoken && elapsed >= handHintDelayNanos) {
                handHintSpoken = true
                decision = Decision.HAND_HIDING
            } else if (
                handHintSpoken &&
                !pageAfterHandHintSpoken &&
                elapsed >= handHintDelayNanos + pageAfterHandDelayNanos
            ) {
                pageAfterHandHintSpoken = true
                decision = Decision.PAGE_NOT_CLEAR_AFTER_HAND
            }
        }

        if (!visibilityActive || handActive) {
            visibilitySinceNanos = null
            visibilityHintSpoken = false
        } else {
            val since = visibilitySinceNanos ?: nowNanos.also { visibilitySinceNanos = it }
            if (
                decision == Decision.NONE &&
                !visibilityHintSpoken &&
                nowNanos - since >= visibilityHintDelayNanos
            ) {
                visibilityHintSpoken = true
                decision = Decision.VISIBILITY_BLOCKED
            }
        }

        if (!unclearActive) {
            unclearSinceNanos = null
            unclearHintSpoken = false
        } else {
            val since = unclearSinceNanos ?: nowNanos.also { unclearSinceNanos = it }
            if (
                decision == Decision.NONE &&
                !handActive &&
                !unclearHintSpoken &&
                nowNanos - since >= unclearHintDelayNanos
            ) {
                unclearHintSpoken = true
                decision = Decision.UNCLEAR
            }
        }
        return decision
    }

    fun reset() {
        handSinceNanos = null
        handHintSpoken = false
        pageAfterHandHintSpoken = false
        visibilitySinceNanos = null
        visibilityHintSpoken = false
        unclearSinceNanos = null
        unclearHintSpoken = false
    }

    fun resetUnclear() {
        unclearSinceNanos = null
        unclearHintSpoken = false
    }
}
