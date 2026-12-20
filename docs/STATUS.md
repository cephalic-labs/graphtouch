# GraphTouch Project Status

## Ordinary-paper drawing coach — 2026-12-19

### Short live cues and uninterrupted dot placement — 0.8.0-rc1 (15)

**User observations:** Tracking worked, but lowering the pen after a dot cue restarted steering. Long distance cues and hand occlusion made it hard to reach the mark. The first revision could get stuck saying “Lift hand” or “Check paper” without telling the student how to recover. No completed physical plot or measured accuracy claimed.

**Changes:** `app/build.gradle.kts`, `app/proguard-rules.pro`, `README.md`, `docs/STATUS.md`; main Kotlin `coach/{Coach,CoachCamera,Guidance,Ink,Paper,Plot}.kt`, `ui/CoachScreen.kt`, `speech/AndroidTextToSpeechOutput.kt`; host `coach/{CoachTest,GuidanceTest,PlotTest}.kt` and Android `coach/CoachDeviceTest.kt`. One direction per cue, slowing and nudging on approach, protected dot step, 650 ms tracking dropout grace, a 1.2 s minimum drawing window with no timeout back to steering, distinct sustained blocker cues, same-dot recovery and independent three-reading ink verification. Ignore isolated noise and allow parked pens well outside the work area. Release uses R8, resource shrinking and excludes the unused OpenCV shared object; debug and instrumentation retain it.

**Host:** With `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk`, `./gradlew --offline :app:testDebugUnitTest --tests '*coach.*' -q` first failed the brief page-loss check, then passed after suppressing the stale prompt. `./gradlew --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest -q` passed; final JUnit XML totals 140 tests, 0 failures/errors/skips. `./gradlew --offline :app:assembleDebug -Parm64Only=true -q` passed. Both named local APKs refreshed by the copy commands below. `git diff --check` passed.

**Emulator before phone:** Restored the existing `gt_api30` profile's missing emulator and system image from Google's `emulator-linux_x64-16970787.zip` and `sys-img/android/x86_64-30_r11.zip`, verified archive checksums against Google repository metadata. SwiftShader initially crashed; `ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ~/.cache/opencode-toolchain/android-sdk/emulator/emulator -avd gt_api30 -port 5554 -read-only -no-window -no-audio -no-boot-anim -gpu off -no-snapshot -no-metrics -memory 1536 -cores 2 -camera-back emulated` succeeded. Using `adb` from that SDK: `adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk`, `adb -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`, `adb -s emulator-5554 shell pm grant com.cephaliclabs.graphtouch android.permission.CAMERA`, `adb -s emulator-5554 shell am instrument -w -e class com.cephaliclabs.graphtouch.coach.CoachDeviceTest com.cephaliclabs.graphtouch.test/androidx.test.runner.AndroidJUnitRunner` passed 2/2 on both revisions. CameraX preview/analysis/overlay test uses the emulator camera. Calibration, band loss during drawing and origin use generated Android frames. Emulator lacks offline English TTS; the voice fallback appeared. `adb -s emulator-5554 emu kill` stopped it.

**Phone:** `adb -s db67b538 install -r app/build/outputs/apk/debug/app-debug.apk` and `adb -s db67b538 shell am start -W -n com.cephaliclabs.graphtouch/.ui.MainActivity` succeeded after emulator tests for both revisions. `adb -s db67b538 exec-out uiautomator dump /dev/tty` filtered to app text confirmed relative mode and the old “Lift hand” state; final build opened at “Show pen. Top left.” No camera images persisted. Installed build is debug signed.

**Next acceptance test:** Physical calibration, then origin with pen lowered and tape temporarily obscured, draw, remove hand, and confirm next point only after visible ink. Check an actual miss and retry, both axis strokes, low light, a shifted sheet, TalkBack and offline voice timing with blind students. Measure positional error, battery and thermal impact across phones. Owner signing and physical acceptance remain release gates.

### Calibration and muted tape regression

**User observations**: screenshots show a pen beside the sheet with a muted green band, no cyan tracking ring and alternating calibration and ambiguous-ink prompts. The displayed rectangle is the interior area. Prior builds called ink comparison whenever no band was detected, even before any drawing cue.

**Changes**: `coach/{Band,Coach,CoachCamera,Ink,Paper}.kt`, `ui/CoachScreen.kt`, `coach/{BandTest,CoachTest,PaperTest}.kt`, `app/src/androidTest/java/com/cephaliclabs/graphtouch/coach/CoachDeviceTest.kt`, `README.md`, `docs/STATUS.md`. Compare ink only after drawing instructions, handle muted green in YUV, show goal and tracking state, add a lower segmentation threshold for shaded corners, and compensate for moderate global exposure shifts. Local obstruction remains a reason to withhold confirmation. No screenshots or camera captures stored in the app.

**Host**: `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:testDebugUnitTest --tests '*coach.*' -q` passed. Same environment with `./gradlew --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug -q` passed (134 tests, 0 skipped; lint 0 errors, 11 warnings, 5 hints), `./gradlew --offline :app:assembleDebug -Parm64Only=true -q` and `./gradlew --offline :app:assembleDebugAndroidTest -q` succeeded. Copied both named APKs as below. `git diff --check` passed.

### Phone trial and live preview revision

**Device**: Android 16, model 23122PCD1I, ARM64. `~/.cache/opencode-toolchain/android-sdk/platform-tools/adb devices -l` detected the phone; USB was intermittent. `lsusb` confirmed MTP + ADB after reconnection. With `adb` below referring to that same SDK binary, `adb install -r app/build/outputs/apk/GraphTouch-arm64-debug.apk` installed the initial build; `adb -s db67b538 install -r app/build/outputs/apk/GraphTouch-arm64-debug.apk` installed preview and `adb -s db67b538 install -r app/build/outputs/apk/debug/app-debug.apk` installed the final ARM64 revision. `adb shell am start -W -n com.cephaliclabs.graphtouch/.ui.MainActivity` succeeded after each. `adb shell input tap 610 830` was blocked by Android input permissions; user operated controls. `adb exec-out uiautomator dump /dev/tty` (filtered to app text) confirmed **Visible area · graph units** and **Pen calibration**. `adb shell dumpsys media.camera` showed active preview and 960x720 ImageReader, both at 4,885 frames produced at one observation. `adb shell dumpsys meminfo com.cephaliclabs.graphtouch`: snapshot total PSS 232,885 KiB. `adb shell dumpsys cpuinfo` referenced an older PID, so CPU usage remains unknown. No camera images saved.

**User observations**: initial missing video and repeated height cue; then live video visible but repeated edge alignment; finally the revised app reached “Show the green pen” at the existing mount height. Actual green-band tracking, dot placement, axes, correction and sustained power remain unverified.

**Changes since initial prototype**: `ui/MainActivity.kt` opens `ui/CoachScreen.kt` directly; initial `ui/GraphTouchApp.kt` changes reverted. `coach/{CoachCamera,Coach,Paper,Plot}.kt` add live preview, sensor-mapped outline and band, wide view where exposed, connected regions, automatic relative work area and graph-unit guidance. Updated `coach/{CoachTest,PaperTest}.kt`, `README.md`, `docs/STATUS.md`. The relative mode assumes paper underneath the selected area, a fixed overhead camera and stationary paper. It cannot infer physical dimensions or detect all movement.

**Host**: `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:testDebugUnitTest :app:assembleDebug -Parm64Only=true -q` passed, 130 tests including no-border calibration, covered lens and bright background clutter. `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:assembleDebug :app:lintDebug -q` passed, 0 errors, 11 warnings and 5 hints. Updated both named local APK copies using the commands below.

**Next acceptance test**: show one green band and check the cyan ring follows it. Make one calibration dot after the cue, lift the hand, and verify the app advances on independently measured ink. Check a deliberate miss and correction on the same sheet. Measure error separately for physical and proportional modes.

### Initial host prototype (before phone trial)

Branch `feature/plain-paper-coach` created from clean `main` at `8189deb`. Local prototype. Grid 01 and the print inputs are unchanged. See [ordinary-paper setup](../README.md) for assumptions and limitations.

