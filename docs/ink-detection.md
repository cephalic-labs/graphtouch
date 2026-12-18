# GraphTouch Ink Detection Specification — Phase 04

This document defines the Phase 04 newly-visible-ink detector operating on canonical
`840 × 1188` grayscale pages (`4 px/mm`) from [rectification.md](rectification.md). It obeys
the immutable Grid 01 contract in [AGENTS.md](../AGENTS.md) and
[geometry.md](geometry.md).

## 1. Entry Point and Isolation

```kotlin
InkDetector.detectNewInk(
    baseline: CanonicalGrayPage,   // clear rectified page before the new mark
    later: CanonicalGrayPage,      // clear rectified page after the new mark
    config: InkDetectionConfig = InkDetectionConfig(),
): InkDetectionResult
```

- There is **no target, pen-band, hand-location, test-sequence, or exercise input** to the
  detector. Ground truth is strictly newly visible ink relative to the supplied baseline.
- `CanonicalGrayPage` is an immutable 840 × 1188 8-bit grayscale buffer (`0` black, `255`
  white). Conversion helpers `OpenCvCanonicalPage.fromMat` / `toMat` connect the Phase 03
  OpenCV canonical Mat to this pure-Kotlin detector.
- The detector is stateless. After exactly one accepted new dot, the caller adopts the clear
  later frame as the next baseline; identical frames cannot create repeated events.

## 2. Results and Diagnostics

- `NoNewInk(diagnostics)` — no significant newly darkened change.
- `OneDot(positionMm, diagnostics)` — exactly one accepted dot-like component. `positionMm`
  is the continuous centroid in page millimetres (never clamped or snapped). The candidate
  in `diagnostics.candidates` contains continuous graph coordinates, `Grid01.classify`
  classification (`OnIntersection`, `BetweenIntersections`, or `Outside`), area/diameter,
  bounding box, aspect/fill ratios, and mean darkness values.
- `Ambiguous(candidates, diagnostics)` — more than one competing dot-like candidate; never
  confirms a single dot.
- `Unreadable(reason, detail, diagnostics)` — quality, registration, illumination, broad
  change, or rejected-shape safety check failed; confirmation is withheld.
  Reasons: `LOW_CONTRAST`, `BLURRY`, `EXPOSURE_OUT_OF_RANGE`, `REGISTRATION_FAILED`,
  `MISREGISTERED_FRAME`, `ILLUMINATION_MISMATCH`, `BROAD_CHANGE`,
  `REJECTED_CHANGE_SHAPE`.

## 3. Configuration (`InkDetectionConfig`)

All tunable values live in one config with physical or normalized-gray units:

| Field | Default | Unit / meaning |
| :--- | :---: | :--- |
| `roiBorderMm` | `5.0` | mm border around Grid 01 bounds to avoid clipping edge dots |
| `darkeningThresholdGray` | `35.0` | normalized 8-bit gray levels of newly darkened ink |
| `maxInkPixelNormalizedGray` | `190.0` | max normalized later intensity for ink pixels |
| `closingRadiusPx` | `2` | canonical pixels for closing across printed grid lines |
| `minComponentAreaMm2` / `maxComponentAreaMm2` | `1.5` / `22.0` | mm² noise floor / broad-change limit |
| `minDotBoundingExtentMm` / `maxDotBoundingExtentMm` | `1.4` / `5.5` | mm bounding extent limits |
| `maxDotAspectRatio` / `minDotFillRatio` | `1.8` / `0.45` | dot-like shape limits |
| `minMeanDarkeningGray` / `maxMeanNormalizedLaterGray` | `45.0` / `180.0` | component darkness limits |
| `maxRegistrationSearchPx` / `maxAllowedRegistrationShiftPx` | `16` / `0.25` | canonical px registration bounds |
| `minRegistrationCorrelation` | `0.65` | minimum grid-profile normalized correlation |
| `minMeanGray` / `maxMeanGray` | `25` / `255` | exposure range |
| `minContrastStdDevGray` | `5.0` | minimum page contrast |
| `minSharpnessLaplacianGray` | `0.75` | minimum mean absolute Laplacian sharpness |
| `minIlluminationGain` / `maxIlluminationGain` | `0.4` / `2.5` | allowed later→baseline linear gain |
| `illuminationFitMinGray` | `120.0` | bright-pixel floor for robust illumination fit |
| `illuminationInlierToleranceGray` | `8.0` | gray-level RANSAC inlier residual tolerance |
| `illuminationRansacTrials` | `96` | deterministic two-point RANSAC trials |
| `illuminationMaxSamples` | `20000` | max sampled pixel pairs for illumination fit |

