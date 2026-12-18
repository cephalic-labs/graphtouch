# Phase 06 — Voice Exercise and Framing Guidance

This phase makes the live exercise usable by ear with local, offline Android TextToSpeech
and TalkBack coordination. No network permission, backend, account, telemetry, remote
inference, or runtime model download is used.

## 1. Pure Voice and Exercise Components

### `speech/SpokenText.kt`

Natural English wording used for speech and visible text:

- Careful numbers for grid coordinates: `zero`, `one`, `minus one`, `minus two, four`.
- Singular/plural movement squares: `one square left`, `two squares right and one square up`.
- One-decimal (or configurable) continuous coordinates: `minus one point five, four`.
- Movement instructions (`Move one square left.`) and origin instructions (`From the origin,
  move four squares up and two squares left.` for the default guided target `(-2, 4)`).

### `exercise/ExerciseLogic.kt`

Pure Kotlin exercise state and feedback consuming only accepted `ObservedDot` results from
`LiveSessionController`; no raw frames, target from vision, pen/hand data, or ambiguous
results enter exercise logic.

- **Guided practice (`Start practice`)**: default target `GridIntersection(-2, 4)`. Target
  can be moved with the **Target left/right/up/down** controls, clamped to Grid 01
  `[-4, 4] x [-5, 5]`. Origin directions are spoken once per page/baseline session, then
  only the target reminder is given on later page-ready events. At `(0, 0)` the guidance says
  "The target is the origin." instead of an empty movement phrase.
- **Check a point**: no target; reports the continuous or intersection reading without ever
  saying "Correct".
- **Incorrect intersection**: short real-time feedback gives the actual coordinate and
  correction relative to the last actual mark, e.g.
  `At minus one, four. Move one square left and draw again.` With directions off:
  `At minus one, four. Draw on minus two, four.` The exercise remains active; the student
  places another new dot without erasing the first. Readiness is `Ready. Target minus two,
  four.` and success is `Correct.`
- **Correct intersection**: `<coordinate>. Correct.` and `targetReached = true`; the mode and
  target stay visible.
- **Between intersections / outside grid**: explicitly says it is not on a target (guided) or
  reports the continuous position (free); never confirms a target hit.
- **Movement directions toggle**: on/off for independent solving; off removes origin and
  correction movement phrases while keeping target and position feedback.
- **Restart/baseline reset**: clears accepted-mark progress and target-reached state, keeps
  selected mode/target/directions setting, and sets origin directions to speak again after
  the next baseline is ready.

### `speech/SpeechOutput.kt`

- `SpeechOutput` boundary with explicit `SpeechEngineStatus`:
  `Initializing`, `Ready(voiceName)`, `Unavailable(reason)`, `OfflineVoiceMissing(reason)`,
  each with a visible message and retry guidance.
- `SpeechController` policy:
  - Meaningful cues have priorities `SAFETY`, `READY`, `EXERCISE`; `ALIGNMENT` is lowest.
  - Transitions with a `transitionKey` are spoken once; duplicates are suppressed.
  - Every dispatch stops any utterance in progress before speaking, preventing overlapping
    app cues.
  - Alignment cues are throttled globally by `alignmentRepeatIntervalNanos` (default 4 s),
    held back for `alignmentGapAfterMeaningfulNanos` (default 5 s) after a meaningful cue,
    and suppressed while `SpeechOutput.isSpeaking` is true, so framing chatter cannot
    interrupt exercise feedback.
  - `ExerciseVoiceSession.onAlignmentCue` speaks the same framing cue only once until
    `onAlignmentClear`/a new condition; tracking-loss guidance is owned by the one-shot
    `TrackingLost` safety event, not repeated alignment.
  - Guidance/uncertainty/hand/zoom prompts are marked `transient`; `stopTransient()` cuts
    stale speech immediately when the condition resolves (hand enters to draw, visibility
    returns, page becomes ready, zoom changes) so completed actions do not keep hearing old
    dialogue. Exercise feedback (`At ..., Move ... and draw again.`, `Correct.`) is concise
    and not transient.
  - **Repeat** replays the last meaningful (safety/ready/exercise) cue, not alignment chatter,
    and is available even while paused.
  - **Pause/resume** stops current speech and suppresses automatic cues while paused;
    resuming restores automatic feedback (the UI replays the last meaningful cue when
    available).
  - If the offline voice is not ready, the decided cue is still visible and marked not spoken;
    when the engine becomes ready it can be replayed.

### `speech/ExerciseVoiceSession.kt`

Pure coordinator between live session events, `ExerciseLogic`, and `SpeechController`:

- Page ready, accepted dot, uncertain ink, tracking lost, reset required, baseline reset,
  camera restart, Check now no ink / not safe, target adjust, directions toggle, Repeat,
  Pause/Resume, and alignment/framing cues.
