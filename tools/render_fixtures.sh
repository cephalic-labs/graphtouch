#!/usr/bin/env bash
# Local development-only fixture renderer for Phase 03 instrumentation tests.
# Renders only the printable worksheet; never renders or packages the test key.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SOURCE_PDF="$ROOT_DIR/docs/print/GraphTouch-Worksheet.pdf"
OUT_DIR="$ROOT_DIR/app/src/androidTest/assets/fixtures"
OUT_PREFIX="$OUT_DIR/worksheet_200dpi"

mkdir -p "$OUT_DIR"
pdftoppm -gray -r 200 -png -singlefile "$SOURCE_PDF" "$OUT_PREFIX"
echo "Rendered $OUT_PREFIX.png"
