# GraphTouch Live Camera Specification — Phase 05

This document specifies the live CameraX capture path, canonical-page session controller,
registration/stability policy, and accessibility boundary for Phase 05.

## 1. CameraX Binding and Frame Path

- Rear camera only: `CameraSelector.DEFAULT_BACK_CAMERA`.
- `Preview` and `ImageAnalysis` are bound together to the lifecycle via `ProcessCameraProvider`
  and a shared `UseCaseGroup` / `ViewPort` from `PreviewView`.
- `ImageAnalysis`:
  - `STRATEGY_KEEP_ONLY_LATEST`;
  - `OUTPUT_IMAGE_FORMAT_YUV_420_888`;
  - resolution selector requests `1280 × 960` with
    `FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER` and prefers higher resolution over capture rate;
  - dedicated single-thread `GraphTouchCameraAnalysis` executor.
- Every `ImageProxy` is closed exactly once in `finally` in `LiveFrameAnalyzer.analyze()`.
  Before closing, the Y plane is copied into an owned `OwnedGrayFrame` via
  `YPlaneFrameCopier`, respecting `rowStride`, `pixelStride`, `cropRect`, and
  `imageInfo.rotationDegrees`. No proprietary/camera buffer escapes the callback.
- The owned frame is converted to a temporary CV_8UC1 `Mat`, passed once through
  `StillFrameRectifier.rectify(input, rotationDegrees = frame.rotationDegrees)`, then the Mat
  is released in `finally`. Canonical pages are immutable pure-Kotlin `CanonicalGrayPage`.
- Debug builds log actual preview/analysis resolutions and first Y-plane dimensions/strides/
  rotation (`GraphTouchCamera` tag). On the physical phone this logged
  preview `1440×1080`, analysis `1280×960`, Y-plane rowStride `1280`, pixelStride `1`,
  rotation `90°`.
- Shared viewport: preview and analysis are bound with one CameraX `ViewPort` derived from
  `PreviewView`. The live preview is intentionally unannotated; if a future overlay is drawn
  on `PreviewView`, it must use the shared viewport / `PreviewView.getOutputTransform()`
  (documented transform). Rectified debug overlays use the single `CanonicalPage` transform
  from Phase 03.

## 2. Live Session Controller (Pure Kotlin)

`LiveSessionController` consumes timestamped `SessionObservation` records and emits
`LiveSessionEvent` events; it contains no Android, CameraX, or OpenCV dependency.

### States

`SEARCHING → STABILIZING → READY → CHANGE_OR_OCCLUSION → CLEAR_CANDIDATE → READY`, plus
`TRACKING_LOST`, `UNCERTAIN`, and `NEEDS_RESET`.

- Baseline capture requires `baselineStableFrames` (default 3) **consecutive** frames with
  reliable geometry, stable geometry, clear sharp image, no large foreground and no motion.
  Elapsed time alone never proves a clear page.
- `PageReady` is emitted once when the baseline is captured; it is spoken by the Phase 06
  voice session and appears visibly as "Page ready. You can write one new dot."
- While READY/writing, the baseline is frozen. New ink is evaluated only from clear,
  registering, stable frames (`LiveFrameAnalyzer` runs Phase 04 `InkDetector` against the
  frozen smoothed baseline).
- `DotAccepted` is emitted once after `candidateStableFrames` (default 2) consistent OneDot
  observations within `candidatePositionToleranceMm`; the coordinator then updates the
  baseline **once** to that clear frame. Identical subsequent frames compare as NoNewInk and
  emit no repeated event.
- Ambiguous or rejected/unreadable ink enters `UNCERTAIN`; confirmation is withheld.
- Manual **Check now** reruns all safety checks on the next frame; it can accept a clear,
  stable, registered OneDot immediately, reports `CheckNowNoInk`, or rejects unsafe views
  with `CheckNowNotSafe`.
- Stale/duplicate frame ids, out-of-order timestamps, and old generations after reset /
  background / camera restart are ignored.
- `resetBaseline` / `onCameraRestart` increment the generation, clear the baseline, and emit
  `BaselineReset` / `CameraRestarted`; UI requires explicit confirmation before resetting a
  live baseline and explains existing dots become background.

### Accessibility / marker-occlusion policy (Option A)

