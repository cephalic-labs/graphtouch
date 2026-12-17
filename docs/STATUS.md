# GraphTouch Project Status

**Current Phase**: Phase 0 — Documentation, Contract & Environment Check (**Complete**, with `adb` device check blocked by sandbox/permission policy)
**App Scaffolding**: Not started (explicitly excluded from Phase 0)
**Repository**: `/home/agspades/projects/graphtouch` (`main...origin/main` @ `6827a93`)

---

## 1. Phase Checklist

- [x] **Phase 0 — Documentation & Environment Check**
  - Inspect repository, working tree, JDK, Gradle, Android SDK, and attached devices
  - Locate, verify, and record SHA-256 hashes of `GraphTouch-Worksheet.pdf` and `GraphTouch-Test-Key.pdf`
  - Author [AGENTS.md](../AGENTS.md), [docs/geometry.md](geometry.md), and [docs/STATUS.md](STATUS.md) without scaffolding the app
- [ ] **Phase 1 — Offline Android App Scaffold & Pure-Kotlin Grid 01 Geometry**
  - Create offline Kotlin + Jetpack Compose Android project (no `INTERNET` permission, no test key / real camera captures packaged)
  - Implement Grid 01 coordinate transforms, `DICT_4X4_50` 16-corner lookup table, and host unit tests
- [ ] **Phase 2 — Fiducial Detection, Homography & Framing Guidance**
  - Integrate CameraX + OpenCV Android (`DICT_4X4_50`)
  - Implement orientation-safe 16-corner homography, rotation invariance, framing feedback, and Android OpenCV verification against rendered worksheet PDF (host `cv2 5.1.0` decode already verified)
- [ ] **Phase 3 — Clear-View Gate & Incremental New-Ink Dot Detection**
  - Implement clear-view stability check (hand/pen occlusion rejection), sheet baseline capture, and new-ink dot localization isolated from target coordinates
- [ ] **Phase 4 — Exercise Flow, Mistake Correction & Local English TTS**
  - Implement exercise loop, post-measurement target comparison, mistake correction without erasing the first mark, and local Android `TextToSpeech` + accessible Compose UI
- [ ] **Phase 5 — Device Integration & Physical Worksheet Acceptance**
  - On-device CameraX stand tests and off-camera evaluation with printed `GraphTouch-Worksheet.pdf` and `GraphTouch-Test-Key.pdf` (plus fresh-sheet correction demo)

---

## 2. Environment & Toolchain Inventory (Observed)

| Component | Observed State | Notes / Implications |
| :--- | :--- | :--- |
| Host OS | Linux `7.3.8-1-cachyos` (`x86_64`) | — |
| JDK (`JAVA_HOME`) | `/home/agspades/.sdkman/candidates/java/current` (`openjdk version "21.0.2"`, GraalVM CE `21.0.2+13.1`, `javac 21.0.2`) | `/usr/lib/jvm/java-27-openjdk` also present |
| Kotlin CLI (`kotlinc`) | Not on `PATH` | Gradle Kotlin plugin handles compilation |
| Gradle | No `gradle` on `PATH`; no `./gradlew` in repo yet | `~/.gradle/wrapper/dists/` has `gradle-9.4.1-bin` and `gradle-9.6.0-bin` cached |
| Gradle Plugin Cache | `~/.gradle/caches/modules-2/files-2.1/` contains AGP (`7.0.4`, `9.2.1`, `9.5.3`), Kotlin Gradle Plugin (`2.2.0`, `2.2.10`, `2.2.21`, `2.4.0`), Compose & AndroidX libs | **Missing from local cache**: `androidx.camera` (CameraX) and Android `org.opencv` AAR (`org.opencv` directory absent) |
| Android SDK (`ANDROID_HOME`) | `/home/agspades/Android/Sdk` (`ANDROID_SDK_ROOT` unset) | — |
| Android Platforms | `android-37.0` (Android SDK Platform 17, API `37.0`, rev `2`) only | No API 34/35/36 platform installed locally |
| Build Tools | `36.0.0`, `37.0.0` | — |
| NDK / CMake | NDK `27.1.12297006`, CMake `3.22.1` | — |
| `adb` | `/home/agspades/Android/Sdk/platform-tools/adb` (`1.0.41`, `37.0.3-16887417`) and `/usr/bin/adb` (`1.0.41`, `37.0.1-android-tools`) | Daemon startup blocked in sandbox (see Device Tests below) |
| Emulator / `cmdline-tools` | `emulator` + `system-images/android-37.0/google_apis_playstore` present; no `cmdline-tools` (`sdkmanager` missing); no AVDs in `~/.android/avd` | — |
| Host PDF / Python tools | `pdfinfo`, `pdftoppm`, `pdftotext`, `python3`, and host OpenCV `5.1.0` (`libopencv_*.so.5.1.0` + Python `cv2 5.1.0` with `cv2.aruco`) installed | Used for host PDF rasterization & `DICT_4X4_50` verification |

