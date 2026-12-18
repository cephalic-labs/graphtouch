# GraphTouch Rectification Specification — Phase 03

This document specifies the still-frame rectification pipeline in
`com.cephaliclabs.graphtouch.vision`. It conforms to the immutable Grid 01 contract in
[AGENTS.md](../AGENTS.md) and [geometry.md](geometry.md).

## 1. Entry Point and Input Contract

Public entry point:

```kotlin
StillFrameRectifier.rectify(
    input: Mat,
    rotationDegrees: Int = 0,       // clockwise, one of 0, 90, 180, 270
    mirrorHorizontal: Boolean = false,
    config: RectificationConfig = RectificationConfig(),
): RectificationResult
```

- `input` must be a non-empty 8-bit OpenCV `Mat` with 1, 3, or 4 channels.
  - 1 channel: grayscale.
  - 3 channels: BGR (`Imgproc.COLOR_BGR2GRAY`).
  - 4 channels: RGBA (`Imgproc.COLOR_RGBA2GRAY`, matching Android `Utils.bitmapToMat`).
- Preprocessing converts the input to one owned upright, unmirrored `CV_8UC1` grayscale
  `Mat` exactly once, in this documented order:
  1. grayscale conversion;
  2. optional horizontal unmirror (`Core.flip(..., 1)`);
  3. clockwise rotation by `rotationDegrees` (`Core.rotate`).
- The caller retains ownership of `input`; rectification does not release or mutate it.
- `StillFrameRectifier` is stateless: every call re-detects markers and re-fits a homography;
  no pose cache or stale pose is reused.
- Future CameraX analysis will construct an owned `Mat` from the Y plane (respecting
  strides, crop rect and `rotationDegrees`) and call this same entry point.

## 2. Unit Convention and Homography Fit

- Detected markers use OpenCV `DICT_4X4_50` via `org.opencv.objdetect.ArucoDetector`.
- Detections are matched by `(markerId, cornerIndex)` to all 16 Grid 01 physical corners from
  `Grid01.markerCorner(id, index)`; detection array order is ignored.
- Homography is fitted with OpenCV `org.opencv.geometry.Geometry.findHomography(...,
  Geometry.RANSAC, ...)` using:
  - **source points**: upright grayscale image pixels `(x_px, y_px)`, origin top-left,
    `+x` right, `+y` down;
  - **destination points**: page millimetres `(Xmm, Ymm)`, origin top-left, `+x` right,
    `+y` down;
  - **RANSAC residual threshold**: destination page millimetres (`1.5 mm` default).
- `Success.homographyImageToPage` maps upright processed grayscale pixels to page mm.
- Reprojection error is Euclidean distance in page millimetres between mapped detected
  corners and Grid 01 expected page-mm corners.

## 3. Validation and Failure Reasons

`RectificationFailure` returns specific codes/details for:

- `OPENCV_UNAVAILABLE` — local OpenCV initialisation failed.
- `INVALID_INPUT` — empty input, unsupported type/channels, non-90-degree rotation.
- `MISSING_MARKER_IDS` — one or more expected IDs in `{0,1,2,3}` missing.
- `DUPLICATE_MARKER_IDS` — an expected marker ID decoded more than once.
- `HOMOGRAPHY_ESTIMATION_FAILED` — empty/nonfinite/invalid homography or inlier mask.
- `INSUFFICIENT_INLIERS` — per-marker inlier count below configured minimum (`4` by default).
- `DEGENERATE_HOMOGRAPHY` — singular/near-zero determinant or no finite inverse.
- `INVALID_WINDING` — projected marker corner polygon has nonpositive/too-small area
  (`minWindingAreaMm2 = 100.0`).
- `INVALID_PROJECTED_SCALE` — local image pixels per page-mm at page centre outside
  `0.5..200.0 px/mm`, nonfinite, or X/Y aspect ratio above `5.0`.
- `REPROJECTION_ERROR_TOO_HIGH` — max corner reprojection error above `2.0 mm` default
  (`meanErrorMm`, `maxErrorMm`, `thresholdMm` included).
- `GRID_NOT_VISIBLE` — any of the 99 printed grid intersections project outside the frame.
- `PROCESSING_ERROR` — unexpected OpenCV/native exception.

Unexpected marker IDs outside `{0,1,2,3}` are ignored for matching; duplicate expected IDs
are rejected. All thresholds are centralized in `RectificationConfig` with units.