- **Strict four-marker validation is kept** for rectification/calibration (Grid 01 contract).
  Blind students are never asked to visually check or find ArUco boxes; Phase 06 provides
  spoken framing guidance (see [voice-guidance.md](voice-guidance.md)), with a fixed overhead
  stand/jig recommended as the physical aid.
- **One or two covered markers/hand/pen occlusion never force a reset**: rectification failure
  produces `geometryReliable = false`, which moves the controller to `TRACKING_LOST`,
  suspends scoring, freezes the baseline, and automatically reacquires when the full page is
  visible again. Only persistent baseline-registration failure on a clear visible page leads
  to `ResetRequired` / `NEEDS_RESET`.
- Live status copy avoids instructing a blind user to look for boxes; Phase 06 implements
  the full local voice framing/correction cue set ("Centre the page", directional nudges,
  "Clear your hand or centre the page", rotated-page request, repeat, priority safety cues).

## 3. Live Registration and Stability Preprocessing

- `LivePageRegistration` estimates small whole-pixel translation jitter between the frozen
  baseline and the current canonical page using high-frequency grid profiles
  (`maxAlignmentShiftPx = 3`, `minAlignmentCorrelation = 0.65`). Reliable small shifts are
  compensated before comparison; larger/unreliable shifts suspend scoring and request reset
  after persistent failure.
- `LivePageSmoothing` applies a live-only 3×3 binomial smoothing identically to baseline and
  candidate pages before ink comparison to suppress subpixel rectification/focus jitter along
  thin printed grid lines while preserving 2–4 mm ink dots.
- `LiveFrameInspector` measures canonical-page clarity/stability with physical/config units:
  `LiveFrameInspectionConfig(roiBorderMm=5.0, foregroundGrayThreshold=140.0,
  maxForegroundFraction=0.10, motionPixelDeltaGray=25.0, maxMotionFraction=0.03,
  maxAlignmentShiftPx=3, minAlignmentCorrelation=0.65, minSharpnessLaplacianGray=0.75,
  minContrastStdDevGray=5.0)`.

## 4. Tests

- `app/src/test/java/.../camera/LiveSessionControllerTest.kt` — 11 pure-JVM synthetic stream
  tests: baseline consecutive stability/elapsed-time trap; one-dot accept once/duplicates;
  flicker & inconsistent candidate rejection; occlusion/stationary hand/pen rejection;
  ambiguous/unreadable withholding; tracking loss/reacquire/reset required; hand covering
  markers for 12 frames never forces reset; rotated worksheet withheld until upright;
  reset/camera restart generation stale callbacks; manual Check now safety; stale
  out-of-order/duplicate frames.
- `FramingGuidanceTest.kt` — 3 tests: upright/90/180/270 orientation & rotate cue, unknown
  orientation/centre cue, conservative missing-row/column directional cues.
- `LivePageRegistrationTest.kt` — 2 tests: whole-pixel alignment & out-of-range rejection,
  mispatterned registration failure.
- `LiveFrameInspectionTest.kt` — 3 tests: quality/foreground inspection, frame motion
  fraction, smoothing suppresses subpixel-jitter false changes while preserving dots.
- `YPlaneFrameTest.kt` — 2 tests: stride/crop copying and invalid stride/rotation rejection.
- Live-camera JVM tests: 21. Full project JVM suite after Phase 06: **85 tests** passing.

## 5. Live Verification Status

- Physical phone `23122PCD1I` (Android 16 / API 36): CameraX bound rear preview `1440×1080`
  + analysis `1280×960`; Y-plane copy/rotation path ran; logs observed `PageReady` and
  `DotAccepted` in live session. Live log analysis found and fixed two real issues:
  hand/marker occlusion forcing `NEEDS_RESET`, and subpixel rectification jitter causing false
  `MISREGISTERED_FRAME`/`BROAD_CHANGE`; bounded translation alignment + live smoothing +
  re-acquirable occlusion tracking are implemented.
- **Voice/framing cues: implemented in Phase 06** (see [voice-guidance.md](voice-guidance.md));
  device/live voice verification pending because the phone was not attached in the latest
  host session.
- **Outstanding live retest**: verify sequential blank → dot → second dot without manual reset
  and hand covering one/two markers auto-recovering on the physical phone after the latest
  install; physical stand/jig, offline voice discovery, and TalkBack checks remain pending.