- Uncertain results never confirm ink; tracking loss tells the student to clear their hand or
  centre the page and explicitly states no reset is needed; reset required explains existing
  dots become background; baseline/camera restart restarts exercise progress.

## 2. Android TTS and TalkBack Integration

### `speech/AndroidTextToSpeechOutput.kt`

- Uses local Android `TextToSpeech` and declares the Android 11+ `<queries>` intent
  `android.intent.action.TTS_SERVICE` in the manifest.
- Queries installed voices and selects **only** English voices with
  `Voice.isNetworkConnectionRequired == false`, preferring US English, higher quality, and
  deterministic voice-name ordering.
- Rejects/never falls back to a network-required voice; reports `OfflineVoiceMissing` if no
  installed offline English voice exists or can be selected, and `Unavailable` for init or
  speak errors.
- Sets accessibility speech audio attributes and speech rate/pitch for clarity.
- `retry()` safely shuts down the old engine and reinitializes with explicit status updates;
  `shutdown()` stops and releases the engine on screen dispose.
- The status callback is marshalled to the main thread; no network fallback or runtime asset
  download exists.

### `speech/AndroidAccessibleSpeechOutput.kt`

- When TalkBack/touch exploration is active, cues are routed through Android
  `announceForAccessibility` (via the screen callback); the local TTS adapter is not allowed
  to speak simultaneously, avoiding overlapping app/TalkBack speech.
- When touch exploration is off, cues use the offline English `TextToSpeech` adapter.
- Live screen dynamic status/voice text does not use a duplicate Compose `liveRegion`, so
  TalkBack does not double-announce the same cue.

## 3. Voice Framing Guidance

### `camera/FramingGuidance.kt`

- Pure `PageOrientation` (`UPRIGHT`, `ROTATED_90_CW`, `ROTATED_180`, `ROTATED_270_CW`,
  `UNKNOWN`) derived from decoded ArUco marker corner directions in upright camera
  coordinates. Array order is ignored; duplicate IDs/parallel/inconsistent marker directions
  yield `UNKNOWN`.
- `FramingCue`:
  - Rotated page: `Rotate the page upright before moving it.` Physical movement directions
    are withheld until orientation is upright.
  - Unknown orientation, no markers, or a non-clean partial set of corners:
    `Can't see all four corners. Hold steady or adjust zoom.` This avoids telling a student
    to centre an already-visible page when marker detection is the real issue.
  - Reliably upright page missing a clean left/right column or top/bottom row: conservative
    single-direction cue such as `Move page right.` (only before a baseline is active;
    ambiguous/diagonal missing sets use the corners-not-clear cue).
  - Live rectification requires all four marker IDs and allows 3 inlier corners per marker
    (still 16-corner homography, live-only max error 3 mm) so a small shake/reflection on one
    corner does not reject a clearly visible page; still-image rectification tests keep
    their original strict defaults. Trusted four-marker IDs still required (Option A).
- The analyzer reports `framingCue`/`pageOrientation` in `LiveFrameStatus`; rectification
  failures probe detected markers so orientation and framing cues remain available when
  markers are missing/occluded.
- **Option A remains in force**: strict four-marker rectification; no 3-marker fallback.
  Hand/pen covering one or two markers is re-acquirable `TRACKING_LOST`, baseline stays
  frozen, and rotated/unknown pages never start a baseline or accept dots.

### `speech/AlignmentCuePolicy.kt`

- Before baseline: framing cues and clarity cues (`blurry`, `motionDetected`,
  `largeForeground`) may be spoken once per condition with alignment throttling.
- After baseline: a missing-marker cue is not treated as a request to move the whole page;
  the one-shot `TrackingLost` safety event says `Part of the page is covered or out of view.
  Clear your hand or centre the page so the whole sheet is visible. No reset is needed.`
  and alignment does not repeat it. Upright-orientation and clarity cues still speak once
  per condition. This prevents a hand covering a corner marker from telling the student to
  move the sheet or looping the same sentence.
- Live registration (`LivePageRegistration`) now uses illumination-resistant dark-line
  curvature profiles with subpixel correlation and bilinear translation, preventing residual
  post-dot jitter from producing false `MISREGISTERED_FRAME`/`TrackingLost` chatter.
  `LiveSessionController` requires consecutive registration failures to confirm tracking loss
  and uses a longer default reset threshold, so transient noisy frames stay silent and
  scoring is withheld safely in the meantime.
