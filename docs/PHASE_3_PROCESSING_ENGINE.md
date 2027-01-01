# Phase 3 — Bounded RAW Processing Engine

## Status

| Area | Status |
| --- | --- |
| Native CFA/calibration, star analysis, registration, stacking, denoise, and render algorithms | Implemented; host ground-truth tests pass |
| DNG/TIFF input | Implemented for the explicitly supported subset below |
| File-backed bounded job pipeline | Implemented |
| Streamed PNG and bounded JPEG export | Implemented |
| Compose processing screen, source selection/import, progress, and cancellation | Implemented |
| JVM synthetic DNG/job tests and PNG round-trip test | Added; Android CI result pending at documentation time |
| Android/JNI/Gradle/APK validation | **PENDING CI** |
| Samsung Galaxy S21 Exynos / real-image quality validation | **PENDING — no physical-device test has been performed** |

This is a processing prototype, not a claim of professional astrophotography quality or parity with a manufacturer algorithm.

## Pipeline

```text
DNG/TIFF (read-only)
  → one bounded decoded raw frame
  → CFA tiles with scalar or per-phase black-level calibration
  → file-backed linear-RGB tile cache
  → bounded downsampled analysis image → star detection → star-pair alignment
  → transform-derived source halos → registered tiles
  → average / median / sigma-clipped stack
  → conservative denoise → linear-RGB render
  → streamed PNG + capped-size JPEG + JSON provenance report
```

The source DNGs are never opened for writing. Temporary frame and rendered-tile caches are removed after the job. A failed or cancelled job removes its partial outputs and leaves the source files untouched.

### Memory and disk bounds

- `maxPixelsPerFrame` caps decoded input at 24,000,000 pixels; the decoder also caps file size at 512 MiB.
- Only one decoded raw frame is retained while its tiles are written. Calibrated full frames are not retained in RAM.
- `tileSize` is bounded to 32–256 pixels. Registration assembles only the source halo required by the inverse transform and bilinear kernel, rather than a full-frame resampling buffer.
- `maxAnalysisDimension` bounds each star-analysis image. Analysis accumulators are released after each frame.
- `maxFrames` bounds the sequence (2–32 frames).
- PNG rows are encoded directly from rendered tile-cache rows; no full-resolution Android bitmap or full-image PNG byte array is allocated.
- JPEG export is downsampled directly from rendered tiles to `maxJpegPixels` (default 2,000,000), and only that bounded bitmap is compressed.

Disk usage is proportional to the calibrated input tiles plus the rendered output tiles. It is intentionally a file-backed prototype; available storage should be checked on low-storage devices.

## DNG support and rejection rules

The dependency-free decoder reads TIFF IFDs and single-sample, 16-bit CFA images with strip offsets. It supports:

- little- and big-endian TIFF headers;
- uncompressed, PackBits, and Deflate strips (compression 1, 32773, 8, and 32946);
- scalar black levels and `BlackLevelRepeatDim`/`BlackLevel` patterns;
- `ActiveArea` cropping with CFA/black-pattern phase preserved in sensor coordinates;
- exposure, ISO, camera model, orientation, and `AsShotNeutral` metadata used by the pipeline/report.

It rejects unsupported input with an `IOException` instead of relabeling it or returning guessed pixels:

- JPEG or other non-TIFF data;
- non-16-bit, signed, reversed-fill-order, planar, predicted, or tiled images;
- unsupported compression and non-CFA photometric interpretations;
- per-channel white levels and non-normal orientation (normalize these files first);
- malformed/truncated strip tables or data outside the configured bounds.

AOSP `DngCreator` writes uncompressed strips and a four-value black-level pattern; the pattern path is intentional and covered by native ground truth. Compressed-DNG support beyond the listed codecs is not claimed.

## Alignment behavior

Star detection uses robust background/noise estimates and compact-peak filtering. Alignment estimates a translation/rotation-only transform from star pairs, with distance compatibility checks and bounded candidate scoring. Coordinates are converted from the analysis image back to full-frame coordinates before transform estimation.

The reference frame is the frame with the most detected stars. Its self-registration is explicitly recorded as identity. **A failed match for any other frame fails the job**; the engine never silently substitutes an identity transform or stacks an unregistered frame. At least two usable stars are required for the reference and each moving frame.

Registration uses the inverse transform and a transform-derived source halo. Pixels outside the valid source remain NaN and are excluded by stacking.

## Rendering and exports

- Raw calibration and CFA interpolation produce linear RGB.
- Camera white balance is applied once, during rendering (not again during preprocessing).
- Stack modes are average, median, and sigma-clipped average; non-finite samples are excluded.
- Conservative denoising preserves strong edges and compact bright peaks. It is tile-local in this prototype, so tile seams and advanced sky/foreground separation remain limitations.
- Rendering clamps linear values before gamma and writes packed ARGB tiles.
- PNG is standards-compliant non-interlaced 8-bit RGB with streamed IDAT chunks.
- JPEG uses Android's encoder on a bounded, nearest-neighbor-downsampled export image.
- The JSON report records settings, source metadata, black/CFA patterns, alignments, output paths, and elapsed time.

## Tests and validation

Host native command (also added to `.github/workflows/android.yml`):

```text
c++ -std=c++17 -Wall -Wextra -pedantic -O2 -Iapp/src/main/cpp \
  app/src/main/cpp/processing/analysis.cpp \
  app/src/main/cpp/processing/preprocessing.cpp \
  app/src/main/cpp/processing/rendering.cpp \
  app/src/main/cpp/processing/resampling.cpp \
  app/src/main/cpp/processing/stacking.cpp \
  app/src/test/cpp/processing_tests.cpp \
  -o /tmp/astrocore-processing-tests
/tmp/astrocore-processing-tests
```

The native fixtures cover average/median/sigma-clipped stacking, invalid samples, large-value stability, CFA calibration, per-phase black levels, synthetic star detection, translation and rotation ground truth, explicit alignment failure, bilinear/border resampling, denoising, and rendering.

JVM tests cover real synthetic TIFF/DNG structures (both byte orders, active-area crop, black-level patterns, PackBits, and Deflate), malformed-input rejection, PNG chunk/row round-trip, export bounds, settings validation, cancellation, and a complete synthetic job using a fake native adapter. The fake adapter tests orchestration only; it is not a substitute for JNI or algorithm validation.

Android CI command:

```text
./gradlew --no-daemon checkDebugAarMetadata testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --console=plain
```

No Android build result is claimed in this document until the corresponding CI run is recorded.

## Physical validation checklist — PENDING

- [ ] Capture a genuine RAW_SENSOR sequence on the Samsung Galaxy S21 Exynos.
- [ ] Open the DNGs in an independent reader and compare dimensions, CFA phase, black/white levels, and metadata.
- [ ] Process a fixed labelled sequence and inspect detection/alignment residuals and stacked-image quality.
- [ ] Verify PNG/JPEG dimensions, color, source preservation, cancellation, storage pressure, and repeated jobs.
- [ ] Measure elapsed time, peak memory, disk use, and thermal behavior on the target device.
- [ ] Test imported DNGs with orientation, compression, and calibration variants not covered by the supported subset.

Until these checks are performed, physical-camera and image-quality validation remains **PENDING**.