**Changed files**: `README.md`, `docs/STATUS.md`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`; under `app/src/main/java/com/cephaliclabs/graphtouch/`, `ui/{GraphTouchApp,CoachScreen}.kt` and `coach/{Plot,Paper,Band,Ink,Coach,CoachCamera}.kt`; corresponding `app/src/test/java/com/cephaliclabs/graphtouch/coach/{Plot,Paper,Band,Coach}Test.kt`.

**Host verification** (from repository root):

- `git status -sb`, `git switch -c feature/plain-paper-coach`, `git rev-parse --short HEAD`: clean main, branch created, base above.
- `./gradlew --offline :app:testDebugUnitTest` failed with default Java 25. `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:testDebugUnitTest` passed on the baseline.
- `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:testDebugUnitTest --tests '*coach.*'` (also run with `-q`): fixed bottom-left extremum sign and ByteBuffer position/get compilation; all eight coach tests passed. Synthetic data covers rotated, strided chroma and multiple bands, framing, obstruction, movement, independent ink, both axes, calibration, no-ink, correction, retry, equations and angles.
- `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:testDebugUnitTest :app:assembleDebug :app:lintDebug -q`: fixed lifecycle overload on first run; reran successfully. JUnit XML totals: 127 tests, no failures, errors or skips. Debug APK at `app/build/outputs/apk/debug/app-debug.apk`.
- `~/.cache/opencode-toolchain/android-sdk/build-tools/36.0.0/aapt dump permissions app/build/outputs/apk/debug/app-debug.apk` showed camera, microphone and app-local receiver permission, no internet. `git diff --check` passed.
- `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:assembleDebug -Pandroid.injected.build.abi=arm64-v8a -q` retained all four native ABIs. Added an explicit optional filter. `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ANDROID_HOME=$HOME/.cache/opencode-toolchain/android-sdk ./gradlew --offline :app:assembleDebug -Parm64Only=true -q` succeeded. `unzip -l app/build/outputs/apk/debug/app-debug.apk 'lib/*/*.so'` showed only ARM64. `ls -lh app/build/outputs/apk/debug/app-debug.apk` reported 49M versus universal 198M. `JAVA_HOME=$HOME/.cache/opencode-toolchain/jdk21 ~/.cache/opencode-toolchain/android-sdk/build-tools/36.0.0/apksigner verify app/build/outputs/apk/debug/app-debug.apk` passed for both builds. Saved local copies via `cp app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/GraphTouch-universal-debug.apk` and `cp app/build/outputs/apk/debug/app-debug.apk app/build/outputs/apk/GraphTouch-arm64-debug.apk` after the respective builds. Lint: 0 errors, 10 warnings, 5 hints.

**Device tests**: `adb devices` unavailable on PATH; `~/.cache/opencode-toolchain/android-sdk/platform-tools/adb devices` listed no devices. No live tests or measurements. **User observations**: none collected for this build.

**Next acceptance test**: mount a phone above A4 on a dark surface in airplane mode. Check spoken alignment, yes/no and button paths, calibration and natural grip. Plot a line with and without axes, then repeat on graph paper and a smaller measured sheet. Measure actual ink errors against a ruler and count false confirmations. Cover one edge, shift the page, hide or duplicate the band, leave no ink, miss then correct. Verify recovery, TalkBack and voice latency. Profile sustained frame intervals, CPU, memory, battery and thermal behaviour on a low-cost phone. No accuracy or power claim until these trials pass.

## Historical worksheet status (before ordinary-paper branch)

**Previous Phase**: Phase 07B — Debug Pen-Band Observation (**Host implementation, synthetic tests, build and lint complete; live natural-grip track/update-gap physical gate and 07A hardware timing gate pending because no authorized phone is attached**)
**Repository base**: branch `phase-07b-pen-observation` created from `phase-07a-protect-checker` (`f6a7524`), which was based on `phase-06-accessible-voice` (`a655d87`). Local `main` is still at Phase 04 merge `4b34f1c` and does **not** contain Phase 05/06 integration; current Phase 06/07A work was preserved rather than switching to older `main`. No pushes/merges performed.
**Phase 07 contract**: [docs/phase07-contract.md](phase07-contract.md) · [docs/pen-observation.md](pen-observation.md)
**Last updated**: 2026-12-19

---

## 1. Phase Checklist (Round 2)

- [x] **Phase 00 — Establish the project contract**
  - Contract in [AGENTS.md](../AGENTS.md), worksheet specification in [docs/geometry.md](geometry.md), PDF hashes verified, and status reconciled to the Round 2 phase numbering.
- [x] **Phase 01 — Build an installable shell** (host complete; launch + smoke verified on API 30 emulator; physical phone pending)
  - Single Android application `com.cephaliclabs.graphtouch`, Kotlin DSL, checked-in Gradle wrapper, Compose Material 3, minSdk 26, compile/target SDK 36.
  - CameraX core/camera2/lifecycle/view, official `org.opencv:opencv:5.1.0`, local OpenCV initialisation with explicit status, tag-0 instrumentation smoke test compiled and passed on API 30 emulator.
  - High-contrast accessible home screen, permission requested on action, denial handling and settings recovery, README quick start.
- [x] **Phase 02 — Lock the geometry with tests** (complete on host/JVM)
  - Pure Kotlin models `PageMm`, `GraphPoint`, `GridIntersection`; single `Grid01` specification.
  - Reversible page-mm ↔ graph-unit conversions, marker centre/corner lookup, configurable `OnIntersection` / `BetweenIntersections` / `Outside` classification with provisional 4 mm radial tolerance (upper bound below half grid pitch) and nonfinite rejection.
  - Safe `Outside` handling for extreme finite `GraphPoint` coordinates whose page conversion overflows.
  - 16 JVM geometry tests (including all 99 intersections, extreme coordinates, tolerance bounds, and model wrapper helpers) plus 9 camera policy tests pass; no Android/camera imports in geometry source or tests.
- [x] **Phase 03 — Rectify one photograph** (complete on host + API 30 emulator; physical phone images pending)
  - `StillFrameRectifier.rectify(input, rotationDegrees, mirrorHorizontal, config)` converts 8-bit input once to upright unmirrored grayscale, runs `DICT_4X4_50` `ArucoDetector`, matches decoded `(id, corner)` to all 16 Grid 01 corners, and fits `Geometry.findHomography(..., Geometry.RANSAC, ...)` in image-pixel → page-mm units with residual thresholds in mm.
  - Explicit failure reasons for missing/duplicate IDs, malformed/empty homography, degenerate homography, insufficient per-marker inliers, invalid winding, invalid projected scale, reprojection error above threshold, grid not visible, invalid input, OpenCV unavailable, and processing errors.
  - Canonical `CanonicalPage`: single `4 px/mm` page-mm ↔ raster definition, `840 × 1188` `CV_8UC1` warp, deterministic release of temporary Mats, debug-only `DebugRectifiedPreview` on a separate ARGB bitmap copy.
  - Fixtures rendered from original worksheet PDF via `tools/render_fixtures.sh` (test APK asset only): upright, 90/180/270° rotations, perspective skew, missing marker, duplicate ID, rotation metadata, mirror preprocessing, grayscale, invalid inputs; `LocalRealFrameTest` optional path skips when no local real PNGs are supplied.
  - Emulator measurements (max recovery error): upright/rotations `0.1672 mm`, skew `0.1750 mm`; canonical marker corner error `0.250–0.354 mm`; all well below the `2.0 mm` target.
- [x] **Phase 04 — Prove physical ink detection** (host/JVM + physical phone instrumentation + real blank/one-dot physical pair complete; TalkBack/print-scale still pending)
  - Pure Kotlin `InkDetector.detectNewInk(baseline, later, config)` receives no target; checks quality and registration first; robust bright-pixel illumination normalization; signed/saturating newly-darkened mask; closing across grid lines; physical-unit component/darkness/shape filtering; continuous centroid with `Grid01` classification; results `NoNewInk` / `OneDot` / `Ambiguous` / `Unreadable`.
  - `Isolation`: detector input is only two canonical grayscale pages + config; no pen band, hand location, target, or test sequence.
  - 10 pure-JVM detector tests + full JVM suite pass; 24 phone instrumentation tests (22 executed + 2 optional local-photo skips) cover 2–4 mm dots, axes, edges, outer-border `Outside`, between-cell, blank/existing/identical/three-frame sequences, simultaneous marks, exposure differences, shifted misregistration, blur/broad-change/rejected-shape rejection; optional local real-photo pair test skips when absent.
- [x] **Phase 05 — Connect the live camera** (committed on `phase-05-live-camera`; implementation + synthetic observation streams complete; live camera binding verified on phone; final physical occlusion/sequential-dot retest pending)
  - Rear CameraX `Preview` + `ImageAnalysis` bound to lifecycle with `KEEP_ONLY_LATEST`, dedicated single-thread analysis executor, stride/crop/rotation-aware Y-plane copy, exactly-once `ImageProxy.close()` in `finally`, owned byte data before processing, shared CameraX `ViewPort`, 1280×960 resolution selection and debug dimension logging.
  - Pure-Kotlin `LiveSessionController` with states SEARCHING/STABILIZING/READY/CHANGE_OR_OCCLUSION/CLEAR_CANDIDATE/TRACKING_LOST/UNCERTAIN/NEEDS_RESET; baseline freezes, updates once after one stable accepted dot, manual Check now reruns all safety checks, explicit confirmed reset, generation-based stale callback rejection.
  - Accessibility decision Option A: strict four-marker rectification retained; blind students are not asked to visually verify boxes (fixed stand/jig + voice framing in Phase 06). Hand/pen covering one or two markers is re-acquirable `TRACKING_LOST` and never forces reset.
  - Live-only `LivePageRegistration` bounded translation reacquisition + `LivePageSmoothing` 3×3 binomial smoothing suppress subpixel rectification/focus false changes while preserving 2–4 mm dots.
  - 17 new JVM tests (10 session controller, 2 registration, 3 inspection/smoothing, 2 Y-plane copy) — total suite **57 JVM tests passing**.
- [x] **Phase 06 — Make the exercise usable by ear** (implementation + host JVM tests/lint/APK complete; phone/offline-voice/TalkBack verification pending because device was not attached)
  - Pure `ExerciseLogic` (guided practice default `(-2,4)` + target ± controls + directions toggle; free Check a point; corrections relative last actual mark; wrong mark keeps exercise active; between/outside/ambiguous never confirm; origin directions spoken once).
  - `SpokenText` natural English numbers, zero, signs, plurals, movement/origin instructions, one-decimal continuous coordinates; `SpeechController` priority/cancellation/transition-once/global alignment throttle/repeat/pause-resume/unavailable-visible policy; `ExerciseVoiceSession` event coordinator.
  - `AndroidTextToSpeechOutput` selects only installed offline English voices (`isNetworkConnectionRequired == false`), reports `OfflineVoiceMissing`/`Unavailable`, supports explicit Retry, never falls back to network; manifest adds `<queries>` `TTS_SERVICE` and keeps no `INTERNET`/`ACCESS_NETWORK_STATE`.
  - `AndroidAccessibleSpeechOutput` routes cues through TalkBack announcements when touch exploration is active and TTS otherwise; live status/voice text avoids duplicate `liveRegion` announcements.
  - `FramingGuidance` + `AlignmentCuePolicy`: orientation from marker corners, rotated page asks upright before movement, unknown orientation says "Centre the page under the camera.", conservative missing-row/column directional cues only before baseline; after baseline covered markers say clear hand/centre page/no reset needed. Analyzer probes markers on rectification failure; rotated pages never start baseline or accept dots.
  - `LiveCameraScreen`: visible spoken guidance text, Repeat, Pause/Resume voice, target left/right/up/down, movement directions on/off, Check now, New sheet/Reset baseline confirmation, Retry voice, Back; large high-contrast TalkBack-friendly controls.
  - 28 new JVM tests (3 SpokenText, 8 ExerciseLogic, 5 SpeechController, 4 ExerciseVoiceSession, 4 AlignmentCuePolicy, 3 FramingGuidance, 1 rotated-page LiveSessionController regression); **85 JVM tests total, 0 failures**. Lint **0 errors, 10 warnings**.
  - Device/live voice verification blocked during initial implementation because device was not attached; later phone log analysis after a user live test found repeated tracking-loss churn and speech interruption. Fixed in `0.6.1-phase06`: subpixel live alignment (`LivePageRegistration`) suppresses false post-dot `MISREGISTERED_FRAME`; controller debounces transient registration loss (2-frame confirmation, default 8-frame reset threshold) so it does not flap `TrackingLost`; alignment cues speak once per condition until cleared/changed and never interrupt active speech; Pause/Resume moved next to visible voice guidance; wrong-dot feedback now explicitly says to move relative to the mark, place a new dot on the target, and not erase. Device logcat from the user test is recorded below; final physical voice/TalkBack retest remains pending.
- [x] **Phase 07A — Protect the working checker and measure its speed** (host implementation + synthetic aggregator tests + build/lint complete; physical 30 s baseline/rehearsal and timing measurements pending because no phone was attached)
  - Standing rules recorded in [docs/phase07-contract.md](phase07-contract.md): offline/privacy-only stack; ink detection never receives target/pen/hand; pen navigation target-free; guidance never emits DotAccepted or updates baseline; four-marker scoring/frozen baseline/one-mark-per-dot/10 s grace/TalkBack preserved; navigation opt-in/debug-only and gated; evidence separated and reported honestly.
  - Debug-only `LiveFrameTimingAggregator` emits at most one numeric log per second: actual analyzed FPS from analyzed-frame timestamps, processing/entry-to-dispatch/dispatch p50/p95, marker detection/rectification/registration/ink detection p50/p95, inter-result gap p50/p95/max, camera timestamp compatibility counts and delta, camera-to-dispatch latency only when compatible, analyzer-entry latency separately, rectification/registration failure counts and Phase 06 event counts including `resetRequired`/`baselineReset`.
  - `StillFrameRectifier.rectify` accepts an optional debug timing listener to split marker detection from other rectification stages; `LiveFrameAnalyzer` measures analyzer entry (elapsedRealtime clock), stages, and result dispatch; per-frame debug logging removed in favor of the once-per-second summary. Camera timestamps are checked before subtraction; incompatible timestamps report `cameraToDispatchMs=n/a` and analyzer-entry latency separately.
  - Isolated timing only; Phase 06 checker/ink engine behavior and thresholds unchanged. Known-good `0.6.6-phase06` APK preserved locally at `app/build/outputs/apk/known-good/GraphTouch-0.6.6-phase06.apk` (SHA-256 `0b251949d2ced15963110168839ec3b509c4ff7d76b7aebd0d2f163d52598329`).
  - **102 JVM tests pass**, including 3 new `LiveFrameTimingTest` tests for FPS/stage latency/gaps/event counts/window reset, incompatible camera-timestamp fallback, and nearest-rank p50/p95. Lint 0 errors/10 warnings/3 hints. New build: `0.7.0-phase07a`, `versionCode=12`, APK SHA-256 `7a956ae2f833c10bd3a6dab129b7c433dce2025bc17c2b72935872b4ff09b705`.
  - **Hardware gate pending**: `adb devices -l` reported no attached device at verification time; no physical FPS/p50/p95/gap/reset measurements or 30 s blank-page / `(-1,4) -> (-2,4)` rehearsal were collected. Do not infer FPS from sparse event logs. Phase 07B must not start until the hardware checker baseline gate is met or ownership explicitly accepts continuing with pending hardware evidence.
- [x] **Phase 07B — See the pen while the hand is present** (host debug-only implementation + synthetic tests complete; no audible guidance; live natural-grip track/update-gap and physical setup gate pending because no phone attached)
  - Owner instructions in `proceed` request started 07B after 07A host completion; 07A hardware timing gate remains pending and is recorded honestly (no phone measurements invented). Implementation is independent debug-only work behind a default-off flag; checker behavior is unchanged when off.
  - `camera/ColorSampleFrame.kt`: bounded downsampled RGB copy from existing CameraX `YUV_420_888` planes before single `ImageProxy.close()` in `finally`; respects plane positions/strides/crop/rotation; max 320 samples longest dimension; no full-resolution conversion/extra binding; grayscale Y scoring input untouched.
  - `camera/GreenBandDetector.kt`: configurable HSV saturated green segmentation, 8-connected components, tiny noise/large-object filtering, multiple plausible bands -> `AMBIGUOUS`; no finger/nib heuristic, reports band centroid only.
  - `camera/PenObservation.kt` / `PenGeometryCache.kt` / `PenObservationEngine.kt`: target-free `PenObservation` states `MISSING`/`AMBIGUOUS`/`UNCALIBRATED`/`STALE`/`USABLE`; fresh four-tag geometry preferred; cached geometry allowed only during short partial obstruction with >=2 independent visible markers, <=2 mm landmark residual, age <=2 s, explicit age/uncertainty; invalidates on slip/orientation/generation/timestamp/age/reset/restart/zoom/lifecycle; motion consistency jump rejection; non-usable observations never reuse stale location.
  - `LiveFrameAnalyzer.kt` / `LiveCameraSession.kt`: debug-only default-off pen path runs before ink-analysis early returns/hand veto, emits `onPenObservation` main-thread callback, resets/invalidates cache on reset/restart/zoom/close, adds pen timing to once-per-second debug timing summary.
  - `ui/LiveCameraScreen.kt`: debug-build-only compact toggle/panel and preview `Canvas` ring overlay showing band image px/page mm, transform source, geometry age/uncertainty, reason and update rate; 1 s no-frame watchdog clears stale visible location. No pen guidance speech/tones.
  - Tests: **118 JVM tests, 0 failures** (16 new: `ColorSampleFrameTest` 3, `GreenBandDetectorTest` 5, `PenObservationEngineTest` 7, timing pen aggregation 1); lint `0 errors, 10 warnings, 5 hints`; APK `0.7.1-phase07b` (`versionCode=13`), SHA-256 `11ac1d2276b48379a72ec27e41739cd2a2d0ee924e8f342edbc74bf862f566df`.
  - **Physical gate pending**: no phone attached; natural-grip live track, update gaps, fluorescent-green physical setup, 100 mm scale bar, moving/stationary band, two green objects, disappearance/shadow/rotation/partial-marker-cover/page-slide tests and flag-on/off timing comparison remain unrun. No tip accuracy claimed; 07C not started.
- [ ] **Phase 07C–07F — Pen nib measurement/feasibility/navigation/feedback (do not start automatically)**
- [ ] **Phase 08 — Two-phone acceptance test**
- [ ] **Phase 09 — Fix regressions and freeze APK**
- [ ] **Phase 10 — Prepare the five submission links**

---

## 2. Current Environment & Toolchain

| Component | Observed State | Notes |
| :--- | :--- | :--- |
| Host OS | Linux Fedora 45 (`x86_64`) | Current session environment |
| System tools initially | No `javac`, `gradle`, `adb`, or Android SDK on `PATH` / in home | Provisioned session-local toolchain outside the repository; no machine paths committed |
| JDK used | Amazon Corretto `21.0.13.1` (`javac 21.0.13.1`) | Session-local, outside repository |
| Android SDK used | Platform `36` (rev 2), Build-Tools `36.0.0`, Platform-Tools `37.0.3` | Session-local, outside repository; selected via `ANDROID_HOME`, no `local.properties` in repo |
| Gradle | Checked-in wrapper uses Gradle `8.13` | Wrapper distribution cached locally from official distribution zip while `services.gradle.org` HEAD check was timing out |
| Devices | Physical phone `23122PCD1I` (`db67b538`), Android 16 / API 36 **not attached** at turn end (`adb devices` empty) | Phone previously passed full synthetic instrumentation `tests="24" failures="0" errors="0" skipped="2"`; Phase 06 voice/TalkBack live checks and physical retests pending |

### Pinned app dependencies (`gradle/libs.versions.toml`)

| Dependency | Version | Why |
| :--- | :--- | :--- |
| Android Gradle Plugin | `8.13.2` | Stable; supports compileSdk 36 and Kotlin DSL |
| Kotlin / Compose compiler plugin | `2.2.21` | Stable, compatible with AGP 8.13.2 and Gradle 8.13 |
| Compose BOM | `2026.06.01` | Latest tested BOM compatible with compileSdk 36 (newer BOMs require compileSdk 37/AGP 9.1) |
| Material 3 | `1.4.0` (from BOM) | Compose Material 3 |
| CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`) | `1.7.0` | Official CameraX artifacts, compileSdk 36 compatible |
| Lifecycle (`runtime-ktx`, `runtime-compose`) | `2.10.0` | `2.11.1` required compileSdk 37/AGP 9.1 and was rejected by AAR metadata check |
| AndroidX Core KTX | `1.18.0` | compileSdk 36 compatible |
| Activity Compose | `1.12.4` | compileSdk 36 compatible |
| OpenCV Android artifact | `org.opencv:opencv:5.1.0` | Official Maven Central artifact with `objdetect.ArucoDetector` |
| JUnit | `4.13.2` | JVM unit tests |
| AndroidX Test JUnit / Runner | `1.3.0` / `1.7.0` | Instrumentation smoke test |

