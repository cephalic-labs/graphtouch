# GraphTouch

**GraphTouch by Cephalic Labs** is an offline Android prototype for blind and low-vision
students. This branch opens directly into ordinary-paper drawing lessons. The earlier Grid 01 checker remains in source, outside the current launch flow.

## Ordinary paper (experimental, initial camera trial completed)

For an ARM64 phone, `./gradlew :app:assembleDebug -Parm64Only=true` builds a smaller APK that includes only ARM64 native libraries. Omit `-Parm64Only=true` for the universal APK. Both write to `app/build/outputs/apk/debug/app-debug.apk`.

1. Put a light, rectangular sheet on a darker uncluttered surface in even light. Mount the rear camera straight overhead with the top of the phone pointing away from you. Keep the phone and paper fixed. Wrap a small bright green band as close as possible to the tip of a dark pen. Remove other green objects.
2. Enter a polynomial such as `y=2x^2-1` (powers 1–5, decimal coefficients, no multiplication sign) or points such as `1,2; 2,3`. Equations sample visible integer X values. The lesson plots dots; it does not interpolate a curve. Enter sheet dimensions in millimetres (A4 default) and the distance per unit. A camera alone cannot establish the physical size of an arbitrary sheet. The origin is the centre. On graph paper, match the scale manually; existing axes and grid alignment are not detected.
3. Choose whether to draw axes. Use the buttons or tap **Answer by voice** and say “yes” or “no” on Android 12+ devices with on-device recognition available. Only this optional action needs microphone access. Install offline English speech data in advance.
4. Clear your hand and pen briefly. The live rear preview shows the candidate area in yellow, the selected area in green and the band with a cyan ring. If a full sheet cannot be measured promptly, the app selects a clear interior area. In **Visible area · graph units** mode, the origin is the selected area's centre and distances are relative to that area. Physical scale and preprinted grid alignment are unknown. Ensure the selected area is on paper and keep both paper and mount fixed. An unmarked surface can move without detection.
5. Hold the pen upright with the tape facing the camera, hovering just above the paper. The cyan ring shows the detected band. The yellow dot is the goal. Follow one direction at a time. “Right” means move right; “Right slowly” means slow down; “Nudge right” means make a tiny move. Use **Repeat guidance** when needed. The first dot near the top left estimates the offset between tape and nib. Keep your grip, height and tilt consistent.
6. At “Dot now. Then lift.” make a solid 2–3 mm dot. Take your time. The app stops steering until it reads ink or you choose to retry. Lift your hand and pen clear of the drawing area. If no ink is visible, darken the dot. **Guide me to this dot again** resumes steering without changing the reference image. **Retry mark · keep ink and reframe** takes a new reference after the paper is clear and preserves the current step.
7. If selected, draw X from left to right and Y from bottom to top before plotting the origin and points. Each mark is checked against independently measured ink. Leave missed marks in place. Leaving the lesson or backgrounding the app ends the session.

The camera processes images in memory. Full-sheet mode uses a four-corner projection, with provisional 4 mm thresholds for the movement prompt and ink agreement. These are decision thresholds, not demonstrated accuracy. Visible-area mode uses proportional thresholds. Shadows, faint marks, heavy existing lines, paper motion or an obscured band can prevent a reading. Physical accuracy validation is pending.

### Release candidate

`./gradlew :app:assembleRelease :app:bundleRelease :app:lintRelease` builds the optimized ordinary-paper app. The release excludes the legacy worksheet OpenCV runtime, which is retained for debug instrumentation. Restore it before exposing any worksheet screens in release. Distribution requires signing with the owner's key and accessibility, accuracy and performance acceptance trials.

## Printed worksheet mode

Phases 01–04
provide the offline shell, Grid 01 geometry, still-frame rectification, and target-free ink
detection; Phase 05 binds rear CameraX Preview + ImageAnalysis, copies Y-plane frames safely,
and adds the pure-Kotlin live session controller with stability/occlusion/registration
safeguards, manual Check now, explicit baseline reset, and live-only jitter stabilization.
Phase 06 adds pure exercise logic, natural English spoken wording, offline English local TTS
with failure/retry and TalkBack coordination, full voice framing/correction guidance, visible
spoken text, Repeat/Pause/Resume, target controls, and directions toggle. The project contract
and specifications live in [AGENTS.md](AGENTS.md), [docs/geometry.md](docs/geometry.md),
[docs/rectification.md](docs/rectification.md), [docs/ink-detection.md](docs/ink-detection.md),
[docs/live-camera.md](docs/live-camera.md), and [docs/voice-guidance.md](docs/voice-guidance.md).