- `LiveInteractionGrace` controls writing-time silence:
  - Known hand/object coverage (`largeForeground`) holds framing cues and gives up to 10 s
    to draw; if it persists, one hint says
    `Your hand is hiding the page. Take your time to draw the dot, then move your hand clear.`
    with one further page-not-clear follow-up after 8 more seconds.
  - Missing markers/rectification failure is handled separately from hand coverage: after a
    short 4 s visibility grace it gives one neutral cue,
    `I cannot see the whole page. If your hand is clear, centre the page under the camera
    and keep all four corners visible. No reset is needed.` This prevents falsely saying the
    hand is hiding after the hand has been removed.
  - As soon as the full page is visible again, the grace resets and dot scoring proceeds
    immediately.
  - Uncertain/faint change frames during writing are also quiet for up to 10 s; only if the
    page remains unclear after that does the app say it cannot read a clear dot yet.
    Manual **Check now** resets that timer and answers immediately.
  - When the hand clears, framing/rotation/clarity cues speak normally once per condition.
  - Page-ready, dot-accepted, baseline reset, and camera restart reset the grace episode.
- Accessibility design note: exact "move N squares" placement from the origin is difficult
  for a blind student without tactile grid references and can drift. Live pen/pointer
  guidance (tracking approximate pen position for directional "left/up/on target, place dot"
  cues while keeping ink coordinate measurement strictly ink-only and isolated) is the
  planned Phase 07 answer rather than relying on exact counting.

### Physical stand/jig placement

Because blind students cannot visually check corner tags or preview framing, the recommended
setup is a fixed overhead rear-camera stand/jig that holds the phone above the A4 worksheet
with the same orientation every session. Spoken left/right/up/down cues are in upright camera
view coordinates; the stand should have a stable orientation reference for the student.

## 4. Live Screen Controls (`ui/LiveCameraScreen.kt`)

- Large high-contrast Compose Material 3 touch targets (56–64 dp minimum) and headings for
  TalkBack navigation.
- **Voice guidance** card shows the last spoken message visibly even when speech is
  unavailable, plus current target/result and paused state.
- Controls: **Repeat**, **Pause voice / Resume voice**, **pinch-to-zoom directly on the
  camera preview** (continuous two-finger pinch; works anywhere on the preview area and
  updates both preview and analysis), plus large accessible **Zoom out / Zoom in / Reset
  zoom** buttons as a TalkBack/one-handed fallback, with visible `Camera zoom: N.Nx` status
  and framing checks still requiring all four page corners in view,
  **Target left/right/up/down**, **Movement directions: on/off**, **Check now**,
  **New sheet / Reset baseline** with confirmation dialog, **Retry voice** when offline
  voice is missing/unavailable, and **Back**.
- Live marker detection uses subpixel ArUco corner refinement and a slightly wider adaptive
  threshold/perimeter range; live-only rectification uses a 2.4 mm RANSAC threshold while
  retaining strict four-marker validation and still-image defaults.
- Live events are wired to `ExerciseVoiceSession`; framing/clarity alignment cues are
  throttled through `SpeechController`; `Shutdown` stops/releases TTS when leaving the screen.

## 5. Verification Status

- **Host JVM tests**: 99 total, 0 failures, including Phase 06 suites/fixes:
  `SpokenTextTest` (3), `ExerciseLogicTest` (8), `SpeechControllerTest` (7),
  `ExerciseVoiceSessionTest` (7), `AlignmentCuePolicyTest` (4), `FramingGuidanceTest` (3),
  `LiveInteractionGraceTest` (6), `LivePageRegistrationTest` (3 incl. subpixel +
  `InkDetector` no-false-misregistration), plus rotated/transient-registration and
  single-geometry-glitch regressions in `LiveSessionControllerTest` (13).
- **Host build/lint**: debug APK built (`versionCode=11`, `versionName=0.6.6-phase06`);
  lint `0 errors, 10 warnings` (pinned dependency updates + pre-existing `mipmap-anydpi-v26`
  notice); merged APK permissions contain only `CAMERA` plus AndroidX signature permission;
  no `INTERNET`/`ACCESS_NETWORK_STATE`; no PDFs/test-key/assets packaged.
- **Device/live voice verification**: initial user live test of `0.6.0-phase06` exposed
  repeated "centre the page" speech; phone logcat showed accurate accepted dots
  `(2.98, 1.99)` and `(-1.00, 3.98)` plus repeated `MISREGISTERED_FRAME`/`TrackingLost`
  churn. `0.6.1-phase06` was then tested live by the user while host watched logcat:
  accurate sequential dots were accepted and hand/palm covering recovered without reset,
  while one registration reset and unrequested speech during drawing prompted `0.6.2-phase06`
  with hand-grace timing and dark-line subpixel alignment. `0.6.2-phase06` built and installed
  on `db67b538`. Final retest pending: hand/10 s prompts, quiet writing, clarity after hand
  removal, offline voice discovery/retry, Pause/Resume/Repeat, TalkBack non-overlap, framing
  cues, and guided/free dots.