---

## 3. OpenCV Binding Verification (Resolved Artifact)

Verified directly against `org.opencv:opencv:5.1.0` (`opencv-5.1.0.aar` → `classes.jar`) using `javap`:

- `org.opencv.android.OpenCVLoader`
  - `public static final String OPENCV_VERSION` (`5.1.0`)
  - `public static boolean initLocal()`
- `org.opencv.objdetect.Objdetect`
  - `public static final int DICT_4X4_50`
  - `public static Dictionary getPredefinedDictionary(int)`
  - `public static void generateImageMarker(Dictionary, int, int, Mat, int)`
- `org.opencv.objdetect.Dictionary`
  - `public void generateImageMarker(int id, int sidePixels, Mat img, int borderBits)`
- `org.opencv.objdetect.ArucoDetector extends org.opencv.core.Algorithm`
  - `public ArucoDetector(Dictionary, DetectorParameters, RefineParameters)`
  - `public void detectMarkers(Mat image, List<Mat> corners, Mat ids, List<Mat> rejectedImgPoints)`
- `org.opencv.geometry.Geometry` (OpenCV 5.1.0 moved calib/homography APIs here; no `org.opencv.calib3d.Calib3d` class exists in 5.1.0)
  - `public static final int RANSAC`
  - `public static Mat findHomography(MatOfPoint2f src, MatOfPoint2f dst, int method, double ransacReprojThreshold, Mat mask)`
  - `public static Mat getPerspectiveTransform(Mat src, Mat dst)` (used by fixture helper)
- `org.opencv.imgproc.Imgproc`
  - `warpPerspective(Mat src, Mat dst, Mat M, Size dsize, int flags, int borderMode, Scalar borderValue)`
  - `cvtColor`, `rectangle`, `line`, `circle`, `putText`
- `org.opencv.core.Core`: `rotate`, `flip`, `determinant`, `invert`
- `org.opencv.android.Utils`: `bitmapToMat`, `matToBitmap`
- Native library packaged as `libopencv_java5.so`.

The smoke probe generates `DICT_4X4_50` tag `0` into a white quiet-zone canvas and detects it with `ArucoDetector`.

---

## 4. Phase 01 Implementation Summary

### App shell

- Namespace/application ID: `com.cephaliclabs.graphtouch`.
- `app/src/main/java/com/cephaliclabs/graphtouch/` packages:
  - `geometry/Grid01.kt` — immutable Grid 01 constants only; transforms/classification deferred to Phase 02.
  - `vision/OpenCvState.kt`, `OpenCvRuntime.kt` — explicit `Initializing` / `Ready(version)` / `Failed(reason)` state.
  - `vision/ArucoSmokeProbe.kt` — generates and detects tag `0` with actual OpenCV bindings.
  - `camera/CameraAccessPolicy.kt` — pure Kotlin permission state machine.
  - `exercise/ExerciseMode.kt` — `Start practice` and `Check a point` modes.
  - `speech/` — package placeholder; TTS adapter deferred to Phase 06.
  - `ui/` — `MainActivity`, `GraphTouchApp`, high-contrast Material 3 theme.
- Home screen uses black/white/yellow contrast, large scalable text, 64 dp minimum button height, visible live status area, and no colour-only meanings.
- Camera permission is checked on launch and requested only after **Start practice** or **Check a point** is pressed. Denial updates visible status; permanent denial exposes **Open app settings** and rechecks permission on resume.
- No camera preview, detection result, or exercise success is faked in Phase 01; status text states explicitly that no camera preview or dot detection is active yet.
- Instrumentation smoke test: `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/OpenCvArucoSmokeTest.kt` (compiled; passed on API 30 emulator; physical phone pending).

### Permissions and packaging

- App manifest requests only `android.permission.CAMERA`.
- CameraX transitively pulled `androidx.media3:media3-common:1.9.0`, which added `android.permission.ACCESS_NETWORK_STATE`. This is explicitly removed with `tools:node="remove"` in `AndroidManifest.xml`.
- Verified APK permissions after merge: `android.permission.CAMERA` plus AndroidX's signature-level `com.cephaliclabs.graphtouch.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. No `INTERNET`, no `ACCESS_NETWORK_STATE`.
- APK scan found no PDFs, no `GraphTouch-Test-Key.pdf` data, and no `assets/` entries.

### Built artifact (rebuilt after Phase 07B performance/speech fix)

