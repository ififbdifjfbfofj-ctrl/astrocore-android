# AstroCore Testing Strategy

Status: Draft v0.1

## 1. Test layers
- Unit: capability parsing, metadata validation, math helpers.
- Native unit: star detector, matcher, alignment, stacker.
- Integration: Kotlin/JNI contract and file handoff.
- Device: Camera2 session and actual capture.
- Image quality: fixed reference dataset and metrics.
- Performance: elapsed time, peak memory, thermal behavior.
- Regression: compare output against approved baselines.

## 2. Reference dataset
Create a versioned test dataset with:
- Several night-sky frames.
- Frames with different noise levels.
- Slightly shifted frames.
- Frames with clouds or moving objects.
- Dark frames where useful.
- Expected star-coordinate annotations for a small labelled subset.

Keep source images unchanged. Document source, permission, and licence for every dataset item.

## 3. Image quality checks
Track:
- Star detection precision/recall on labelled samples.
- Alignment residual/error.
- Background noise estimate.
- Star sharpness and roundness.
- Clipped highlights and colour shifts.
- Output dimensions and bit depth.

Do not judge quality only by visual impression.

## 4. Device checks
- Permission denial and recovery.
- App background/foreground transitions.
- Capture cancellation.
- Storage nearly full.
- Unsupported RAW.
- Camera in use by another app.
- Thermal and memory pressure.

## 5. Release gate
A release must pass automated tests, S21 physical-device tests, image regression review, and source-file preservation checks.