## What exists so far

- Single Android application module (`namespace` and `applicationId`:
  `com.cephaliclabs.graphtouch`) with minSdk 26, compile/target SDK 36, Kotlin DSL, and a
  checked-in Gradle wrapper.
- High-contrast Jetpack Compose Material 3 home screen with **Start practice** and
  **Check a point** actions, an accessible live status area, and a large touch-target
  layout.
- Camera permission requested only when an action is chosen, with denial handling and a
  settings-recovery action for permanently denied access.
- Local OpenCV initialisation with an explicit success or failure status on screen.
- A device instrumentation smoke test that generates `DICT_4X4_50` tag `0` and detects it
  using `org.opencv.objdetect.ArucoDetector`.
- Pure Kotlin package boundaries for `geometry`, `camera`, `exercise`, and `speech`, kept
  separate from Android/OpenCV/Compose code.
- Phase 02 Grid 01 geometry in pure Kotlin: `PageMm`, `GraphPoint`, `GridIntersection`, and
  `GridClassification` (`OnIntersection`, `BetweenIntersections`, `Outside`), reversible
  page/grid conversions, marker centre and 16-corner lookup, configurable classification
  with a provisional 4 mm radial tolerance (bounded below half grid pitch), nonfinite
  rejection, safe handling of extreme finite coordinates, and JVM tests covering all 99
  intersections (16 geometry tests plus 9 camera policy tests).
- Phase 03 still-frame rectification using actual OpenCV 5.1.0 bindings: upright grayscale
  conversion once, `DICT_4X4_50` Grid 01 marker detection, 16-corner image-pixel-to-page-mm
  RANSAC homography with explicit validation/failure reasons, canonical `840 × 1188`
  grayscale page at `4 px/mm`, and a debug-only rectified preview drawn on a separate display
  copy. Instrumentation fixtures cover 90/180/270° rotations, perspective skew, missing tag,
  duplicate ID, rotation metadata, mirror preprocessing, and input/validation failures; clean
  fixtures measured ≤`0.18 mm` maximum recovery error (target ≤`2 mm`).
- Phase 04 newly-visible-ink detection in pure Kotlin (`InkDetector.detectNewInk`) consuming
  only a clear canonical baseline and later page, with no target input: contrast/sharpness
  quality checks, grid-profile registration, robust illumination normalization, signed
  saturating darkening mask, morphological closing across grid lines, physical-unit
  connected-component/darkness/shape filtering, continuous centroid page-mm output, and
  `NoNewInk` / `OneDot` / `Ambiguous` / `Unreadable` results. Repeated identical frames emit
  no new event. A debug-only `LocalRealInkPairTest` path accepts local-only photo pairs from
  app external storage and skips when absent. On a physical Android 16 phone, the 24-test
  synthetic instrumentation suite passed with 0 failures, and a real printed blank-worksheet
  + one-dot photo pair returned `OneDot` at page `(84.9784, 68.4483)` mm with `0.056 mm`
  radial error (graph `(-1.0011, 4.0026)`).
- Phase 05 live CameraX camera path: rear `Preview` + `ImageAnalysis` bound to lifecycle with
  `KEEP_ONLY_LATEST`, dedicated analysis executor, stride/crop/rotation-aware Y-plane copy,
  exactly-once `ImageProxy` close in `finally`, owned frames, shared CameraX `ViewPort`,
  bounded 1280×960 analysis selection with debug dimension logging, and release of temporary
  Mats. `LiveSessionController` is pure Kotlin and runs searching → stabilizing → ready →
  change/occlusion → clear candidate → accepted/uncertain with manual **Check now**;
  baseline freezes during writing, updates once per accepted dot, and stale callbacks after
  reset/background/restart are ignored. Missing/covered markers (one or two ArUco boxes) are
  re-acquirable tracking loss, not a forced reset (Option A: strict four-marker validation
  retained; voice framing added in Phase 06).