---

## 3. Input Artifacts & Integrity

| File | Size | SHA-256 | Verification State |
| :--- | :---: | :--- | :--- |
| `docs/print/GraphTouch-Worksheet.pdf` | 27,505 B | `6f6ac3b9e381d185ad101d3eb03e5164a0e4cdf0e9174fb6518fb6c285f241c6` | Preserved unmodified. PDF vector geometry and host OpenCV `5.1.0` `DICT_4X4_50` 4-rotation decode/homography checks passed (`max_err = 0.0973 mm`, `rms = 0.0772 mm`). |
| `docs/print/GraphTouch-Test-Key.pdf` | 27,903 B | `43161f92997b50c82de195eb2f908b67c31a5c1209fba01350590d1d51122cdf` | Preserved unmodified. Off-camera evaluation key only; grid coordinates verified to match Grid 01; trial points intentionally omitted from docs/code. |

---

## 4. Verification Log

### 4.1 Host Checks / Tests
1. `ls -la && find . -maxdepth 4 -not -path '*/.git/*'` and `git status -sb; git log -n 5 --oneline`
   - **Outcome**: Passed. Clean working tree on `main...origin/main` at `6827a93`; existing files: `README.md` (`# GraphTouch`), empty `docs/arch/`, `docs/print/GraphTouch-Worksheet.pdf`, `docs/print/GraphTouch-Test-Key.pdf`.
2. `which java javac gradle adb sdkmanager ...; java -version; javac -version; gradle -v` and SDK/Gradle cache inspection
   - **Outcome**: Passed. Recorded exact JDK (`21.0.2`), SDK (`android-37.0`, build-tools `36.0.0`/`37.0.0`, NDK `27.1.12297006`, CMake `3.22.1`), cached Gradle distributions (`9.4.1`, `9.6.0`), cached AGP/Kotlin/Compose artifacts, and absence of `androidx.camera` and `org.opencv` in local Gradle cache.
3. `sha256sum docs/print/GraphTouch-Worksheet.pdf docs/print/GraphTouch-Test-Key.pdf` and `pdfinfo` / `pdftotext`
   - **Outcome**: Passed. Both PDFs confirmed 1-page A4 portrait (`595.276 x 841.89 pts`, rot `0`, PDF 1.3) with exact SHA-256 hashes recorded above.
4. Host Python PDF vector stream verification (`base64.a85decode` + `zlib.decompress` on `GraphTouch-Worksheet.pdf` and `GraphTouch-Test-Key.pdf`)
   - **Outcome**: Passed. Confirmed 4 markers (`6×6` cells of `4×4 mm` = `24.0×24.0 mm`) centred at `(24,24)`, `(186,24)`, `(186,273)`, `(24,273)` mm; vertical grid lines `Xmm = [25, 45, 65, 85, 105, 125, 145, 165, 185]`; horizontal grid lines `Ymm = [48.5, 68.5, 88.5, 108.5, 128.5, 148.5, 168.5, 188.5, 208.5, 228.5, 248.5]`; `100 mm` calibration scale bar from `(55.0, 278.0)` to `(155.0, 278.0)` mm.
5. `python3 -c "import cv2"` (initial Phase 0 check, prior to OpenCV install)
   - **Outcome**: Failed (`No module named 'cv2'`). Superseded by check 6 below after user installed OpenCV.