- **APK path**: `app/build/outputs/apk/debug/app-debug.apk`
- **Size**: `206,844,235` bytes
- **SHA-256**: `b9c8d710eaa9e01d1c549ed25b97df426accc9806403ea0148bdf6dca3a496e3`
- **Version**: `versionCode = 14`, `versionName = "0.7.2-phase07b"`
- **Preserved known-good checker APK**: `app/build/outputs/apk/known-good/GraphTouch-0.6.6-phase06.apk`, size `206,762,311`, SHA-256 `0b251949d2ced15963110168839ec3b509c4ff7d76b7aebd0d2f163d52598329`
- **Signing**: debug-signed (APK Signature Scheme v2 verified), not a release evaluation APK
- **AndroidTest APK**: `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`
- **Permissions verified after rebuild**: only `android.permission.CAMERA` plus AndroidX signature-level `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; no `INTERNET` or `ACCESS_NETWORK_STATE`; no PDFs/test-key/assets packaged.
- **Lint**: `:app:lintDebug` passed with 0 errors and 10 warnings (pinned-dependency version notices and the minSdk-equals-v26 adaptive icon folder notice).

---

## 4.1 Phase 02 Implementation Summary — Grid 01 Geometry

### Files

- `app/src/main/java/com/cephaliclabs/graphtouch/geometry/GridModels.kt`
  - `PageMm(x, y)`: continuous page millimetres from top-left; rejects nonfinite values.
  - `GraphPoint(gx, gy)`: continuous graph units with origin at sheet centre, +gy up; rejects nonfinite values.
  - `GridIntersection(gx, gy)`: validates printed range `gx ∈ [-4, 4]`, `gy ∈ [-5, 5]`.
  - `GridClassification` sealed interface with `OnIntersection`, `BetweenIntersections`, and `Outside`; all variants retain `continuousPageMm` and `continuousGraphPoint` for diagnostics. `Outside` carries no edge intersection.
- `app/src/main/java/com/cephaliclabs/graphtouch/geometry/Grid01.kt`
  - Single Grid 01 specification with existing sheet/grid/marker constants plus `MARKER_IDS`, typed `MARKER_CENTRES_MM`, and `PROVISIONAL_RADIAL_TOLERANCE_MM = 4.0`.
  - `pageToGraph` / `graphToPage`: exact formulas from the contract without rounding, clamping, or snapping.
  - `markerCentre`, `markerCorner`, `markerCorners`: corner order `c0=TL, c1=TR, c2=BR, c3=BL`; corners derived with `±12.0 mm` from centres; invalid IDs/indices rejected.
  - `classify(PageMm, radialToleranceMm)` and `classify(GraphPoint, radialToleranceMm)`: configurable radial tolerance, finite/non-negative validation, inclusive printed-grid bounds checked before tolerance. A point even slightly outside the grid is always `Outside`, never an edge hit.
- `app/src/test/java/com/cephaliclabs/graphtouch/geometry/Grid01Test.kt`
  - 16 tests covering specification constants, documented examples, both axes, round-trip of all 99 intersections, boundaries/corners, half-cells, edge-between-intersections, just-inside/just-outside 4 mm tolerance, configurable tolerance including 0 mm and rehearsal of the sub-10 mm upper bound, slightly-outside-grid rejection, extreme finite graph coordinates, nonfinite/negative input rejection, all four marker centres and 16 outer corners, invalid marker/corner/intersection IDs, and model wrapper helpers.
  - Test imports are limited to `org.junit.*`; geometry main imports are limited to `kotlin.math.*`. No Android, CameraX, or OpenCV dependency.

---

## 4.2 Review Fixes Applied

1. **Camera permission state machine (`CameraAccessPolicy.kt`, `GraphTouchApp.kt`)** — Replaced the fragile `shouldShowRequestPermissionRationale`-based `DENIED_PERMANENTLY` trap with `NOT_REQUESTED` / `GRANTED` / `DENIED`. Every denial can retry the system permission request, and `DENIED` always offers **Open app settings**. This covers dismissed dialogs, "Ask every time", null Activity fallback, and revoked permission. Added regression tests for dismissed first prompt, "Ask every time" resume, revoked permission, and settings recovery.
2. **Extreme finite graph points (`Grid01.kt`, `GridModels.kt`)** — `classify(GraphPoint)` now checks printed-grid bounds before converting to page mm; extreme finite points such as `GraphPoint(Double.MAX_VALUE, 0.0)` return `Outside` instead of overflowing. `Outside.continuousPageMm` is nullable solely when page conversion is not representable as a finite `Double`; `continuousGraphPoint` is always preserved. Added tests.
3. **OpenCV status recreation flicker (`GraphTouchApp.kt`)** — `produceState` now starts from `OpenCvRuntime.state` instead of always `Initializing`, preventing redundant live-region announcements on configuration changes.
4. **Accessibility feedback (`GraphTouchApp.kt`)** — Permission/action status and OpenCV status are separate live-region text nodes, and repeated taps on an already-selected action or repeated denials produce visible feedback.
5. **Edge-to-edge / system bars (`MainActivity.kt`, `themes.xml`)** — Added `enableEdgeToEdge` with dark transparent system bar styles for targetSdk 36 and removed deprecated `statusBarColor` / `navigationBarColor` / `windowLightStatusBar` theme attributes.
6. **Theme tokens (`GraphTouchApp.kt`)** — Replaced hardcoded `Color.White` / `Color.Black` with `MaterialTheme.colorScheme` tokens.
7. **Tolerance bound + helpers (`Grid01.kt`, `Grid01Test.kt`)** — Added `RADIAL_TOLERANCE_LIMIT_MM = 10.0` exclusive bound to prevent overlapping tolerance circles; added tests for values at/above the limit and for `PageMm` / `GraphPoint` wrapper conversion and classification helpers.
8. **Fresh artifacts** — Re-ran `:app:assembleDebug`, `:app:assembleDebugAndroidTest`, and `:app:testDebugUnitTest` after all fixes so APK/AndroidTest APK match the current source.
9. **Lint/manifest cleanup** — Added explicit `<uses-feature android:name="android.hardware.camera" android:required="false" />`, disabled Android 12+ cloud/device-transfer backup via `data_extraction_rules.xml` and `backup_rules.xml`, removed redundant activity label, and added monochrome adaptive-icon tags. `:app:lintDebug` now passes with 0 errors and 10 warnings (pinned-version notices + `mipmap-anydpi-v26` notice).

---

## 4.3 Phase 03 Implementation Summary — Single-Photo Rectification

See [docs/rectification.md](rectification.md) for the full unit/validation/fixture specification.

### Production code

- `vision/CanonicalPage.kt` — single page-mm ↔ raster definition (`4.0 px/mm`, `840 × 1188`), `pageMmToRaster`, `rasterToPageMm`, `imageToRasterMatrix`.
- `vision/Homography3x3.kt` — pure Kotlin 3x3 homography matrix, inverse/determinant, image-pixel → page-mm and page-mm → image-pixel mapping; documented finite checks.
- `vision/RectificationModels.kt` — `ImagePoint`, `DetectedMarker`, `RectificationConfig` (all thresholds with units), sealed `RectificationFailure` reasons, `RectificationResult.Success/Failure`.
- `vision/UprightGrayscaleFrame.kt` — one owned upright unmirrored 8-bit grayscale conversion (1ch unchanged, 3ch BGR, 4ch RGBA; optional horizontal flip then clockwise 90° rotation).
- `vision/Grid01MarkerDetector.kt` — actual OpenCV `ArucoDetector` wrapper that copies decoded IDs/corners into pure models and registers every temporary Mat for deterministic release.
- `vision/StillFrameRectifier.kt` — stateless entry point: validate input/config → preprocess once → detect → reject duplicates/missing → 16 correspondences → RANSAC homography in page mm → validate inliers, degeneracy, winding, projected scale, reprojection error, grid visibility → warp to canonical page → release all temporaries in `finally`.
- `app/src/debug/java/.../vision/DebugRectifiedPreview.kt` — debug-only preview on a separate ARGB `Bitmap` copy with grid/axes/marker outlines/IDs; canonical scoring Mat is untouched and release builds exclude the file.

### Fixtures and tests

- `tools/render_fixtures.sh` — local development-only `pdftoppm -gray -r 200` renderer for `docs/print/GraphTouch-Worksheet.pdf` only; writes `app/src/androidTest/assets/fixtures/worksheet_200dpi.png` (1654 × 2339 RGB PNG, 49,515 bytes, SHA-256 `e860cae12015bbffe97fbdcb053634a26c2fb094853aaad739e1df9df87fdfa3`). Main APK scan confirms no fixture/assets/PDF/test-key entries; only test APK contains the fixture.
- `RectificationFixtures.kt` — independent ground-truth transforms (base DPI page mapping, pixel-index rotation formulas, explicit perspective fixture transform), whiteout missing marker, copied duplicate tag, canonical marker detection error helper.
- `StillFrameRectifierTest.kt` — 11 device tests (clean upright, 90/180/270 rotations, perspective skew, rotation metadata + mirror preprocessing, combined mirror+rotation, missing marker + no stale pose, duplicate ID, validation failures/invalid inputs, invalid depth/2-channel inputs, grayscale input, 3-channel BGR input).
- `DebugRectifiedPreviewTest.kt` — verifies preview differs from canonical page and canonical Mat remains byte-identical.
- `LocalRealFrameTest.kt` — optional local-only `.png`/`.jpg`/`.jpeg` test path in target external files `real-frames/`; JPEG EXIF orientation mapped to rectifier rotation/mirror; skipped when empty.
- `app/src/test/java/.../vision/CanonicalHomographyTest.kt` — 5 pure JVM tests for canonical conversion, homography inverse/matrix composition, and inverse-overflow null handling.

### Phase 03 review fixes

- `Homography3x3.inverse()` now checks all computed inverse components for finiteness before constructing the result and returns `null` on overflow instead of throwing `IllegalArgumentException`; regression test added.
- Camera denial status no longer repeats near-identical guidance: first denial relies on the policy status; repeat denial shows `Camera permission was denied again.`. Repeated taps on an already-selected action and repeat denials call `announceForAccessibility` when the visible feedback string is unchanged, resolving the silent 3rd-tap/live-region case.
- `validateGridVisibility` now bounds intersection coordinates to `[0, width-1]` / `[0, height-1]` pixel indices.
- `LocalRealFrameTest` accepts `.png`, `.jpg`, `.jpeg` and applies EXIF orientation metadata; documented in `docs/rectification.md`.
- `app/build.gradle.kts` version bumped to `versionCode = 2`, `versionName = "0.3.0-phase03"`.
- Added tests for 3-channel BGR input, combined mirror + nonzero rotation metadata, invalid depth/2-channel input, and inverse overflow.

---

## 4.4 Phase 04 Implementation Summary — Physical Ink Detection

See [docs/ink-detection.md](ink-detection.md) for the full result/config/pipeline specification.

### Production code

- `vision/CanonicalGrayPage.kt` — immutable pure-Kotlin `840 × 1188` 8-bit canonical grayscale page buffer.
- `vision/OpenCvCanonicalPage.kt` — `fromMat` / `toMat` CV_8UC1 canonical page conversion helpers.
- `vision/InkDetectionModels.kt` — `InkDetectionConfig` (all thresholds with units), `UnreadableReason`, `InkCandidate`, `InkDiagnostics`, sealed `InkDetectionResult` (`NoNewInk`, `OneDot(positionMm, diagnostics)`, `Ambiguous`, `Unreadable`).
- `vision/InkDetector.kt` — stateless target-free `detectNewInk(baseline, later, config)`:
  - canonical ROI = grid bounds plus `roiBorderMm`;
  - quality checks (exposure mean, contrast std, Laplacian sharpness);
  - grid-profile registration (reject nonzero shift / low correlation);
  - robust linear illumination gain/offset fit on bright pixels only;
  - signed saturating newly-darkened mask `max(0, baseline - normalizedLater)`;
  - binary closing across printed grid lines/axes;
  - 8-connected component filtering by physical area/extent/aspect/fill/darkness;
  - continuous centroid -> `CanonicalPage.rasterToPageMm` -> `Grid01.classify`; never snaps or clamps.
  - broad changed regions return `Unreadable(BROAD_CHANGE)`; non-dot changes return `Unreadable(REJECTED_CHANGE_SHAPE)`; competing dot candidates return `Ambiguous`.

### Tests and debug real-pair path

- `app/src/test/java/.../vision/InkDetectorJvmTest.kt` — 10 pure-JVM synthetic-grid tests (2–4 mm dots, blank/three-frame/existing marks, axes/edges/outer-border/between-cell, two marks, exposure normalization, shifted/broad/low-quality/rejected-shape/saturated-paper reasons).
- `app/src/androidTest/java/.../vision/InkDetectorTest.kt` — instrumentation tests using the actual rectified worksheet fixture and canonical Mat conversions; includes all Phase 04 required fixture categories.
- `app/src/androidTest/java/.../vision/LocalPhotoFixtures.kt` — shared local photo decode with EXIF orientation mapping.
- `LocalRealFrameTest.kt` updated to use shared loader; `LocalRealInkPairTest.kt` optional debug-only local pair path (`files/ink-pairs/baseline.*` + `later.*`) using Phase 03 rectification then `InkDetector`, skipped when absent.
- `app/build.gradle.kts` version bumped to `versionCode = 3`, `versionName = "0.4.0-phase04"`.

### Phase 04 review fixes

- `fitIllumination` replaced plain OLS with deterministic two-point RANSAC + inlier OLS refinement (`illuminationInlierToleranceGray`, `illuminationRansacTrials`, `illuminationMaxSamples` in config) and a uniform/saturated bright-paper fallback (identity gain + mean offset), so identical saturated frames no longer return `ILLUMINATION_MISMATCH` and medium shadows do not tilt normalization.
- `REJECTED_CHANGE_SHAPE` now takes precedence over `OneDot`: one valid dot plus any rejected changed region returns `Unreadable(REJECTED_CHANGE_SHAPE)`.
- Broad-change scan no longer returns early; all components are processed and `diagnostics.candidates` / `rejectedRegions` are complete.
- Sharpness Laplacian now samples every interior pixel rather than odd-only parity, including exact grid-line centers on canonical 4 px/mm coordinates.
- `LocalRealInkPairTest` accepts all four result types and supports optional `ink-pairs/expect.txt` (`NoNewInk`/`OneDot`/`Ambiguous`/`Unreadable`) when an assertion is desired.
- Added JVM tests for saturated paper, medium shadow, rejected shape + dot, complete broad diagnostics, `EXPOSURE_OUT_OF_RANGE`, `REGISTRATION_FAILED`, `ILLUMINATION_MISMATCH`, explicit `LOW_CONTRAST`, and outer-border `Outside` dot; added instrumentation outer-border dot test.

---

## 4.5 Phase 05 Implementation Summary — Live Camera

See [docs/live-camera.md](live-camera.md) for full binding/controller/accessibility/registration
specification.

### Production code

- `camera/LiveSessionModels.kt` / `LiveSessionController.kt` — pure Kotlin state machine and
  timestamped observation/event models (no Android/OpenCV dependencies).
- `camera/YPlaneFrame.kt` — `OwnedGrayFrame` + `YPlaneFrameCopier` honoring rowStride,
  pixelStride, cropRect and rotation degrees.
- `camera/LiveFrameInspection.kt` — canonical-page clarity/foreground/motion inspection with
  config thresholds in units/mm.
- `camera/LivePageRegistration.kt` — bounded whole-pixel translation reacquisition from
  high-frequency grid profiles; persistent unreliable registration drives reset requirement.
- `camera/LivePageSmoothing.kt` — live-only 3×3 binomial smoothing for subpixel jitter.
- `camera/LiveFrameAnalyzer.kt` — CameraX `ImageAnalysis.Analyzer`: copy Y plane, close
  ImageProxy once in finally, rectify frame, inspect, align/smooth, run Phase 04 InkDetector
  against frozen baseline, feed `LiveSessionController`, update baseline once on PageReady /
  DotAccepted, log debug dimensions/frame metrics.
- `camera/LiveCameraSession.kt` — lifecycle-bound rear `Preview` + `ImageAnalysis`, shared
  `ViewPort`, resolution selection, dedicated analysis executor, CameraX cleanup, reset /
  Check now / background generation handling.
- `ui/LiveCameraScreen.kt` — live preview, accessible status/live region, **Check now**,
  **New sheet / Reset baseline** with confirmation dialog, **Back**; home actions route into
  live camera after camera permission grant.
- `ui/GraphTouchApp.kt` — pending permission mode opens live camera on grant; home status
  updated.

### Option A accessibility decision

- Strict four-marker validation remains (no 3-marker fallback).
- Blind students are not expected to visually find/check ArUco boxes; framing will be spoken
  in Phase 06 with a recommended fixed overhead stand/jig.
- Covering one or two markers with hand/pen is normal `TRACKING_LOST` occlusion: baseline is
  frozen, scoring suspended, and automatic reacquisition occurs once the full page is visible;
  it never forces reset. Only persistent clear-page registration failure requires explicit
  reset (with confirmation explaining existing dots become background).
- Full local voice framing/correction agent is scheduled for Phase 06 as requested.

### Live device findings fixed

- Initial live phone logs showed repeated false `MISREGISTERED_FRAME`/`BROAD_CHANGE` from
  subpixel rectification/focus jitter; fixed with bounded translation alignment + identical
  3×3 smoothing on baseline/candidate.
- Initial live logs showed hand covering markers caused `NEEDS_RESET` after 3 frames and
  ignored accepted dots; fixed controller to treat geometry/occlusion loss as re-acquirable
  `TRACKING_LOST` with a dedicated 12-frame missing-marker regression test.

---

## 4.6 Phase 06 Implementation Summary — Voice Exercise and Framing

See [docs/voice-guidance.md](voice-guidance.md) for full exercise/speech/framing/UI
specification.

### Production code

- `speech/SpokenText.kt` — natural English numbers, zero, signs, singular/plural squares,
  movement/origin phrases, one-decimal continuous coordinates.
- `exercise/ExerciseMode.kt` — added `sessionLabel` ("Guided practice" / "Check a point").
- `exercise/ExerciseLogic.kt` — pure guided/free exercise state/feedback with default target
  `(-2,4)`, target adjust clamped to Grid 01, directions toggle, origin directions once,
  correction relative last actual mark, never confirming between/outside/ambiguous.
- `speech/SpeechOutput.kt` — `SpeechPriority`, `SpeechEngineStatus` visible states,
  `SpeechOutput` boundary, `SpeechController` transition-once/cancellation/global alignment
  throttle/Repeat/Pause/Resume/unavailable-visible policy.
- `speech/ExerciseVoiceSession.kt` — pure event-to-exercise-to-speech coordinator for live
  events, controls, framing cues, and restarts/resets.
- `speech/AndroidTextToSpeechOutput.kt` — local Android TTS adapter selecting only installed
  offline English voices (`!isNetworkConnectionRequired`), explicit unavailable/
  offline-voice-missing status, main-thread status callbacks, safe retry/shutdown, no network
  fallback.
- `speech/AndroidAccessibleSpeechOutput.kt` — routes announcements through TalkBack when
  touch exploration is active, otherwise local offline TTS; avoids overlapping speech.
- `camera/FramingGuidance.kt` — pure orientation from decoded marker corners and conservative
  `FramingCue` selection (rotated/upright/unknown/missing clean row/column).
- `speech/AlignmentCuePolicy.kt` — pure alignment/clarity cue policy; before baseline gives
  framing/clarity cues; after baseline covered markers say clear hand or centre page with no
  reset needed instead of moving the page.
- `camera/LiveFrameAnalyzer.kt` / `LiveFrameStatus.kt` / `LiveSessionModels.kt` /
  `LiveSessionController.kt` — report framing cue/orientation, probe markers on rectification
  failure, and require upright orientation before baseline capture or dot scoring.
- `ui/LiveCameraScreen.kt` — integrated voice/exercise session and visible spoken text;
  large controls for Repeat, Pause/Resume, target left/right/up/down, directions on/off,
  Check now, New sheet/Reset baseline confirmation, Retry voice, Back; no duplicate live
  region announcements.
- `AndroidManifest.xml` — `<queries>` for `android.intent.action.TTS_SERVICE`; no network
  permissions added.
- Removed placeholder `speech/SpeechContract.kt`; version bumped to `0.6.0-phase06`
  (`versionCode = 5`).

### Tests

- Pure JVM: `SpokenTextTest` 3, `ExerciseLogicTest` 8, `SpeechControllerTest` 5,
  `ExerciseVoiceSessionTest` 4, `AlignmentCuePolicyTest` 4, `FramingGuidanceTest` 3, plus
  rotated-page regression in `LiveSessionControllerTest` (11 total) — full suite **85 tests,
  0 failures**.

---

## 4.7 Phase 07A Implementation Summary — Timing & Checker Protection

- Contract/standing rules: [docs/phase07-contract.md](phase07-contract.md).
- `camera/LiveFrameTiming.kt` (new pure Kotlin):
  - `LiveFrameTimingSample` captures monotonic entry, marker detection, rectification,
    registration, ink detection, dispatch start/end, camera timestamp, and failure flags.
  - `LiveFrameTimingAggregator` emits at most one summary per 1 s window: actual analyzed
    FPS from analyzed-frame entry span, processing/entry-to-dispatch/dispatch p50/p95,
    stage p50/p95 for marker detection/rectification/registration/ink detection, inter-result
    gap p50/p95/max, camera timestamp compatibility counts, compatible camera delta and
    camera-to-dispatch latency, analyzer-entry latency separately, rectification/registration
    failure counts, and session event counts (`pageReady`, `dotAccepted`, `uncertain`,
    `trackingLost`, `resetRequired`, `baselineReset`, `cameraRestarted`, check-now events).
  - Quantiles use nearest-rank on the sorted window; tested explicitly.
  - Camera timestamps are subtracted only when positive, not future, and within 5 s of
    analyzer-entry elapsed-realtime; incompatible timestamps produce `cameraToDispatchMs=n/a`
    while `entryToDispatchMs` remains reported.
- `vision/RectificationModels.kt` / `StillFrameRectifier.kt`: optional debug timing listener
  on `rectify(...)` reports total rectification and marker-detection durations without
  altering rectification behavior or existing callers.
- `camera/LiveFrameAnalyzer.kt`: debug-only timing around analyzer entry/copy,
  marker detection (including failure probe), rectification, registration, ink
  detection/preparation and result dispatch; emits once-per-second summary via
  `GraphTouchCamera` log tag; removed sparse per-frame/event debug logs. Existing checker
  controller, registration, smoothing, ink threshold and session behavior unchanged.
- `app/src/test/.../camera/LiveFrameTimingTest.kt`: 3 tests — FPS/stage/gap/event aggregation
  once-per-second and window reset, incompatible camera timestamps fallback to entry
  latency, nearest-rank quantile method.
- **No physical timing measurements yet**: phone `db67b538` was not attached
  (`adb devices -l` empty), so the 30 s blank-page baseline, wrong-dot `(-1,4)` then
  correction `(-2,4)` rehearsal, 1–2 tag brief cover and >10 s cover tests remain pending
  hardware gates. Do not report synthetic aggregator results as phone performance.

---

## 4.8 Phase 07B Implementation Summary — Debug Pen-Band Observation

See [docs/pen-observation.md](pen-observation.md) for full colour/geometry/overlay details.

- Target-free debug-only pen-band path, default off; no audible cues/tones; scoring/ink
  baseline/session controller untouched; flag off performs no colour copy.
- `ColorSampleFrame.kt`: bounded downsampled RGB from YUV_420_888 respecting buffer
  positions/strides/crop/rotations; owned copy before single `ImageProxy.close()` in
  `finally`; longest dimension <=320 samples.
- `GreenBandDetector.kt`: saturated green HSV component detection; single band usable,
  multiple plausible bands ambiguous, tiny/large filtered; centroid is band position, not
  nib/tip.
- `PenObservation` + `PenGeometryCache` + `PenObservationEngine`: states and reasons,
  fresh four-tag geometry, cached partial-obstruction geometry only with >=2 independent
  markers matching within 2 mm and age <=2 s (age/uncertainty reported), slip/orientation/
  generation/time/zoom/lifecycle invalidation, motion-consistency jump rejection, and no
  stale location on missing/ambiguous/stale states.
- Debug UI overlay/panel behind debuggable flag with enable/disable control, band px/page mm,
  transform/age/uncertainty/reason/update rate, 1 s stale watchdog.
- Timing log adds pen flag, penMs p50/p95, pen usable gaps and state counts once per second.
- Host verification: **118 JVM tests, 0 failures**; lint 0 errors/10 warnings/5 hints; APK
  `0.7.1-phase07b` hash `11ac1d2276b48379a72ec27e41739cd2a2d0ee924e8f342edbc74bf862f566df`.
- **Physical gate pending**: no device attached; live natural-grip track/update gaps,
  physical green-band setup and challenge trials not run. No tip accuracy or guidance claim.

---

## 5. Verification Log

### 5.1 Host Checks / Tests (Executed)

1. **Phase 01 build + JVM unit tests**
   - Command: `JAVA_HOME=<session-jdk21> ANDROID_HOME=<session-android-sdk> ./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon --console=plain`
   - Initial run failed AAR metadata check because `lifecycle-runtime-compose 2.11.1` required compileSdk 37/AGP 9.1. Pinned lifecycle to `2.10.0`.
   - Final outcome: **BUILD SUCCESSFUL**; `CameraAccessPolicyTest`: `tests="8" skipped="0" failures="0" errors="0"`.

2. **Instrumentation test compilation**
   - Command: `./gradlew :app:assembleDebugAndroidTest --no-daemon --console=plain` (same JDK/SDK env)
   - Outcome: **BUILD SUCCESSFUL**. Smoke test compiles against resolved OpenCV 5.1.0 Kotlin/Java bindings.

3. **Merged manifest / APK permission check**
   - Command: `<android-sdk>/build-tools/36.0.0/aapt2 dump permissions app/build/outputs/apk/debug/app-debug.apk`
   - Outcome: only `android.permission.CAMERA` and `com.cephaliclabs.graphtouch.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; no `INTERNET`, no `ACCESS_NETWORK_STATE`.

