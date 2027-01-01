# astrocore-android

[![Android CI](https://github.com/ififbdifjfbfofj-ctrl/astrocore-android/actions/workflows/android.yml/badge.svg)](https://github.com/ififbdifjfbfofj-ctrl/astrocore-android/actions/workflows/android.yml)

AstroCore — Android computational astrophotography application.

The Android Gradle project is at the repository root. Phase 1 provides the Kotlin, Jetpack Compose, and NDK/CMake JNI foundation. Phase 2 adds a direct Camera2 engine:

- Runtime discovery of logical and physical cameras and their reported capabilities.
- Explicit RAW_SENSOR detection; cameras without RAW are never relabeled as DNG captures.
- Lifecycle-aware Camera2 preview and camera selection.
- Runtime CAMERA permission handling and app-specific storage (no storage permission).
- Genuine `ImageFormat.RAW_SENSOR` capture, timestamp-matched `TotalCaptureResult` metadata, and `DngCreator` DNG output.
- Hardware-independent JVM tests for capability models, selection, focus classification, state transitions, cancellation, and RAW timestamp matching.
- Phase 2.1 hardening adds AF-mode/focus-calibration reporting, still-capture RAW requests, stricter DNG input validation, generation-based lifecycle cleanup, and compile-only Android instrumentation smoke tests.

See [Phase 2.1 validation](docs/PHASE_2_1_VALIDATION.md) for exact CI results and the physical-device checklist. Samsung Galaxy S21 Exynos validation is **PENDING**; no physical RAW/DNG test result is claimed.

Phase 3 adds a bounded processing prototype:

- Dependency-free DNG/TIFF decoding for supported 16-bit CFA strips, including Camera2 black-level patterns.
- File-backed CFA tiles, downsampled star analysis, explicit alignment failures, registered tile stacking, denoising, and linear-RGB rendering.
- Streamed PNG, capped-size JPEG export, JSON provenance reports, and a Compose processing screen with selection, import, progress, and cancellation.
- Native synthetic ground-truth tests and JVM synthetic DNG/job/PNG tests. See [Phase 3 processing engine](docs/PHASE_3_PROCESSING_ENGINE.md) for supported formats and limitations.

Captured files are written to `Android/data/com.astrocore/files/Pictures/AstroCore/` on external app-specific storage, with an internal app-files fallback. The Camera screen displays the saved path after a successful capture.

`astrocore-phase0/` contains the original Phase 0 product research and specification documents.

## Build and test

From the repository root:

```text
./gradlew checkDebugAarMetadata testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug
```

The build requires JDK 17, Android SDK platform `android-37.1`, Build Tools `36.0.0`, NDK `28.2.13676358`, and CMake `3.22.1`. GitHub Actions installs these packages, runs the host native tests and the checks above, verifies that `libastrocore-native.so` remains in the APK, and uploads `app-debug.apk` as an artifact.

## Hardware validation

Camera2 implementation and JVM tests do not prove physical-camera behavior. RAW support, preview orientation, long exposures, and DNG output must be validated on the Samsung Galaxy S21 Exynos. No physical-device test result is claimed by this repository.
