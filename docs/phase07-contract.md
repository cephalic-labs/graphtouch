# GraphTouch Phase 07 Contract

**Phase 07A owner**: GraphTouch implementing engineer  
**Branch**: `phase-07a-protect-checker` (created from `phase-06-accessible-voice` at `a655d87`, because local `main` is still at Phase 04 merge `4b34f1c` and does not contain Phase 05/06 integration; current work preserved, no push/merge/reset performed)  
**Last updated**: 2026-12-19

This contract records the standing rules for every subsequent Phase 07–10 agent. Read it
with [AGENTS.md](../AGENTS.md), [docs/geometry.md](geometry.md),
[docs/STATUS.md](STATUS.md), and [docs/voice-guidance.md](voice-guidance.md).

## Standing Rules

1. **Offline, local, privacy-preserving implementation**
   - Preserve the offline Kotlin, CameraX, OpenCV, Compose and local Android speech
     implementation.
   - No `INTERNET` permission, cloud calls, analytics/telemetry, raw frame storage or
     student recordings.
   - Keep test key answers, trial coordinates and test sequencing out of the APK (including
     `assets/`, `res/`, and production source).
   - Prefer existing dependencies. CLI builds and real authorized phones are sufficient.
   - Never package or persist real camera captures; frames remain in memory.

2. **Strict separation of measurement and guidance**
   - Ink detection never receives the selected target, hand location, pen location or test
     sequence. Ground truth is strictly newly visible ink on paper.
   - Navigation estimates a pen/band location without target input. Only the guidance
     layer compares that independent estimate to a waypoint.
   - Only independently measured new ink may reach exercise scoring.
   - Guidance must never emit `DotAccepted`, update/freeze/relax the ink baseline, grant
     correctness, or relax registration/image-quality gates.

3. **Preserve the working checker behaviour**
   - Keep four-marker validation for scoring, frozen baseline during occlusion, and one
     accepted mark per new dot.
   - Preserve the 10-second drawing grace period, quiet framing during writing, one reminder
     per episode, and existing TalkBack/speech routing.
   - Use neutral wording whenever the obstruction/visibility cause is unknown.
   - Existing Phase 06 checker behaviour must remain intact when navigation/tracking is
     disabled.

4. **Navigation is opt-in and gated**
   - Navigation is opt-in, independently disableable, and initially debug-only.
   - Flag off must preserve the checker without starting extra camera work or changing
     scoring.
   - Missing, uncertain or stale input means stop cues immediately; never present the last
     known location as current.
   - Do not enable user-facing guidance above the capability supported by measured
     feasibility evidence; with missing physical evidence default to checker-only.

5. **Verification discipline**
   - After each phase run the relevant tests and
     `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` where available.
   - Record exact commands, changed files, failures, unrun phone checks, branch, commit and
     next acceptance gate in `docs/STATUS.md`.
   - Keep host tests, synthetic tests, physical phone evidence and user observations
     separate.
   - Never invent results; if blocked, implement independent pieces and report the smallest
     remaining test and exact blocker.
   - Make small atomic local commits on the appropriate branch; do not push/publish.

## Phase 07A Scope

- Add debug-only aggregated timing around frame arrival, marker detection, rectification,
  registration, ink detection and result dispatch using monotonic timestamps.
- Verify camera timestamp compatibility before subtracting camera timestamps; otherwise
  report analyzer-entry latency separately.
- Measure actual analyzed FPS, p50/p95 processing time, inter-result gaps and
  baseline/reset event counts, with numeric logs sampled at most once per second and no
  frame images logged.
- Keep Phase 06 checker functionality and thresholds unchanged except genuine reproduced
  regressions; do not implement pen tracking in 07A.
- Collect 30 s blank-page baseline and wrong-dot `(-1,4)` then correction `(-2,4)` rehearsal
  on an attached authorized phone when available; otherwise mark the hardware gate pending.