4. **APK badging and signature**
   - Command: `aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk`; `apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk`
   - Outcome: package `com.cephaliclabs.graphtouch`, version `0.1.0-phase01`, minSdk `26`, target/compile SDK `36`, launchable activity `.ui.MainActivity`; APK v2 signature verified (Android Debug certificate).

5. **Packaging scan**
   - Command: `unzip -l app/build/outputs/apk/debug/app-debug.apk | grep -Ei 'Test-Key|Worksheet|\.pdf|assets/'` and OpenCV native-library listing
   - Outcome: no PDF, test-key, or assets entries; `libopencv_java5.so` present for `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`.

6. **Input document preservation**
   - Command: `sha256sum docs/print/GraphTouch-Worksheet.pdf docs/print/GraphTouch-Test-Key.pdf`
   - Outcome: hashes unchanged from `docs/geometry.md` (`6f6ac3b9…f241c6` worksheet; `43161f92…122cdf` test key).

7. **Repository hygiene**
   - `local.properties` absent; no credentials or machine paths in tracked project files; Phase 01 was committed on branch `phase-01-installable-shell` in five atomic commits (`37f1965` … `7c0835e`).

8. **Phase 02 JVM unit tests**
   - Command: `JAVA_HOME=<session-jdk21> ANDROID_HOME=<session-android-sdk> ./gradlew :app:testDebugUnitTest --no-daemon --console=plain`
   - First run: test compile failed due missing explicit casts after JUnit `assertTrue`; fixed the tests.
   - Second run: one test assertion compared the input point to the origin instead of the original point; fixed the test expectation.
   - Final outcome after review fixes: **BUILD SUCCESSFUL**.
     - `Grid01Test`: `tests="16" skipped="0" failures="0" errors="0"`.
     - `CameraAccessPolicyTest`: `tests="9" skipped="0" failures="0" errors="0"`.
     - Total: 25 tests, 0 failures.
   - Import audit: geometry main imports only `kotlin.math.*`; geometry test imports only `org.junit.*`.

9. **Review-fix rebuild, packaging, and lint verification**
   - Command: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
   - Outcome: **BUILD SUCCESSFUL**; fresh debug APK and AndroidTest APK produced; `:app:lintDebug` reports **0 errors, 10 warnings**.
   - `aapt2 dump permissions`, `apksigner verify`, and `unzip -l` rechecked: only `CAMERA` + AndroidX internal signature permission; APK v2 debug-signed; no network permissions, PDFs, test key, or assets.

10. **Phase 03 JVM tests**
    - Command: `./gradlew :app:testDebugUnitTest --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; `CameraAccessPolicyTest` 9, `Grid01Test` 16, `CanonicalHomographyTest` 5 = **30 JVM tests, 0 failures**.

11. **Phase 03 emulator instrumentation tests**
    - Command: `./gradlew :app:connectedDebugAndroidTest --no-daemon --console=plain` on `gt_api30` Android 11 (API 30 x86_64, KVM, headless).
    - Outcome after review fixes: **BUILD SUCCESSFUL**; XML `tests="14" failures="0" errors="0" skipped="1"`. Executed: existing OpenCV tag-0 smoke test, 11 rectifier tests, debug preview test; skipped: `LocalRealFrameTest` (no local real images supplied).
    - Recorded measurements from logcat (`GraphTouchRectify`):
      - upright: `maxRecoveryErrorMm=0.167228`, `meanReprojMm=0.090931`, `maxReprojMm=0.101653`, `canonicalMarkerCornerErrorMm=0.25`.
      - rotation 90/180/270: `maxRecoveryErrorMm≈0.167228`, `meanReprojMm≈0.090931`, `maxReprojMm≈0.101652`, `canonicalMarkerCornerErrorMm=0.25`.
      - perspective skew: `maxRecoveryErrorMm=0.174993`, `meanReprojMm=0.077975`, `maxReprojMm=0.147441`, `canonicalMarkerCornerErrorMm=0.353553`.
      - rotation metadata 90°: `maxRecoveryErrorMm=0.167228`; horizontal mirror: `maxRecoveryErrorMm=0.167228`.
      - missing marker: `MISSING_MARKER_IDS` for `[1]`; duplicate marker: `DUPLICATE_MARKER_IDS` for `[0]`; all explicit validation/invalid-input tests passed.
    - Target `≤ 2 mm` maximum error is met on all clean synthetic fixtures.

12. **Phase 03 final build, lint, and packaging checks**
    - Command: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :app:connectedDebugAndroidTest --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; 30 JVM tests pass; connected tests `tests="14" failures="0" errors="0" skipped="1"`; lint **0 errors, 10 warnings** (pinned-version notices + `mipmap-anydpi-v26` notice).
    - Main APK `aapt2 dump permissions`: only `CAMERA` + AndroidX internal signature permission; `unzip -l` main APK: no fixture/PDF/test-key/assets. Test APK contains only `assets/fixtures/worksheet_200dpi.png`.
    - Both PDF hashes unchanged: worksheet `6f6ac3b9…f241c6`, test key `43161f92…122cdf`.

13. **Phase 04 host JVM tests**
    - Command: `./gradlew :app:testDebugUnitTest --no-daemon --console=plain`
    - Outcome after review fixes: **BUILD SUCCESSFUL**; `InkDetectorJvmTest` 10 tests, plus existing 9 camera policy + 16 geometry + 5 canonical/homography = **40 JVM tests, 0 failures**.
    - Initial JVM runs exposed calibration issues in the synthetic fixture setup: max mean gray `250` rejected a clean bright page (raised to `255`, contrast check still rejects flat white), and broad shadow skewed the global illumination fit; final estimator now uses RANSAC + inlier refinement with uniform-paper fallback.

14. **Phase 04 build/lint (pre-instrumentation)**
    - Command: `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; lint **0 errors, 10 warnings**; version `0.4.0-phase04` (`versionCode = 3`).