6. Host OpenCV `5.1.0` & rendered worksheet PDF verification (`python3 -c "import cv2"`, `ls ~/.gradle/caches/modules-2/files-2.1/org.opencv`, `pdftoppm -png -r 300 -singlefile docs/print/GraphTouch-Worksheet.pdf /tmp/gt_worksheet_300` + `cv2.aruco.ArucoDetector(DICT_4X4_50)` across `0°`, `90° CW`, `180°`, `270° CW`)
   - **Outcome**: Passed for host OpenCV `5.1.0` (`/usr/lib/python3.14/site-packages/cv2.cpython-314-x86_64-linux-gnu.so`, `has aruco: True`, `/usr/lib/libopencv_*.so.5.1.0` present; `~/.gradle/caches/modules-2/files-2.1/org.opencv` still absent). On `2481 × 3508 px` render: all 4 markers `{0, 1, 2, 3}` decoded in every rotation (`ids=[2, 1, 3, 0]` at `0°`/`270° CW`, `[1, 2, 0, 3]` at `90° CW`/`180°`); `0°` `direct_max_err = 0.1543 mm`; 16-corner homography across all 4 rotations `homography_max_err = 0.0973 mm`, `rms = 0.0772 mm`, `sheet_center_graph = (0.0012, 0.0000)`.
7. `git status -sb` and `sha256sum docs/print/GraphTouch-Worksheet.pdf docs/print/GraphTouch-Test-Key.pdf`
   - **Outcome**: Passed. Only `AGENTS.md`, `docs/geometry.md`, and `docs/STATUS.md` present as untracked files; both PDFs unmodified with matching SHA-256 hashes.

### 4.2 Device Tests
- **Not executed (Blocked)**:
  - `adb devices -l` (sandboxed): Failed (`Cannot mkdir '/home/agspades/.android': Read-only file system`, `adb: failed to check server version: cannot connect to daemon`).
  - `adb devices -l` (unsandboxed): Declined by user permission policy (`user denied permission to run command`).
  - Attached Android devices and live camera/TTS hardware capabilities remain **unverified**.

### 4.3 User Observations & Outstanding Physical Checks
1. **Device Connectivity**: Confirm whether a physical Android test device (or emulator) is attached and verify `adb devices -l` outside the sandbox.
2. **Offline Dependency Availability**: Confirm how `androidx.camera` (CameraX) and `org.opencv` (OpenCV Android AAR/SDK) will be resolved in Phase 1 (either allow Gradle network fetch during Phase 1 build or supply local Maven/AAR artifacts, and confirm whether targeting/compiling against `android-37.0` or installing an older SDK platform is desired).
3. **Physical Print Calibration**: Print `docs/print/GraphTouch-Worksheet.pdf` at 100% scale on A4 portrait paper and verify with a ruler that the bottom `100 mm` scale bar measures `100 ± 0.5 mm`.
4. **Stand & Lighting Setup**: Confirm rear-camera overhead stand geometry and room lighting before Phase 5 physical worksheet acceptance tests.

---

## 5. Changed Files (Phase 0)

- Created [AGENTS.md](../AGENTS.md)
- Created [docs/geometry.md](geometry.md)
- Created [docs/STATUS.md](STATUS.md)
- Preserved unmodified: [README.md](../README.md), [docs/print/GraphTouch-Worksheet.pdf](print/GraphTouch-Worksheet.pdf), [docs/print/GraphTouch-Test-Key.pdf](print/GraphTouch-Test-Key.pdf)

---

## 6. Remaining Blockers

1. **Device enumeration blocked**: `adb devices -l` could not run in sandbox (read-only `~/.android`) and unsandboxed execution was denied.
2. **Uncached Android dependencies**: Host system/Python OpenCV `5.1.0` is now installed, but Android Gradle dependencies (`androidx.camera` and Android `org.opencv` AAR) are still absent from `~/.gradle/caches/modules-2/files-2.1/`, which will block an offline Gradle sync/build in Phase 1 unless dependencies are fetched or provided locally.

---

## 7. Next Step & Next Acceptance Test

- **Next Step (Phase 1)**: Scaffold the offline Android Kotlin + Jetpack Compose project (using cached Gradle `9.4.1`/`9.6.0` or project wrapper, zero `INTERNET` permission, no test-key data or camera captures in the app) and implement the pure-Kotlin Grid 01 geometry and `DICT_4X4_50` 16-corner correspondence module.
- **Next Acceptance Test**:
  1. Host unit tests pass (`./gradlew testDebugUnitTest`) verifying `gx`/`gy` ↔ `Xmm`/`Ymm` transforms, sub-grid retention, non-clamping outside `[-4, 4] × [-5, 5]`, and orientation-safe `(markerId, cornerIndex)` lookup across scrambled detection orders and page rotations.
  2. Packaging/manifest check confirms no `INTERNET` permission in the merged manifest and zero occurrences of `GraphTouch-Test-Key.pdf` or test-key trial sequences in the app module.