## 4. Pipeline

1. **Quality first**: contrast, exposure mean range, and Laplacian sharpness are measured on
   the ROI for both baseline and later pages.
2. **Registration first**: high-frequency curvature profiles of thin printed grid lines
   (column/row derivatives of the ROI) are correlated over `±maxRegistrationSearchPx`; a
   nonzero shift beyond `maxAllowedRegistrationShiftPx` returns
   `Unreadable(MISREGISTERED_FRAME)`, and low correlation returns
   `Unreadable(REGISTRATION_FAILED)`. Derivative profiles keep localized shadows from
   masquerading as misregistration.
3. **Lighting normalization**: deterministic two-point RANSAC with inlier least-squares
   refinement maps later → baseline using sampled bright pixels (`illuminationFitMinGray`),
   so slight exposure changes normalize away while medium/broad shadows remain outliers and
   visible as changes. Uniform/saturated bright pixels use an identity-gain mean-offset
   fallback instead of false `ILLUMINATION_MISMATCH`.
4. **Signed newly darkened mask**: for each ROI pixel, `darkening = baseline - (gain * later
   + offset)`; only `darkening >= darkeningThresholdGray` with normalized later intensity
   `<= maxInkPixelNormalizedGray` becomes true. Existing grid lines/axes and previous dots
   are present in the baseline, so only newly visible ink remains.
5. **Grid-line overlap**: binary closing with `closingRadiusPx` bridges any narrow gaps where
   a new dot crosses printed grid lines/axes without erasing the dot.
6. **Connected components (8-neighbour)**: each component is measured in physical units
   (area mm², equivalent diameter, bounding extents mm, aspect ratio, fill ratio, mean
   darkening, mean normalized intensity). Small noise is ignored; all components are scanned
   to completion for diagnostics. Very large/broad regions return
   `Unreadable(BROAD_CHANGE)`; non-dot-like changes return
   `Unreadable(REJECTED_CHANGE_SHAPE)`, including when one valid dot candidate is present
   alongside any rejected changed region (confirmation is withheld).
7. **Continuous centroid + classification**: component centroid in raster pixels is
   converted once with `CanonicalPage.rasterToPageMm`; `Grid01` classification is computed
   from that continuous centroid before returning `OneDot`. No clamping, rounding, or
   snapping occurs. A dot in the 5 mm border outside the grid returns its true continuous
   position and `GridClassification.Outside`, never an edge snap.

## 5. Fixtures and Tests

- **Pure JVM tests**: `InkDetectorJvmTest` (10 tests) builds synthetic canonical grid pages
  and tests 2–4 mm dots, blank/sequence/existing marks, axes/edges/between-cell continuous
  centroids, two simultaneous marks (`Ambiguous`), exposure normalization, shifted-frame
  rejection, broad-change rejection, saturated/uniform bright-paper fallback, medium-shadow
  robust fit, rejected-shape withholding with candidate present, complete broad-change
  diagnostics, explicit `EXPOSURE_OUT_OF_RANGE` / `REGISTRATION_FAILED` /
  `ILLUMINATION_MISMATCH` / `LOW_CONTRAST` reasons, and outer-border `Outside` dot without
  clamping.
- **Instrumentation tests**: `InkDetectorTest` (9 tests) uses the actual rectified worksheet
  fixture from Phase 03 (`OpenCvCanonicalPage.fromMat`), draws 2/3/4 mm black dots on
  canonical Mats, and tests:
  - black 2–4 mm dots at `(-1, 4)`;
  - both axes, edge points (`(-4,5)`, `(4,-5)`, `(-4,0)`), and between-cell `(-1.5, 4)`;
  - outer-border dot `(-4.15, 4)` returning `Outside` at true x≈22 mm;
  - blank pairs, identical frames, existing marks and re-marking the same dot (`NoNewInk`);
  - three-frame sequence blank → `(-1,4)` → `(-1,4)` + `(-2,4)`;
  - two simultaneous marks (`Ambiguous`);
  - slight exposure differences (`alpha=0.90, beta=14` and additive `+8`), blank pages false
    positive check;
  - shifted misregistered frames by `(8,0)` and `(0,-7)` px (`Unreadable`);
  - blurred and broadly shadowed/changed frames (`Unreadable`); the broad-shadow diagnostics
    now retain all scanned components after the full component loop.

## 6. Optional Local Real-Photo Pair Path (Outside Git)

