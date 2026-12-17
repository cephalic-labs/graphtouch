# GraphTouch Worksheet Geometry Specification — Grid 01

This document defines the exact physical and mathematical specification for **Grid 01**, the printed A4 worksheet used by GraphTouch.

## 1. Source Documents & Integrity

| File | Size (bytes) | Format / Page Size | SHA-256 | Role & Packaging Rule |
| :--- | :---: | :--- | :--- | :--- |
| `docs/print/GraphTouch-Worksheet.pdf` | 27,505 | PDF 1.3, 1 page, `595.276 × 841.89 pts` (`210.000 × 297.000 mm`, A4 portrait, rot `0`) | `6f6ac3b9e381d185ad101d3eb03e5164a0e4cdf0e9174fb6518fb6c285f241c6` | Student printable worksheet. Preserve unmodified. |
| `docs/print/GraphTouch-Test-Key.pdf` | 27,903 | PDF 1.3, 1 page, `595.276 × 841.89 pts` (`210.000 × 297.000 mm`, A4 portrait, rot `0`) | `43161f92997b50c82de195eb2f908b67c31a5c1209fba01350590d1d51122cdf` | Off-camera acceptance key only. Preserve unmodified; **never** package into the app or copy its trial coordinates into code. |

### Verification Status of PDF Geometry
- **PDF Vector Stream Inspection (Host)**: Verified directly from the decoded ReportLab stream inside `GraphTouch-Worksheet.pdf` (scale factor `2.834646` pt/mm, bottom-left PDF origin converted via `Ymm = 297.0 - y_pdf_mm`). Marker bounding boxes, grid line coordinates, axes, and calibration scale bar match the Grid 01 contract below.
- **OpenCV `DICT_4X4_50` Decode Check (Host)**: **Passed**. Verified using host OpenCV `5.1.0` (`cv2.aruco.ArucoDetector`, `DICT_4X4_50`) on `GraphTouch-Worksheet.pdf` rendered at 300 DPI (`2481 × 3508 px`) across `0°`, `90° CW`, `180°`, and `270° CW` rotations:
  - All 4 markers `{0, 1, 2, 3}` decoded in every rotation with non-canonical detection array orders (`[2, 1, 3, 0]` at `0°`/`270° CW`; `[1, 2, 0, 3]` at `90° CW`/`180°`).
  - `0°` direct pixel-to-mm outer-corner accuracy: max `0.1543 mm`.
  - 16-corner homography (`image_px → page_mm`) reprojection error across all 4 rotations: max `0.0973 mm`, RMS `0.0772 mm`; sheet center mapped to `(gx = 0.0012, gy = 0.0000)`.
- **Physical 100% Print Check (User Observation)**: **Pending** physical printout measurement of the `100 mm` calibration scale bar.

---

## 2. Coordinate Systems

### 2.1 Page Coordinate Frame (`Xmm`, `Ymm`)
- **Paper size**: A4 portrait, `210.0 mm` wide × `297.0 mm` tall.
- **Origin**: `(0.0, 0.0)` at the **top-left** corner of the sheet in portrait orientation.
- **Axes**:
  - `+Xmm` increases to the **right** (`0.0` to `210.0 mm`).
  - `+Ymm` increases **downward** (`0.0` to `297.0 mm`).
- **PDF Stream Reference**: ReportLab emits vector coordinates `(x_pdf, y_pdf)` in millimetres (after `2.834646` cm scaling) from bottom-left; conversion to page coordinates is `Xmm = x_pdf` and `Ymm = 297.0 - y_pdf`.

### 2.2 Graph Coordinate Frame (`gx`, `gy`)
- **Origin**: `(gx = 0.0, gy = 0.0)` at page `(Xmm = 105.0, Ymm = 148.5)` mm.
- **Axes**:
  - `+gx` increases to the **right**.
  - `+gy` increases **UP** (opposite to `+Ymm`).
- **Grid Pitch**: `20.0 mm` per `1.0` graph unit on both axes.
- **Printed Grid Domain**:
  - Inclusive `gx ∈ [-4, 4]` (9 vertical grid lines)
  - Inclusive `gy ∈ [-5, 5]` (11 horizontal grid lines)

---

## 3. Exact Forward & Inverse Coordinate Transforms

### Page Millimetres → Graph Units
```text
gx = (Xmm - 105.0) / 20.0
gy = (148.5 - Ymm) / 20.0
```

### Graph Units → Page Millimetres
```text
Xmm = 105.0 + 20.0 * gx
Ymm = 148.5 - 20.0 * gy
```

### Precision & Non-Clamping Invariants
1. **Retain sub-grid floating-point values**: Do not round `(gx, gy)` to integers during localization or measurement.
2. **Never clamp to grid bounds**: If an ink mark lies outside `gx ∈ [-4, 4]` or `gy ∈ [-5, 5]` (while still validly projected on the sheet), report the actual un-clamped `(gx, gy)`.
3. **Never silently snap a miss to a target or intersection**: Target proximity/tolerance checks belong strictly in post-measurement exercise logic, never in coordinate estimation.