15. **Phase 04 physical phone instrumentation**
    - Device: `23122PCD1I` (`db67b538`), Android 16 / API 36.
    - First attempt blocked by `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`; after user confirmed USB debugging/install permission and approved prompt, retried.
    - Second run: `tests="23" failures="2" skipped="2"`; phone logcat exposed clean baseline contrast `12.25` and exposure-shifted later contrast `11.59` below default `12.0`, and broad shadow lowered raw-intensity profile correlation into `REGISTRATION_FAILED`. Fixed smallest justified: `minContrastStdDevGray` lowered to `5.0` and registration switched to high-frequency curvature grid profiles.
    - Final phone run command: `ANDROID_SERIAL=db67b538 ./gradlew :app:connectedDebugAndroidTest --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; `tests="23" failures="0" errors="0" skipped="2"` on `23122PCD1I - 16`. Executed: existing OpenCV smoke, 11 rectifier tests, debug preview test, and 8 Phase 04 `InkDetectorTest` tests; skipped: optional `LocalRealFrameTest` + `LocalRealInkPairTest` (no local real images supplied).
    - Phone logcat measurements:
      - 2 mm dot at `(-1,4)`: centroid `(85.0, 68.5)` mm error `0.0 mm`, area `4.5625 mm²`; 3 mm: `(85.0102, 68.5)` error `0.0102 mm`; 4 mm: `(85.0, 68.5)` error `0.0 mm`.
      - registration correlation `> 0.9999`; illumination gain `0.997–0.999`; blur result `Unreadable(BLURRY)` sharpness `0.468 < 0.75`; shadow result `Unreadable(BROAD_CHANGE)` captured region `1620.06 mm²` extent `40.25 × 40.25 mm`; shifted `(8,0)`/`(0,-7)` px returned `Unreadable(MISREGISTERED_FRAME)` with exact estimated shifts.

16. **Phase 04 final build/lint/package checks**
    - Command: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
    - Outcome after review fixes: **BUILD SUCCESSFUL**; 40 JVM tests, 0 failures; lint **0 errors, 10 warnings**; APK `versionCode = 3`, `versionName = "0.4.0-phase04"`; permissions only `CAMERA` + AndroidX internal signature permission; main APK has no fixture/PDF/test-key/assets.

17. **Phase 04 review-fix phone instrumentation**
    - Command: `ANDROID_SERIAL=db67b538 ./gradlew :app:connectedDebugAndroidTest --no-daemon --console=plain`
    - Outcome after fixes: **BUILD SUCCESSFUL**; `tests="24" failures="0" errors="0" skipped="2"` on `23122PCD1I - 16` (22 executed tests passed; 2 optional local-photo tests skipped). Executed 9 `InkDetectorTest` tests including outer-border `Outside` dot at `(21.8349, 68.5)` mm, not clamped to grid edge `x=25 mm`; full-pixel sharpness clean `7.0408`, blur `0.451`; broad shadow `Unreadable(BROAD_CHANGE)` area `1620.06 mm²` with complete diagnostics; medium-shadow/saturated-paper and all `UnreadableReason` paths covered in JVM tests.

18. **Phase 04 real physical blank + one-dot photo pair**
    - Real phone camera photos: printed blank Grid 01 worksheet (`IMG_20261218_101043.jpg`) and the same sheet with one hand-drawn black dot near `(-1,4)` (`IMG_20261218_101147.jpg`), pulled from phone and pushed outside Git to app-local `ink-pairs/`.
    - Command: `ANDROID_SERIAL=db67b538 ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.cephaliclabs.graphtouch.vision.LocalRealInkPairTest --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; `tests="1" failures="0" errors="0" skipped="0"`; logcat result: `OneDot` at page `(84.9784, 68.4483)` mm, graph `(-1.0011, 4.0026)`, classification `OnIntersection(-1, 4)`, radial error `0.0560 mm`; candidate area `3.625 mm²`, equivalent diameter `2.148 mm`, bounding `2.0 × 2.25 mm`, aspect `1.125`, fill `0.806`, mean darkening `77.6`, mean normalized later `95.5`.
    - An initially mis-supplied Test Key photograph was recognized and deleted unprocessed; the retaken worksheet pair above produced the result. Local app-storage and temp copies of the photos were deleted after the run; no real captures are in Git or APK.

19. **Phase 05 host JVM tests**
    - Command: `./gradlew :app:testDebugUnitTest --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; total **57 JVM tests, 0 failures**: CameraAccessPolicy 9, LiveFrameInspection 3, LivePageRegistration 2, LiveSessionController 10, YPlaneFrame 2, Grid01 16, CanonicalHomography 5, InkDetectorJvm 10.
    - New synthetic streams cover consecutive stable baseline / elapsed-time non-proof, accept once & duplicate identical frames, flicker/inconsistent candidates, occlusion & stationary hand/pen, ambiguous/unreadable withholding, tracking loss/reacquire/reset, **hand covering markers 12 frames without reset**, reset/camera-restart generation stale callbacks, manual Check now safety, stale/out-of-order/duplicate frames, Y-plane stride/crop, registration alignment, and subpixel-jitter smoothing with dot preservation.

20. **Phase 05 build/lint/package checks**
    - Command: `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; lint **0 errors, 10 warnings**; APK `versionCode = 4`, `versionName = "0.5.0-phase05"`, size `206,791,282` bytes, SHA-256 `35f78a202f5307120e33f665300cf88e0b580732304ff3dc5b23bc67f6d4eaaa`.

21. **Phase 05 live phone camera observations (partial gate)**
    - Device `23122PCD1I` (Android 16 / API 36): live CameraX bound rear preview `1440×1080` + analysis `1280×960`, viewPort `11/9`, Y-plane `1280×960 rowStride=1280 pixelStride=1 rotation=90°`; debug logging confirmed actual dimensions.
    - Live logs observed `PageReady`, `DotAccepted`, status UI and analyzer frames. Logs also exposed two bugs: subpixel rectification/focus jitter produced false `MISREGISTERED_FRAME`/`BROAD_CHANGE` (fixed by bounded `LivePageRegistration` + identical `LivePageSmoothing`), and hand covering corner markers produced `NEEDS_RESET` after 3 frames and silently suppressed later dots (fixed as re-acquirable `TRACKING_LOST`; dedicated regression test added).
    - Latest APK with all fixes installed on phone; final user retest for sequential dots without reset and one/two covered markers after Option A decision remains pending.
    - Decision with user: **Option A** — keep strict 4-marker validation, no 3-marker fallback; use fixed stand/jig + full local voice framing in Phase 06; hand/pen covering 1–2 markers must never trigger reset.

22. **Phase 06 host JVM tests**
    - Command: `JAVA_HOME=<session-jdk21> ANDROID_HOME=<session-android-sdk> ./gradlew :app:testDebugUnitTest --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; **85 JVM tests, 0 failures**: CameraAccessPolicy 9, FramingGuidance 3, LiveFrameInspection 3, LivePageRegistration 2, LiveSessionController 11, YPlaneFrame 2, ExerciseLogic 8, Grid01 16, AlignmentCuePolicy 4, ExerciseVoiceSession 4, SpeechController 5, SpokenText 3, CanonicalHomography 5, InkDetectorJvm 10.
    - Test coverage includes natural spoken zero/signs/plurals/decimals, target-origin phrasing, guided wrong-mark correction relative last mark then correct mark, free-mode intersection/between/outside, directions suppression, target ± clamping/restart, priority/cancellation/transition-once, global alignment throttling, Repeat/Pause/Resume, unavailable offline voice visible-without-speaking, live event coordination/restart, rotated-page baseline/acceptance blocking, marker-occlusion/no-reset cues, and framing orientation/directional cues.

23. **Phase 06 build/lint/package checks**
    - Command: `JAVA_HOME=<session-jdk21> ANDROID_HOME=<session-android-sdk> ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; debug APK rebuilt `versionCode=5`, `versionName=0.6.0-phase06`, size `206,887,429` bytes, SHA-256 `7c43c468df3ed757addc55d2c1403649565d819cfec678619c4ef4cb7b753b46`; lint `0 errors, 10 warnings`.
    - `aapt2 dump permissions`: only `CAMERA` + AndroidX internal signature permission; no `INTERNET`/`ACCESS_NETWORK_STATE`. `aapt2 dump badging`: version `0.6.0-phase06`, minSdk 26, target/compile 36. `unzip -l`: no PDF/test-key/assets. `apksigner verify`: APK Signature Scheme v2 verified. Worksheet/Test-Key PDF hashes unchanged.

24. **Phase 06 initial device/live voice attempt (blocked)**
    - Command: `ANDROID_SERIAL=db67b538 adb devices -l`
    - Outcome: no devices attached (`adb: device 'db67b538' not found`). Initial Phase 06 implementation was therefore verified only on host.

25. **`0.6.5-phase06` pinch-to-zoom implementation**
    - User feedback: zoom should behave like a camera app via pinch gesture rather than only buttons, with blind-user accessibility in mind.
    - Added continuous two-finger pinch zoom directly on the live camera preview (`detectTransformGestures` overlay, CameraX `CameraControl.setZoomRatio` with ratio updates); `LiveCameraSession.zoomBy(scaleFactor)` now tracks current/min/max zoom optimistically for smooth pinch gestures, with `zoomIn`/`zoomOut`/`resetZoom` reusing the same path. Kept large **Zoom out / Zoom in / Reset zoom** buttons as TalkBack/one-handed fallback, visible `Camera zoom: N.Nx` status, and preview semantics description `Camera preview. Pinch with two fingers to zoom camera.`; zoom changes re-arm framing guidance.
    - Outcome: **97 JVM tests, 0 failures**; lint 0 errors, 10 warnings, 3 hints; APK `versionCode=10`, `versionName=0.6.5-phase06`, size `206,778,695` bytes, SHA-256 `664dd094be923d5661adcd4d052537a597ffda2d446d956a48909a2f0b481c3f`; permissions only `CAMERA` + AndroidX internal; hidden Android SDK/JDK toolchain had to be re-provisioned after `/tmp` cleanup. Phone `db67b538` was not attached at install time (`adb devices` empty / waiting for device), so `0.6.5` is built but **not yet installed**; reinstall once phone reconnects.

26. **`0.6.4-phase06` zoom controls, corner-message fix, live rectifier robustness**
    - Live logs on `0.6.3` (`GraphTouchCamera`) showed repeated rectification failures: `Insufficient inliers: total=14 perMarker={0=4,1=4,2=4,3=2} requiredPerMarker=4` and intermittent `Missing required Grid 01 marker IDs` for different corners, while the page was visible in preview. The old `FramingCue.CentrePage` fallback therefore told the user to centre an already-visible page. User requested camera zoom controls for clearer vision.
    - Fixes: added accessible **Zoom out / Zoom in / Reset zoom** controls (60+ dp) with visible `Camera zoom: N.Nx` status and `CameraControl.setZoomRatio` with 1.3× steps, zoom-state observation and cleanup in `LiveCameraSession`; changed unknown/partial corner framing cue from "Centre the page under the camera." to `I cannot clearly see all four page corners. Keep the whole page inside the camera view, hold steady, and adjust zoom if needed.`; visibility blocked cue uses the same neutral wording; added live 4-marker detector tuning (subpixel corner refinement, adaptive threshold range, perimeter range) and live-only RANSAC threshold 2.4 mm while keeping strict four-marker validation and still-rectifier defaults.
    - Outcome: **97 JVM tests, 0 failures**; lint 0 errors, 10 warnings, 3 hints; APK `versionCode=9`, `versionName=0.6.4-phase06`, size `206,762,311` bytes, SHA-256 `7fcf092f1c752ffcde41efddf64a5743f2f427552be9b5c7a2413c67e31817a6`; permissions only `CAMERA` + AndroidX internal; no PDFs/test-key/assets; installed and launched on `db67b538` with fresh logcat for retest.

27. **`0.6.3-phase06` hand-detection/visibility fix after user retest**
    - User reported `0.6.2-phase06` still waited after drawing, then said the hand was hiding after the hand was removed, and gave no dot feedback.
    - Root cause: `0.6.2` treated any post-baseline `rectificationFailure` (missing markers with known orientation) as `handActive`, so a page that was not fully visible after the hand left stayed in the 10-second hand-hiding wait forever and dot scoring stayed suspended. UI also suppressed uncertain feedback for a full 10 s even when the hand was no longer covering the page.
    - Fix: `handActive` now only means `status.largeForeground == true` (known hand/object covering the page, 10 s hint). Missing-marker visibility failure is a separate 4 s `VISIBILITY_BLOCKED` grace with a neutral `I cannot see the whole page. If your hand is clear, centre the page under the camera and keep all four corners visible. No reset is needed.` cue. When markers return, grace resets immediately so the dot is scored without waiting. Uncertain timing remains independent; manual Check now resets its timer and speaks immediately. Added debug logging for rectification failure/orientation/framing cue and voice-grace state for the next live test.
    - Outcome: **97 JVM tests, 0 failures**; lint 0 errors, 10 warnings; APK `versionCode=8`, `versionName=0.6.3-phase06`, size `206,762,311` bytes, SHA-256 `1f601e5a7140ece1aeb0bd9b4041790a023f698379f07979c5b7d5272c9b0cb8`; installed on `db67b538`, logcat cleared and app launched for retest.

