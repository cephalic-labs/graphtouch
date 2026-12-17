# GraphTouch Engineering Contract

This repository holds **GraphTouch** by **Cephalic Labs**, an offline Android prototype for blind and low-vision students checking physical ink dots plotted on paper. A rear camera on a stand looks down at an A4 worksheet. The app helps frame the sheet, speaks a target or directions, waits for a clear view, reads the actual new dot on paper, and lets the student correct a mistake without erasing the first mark.

## 1. Product & Accessibility Principles

- **Language & Voice**: English first. Use local Android Text-to-Speech (`TextToSpeech`) for spoken targets, framing directions, measurements, and exercise feedback.
- **No False Tactile Claims**: Never claim tactile navigation or raised-feature guidance based on flat printed paper.
- **Mistake Correction Without Erasing**: When a student misses a target, support correcting the attempt by placing a subsequent mark on the sheet without requiring the student to erase the first ink mark.
- **Honest Evidence Policy**: Missing, occluded, or ambiguous evidence means withhold confirmation and tell the student clearly what is needed (e.g., frame the sheet, clear hands/pen, hold steady).

## 2. Immutable Worksheet Contract (Grid 01)

All geometry, homography, and coordinate conversions MUST conform to **Grid 01** (detailed with corner tables in `docs/geometry.md`):

- **Sheet**: A4 portrait, `210.0 x 297.0 mm`.
- **Page Coordinates (`Xmm`, `Ymm`)**: Measured in millimetres from the top-left corner of the page; `+Xmm` is right, `+Ymm` is down.
- **Graph Coordinates (`gx`, `gy`)**: Origin `(0, 0)` at page `(105.0, 148.5)` mm; `+gx` is right, `+gy` is UP; grid pitch is `20.0 mm` per unit.
- **Printed Grid Range**: Inclusive `gx` from `-4` to `4`, `gy` from `-5` to `5`, spanning page mm `(25.0, 48.5)` to `(185.0, 248.5)`.
- **Fiducial Markers**: OpenCV `DICT_4X4_50`, black outer squares `24.0 mm` wide, all 4 printed upright in page portrait orientation:
  - ID `0` (TL): centre `(24.0, 24.0)` mm
  - ID `1` (TR): centre `(186.0, 24.0)` mm
  - ID `2` (BR): centre `(186.0, 273.0)` mm
  - ID `3` (BL): centre `(24.0, 273.0)` mm
- **Corner Mapping & Rotation Invariance**:
  - Derive each marker's 4 outer corners in page mm using `±12.0 mm` offsets from its centre (`(cx ± 12.0, cy ± 12.0)`).
  - Keep detector corner order tied strictly to the decoded tag's upright orientation through arbitrary page rotation.
  - **Ignore detection array order**; always map correspondences by `(markerId, cornerIndex)`.
- **Exact Coordinate Transforms**:
  - `gx = (Xmm - 105.0) / 20.0`
  - `gy = (148.5 - Ymm) / 20.0`
- **No Clamping or Snapping**:
  - Always retain sub-grid floating-point values for measured `(gx, gy)`.
  - Never clamp a detected point to `[-4, 4] x [-5, 5]`.
  - Never silently snap a miss to the target coordinate or nearest grid intersection.

## 3. Ground-Truth & Vision Isolation Invariants

- **Ink-Only Ground Truth**: Ground truth is strictly the newly visible ink on the paper.
- **Strict Separation**: A target coordinate, pen band, hand location, or test sequence must **never** enter coordinate estimation or dot localization.
- **Comparison Boundary**: Restrict target comparison strictly to post-measurement exercise logic after the vision pipeline has independently estimated the dot coordinates (or reported insufficient evidence).

## 4. Architecture, Privacy & Packaging Rules

- **Allowed Stack**: Kotlin, Jetpack Compose, CameraX, OpenCV Android, and local Android TTS (`TextToSpeech`).
- **In-Memory Frames Only**: Keep camera frames strictly in memory; never persist real camera captures to disk or package them in the app.
- **Strictly Offline**:
  - No backend, no user accounts, no analytics or telemetry.
  - **No `INTERNET` permission** in `AndroidManifest.xml` (nor merged transitive network permissions).
  - No remote inference, no LLM calls, and no runtime model or asset downloads.
- **Input Document Preservation & Exclusion**:
  - Preserve `docs/print/GraphTouch-Worksheet.pdf` and `docs/print/GraphTouch-Test-Key.pdf` unmodified.
  - **Never** package `GraphTouch-Test-Key.pdf`, its trial coordinates, or its test sequence into the Android application (APK, `assets/`, `res/`, or production source).
  - Never package real camera captures into the application.

## 5. Engineering Workflow, Verification & Reporting Discipline

- **Phased Scope**: Work only on the requested phase. Fix failures within scope. If blocked, complete all independent tasks and report the exact remaining blocker.
- **Continuous Testing**: Run the smallest relevant tests after every change.
- **Status Tracking (`docs/STATUS.md`)**: After every phase or significant change, record:
  - Exact commands run and their outcomes
  - Changed files
  - Outstanding physical checks and blockers
  - Next step and next acceptance test
- **Evidence Distinction**: Always explicitly separate **host tests**, **device tests**, and **user observations**.
- **Truthfulness**: Never invent results, silently replace live camera/vision processing with a mock, or mark a blocked check as passed.
- **Git & Sharing Safety**: No public uploads, app publishing, or `git push`.
- **Phase Handoff**: End every phase with a short handoff summary and the next acceptance test.