- Phase 06 voice/exercise agent: pure `ExerciseLogic` (guided practice default target
  `(-2, 4)` with target ± controls and origin directions once; free Check a point mode;
  corrections relative to the last actual mark; wrong marks keep the exercise active and
  never confirm between/outside/ambiguous results), `SpokenText` natural numbers/plurals/zero/
  signed coordinates, prioritized/throttled `SpeechController` with Repeat and Pause/Resume,
  `AndroidTextToSpeechOutput` selecting only installed offline English voices with explicit
  unavailability/retry and no network fallback, TalkBack announcement routing to avoid
  overlapping speech, `FramingGuidance` rotation-aware spoken framing cues, visible spoken
  text, pinch-to-zoom directly on the camera preview plus accessible Zoom out/Zoom in/Reset
  controls, and large high-contrast TalkBack-friendly live controls (Check now, New sheet
  with confirmation, Retry voice). Hand covering one/two markers after baseline is handled
  with a drawing grace period (hand hint after 10 s, neutral missing-corners cue, no reset),
  not a request to move the sheet.
- No `INTERNET` permission, no backend, no accounts, no analytics, no test-key packaging,
  and no real camera-capture packaging.

Worksheet fixtures are rendered locally from the original worksheet only by
`tools/render_fixtures.sh` and are packaged into the instrumentation test APK, never the main
APK or test key.

## Requirements

- JDK 17 or newer (verified with JDK 21).
- Android SDK with Platform `36` and Build-Tools `36.0.0`.
- Either set `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) to the SDK path, or create a local,
  untracked `local.properties` with `sdk.dir=...`. Do not commit machine paths.
- No additional modules or dependency-injection framework are used.

## Quick start

```bash
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install it on a connected device with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Compile the instrumentation test APK (works without a device):

```bash
./gradlew :app:assembleDebugAndroidTest
```

Run the host JVM tests (geometry, camera policy/live session controller, framing guidance,
ink detector, exercise logic, spoken wording, speech policy, voice session, alignment cues):

```bash
./gradlew :app:testDebugUnitTest
```

Run the device instrumentation suite on a connected/authorized device or emulator (OpenCV
tag-0 smoke test, Phase 03 rectification fixtures, debug preview test, and Phase 04 ink
detection fixtures):

```bash
./gradlew :app:connectedDebugAndroidTest
```

## Pinned toolchain

- Gradle wrapper: `8.13`
- Android Gradle Plugin: `8.13.2`
- Kotlin: `2.2.21`
- Compose BOM: `2026.06.01` (Material 3 `1.4.0`)
- Lifecycle: `2.10.0`
- CameraX: `1.7.0` (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`)
- OpenCV Android artifact: `org.opencv:opencv:5.1.0`

Versions are pinned in [gradle/libs.versions.toml](gradle/libs.versions.toml). Dependencies
resolve from the official Google Maven and Maven Central repositories.

## Worksheet inputs and privacy rules

- `docs/print/GraphTouch-Worksheet.pdf` is the printable student worksheet. Preserve it
  unmodified.
- `docs/print/GraphTouch-Test-Key.pdf` is an off-camera evaluation key only. It must never
  be packaged into the APK, assets, or resources, and its trial coordinates must not be
  copied into production source.
- Real camera captures stay in memory and must never be persisted or committed.
- The app must remain strictly offline: no `INTERNET` permission in the merged manifest.

## Package layout

```text
app/src/main/java/com/cephaliclabs/graphtouch/
├── geometry/   Grid 01 models, conversions, marker lookup, and classification (pure Kotlin)
├── vision/     OpenCV rectification, canonical page, and pure-Kotlin ink detection
├── camera/     Camera permission policy, Y-plane copy, live session controller, framing guidance, CameraX binding
├── exercise/   Exercise modes and pure guided/free exercise logic
├── speech/     Spoken wording, speech policy, exercise voice session, offline TTS and TalkBack routing
└── ui/         Compose home/live screens and high-contrast theme
```