28. **Live phone retest logs and `0.6.2-phase06` hand-grace/alignment fix**
    - User tested `0.6.1-phase06` live while host watched `adb logcat` (`GraphTouchCamera`). Logs showed accurate accepted dots at `(1.99,-2.97)`, `(-2.01,3.99)`, `(-2.01,-0.97)`, `(-1.00,1.99)`, hand/palm covering page (`largeFg=true`) recovering without reset, and one registration reset around `14:40:14` where raw-profile `corrX` dropped to `~0.5` while sharp.
    - User requested: keep "centre the page" guidance silent while the hand is drawing; wait up to 10 s for drawing, then say the hand is hiding the page; if the page remains unclear after hand removal, say the page is not clear. User also flagged that blind students cannot reliably count exact grid squares from the origin without live guidance; this is recorded as the next accessibility design issue (pen/pointer live guidance in Phase 07, separate from ink-only measurement).
    - Fixes: `LivePageRegistration` returns to illumination-resistant dark-line curvature profiles with subpixel correlation/bilinear translation; new pure `LiveInteractionGrace` delays hand/unclear speech (10 s hand hint, 18 s page-after-hand hint, 10 s unclear hint); UI suppresses alignment/framing and uncertain/tracking-lost chatter while hand/occlusion is active, exposes waiting status, resets grace on accepted dot/page ready/reset/restart, and speaks clarity/framing cues only after the hand clears.
    - Outcome: **96 JVM tests, 0 failures**; lint 0 errors, 10 warnings; APK `versionCode=7`, `versionName=0.6.2-phase06`, size `206,762,311` bytes, SHA-256 `eef5b99241a12df6a97af37e592e596b8a33742ebe27610dc16f56db657ebeb7`; permissions only `CAMERA` + AndroidX internal; no PDFs/test-key/assets; installed on phone `db67b538` (`versionCode=7`, `0.6.2-phase06`). Live retest pending.

29. **Phone logcat from user live test and `0.6.1-phase06` fix verification**
    - User installed `0.6.0-phase06`, tested live, and reported looping "centre the page" voice, repeated speech with no stop, coordinates read but unclear next action.
    - Host logcat (`adb logcat -d -s GraphTouchCamera:V`) showed accepted dots at graph `(2.98, 1.99)` and `(-1.00, 3.98)`, followed by alternating `MISREGISTERED_FRAME` / `BROAD_CHANGE` frames and repeated `TrackingLost` events with small shifts such as `(0,1)` corr `(0.979,0.900)`. Root cause: live alignment was integer-only and InkDetector rejected residual subpixel registration; one-frame registration failures emitted repeated safety speech; alignment cues could repeat and interrupt exercise speech.
    - Fixes: raw-profile subpixel correlation + bilinear translation in `LivePageRegistration`; `LiveSessionConfig.registrationLostConfirmFrames = 2`, default `maxTrackingLostFrames = 8`; controller silent hold on transient registration jitter; one-shot alignment dedupe (`onAlignmentCue`/`onAlignmentClear`); alignment suppressed while `SpeechOutput.isSpeaking` and 5 s post-meaningful gap; TTS `UtteranceProgressListener`; clearer guided wording (`Move ..., then place a new dot on ..., Do not erase your first mark.`); Repeat/Pause/Resume moved below voice guidance card.
    - Outcome after fixes: **90 JVM tests, 0 failures**; `:app:lintDebug` 0 errors, 10 warnings; debug APK `versionCode=6`, `versionName=0.6.1-phase06`, size `206,762,311` bytes, SHA-256 `08a85ef03447715b027c2fe1a8b873428780f85e752a2e3cb0c5c89bfde262f3`; merged permissions only `CAMERA` + AndroidX internal signature permission; no PDFs/test-key/assets; APK installed successfully on phone `db67b538` (`versionCode=6`, `0.6.1-phase06`). Live voice/behavior retest by user pending.

30. **`0.6.6-phase06` concise real-time UI/speech and shake-tolerant live rectification**
    - User sent screenshots and feedback: screen looked like a wall of huge cards/paragraphs; speech was story-length and stale after actions completed; page was visibly in the preview yet app said part of page not fully visible and single shakes triggered `Insufficient inliers total=15 perMarker={0=4,1=4,2=3,3=4} requiredPerMarker=4`; zoom should support pinch.
    - Fixes:
      - Live-only rectification config allows `minInliersPerMarker=3` and `maxReprojectionErrorMm=3.0` with `ransacReprojectionThresholdMm=2.4` (still requires all 4 marker IDs detected and strict 16-corner homography; still-image defaults unchanged). Controller adds `geometryLostConfirmFrames=2` so a single shake does not emit `TrackingLost`.
      - Shortened all spoken/exercise/framing cues to real-time phrases (`Ready. Target minus two, four.`, `At minus one, four. Move one square left and draw again.`, `Correct.`, `Dot unclear. Try again or press Check now.`, `Can't see all four corners. Hold steady or adjust zoom.`, `Hand hiding page. Finish your dot, then move your hand clear.`).
      - Added `SpeechRequest.transient` + `SpeechController.stopTransient()`; framing/visibility/uncertainty/hand prompts are transient and stopped immediately when the condition resolves (hand enters, visibility/state returns ready, zoom changes). Defaults shortened (alignment gap 2 s, repeat 3 s).
      - Rewrote `LiveCameraScreen` compactly: spoken cue + target at top, Repeat/Pause, preview early with pinch overlay, compact Zoom out/in + `Zoom N.Nx · pinch preview` + Reset, concise status + compact last-dot line, compact target controls/actions, voice status card only shown when voice is not ready; removed verbose raw error/status paragraphs.
    - Outcome: **99 JVM tests, 0 failures** (`SpeechControllerTest` adds transient-stop regression; `LiveSessionControllerTest` adds single-shake geometry regression); lint 0 errors, 10 warnings, 3 hints; APK `versionCode=11`, `versionName=0.6.6-phase06`, size `206,762,311` bytes, SHA-256 `0b251949d2ced15963110168839ec3b509c4ff7d76b7aebd0d2f163d52598329`; installed and launched on `db67b538` with cleared logcat.

31. **Phase 07A host tests/build/lint and hardware gate**
    - Branch: `phase-07a-protect-checker` from `phase-06-accessible-voice` (`a655d87`). `main` remains at `4b34f1c` (Phase 04 merge) and is behind Phase 05/06; no switch/merge/reset/stash/push performed.
    - Command: `JAVA_HOME=/home/yaazh/.cache/opencode-toolchain/jdk21 ANDROID_HOME=/home/yaazh/.cache/opencode-toolchain/android-sdk ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; **102 JVM tests, 0 failures** (including `LiveFrameTimingTest` 3); lint `0 errors, 10 warnings, 3 hints`; debug APK `versionCode=12`, `versionName=0.7.0-phase07a`, size `206,970,030`, SHA-256 `7a956ae2f833c10bd3a6dab129b7c433dce2025bc17c2b72935872b4ff09b705`; permissions only `CAMERA` + AndroidX internal signature permission; no PDFs/test-key/assets in main APK.
    - Known-good preserved: `app/build/outputs/apk/known-good/GraphTouch-0.6.6-phase06.apk`, SHA-256 `0b251949d2ced15963110168839ec3b509c4ff7d76b7aebd0d2f163d52598329`.
    - Hardware attempt: `ANDROID_SERIAL=db67b538 adb devices -l` returned no attached device. **No actual analyzed FPS, p50/p95 processing, inter-result gap, camera timestamp delta or reset-count phone measurements were collected; hardware gate pending.** No physical rehearsal run; no speech observations claimed for 07A.

33. **`0.7.2-phase07b` live performance and false "page moving/can't see dot" fix**
    - User tested `0.7.1-phase07b` live on `db67b538` with phone on a stand; reported frequent "can't see the dot" and "page moving" while mounted.
    - Actual phone timing log measurements before fix (`GraphTouchCamera`): scoring frames took **~1.40–1.70 s/frame** (`processingMs` p50/p95 1,448/1,468 ms samples; regMs ~490–560 ms; inkMs ~745–880 ms; markerMs ~30–60 ms; penMs ~10 ms with debug tracking on), baseline actual analyzed rate **~0.6 fps** during scoring; rectification-failure frames ~140–180 ms. This is why motion/uncertainty flipped across 1.5 s gaps and speech repeated.
    - Optimized while preserving checker semantics/results: direct pixel-array access in `LivePageSmoothing`, `LiveFrameInspection`, `LivePageRegistration`, `InkDetector`; 2-pixel profile sampling for registration/ink registration; reusable correlation workspace and fast interior bilinear/integer shifts in `LivePageRegistration`; primitive arrays in illumination fit; early `NoNewInk` return when darkness mask is empty; linear-time sliding-window morphological closing; bulk `Mat` get/put in `OpenCvCanonicalPage` and frame Mat copy; bulk Y-plane copy for `pixelStride==1`.
    - False-speech fix: after baseline, `motionDetected`/`blurry` no longer trigger immediate "Page moving/Image blurry" cues; they route through the existing writing/clarity grace so transient pen/hand movement stays quiet and a sustained issue gets one neutral unclear prompt after 10 s. Existing 10 s hand grace, phone-mounted stability and scoring withheld gates unchanged.
    - Host: **119 JVM tests, 0 failures** (includes new alignment-clarity test; all existing ink/registration/observation tests pass unchanged); lint 0 errors/10 warnings/5 hints; APK `versionCode=14`, `versionName=0.7.2-phase07b`, size `206,844,235`, SHA-256 `b9c8d710eaa9e01d1c549ed25b97df426accc9806403ea0148bdf6dca3a496e3`; installed and launched on `db67b538` with cleared logs. Post-fix actual phone timing measurement and live voice retest pending user test.

32. **Phase 07B host tests/build/lint and pending physical gate**
    - Branch: `phase-07b-pen-observation` from `phase-07a-protect-checker` (`f6a7524`).
    - Command: `JAVA_HOME=/home/yaazh/.cache/opencode-toolchain/jdk21 ANDROID_HOME=/home/yaazh/.cache/opencode-toolchain/android-sdk ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --no-daemon --console=plain`
    - Outcome: **BUILD SUCCESSFUL**; **118 JVM tests, 0 failures** (`ColorSampleFrameTest` 3, `GreenBandDetectorTest` 5, `PenObservationEngineTest` 7, `LiveFrameTimingTest` 4, existing 99); lint `0 errors, 10 warnings, 5 hints`; APK `versionCode=13`, `versionName=0.7.1-phase07b`, size `206,827,851`, SHA-256 `11ac1d2276b48379a72ec27e41739cd2a2d0ee924e8f342edbc74bf862f566df`; permissions only `CAMERA` + AndroidX internal signature permission; no PDFs/test-key/assets.
    - Hardware: `adb devices -l` returned no attached device. No physical pen-band track, update-gap measurement, fluorescent band setup, marker-cover/slide trials or flag-on/off live timing comparison was run. No speech/tone guidance exists in 07B.

### 5.2 Device Tests

#### Emulator (Executed — API 30 x86_64 AVD)

- Environment: headless Android 11 (API 30) default x86_64 AVD `gt_api30`, KVM, `emulator ... -no-window -gpu off -no-snapshot`; SwiftShader GPU mode segfaulted, `-gpu off` booted successfully.
- **OpenCV ArUco smoke test**
  - Command: `./gradlew :app:connectedDebugAndroidTest --no-daemon --console=plain`
  - Outcome: **BUILD SUCCESSFUL**; 1 test run on `gt_api30(AVD) - 11`; `tests="1" failures="0" errors="0" skipped="0"`. Confirms `OpenCVLoader.initLocal()` loads `libopencv_java5.so`, and `ArucoDetector` generates/detects `DICT_4X4_50` tag `0` at runtime on Android.
- **Cold install + launch**
  - Installed rebuilt `app/build/outputs/apk/debug/app-debug.apk` via `adb install -r`; `am start -W -n com.cephaliclabs.graphtouch/.ui.MainActivity` returned `Status: ok`, `LaunchState: COLD`, total time 943 ms.
  - UI Automator dump showed `GraphTouch`, `Start practice`, `Check a point`, `Status`, and `OpenCV 5.1.0 is ready.`; no `AndroidRuntime` crash entries.
- **Permission regression checks (UI Automator + adb)**
  - Dismissed first permission dialog with Back → status became `DENIED` with visible retry/settings guidance and `Open app settings`; tapping `Start practice` again reopened the system permission dialog (old `DENIED_PERMANENTLY` trap fixed).
  - Denied prompt twice → tapping an action stayed safely in denied state (no dead-end/crash); `Open app settings` launched `com.android.settings/.applications.InstalledAppDetails`; Back returned to the app.
  - `pm grant CAMERA` + resume → status became granted; selecting `Check a point` updated status; repeated tap showed visible `already selected` feedback.
  - Revoked permission in background + resume → status returned to `DENIED` with `Open app settings`.
  - Rotated to landscape and scrolled → `OpenCV 5.1.0 is ready.` remained (no stuck `Initialising` state); no crashes.
- **Phase 03 rectification fixtures**
  - `connectedDebugAndroidTest` XML: `tests="11" failures="0" errors="0" skipped="1"`; all clean fixture errors and failure reasons recorded in Verification Log item 11.
  - Debug preview test verified separate bitmap overlay and unchanged canonical Mat bytes; optional local real-frame test skipped (no files pushed).

#### Physical phone (Executed — Synthetic instrumentation; real images pending)

- Device `23122PCD1I` (`db67b538`), Android 16 / API 36; latest APK built and synthetic phone instrumentation suite passed `tests="24" failures="0" errors="0" skipped="2"`.
- Real physical blank-worksheet + one-dot photo pair passed `LocalRealInkPairTest` (`tests="1" failures="0" errors="0" skipped="0"`): `OneDot` at `(84.9784, 68.4483)` mm, graph `(-1.0011, 4.0026)`, classification `OnIntersection(-1,4)`, radial error `0.0560 mm`. Photos were supplied outside Git, loaded from app-local `ink-pairs/`, and local copies removed afterward.
- App shell cold launch and home screen were previously verified on this phone; TalkBack on device and physical 100 mm print-bar calibration remain pending.
- **Phase 05 live camera**: rear preview `1440×1080`, analysis `1280×960`, Y-plane stride/rotation path verified with `PageReady`/`DotAccepted` logs; user also tested live drawing and reported occlusion-reset/multi-dot behavior; occlusion/NEEDS_RESET and subpixel jitter fixes built and installed; user chose Option A (strict 4-marker validation, voice framing in Phase 06, 1–2 covered markers never reset). Final live retest pending.
- **Phase 06 voice/framing**: user tested live across `0.6.0`–`0.6.5`; `0.6.6-phase06` adds concise real-time speech with stale-guidance cancellation, compact redesigned UI, pinch-to-zoom, and shake-tolerant live rectification (`minInliersPerMarker=3`, geometry loss needs 2 frames). Installed and launched on `db67b538` on Dec 18; physical retest of layout, speech timing, zoom/pinch framing, and dot flow pending.
- **Phase 07A**: no phone attached at verification (`adb devices -l` empty). Debug timing logs are implemented in `0.7.0-phase07a`; 30 s blank-page baseline, `(-1,4)` then `(-2,4)` correction rehearsal, brief 1–2 tag cover, >10 s cover/recovery, automatic recovery/no repeated speech/no false score/no silent rebaseline checks, and actual FPS/p50/p95/gap/reset timing collection remain pending.
- **Phase 07B**: host debug pen-band observation path implemented in `0.7.1-phase07b` with synthetic tests; `0.7.2-phase07b` installed on `db67b538` after live logs exposed ~1.5 s/frame scoring latency and false motion/blur cues during hand drawing. Post-fix actual FPS/p50/p95/gap measurement and live voice retest pending; physical fluorescent-band setup, natural-grip live track/update gap and challenge trials remain pending. No audible guidance implemented or validated.

### 5.3 User Observations

- Physical phone connected and authorized; app shell launched previously on the phone and phone instrumentation/full real-pair tests ran via `ANDROID_SERIAL=db67b538`.
- Real printed worksheet blank + one-dot pair was supplied by the user and verified; a mis-supplied Test Key photo was deleted unprocessed and never used for detection.
- Pending physical worksheet check from Phase 00 still applies: measure the printed `100 mm` calibration bar with a ruler and record the value.

---

## 6. Changed Files

### Phase 07B (branch `phase-07b-pen-observation`)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/ColorSampleFrame.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/GreenBandDetector.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/PenObservation.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/PenGeometryCache.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/PenObservationEngine.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/ColorSampleFrameTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/GreenBandDetectorTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/PenObservationEngineTest.kt`
- `docs/pen-observation.md`

