# GraphTouch

**GraphTouch by Cephalic Labs** is an offline Android prototype for blind and low-vision
students checking physical ink dots plotted on a printed A4 graph worksheet. A rear camera on
a stand looks down at the page, checks that the sheet is framed and clear, reads the newly
added ink dot, and speaks feedback with local Android TextToSpeech.

The current milestone is **Phase 02 — Grid 01 geometry locked with JVM tests**. The Phase 01
shell is complete and its on-device launch/smoke test remains pending a phone. The project
contract and worksheet geometry live in [AGENTS.md](AGENTS.md) and
[docs/geometry.md](docs/geometry.md).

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
- No `INTERNET` permission, no backend, no accounts, no analytics, and no test-key or
  camera-capture packaging.

Live CameraX preview, rectification, ink detection, and speech feedback arrive in later
phases; the current shell does not pretend to read dots or show a camera feed.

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

Run the OpenCV tag-0 device smoke test on a connected/authorized device or emulator:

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
├── vision/     Local OpenCV initialisation and ArUco smoke probe
├── camera/     Pure Kotlin camera permission policy
├── exercise/   Exercise mode definitions
├── speech/     Speech package placeholder (local TTS adapter in Phase 06)
└── ui/         Compose home screen and high-contrast theme
```
