# GraphTouch Project Status

**Current Phase**: Phase 01 — Build an Installable Shell (**Host build/tests complete; on-device launch and smoke test pending a physical phone**)
**Repository base**: `main` at `3308579` plus uncommitted Phase 01 working-tree changes; no commits or pushes made in this phase
**Last updated**: 2026-12-17

---

## 1. Phase Checklist (Round 2)

- [x] **Phase 00 — Establish the project contract**
  - Contract in [AGENTS.md](../AGENTS.md), worksheet specification in [docs/geometry.md](geometry.md), PDF hashes verified, and status reconciled to the Round 2 phase numbering.
- [x] **Phase 01 — Build an installable shell** (host complete; device launch/smoke pending phone)
  - Single Android application `com.cephaliclabs.graphtouch`, Kotlin DSL, checked-in Gradle wrapper, Compose Material 3, minSdk 26, compile/target SDK 36.
  - CameraX core/camera2/lifecycle/view, official `org.opencv:opencv:5.1.0`, local OpenCV initialisation with explicit status, tag-0 instrumentation smoke test compiled.
  - High-contrast accessible home screen, permission requested on action, denial handling and settings recovery, README quick start.
- [ ] **Phase 02 — Lock the geometry with tests**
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
| Devices | `adb devices -l` returned an empty device list | No phone/emulator attached; device tests pending |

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
- Instrumentation smoke test: `app/src/androidTest/java/com/cephaliclabs/graphtouch/vision/OpenCvArucoSmokeTest.kt` (compiled, not yet run on hardware).

### Permissions and packaging

- App manifest requests only `android.permission.CAMERA`.
- CameraX transitively pulled `androidx.media3:media3-common:1.9.0`, which added `android.permission.ACCESS_NETWORK_STATE`. This is explicitly removed with `tools:node="remove"` in `AndroidManifest.xml`.
- Verified APK permissions after merge: `android.permission.CAMERA` plus AndroidX's signature-level `com.cephaliclabs.graphtouch.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. No `INTERNET`, no `ACCESS_NETWORK_STATE`.
- APK scan found no PDFs, no `GraphTouch-Test-Key.pdf` data, and no `assets/` entries.

### Built artifact

- **APK path**: `app/build/outputs/apk/debug/app-debug.apk`
- **Size**: `206,550,017` bytes
- **SHA-256**: `ed38d6a333ca47db62ba2ba4669033df4cb24566d64775bbc31c3b2ab58b5008`
- **Signing**: debug-signed (APK Signature Scheme v2 verified), not a release evaluation APK
- **AndroidTest APK**: `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` (`361,129` bytes)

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
   - `local.properties` absent; no credentials or machine paths in tracked project files; `git status` shows only Phase 01 source/config/docs changes.

### 5.2 Device Tests (Not Executed — Blocked)

- Command: `adb devices -l`
- Outcome: daemon started; **no devices attached** (empty list). No emulator/AVD configured.
- Therefore **not executed**:
  - Installing/launching `app-debug.apk` on a phone.
  - `./gradlew :app:connectedDebugAndroidTest` (`OpenCvArucoSmokeTest` tag-0 generation/detection on device).
  - Permission grant/denial/settings-recovery interaction and TalkBack traversal on hardware.

### 5.3 User Observations (None Yet)

- No hands-on phone observations in Phase 01. App launch and accessibility behavior remain to be observed on hardware.
- Pending physical worksheet check from Phase 00 still applies: print `GraphTouch-Worksheet.pdf` at 100% and measure the `100 mm` calibration bar.

---

## 6. Changed Files (Phase 01)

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

1. **No authorized Android device attached**: app launch, permission UI flow, settings recovery, TalkBack ordering, and the OpenCV tag-0 device smoke test are pending a phone.
2. **Session-local toolchain**: JDK 21 and Android SDK 36 were provisioned outside the repository for this session; a fresh machine needs JDK 17+ and Android SDK Platform 36 / Build-Tools 36.0.0 (or a deliberate update of the pinned versions).
3. **Physical worksheet calibration**: print the worksheet at 100% and verify the 100 mm scale bar with a ruler before later camera acceptance tests.
4. **Phase 05 camera/stand setup**: overhead stand geometry and lighting still to be confirmed before live camera acceptance.

---

## 8. Next Step & Next Acceptance Test

- **Next step**: Implement **Phase 02 — Lock the geometry with tests** in pure Kotlin (`PageMm`, `GraphPoint`, `GridIntersection`, single `Grid01` specification, reversible conversions, marker corner lookup, configurable classification with provisional 4 mm radial tolerance, nonfinite input rejection).
- **Next acceptance test**:
  - Command: `./gradlew :app:testDebugUnitTest` (must remain free of Android/camera dependencies in the geometry tests).
  - Assert round-trip of all 99 grid intersections, `(65, 68.5) → (-2, 4)`, `(85, 68.5) → (-1, 4)`, `(105, 148.5) → (0, 0)`, both axes, boundaries, half-cells, inside/outside tolerance, invalid marker IDs, four marker centres and all 16 outer corners.
- **Phase 01 handoff**: App builds and unit tests pass; APK and compiled instrumentation smoke test are ready. **Device gate pending**: install `app-debug.apk` on an authorized phone, confirm launch and permission/settings flow, then run `./gradlew :app:connectedDebugAndroidTest` for tag-0 OpenCV detection.