## 4. Canonical Page and Debug Preview

- `CanonicalPage` is the **single** page-mm to raster definition: `4.0 px/mm`, A4
  `840 x 1188` pixels (`WIDTH_PX`, `HEIGHT_PX`).
- `CanonicalPage.pageMmToRaster`, `rasterToPageMm`, and `imageToRasterMatrix` are used by
  warp, preview overlay, and tests.
- Warp uses `Imgproc.warpPerspective` with linear interpolation and white border (`Scalar(255)`)
  to produce `CV_8UC1` `840 x 1188` canonical grayscale page.
- All temporary Mats (grayscale, rotated, corner lists, point mats, inlier mask, homography,
  warp matrix, rejected/released Mats) are released in `finally`; on failure the pending
  canonical Mat is also released. Caller releases `Success.canonicalPage`.
- Debug-only preview lives in `app/src/debug/java/.../DebugRectifiedPreview.kt` (excluded
  from release source sets). It converts the canonical Mat to a separate ARGB `Bitmap`
  display copy and draws Grid 01 lines/axes and marker boxes/IDs; the canonical scoring Mat
  is never modified.

## 5. Fixtures and Tests

- Local development-only renderer: `tools/render_fixtures.sh` renders only
  `docs/print/GraphTouch-Worksheet.pdf` at 200 DPI PNG with `pdftoppm` into
  `app/src/androidTest/assets/fixtures/worksheet_200dpi.png` (test APK asset only; never in
  the main APK and never involving the test key).
- Instrumentation tests build fixtures at runtime from that rendered worksheet:
  - upright clean fixture;
  - 90°, 180°, 270° clockwise rotations;
  - perspective skew;
  - missing marker 1;
  - duplicate marker ID 0 (copied tag);
  - rotation metadata (`rotationDegrees = 90`) and horizontal mirror preprocessing;
  - single-channel grayscale input;
  - invalid input, projected-scale rejection, reprojection-threshold rejection;
  - debug preview immutability check.
- Ground truth comparisons use independent fixture transforms (`basePageToImage`,
  pixel-index rotation formulas, explicit test skew transform) against known Grid 01 page
  points, never the recovered homography used to generate expected positions. Recovered
  canonical pages are additionally checked by detecting all four markers in the canonical
  raster and comparing to `CanonicalPage` expected corners.
- Local-only real phone image path (outside Git): push `.png`, `.jpg`, or `.jpeg` images into
  the debug app's external files directory and run `LocalRealFrameTest`. JPEG EXIF orientation
  is mapped to the rectifier's rotation/mirror metadata before rectification:

```bash
adb shell mkdir -p /sdcard/Android/data/com.cephaliclabs.graphtouch/files/real-frames
adb push real_upright.jpg /sdcard/Android/data/com.cephaliclabs.graphtouch/files/real-frames/
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.cephaliclabs.graphtouch.vision.LocalRealFrameTest
```

When no files are present the test is skipped (`Assume`), never simulated.

## 6. Recorded Emulator Results (API 30 x86_64)

Device instrumentation run on `gt_api30` Android 11 (API 30):

| Fixture | Max recovery error | Mean reprojection error | Max reprojection error | Canonical marker corner error |
| :--- | :---: | :---: | :---: | :---: |
| Upright | 0.1672 mm | 0.0909 mm | 0.1017 mm | 0.250 mm |
| Rotation 90° | 0.1672 mm | 0.0909 mm | 0.1017 mm | 0.250 mm |
| Rotation 180° | 0.1672 mm | 0.0909 mm | 0.1017 mm | 0.250 mm |
| Rotation 270° | 0.1672 mm | 0.0909 mm | 0.1017 mm | 0.250 mm |
| Perspective skew | 0.1750 mm | 0.0780 mm | 0.1474 mm | 0.354 mm |
| Rotation metadata 90° | 0.1672 mm | — | — | — |
| Horizontal mirror | 0.1672 mm | — | — | — |

All clean fixtures are well below the `2.0 mm` maximum-error target. Missing marker returns
`MISSING_MARKER_IDS` for ID `[1]`; duplicate ID returns `DUPLICATE_MARKER_IDS` for ID `[0]`.
Local-real-frame test is skipped on emulator because no local phone PNGs were supplied.
Physical phone images and physical printing remain pending.