Debug-only instrumentation test `LocalRealInkPairTest` loads `baseline.<ext>` and
`later.<ext>` (`.png`, `.jpg`, `.jpeg`, EXIF orientation applied) from the debug app's
external files directory, rectifies each with Phase 03, converts to canonical grayscale,
and runs `InkDetector.detectNewInk` with no target input. It skips with `Assume` when no pair
exists; real images are never committed or packaged.

Run once to create the directory, push the pair, then run again. Optionally push
`expect.txt` containing `NoNewInk`, `OneDot`, `Ambiguous`, or `Unreadable` to assert the
expected diagnostic; without it the test logs all four valid outcomes without failing:

```bash
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.cephaliclabs.graphtouch.vision.LocalRealInkPairTest

adb shell mkdir -p /sdcard/Android/data/com.cephaliclabs.graphtouch/files/ink-pairs
adb push baseline.jpg \
  /sdcard/Android/data/com.cephaliclabs.graphtouch/files/ink-pairs/baseline.jpg
adb push later.jpg \
  /sdcard/Android/data/com.cephaliclabs.graphtouch/files/ink-pairs/later.jpg
# optional: echo OneDot | adb shell tee \
#   /sdcard/Android/data/com.cephaliclabs.graphtouch/files/ink-pairs/expect.txt

./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.cephaliclabs.graphtouch.vision.LocalRealInkPairTest
```

## 7. Recorded Results

- **Host JVM**: `InkDetectorJvmTest` — 10 tests passing; full JVM suite **40 tests passing**.
- **Physical phone instrumentation** (`23122PCD1I`, Android 16 / API 36):
  `tests="24" failures="0" errors="0" skipped="2"` — 22 executed tests passed (existing
  OpenCV smoke + 11 rectifier + preview + 9 `InkDetectorTest` tests); skipped tests are
  optional `LocalRealFrameTest` and `LocalRealInkPairTest` because no local real images were
  supplied. Synthetic canonical worksheet fixtures only; no physical pair claimed.
- Measured Phase 04 phone metrics (synthetic canonical fixtures):
  - 2 mm dot at `(-1,4)`: centroid `(85.0, 68.5)` mm (error `0.0 mm`), area `4.5625 mm²`,
    mean darkening `208.9`, mean normalized later `27.1`.
  - 3 mm dot at `(-1,4)`: centroid `(85.0102, 68.5)` mm (error `0.0102 mm`), area
    `9.1875 mm²`.
  - 4 mm dot at `(-1,4)`: centroid `(85.0, 68.5)` mm (error `0.0 mm`), area `14.5625 mm²`.
  - Outer-border dot at `(-4.15, 4)`: centroid `(21.8349, 68.5)` mm, classification
    `Outside`, not clamped to grid edge `x=25 mm`.
  - Registration correlations `> 0.9999`; identical clean frames fit identity
    (gain `1.0`, offset `0.0`); exposure-normalized pairs tested separately.
  - 11 px blur: `Unreadable(BLURRY)` — sharpness `0.451 < 0.75` (clean baseline
    `7.041`); contrast floor calibrated to `5.0` after phone testing.
  - Broad shadow rectangle: `Unreadable(BROAD_CHANGE)` — captured region `1620.06 mm²`
    extent `40.25 × 40.25 mm`; high-frequency grid-profile registration correlation
    `0.991/0.986`.
  - Shifted frames `(8,0)` and `(0,-7)` px: `Unreadable(MISREGISTERED_FRAME)` with exact
    shift estimates and correlation `> 0.9997`.
  - Exposure `alpha=0.90, beta=14` and additive `+8`: dot detected and blank pairs returned
    `NoNewInk`.
- **Physical pair (verified)**: real phone camera photos of the printed blank Grid 01
  worksheet and the same sheet with one black ink dot near `(-1, 4)` were pulled from the
  phone, pushed outside Git into app-local `ink-pairs/`, rectified, and passed through
  `InkDetector.detectNewInk` with no target input:
  - result: `OneDot` at page `(84.9784, 68.4483)` mm;
  - graph coordinate `(-1.0011, 4.0026)`, classification
    `OnIntersection(-1, 4)`, radial error `0.0560 mm`;
  - candidate area `3.625 mm²`, equivalent diameter `2.148 mm`, bounding box
    `2.0 × 2.25 mm`, fill `0.806`, mean darkening `77.6`, mean normalized later `95.5`.
  - The initial mis-supplied Test Key photograph was deleted unprocessed; the retaken
    blank-worksheet pair produced the result above. Local app-storage and temp copies were
    removed after the run; no real captures are in Git or the APK. Optional `expect.txt` can
    assert `NoNewInk`/`OneDot`/`Ambiguous`/`Unreadable`.