---

## 4. Printed Grid Bounds, Lines & Auxiliary Features

- **Grid Bounding Box (Page mm)**:
  - Top-left grid intersection `(-4, +5)`: `(25.0, 48.5)` mm
  - Bottom-right grid intersection `(+4, -5)`: `(185.0, 248.5)` mm
  - Grid span: `160.0 mm` wide × `200.0 mm` tall.
- **Exact Grid Line Positions (Page mm)**:
  - **Vertical lines (`gx = -4..4`)**: `Xmm = [25.0, 45.0, 65.0, 85.0, 105.0, 125.0, 145.0, 165.0, 185.0]` spanning `Ymm = 48.5..248.5`.
  - **Horizontal lines (`gy = +5..-5`)**: `Ymm = [48.5, 68.5, 88.5, 108.5, 128.5, 148.5, 168.5, 188.5, 208.5, 228.5, 248.5]` spanning `Xmm = 25.0..185.0`.
- **Printed Styling (from `GraphTouch-Worksheet.pdf`)**:
  - Regular grid lines: `0.24 mm` stroke width, `0.74` gray level.
  - Primary axes (`Xmm = 105.0` and `Ymm = 148.5`): `0.42 mm` stroke width, `0.45` gray level.
  - Header (`GraphTouch / CEPHALIC LABS / GRID 01`), axis labels (`X`, `Y`, `-5..5`, `-4..4`), and footer (`Print at 100% / One square = 20 mm`) are outside the grid interior; axis tick numbers lie to the left of `Xmm = 25.0` and below `Ymm = 248.5`.
  - **100 mm Calibration Scale Bar**: Black (`0 G`), `0.28 mm` stroke, horizontal segment from `(55.0, 278.0)` to `(155.0, 278.0)` mm (`100.0 mm` length) with vertical end ticks `Ymm = 276.0..280.0` at `Xmm = 55.0` and `Xmm = 155.0`.

---

## 5. ArUco Fiducial Markers (`DICT_4X4_50`) & Corner Table

- **Dictionary**: OpenCV `DICT_4X4_50`.
- **Physical Size**: `24.0 × 24.0 mm` black outer square per marker (`6 × 6` grid of `4.0 × 4.0 mm` cells: 1-cell black perimeter + `4 × 4` bit payload).
- **Printed Orientation**: All 4 tags are upright in printed portrait orientation.
- **Outer Corner Derivation**: Each outer corner is offset by `(±12.0, ±12.0)` mm from the tag centre `(cx, cy)`.

### Canonical Marker & Outer Corner Table (Page mm)

In OpenCV ArUco detection, `corners[i]` for a single detected tag is ordered `[c0, c1, c2, c3]` clockwise starting from the tag's own upright top-left corner (`c0 = TL`, `c1 = TR`, `c2 = BR`, `c3 = BL`). Because all 4 tags are printed upright on Grid 01, each decoded tag's corner indices map directly to page coordinates as follows:

| Marker ID | Page Role | Centre `(cx, cy)` mm | `c0` (Tag TL) | `c1` (Tag TR) | `c2` (Tag BR) | `c3` (Tag BL) |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: |
| `0` | Top-Left (TL) | `(24.0, 24.0)` | `(12.0, 12.0)` | `(36.0, 12.0)` | `(36.0, 36.0)` | `(12.0, 36.0)` |
| `1` | Top-Right (TR) | `(186.0, 24.0)` | `(174.0, 12.0)` | `(198.0, 12.0)` | `(198.0, 36.0)` | `(174.0, 36.0)` |
| `2` | Bottom-Right (BR) | `(186.0, 273.0)` | `(174.0, 261.0)` | `(198.0, 261.0)` | `(198.0, 285.0)` | `(174.0, 285.0)` |
| `3` | Bottom-Left (BL) | `(24.0, 273.0)` | `(12.0, 261.0)` | `(36.0, 261.0)` | `(36.0, 285.0)` | `(12.0, 285.0)` |

### Orientation-Safe Homography Rules
1. **Ignore detection array order**: OpenCV returns detected markers in arbitrary order. Never assume `ids[0]` is TL or `ids[0..3]` follow a fixed sequence.
2. **Key strictly by `(markerId, cornerIndex)`**: After decoding `ids` and `corners`, match each detected `markerId ∈ {0, 1, 2, 3}` and its 4 decoded corners `(c0, c1, c2, c3)` to the exact `(Xmm, Ymm)` entries in the table above.
3. **Preserve decoded corner order across rotation**: OpenCV aligns `[c0, c1, c2, c3]` to the tag's own decoded orientation regardless of whether the camera or sheet is rotated 0°, 90°, 180°, 270°, or skewed in perspective. Using all 4 detected tags supplies **16 outer-corner correspondences** (`image_px ↔ page_mm`) for homography estimation.
4. **Reject duplicate or unexpected IDs**: Ignore or reject marker IDs outside `{0, 1, 2, 3}` and fail framing cleanly if duplicate IDs or fewer than the required markers are detected.
