# GraphTouch Project Status

**Current Phase**: Phase 02 — Lock the Geometry with Tests + Review Fixes (**Complete on host/JVM; Phase 01 launch + OpenCV smoke verified on API 30 emulator; physical phone pending**)
**Repository base**: branch `phase-01-installable-shell` with Phase 01 and Phase 02/review fixes committed; no pushes made
**Last updated**: 2026-12-17

---

## 1. Phase Checklist (Round 2)

- [x] **Phase 00 — Establish the project contract**
  - Contract in [AGENTS.md](../AGENTS.md), worksheet specification in [docs/geometry.md](geometry.md), PDF hashes verified, and status reconciled to the Round 2 phase numbering.
- [x] **Phase 01 — Build an installable shell** (host complete; launch + smoke verified on API 30 emulator; physical phone pending)
  - Single Android application `com.cephaliclabs.graphtouch`, Kotlin DSL, checked-in Gradle wrapper, Compose Material 3, minSdk 26, compile/target SDK 36.
  - CameraX core/camera2/lifecycle/view, official `org.opencv:opencv:5.1.0`, local OpenCV initialisation with explicit status, tag-0 instrumentation smoke test compiled.
  - High-contrast accessible home screen, permission requested on action, denial handling and settings recovery, README quick start.
- [x] **Phase 02 — Lock the geometry with tests** (complete on host/JVM)
  - Pure Kotlin models `PageMm`, `GraphPoint`, `GridIntersection`; single `Grid01` specification.
  - Reversible page-mm ↔ graph-unit conversions, marker centre/corner lookup, configurable `OnIntersection` / `BetweenIntersections` / `Outside` classification with provisional 4 mm radial tolerance (upper bound below half grid pitch) and nonfinite rejection.
  - Safe `Outside` handling for extreme finite `GraphPoint` coordinates whose page conversion overflows.
  - 16 JVM geometry tests (including all 99 intersections, extreme coordinates, tolerance bounds, and model wrapper helpers) plus 9 camera policy tests pass; no Android/camera imports in geometry source or tests.
- [ ] **Phase 03 — Rectify one photograph**
- [ ] **Phase 04 — Prove physical ink detection**
- [ ] **Phase 05 — Connect the live camera**
- [ ] **Phase 06 — Make the exercise usable by ear**
- [ ] **Phase 07 — Optional hand and pen assistance (only after core works)**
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
| Devices | No physical phone attached; API 30 x86_64 emulator provisioned for device checks | Emulator passed cold launch, permission-flow checks, and OpenCV smoke test; physical phone pending |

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

### Built artifact (rebuilt after Phase 02 + review fixes)

- **APK path**: `app/build/outputs/apk/debug/app-debug.apk`
- **Size**: `207,236,481` bytes
- **SHA-256**: `852bec826426328997d74af46c53236fdd72776b72f7e64aa38644cf6b103545`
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

#### Physical phone (Not Executed — Pending Hardware)

- No physical phone attached. Real camera hardware, real worksheet/stand checks, TalkBack on device, and physical print calibration remain pending.

### 5.3 User Observations

- No physical phone hands-on observations yet; emulator behavior was observed through adb/UI Automator only.
- Pending physical worksheet check from Phase 00 still applies: print `GraphTouch-Worksheet.pdf` at 100% and measure the `100 mm` calibration bar.

---

## 6. Changed Files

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

1. **Physical phone still pending**: emulator verified cold launch, permission flow/settings recovery, rotation, and OpenCV tag-0 smoke test; real phone hardware, real camera, TalkBack hardware check, and physical worksheet tests remain pending.
2. **Session-local toolchain**: JDK 21 and Android SDK 36 (plus emulator/API 30 image provisioned for this check) were set up outside the repository; a fresh machine needs JDK 17+ and Android SDK Platform 36 / Build-Tools 36.0.0 (or a deliberate update of the pinned versions).
3. **Physical worksheet calibration**: print the worksheet at 100% and verify the 100 mm scale bar with a ruler before later camera acceptance tests.
4. **Phase 05 camera/stand setup**: overhead stand geometry and lighting still to be confirmed before live camera acceptance.

---

## 8. Next Step & Next Acceptance Test

- **Next step**: Implement **Phase 03 — Rectify one photograph** using actual Android OpenCV bindings, the Grid 01 marker corner table from this phase, 16-corner image-to-page homography, validation/rejection reasons, canonical `840 × 1188` page at `4 px/mm`, and rotation/skew/missing-tag/duplicate-ID fixtures.
- **Next acceptance test (Phase 03 gate)**:
  - Upright canonical grid after 90/180/270° rotations; clean synthetic fixture error reported and `≤ 2 mm` maximum; missing marker and duplicate ID fail calibration with specific reasons; temporary Mats released deterministically.
  - Run JVM tests plus available instrumentation/OpenCV fixture checks.
- **Phase 02 handoff**: Pure Kotlin geometry, review fixes, and tests are complete (`25` JVM tests pass, 0 failures); no Android/camera dependency was introduced into geometry tests. Fresh APK is built; cold launch, permission/settings flow, and tag-0 OpenCV smoke test passed on an API 30 emulator.
- **Physical phone gate still pending**: install `app-debug.apk` on an authorized phone, confirm hardware launch and permission/settings flow, check TalkBack on device, then run `./gradlew :app:connectedDebugAndroidTest` there. Existing APK SHA-256: `852bec826426328997d74af46c53236fdd72776b72f7e64aa38644cf6b103545`.
