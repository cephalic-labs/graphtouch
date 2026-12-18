# GraphTouch

**GraphTouch by Cephalic Labs** is an offline Android prototype for blind and low-vision
students checking physical ink dots plotted on a printed A4 graph worksheet. A rear camera on
a stand looks down at the page, checks that the sheet is framed and clear, reads the newly
added ink dot, and speaks feedback with local Android TextToSpeech.

The current milestone is **Phase 04 — prove physical ink detection on canonical rectified
page pairs**. Phases 01–03 provide the offline shell, Grid 01 geometry, and still-frame
rectification; Phase 04 adds a pure-Kotlin, target-free newly-visible-ink detector with
quality, registration, illumination normalization, component filtering, and an optional
local real-photo pair test path. The project contract and specifications live in
[AGENTS.md](AGENTS.md), [docs/geometry.md](docs/geometry.md),
[docs/rectification.md](docs/rectification.md), and [docs/ink-detection.md](docs/ink-detection.md).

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
- No `INTERNET` permission, no backend, no accounts, no analytics, no test-key packaging,
  and no real camera-capture packaging.

Live CameraX preview, exercise logic, and speech feedback arrive in later phases; the app
does not pretend to read dots or show a camera feed yet. Worksheet fixtures are rendered
locally from the original worksheet only by `tools/render_fixtures.sh` and are packaged into
the instrumentation test APK, never the main APK or test key.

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
├── camera/     Pure Kotlin camera permission policy
├── exercise/   Exercise mode definitions
├── speech/     Speech package placeholder (local TTS adapter in Phase 06)
└── ui/         Compose home screen and high-contrast theme
```