Modified:
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameAnalyzer.kt` — debug colour copy/pen observation before ink early returns, flag, reset/invalidate hooks, timing integration
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveCameraSession.kt` — pen observation callback, setPenTrackingEnabled, geometry invalidation on zoom/lifecycle
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameTiming.kt` — pen timing/state/gap aggregation
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/LiveCameraScreen.kt` — debug-only toggle/panel/overlay, stale watchdog
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/LiveFrameTimingTest.kt` — pen aggregation test
- `app/build.gradle.kts` — version `0.7.1-phase07b`, `versionCode = 13`
- `docs/STATUS.md` — Phase 07B record and links

### Phase 07A (branch `phase-07a-protect-checker`)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameTiming.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/LiveFrameTimingTest.kt`
- `docs/phase07-contract.md`

Modified:
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameAnalyzer.kt` — debug timing integration, once-per-second aggregated logs, removal of per-frame debug logs
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/RectificationModels.kt` — `RectificationTiming`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/StillFrameRectifier.kt` — optional timing listener
- `app/build.gradle.kts` — version `0.7.0-phase07a`, `versionCode = 12`
- `docs/STATUS.md` — Phase 07A record and contract link

Preserved locally outside Git (ignored build outputs):
- `app/build/outputs/apk/known-good/GraphTouch-0.6.6-phase06.apk`

### Phase 06 (committed on branch `phase-06-accessible-voice`)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/SpokenText.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/SpeechOutput.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/AndroidTextToSpeechOutput.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/AndroidAccessibleSpeechOutput.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/ExerciseVoiceSession.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/AlignmentCuePolicy.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/exercise/ExerciseLogic.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/FramingGuidance.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/speech/SpokenTextTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/speech/SpeechControllerTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/speech/ExerciseVoiceSessionTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/speech/AlignmentCuePolicyTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/exercise/ExerciseLogicTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/FramingGuidanceTest.kt`
- `docs/voice-guidance.md`

Modified:
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/LiveCameraScreen.kt` — voice/exercise integration and controls
- `app/src/main/java/com/cephaliclabs/graphtouch/exercise/ExerciseMode.kt` — session labels
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameAnalyzer.kt` — framing cue/orientation reporting and marker probe on rectification failure
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameStatus.kt` — framing cue/orientation fields
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveSessionModels.kt` — orientation in observations/clear predicates
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveSessionController.kt` — upright-orientation gating and reason
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveSessionControllerTest.kt` — rotated-page regression
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/SpeechContract.kt` — removed placeholder
- `app/src/main/AndroidManifest.xml` — TTS service queries entry
- `app/build.gradle.kts` — `versionCode = 5`, `versionName = "0.6.0-phase06"`
- `README.md`, `docs/STATUS.md`, `docs/live-camera.md`

### Phase 05 (committed on branch `phase-05-live-camera`)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveSessionModels.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveSessionController.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameInspection.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LivePageRegistration.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LivePageSmoothing.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/YPlaneFrame.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameStatus.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveFrameAnalyzer.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/LiveCameraSession.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/LiveCameraScreen.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/LiveSessionControllerTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/LiveFrameInspectionTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/LivePageRegistrationTest.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/YPlaneFrameTest.kt`
- `docs/live-camera.md`

Modified:
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/GraphTouchApp.kt` — live camera navigation after permission
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/CameraAccessPolicy.kt` — granted message references live camera
- `app/build.gradle.kts` — `versionCode = 4`, `versionName = "0.5.0-phase05"`
- `README.md`, `docs/STATUS.md`

### Phase 04 (committed on branch `phase-04-ink-detection`)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/CanonicalGrayPage.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/OpenCvCanonicalPage.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/InkDetectionModels.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/InkDetector.kt`
- `app/src/test/java/com/cephaliclabs/graphtouch/vision/InkDetectorJvmTest.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/InkDetectorTest.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/LocalPhotoFixtures.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/LocalRealInkPairTest.kt`
- `docs/ink-detection.md`

Modified:
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/LocalRealFrameTest.kt` — uses shared local photo loader with EXIF orientation
- `app/build.gradle.kts` — `versionCode = 3`, `versionName = "0.4.0-phase04"`
- `README.md` — Phase 04 summary, package layout, local real-pair notes
- `docs/STATUS.md` — this file

### Phase 03 (committed on branch `phase-03-rectify-photograph`)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/CanonicalPage.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/Homography3x3.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/RectificationModels.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/UprightGrayscaleFrame.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/Grid01MarkerDetector.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/StillFrameRectifier.kt`
- `app/src/debug/java/com/cephaliclabs/graphtouch/vision/DebugRectifiedPreview.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/RectificationFixtures.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/StillFrameRectifierTest.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/DebugRectifiedPreviewTest.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/LocalRealFrameTest.kt`
- `app/src/androidTest/assets/fixtures/worksheet_200dpi.png` — generated from original worksheet PDF only
- `app/src/test/java/com/cephaliclabs/graphtouch/vision/CanonicalHomographyTest.kt`
- `tools/render_fixtures.sh`
- `docs/rectification.md`

Modified:
- `README.md` — Phase 03 milestone, package layout, test command, fixture/privacy notes
- `docs/STATUS.md` — this file

### Phase 02 and review fixes (committed)

Created:
- `app/src/main/java/com/cephaliclabs/graphtouch/geometry/GridModels.kt` — `PageMm`, `GraphPoint`, `GridIntersection`, `GridClassification` (`Outside.continuousPageMm` is nullable when page conversion overflows)
- `app/src/test/java/com/cephaliclabs/graphtouch/geometry/Grid01Test.kt`
- `app/src/main/res/xml/data_extraction_rules.xml` — disable cloud backup and device transfer
- `app/src/main/res/xml/backup_rules.xml` — disable legacy full backup

Modified:
- `app/src/main/java/com/cephaliclabs/graphtouch/geometry/Grid01.kt` — conversions, marker corner lookup, classification, provisional tolerance and upper bound, safe extreme-coordinate handling
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/CameraAccessPolicy.kt` — fixed permission state machine
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/CameraAccessPolicyTest.kt` — regression tests for denied/retry/settings recovery
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/GraphTouchApp.kt` — live-region split, repeated-action feedback, OpenCV state restore, theme tokens
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/MainActivity.kt` — `enableEdgeToEdge` dark system bars
- `app/src/main/res/values/themes.xml` — removed deprecated system bar attributes
- `app/src/main/AndroidManifest.xml` — explicit non-required camera feature, backup rules, removed redundant label
- `app/src/main/res/mipmap-anydpi-v26/{ic_launcher,ic_launcher_round}.xml` — added monochrome tag
- `README.md` — Phase 02 geometry summary and package description
- `docs/STATUS.md` — this file

### Phase 01 (committed at `7c0835e` on `phase-01-installable-shell`)

Created:
- `.gitignore`
- `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradlew`, `gradlew.bat`
- `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`
- `app/build.gradle.kts`, `app/proguard-rules.pro`, `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/cephaliclabs/graphtouch/geometry/Grid01.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/camera/CameraAccessPolicy.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/exercise/ExerciseMode.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/speech/SpeechContract.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/OpenCvState.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/OpenCvRuntime.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/vision/ArucoSmokeProbe.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/MainActivity.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/GraphTouchApp.kt`
- `app/src/main/java/com/cephaliclabs/graphtouch/ui/theme/Theme.kt`
- `app/src/main/res/values/{strings,colors,themes}.xml`
- `app/src/main/res/drawable/ic_launcher_foreground.xml`
- `app/src/main/res/mipmap-anydpi-v26/{ic_launcher,ic_launcher_round}.xml`
- `app/src/test/java/com/cephaliclabs/graphtouch/camera/CameraAccessPolicyTest.kt`
- `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/OpenCvArucoSmokeTest.kt`

Modified:
- `README.md` — quick start, toolchain versions, package layout, privacy rules
- `docs/STATUS.md` — this file

Preserved unmodified:
- `AGENTS.md`, `docs/geometry.md`
- `docs/print/GraphTouch-Worksheet.pdf`, `docs/print/GraphTouch-Test-Key.pdf`

---

## 7. Remaining Blockers & Outstanding Physical Checks

1. **Final live phone retest pending**: verify latest installed APK for sequential blank → dot → second dot without manual reset, and hand covering one/two corner markers auto-reacquiring without reset. Synthetic controller tests pass; live logs already showed camera binding/PageReady/DotAccepted before latest fixes.
2. **Phase 06 full local voice agent required next**: blind students cannot visually inspect ArUco boxes/preview; implement complete offline TTS + framing/correction cues (per user Option A decision and "perfectly implemented next phase"). A fixed overhead stand/jig is recommended physical aid; no tactile navigation claims on flat paper.
3. **TalkBack + physical print checks**: TalkBack hardware walkthrough and 100% print calibration (100 mm scale bar measurement) remain pending.
4. **Session-local toolchain**: JDK 21 and Android SDK 36 are outside the repository; a fresh machine needs JDK 17+ and Android SDK Platform 36 / Build-Tools 36.0.0 (or deliberate version update).

---

## 8. Next Step & Next Acceptance Test

- **Current handoff (Phase 07B host scope)**:
  - Branch `phase-07b-pen-observation` from `phase-07a-protect-checker`; host debug-only pen-band observation path implemented; **118 JVM tests pass**; lint 0 errors/10 warnings/5 hints; APK `0.7.1-phase07b` (`versionCode=13`) SHA-256 `11ac1d2276b48379a72ec27e41739cd2a2d0ee924e8f342edbc74bf862f566df`.
  - Known-good Phase 06 build preserved at `app/build/outputs/apk/known-good/GraphTouch-0.6.6-phase06.apk` SHA-256 `0b251949d2ced15963110168839ec3b509c4ff7d76b7aebd0d2f163d52598329`.
  - **Hardware gates pending**: no authorized phone attached (`adb devices -l` empty). Connect/unlock `23122PCD1I` (`db67b538`), install `0.7.1-phase07b` without uninstalling/clearing data; collect 07A 30 s baseline/rehearsal/marker-cover timing logs and 07B natural-grip pen-band track/update-gap logs, flag-on vs flag-off timing, and physical challenge trials. Do not claim track/accuracy/tip performance before observing.
- **Next gate**: Physical 07A checker baseline + 07B live natural-grip track/update-gap gate before Phase 07C. Phase 07C is **not started**. Keep pen tracking debug-only/default-off and preserve existing checker when tracking is off.
