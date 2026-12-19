# Phase 07B — Debug Pen-Band Observation

**Status**: host implementation + synthetic tests complete; physical live-track gate pending (no authorized phone attached)  
**Build**: `0.7.1-phase07b` (`versionCode=13`)  
**Branch**: `phase-07b-pen-observation`

This phase adds a debug-only, target-free pen-band observation path. It emits **no audible
guidance**, never scores an exercise, never updates the ink baseline, and does not change
the Phase 06 checker. Tracking is disabled by default; with the debug switch off the
analyzer performs no colour copy or pen-observation work.

## Colour input path

- `camera/ColorSampleFrame.kt`:
  - Copies a bounded, downsampled RGB grid from the existing CameraX `YUV_420_888` stream
    (`ImageAnalysis` output format unchanged) before the single `ImageProxy.close()` in
    `finally`.
  - Uses all three planes (`Y`, `U`, `V`) and respects each plane's `position()`, `limit()`,
    `rowStride`, `pixelStride`, `cropRect` offset/size, and `imageInfo.rotationDegrees`.
  - Longest source dimension is bounded to 320 samples (`sampleStride = ceil(maxDim/320)`),
    so there is no full-resolution colour conversion or second camera binding.
  - Converts limited-range YUV to RGB while copying, then stores only an owned byte array.
    No `ImageProxy`/plane buffer references survive close.
  - `OwnedColorSampleFrame.rawToUpright`/`sampleToUpright` map raw cropped coordinates through
    0/90/180/270° rotation into upright full-resolution camera pixel coordinates shared with
    marker/rectification geometry.
  - The grayscale Y-plane copy for scoring (`YPlaneFrameCopier`) is unchanged.

## Band detection (`GreenBandDetector`)

- Configurable saturated green HSV bounds (`PenDetectionConfig`: hue 70–170°, saturation
  >= 0.45, value >= 0.20, min 4 samples, max 25% of sample grid).
- 8-connected components on the sampled grid; tiny noise components are rejected; large
  green objects over the fraction bound are ignored; **two or more plausible bands are
  `AMBIGUOUS`** and never collapsed to the nearest blob.
- No finger/skin heuristic and no nib/tip claim: the reported `imageLocation` is the centre
  of the observed green band, with sample stride/uncertainty in quality evidence.
- Detection runs before ink-analysis hand/foreground paths and does not depend on the
  scoring hand/foreground veto.

## Observation model (`PenObservation`)

Fields: `frameId`, `generation`, `timestampNanos` + `clockSource`
(`ELAPSED_REALTIME_NANOS`), optional `cameraTimestampNanos`, `state`, `reason`,
`imageLocation` (upright pixels), optional `pageMm`, `quality`, optional geometry source/age/
uncertainty, and upright image dimensions.

States: `MISSING`, `AMBIGUOUS`, `UNCALIBRATED`, `STALE`, `USABLE`.

- `MISSING`: no plausible green band / no colour frame.
- `AMBIGUOUS`: multiple plausible green bands, or motion-inconsistent sudden jump.
- `UNCALIBRATED`: band present but no trustworthy page geometry/transform.
- `STALE`: cached geometry too old, non-monotonic timestamp, or missing fresh input.
- `USABLE`: one band with fresh/verified geometry mapped to page mm.
- Non-usable observations never reuse the previous band/page location; `MISSING`,
  `AMBIGUOUS` and `STALE` observations carry null location/page.

## Geometry gating (`PenGeometryCache`)

- Fresh four-tag geometry from the current upright rectification success is preferred;
  uncertainty is the rectifier's max reprojection error in mm.
- During a short partial obstruction, cached geometry may be used **only** when:
  - orientation is upright (unknown/no-marker unknown does not permit mapping without
    landmarks),
  - at least 2 independent visible markers are detected,
  - every visible landmark corner maps within `2.0 mm` of its Grid 01 expected page corner
    (page-slip check), and
  - cached geometry age is at most `2.0 s`.
  - Reported uncertainty bound = `1.0 mm + max landmark residual + 0.5 mm/s × age`.
- Cache is invalidated on page slip, orientation change, generation/session change,
  non-monotonic timestamp, age overrun, explicit reset, camera restart/lifecycle stop, zoom
  change, and engine close. This cache is **only** for pen observation; scoring continues to
  require strict four-marker validation and never consumes the cached geometry.
- `PenObservationEngine` also enforces motion consistency: a jump larger than 50% of the
  upright image diagonal within 1 s becomes `AMBIGUOUS` and clears the previous band; a
  consistent subsequent observation can reacquire.

## Debug UI and logging

- Debug builds (`FLAG_DEBUGGABLE`) only: compact **Debug pen-band tracking (no guidance)**
  card with an **Enable/Disable pen tracking** control; shows state, reason, band image px,
  band page mm, transform source, geometry age/uncertainty, and estimated update rate Hz.
- Compose `Canvas` overlay draws a green ring at the current band location on the preview
  overlay only (not on canonical/scoring Mats).
- A 1 s no-fresh-observation watchdog marks the overlay `STALE` and clears visible
  location/page; lifecycle stop clears it.
- Existing `LiveFrameTimingAggregator` log adds once-per-second `penFlag=on/off`,
  `penMs=p50/p95`, pen usable gap p50/p95/max, and pen state counts. With tracking off there
  is no colour copy and zero pen work.

## Tests (host)

Total suite: **118 JVM tests, 0 failures** (new 16 tests):

- `ColorSampleFrameTest` (3): non-contiguous Y/U/V buffers, nonzero buffer positions,
  strides/crop, 0/90/180/270° coordinate mapping, bounded downsampling and invalid buffer
  rejection.
- `GreenBandDetectorTest` (5): single band evidence, disappearance/shadow missing, multiple
  plausible bands ambiguous, tiny green noise rejection, rotated-frame location mapping.
- `PenObservationEngineTest` (7): fresh four-tag usable observation with page mm and
  quality; missing/ambiguous/uncalibrated no stale location; cached partial obstruction with
  visible landmarks/age/uncertainty bounds; page slide while covered invalidates cache;
  orientation change and old cache stop guidance; sudden jump rejected then reacquired;
  generation change/backwards timestamp/explicit invalidation reset geometry.
- `LiveFrameTimingTest` (4): added pen timing/counts/gap once-per-second aggregation.

## Outstanding physical gate

No authorized phone was attached (`adb devices -l` empty). Still required:

- Physical setup: flat A4 page taped outside markers, measured 100 mm scale bar, phone
  secured overhead, narrow fluorescent green band near nib with visible tip, natural grip.
- Demonstrate a live usable band track during a natural grip and measure update gaps
  (expected once-per-second log `penFlag=on penMs=... penUsableGapMs=...` plus debug overlay
  update rate).
- Test moving band, stationary grip, two green objects, disappearance, shadow, rotated
  frame, partial marker cover, and page slide while covered; verify no stale visible band
  after loss.
- Compare flag-on vs flag-off timing logs; confirm checker unchanged with tracking off.
- No audible guidance is enabled in 07B and no nib/tip accuracy is claimed.
